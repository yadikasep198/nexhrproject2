-- Phase 02F: close repeated daily-request and concurrent shared-budget quota bypasses.
CREATE OR REPLACE FUNCTION public.enforce_verified_overtime_policy_before_insert()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_rule record;
  v_budget record;
  v_has_budget boolean := false;
  v_duration integer;
  v_daily_limit integer;
  v_daily_used integer;
  v_weekly_used integer;
  v_monthly_used integer;
  v_budget_used integer;
  v_week_start date;
  v_month_start date;
  v_budget_scope_key text;
BEGIN
  IF NEW.status = 'DRAFT' THEN RETURN NEW; END IF;
  IF NEW.workday_type <> 'WORKDAY' OR NEW.work_system <> 'FIVE_DAY'
    OR NEW.overtime_type <> 'PLANNED' THEN
    RAISE EXCEPTION 'Jenis hari, sistem kerja, atau jenis lembur belum didukung oleh alur aplikasi aktif.';
  END IF;
  SELECT r.* INTO v_rule FROM public.overtime_calculation_rules r
  WHERE r.tenant_id = NEW.tenant_id AND r.is_active = true
    AND r.legal_verification_status = 'VERIFIED' AND r.verified_at IS NOT NULL
    AND r.work_system = 'FIVE_DAY' AND r.workday_type = 'WORKDAY'
    AND r.effective_date <= NEW.work_date
    AND (r.expiration_date IS NULL OR r.expiration_date >= NEW.work_date)
  ORDER BY r.effective_date DESC, r.updated_at DESC LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur ditolak: kebijakan lembur tenant belum dikonfigurasi dan diverifikasi HR.';
  END IF;
  v_duration := COALESCE(NEW.estimated_minutes, NEW.duration_minutes, 0);
  IF v_duration <= 0 THEN RAISE EXCEPTION 'Durasi lembur tidak valid.'; END IF;
  v_daily_limit := LEAST(v_rule.statutory_daily_max_minutes,
    COALESCE(v_rule.company_daily_max_minutes, v_rule.statutory_daily_max_minutes));
  v_week_start := date_trunc('week', NEW.work_date::timestamp)::date;
  v_month_start := date_trunc('month', NEW.work_date::timestamp)::date;
  PERFORM pg_advisory_xact_lock(hashtextextended(
    NEW.tenant_id::text || ':' || NEW.employee_id::text || ':D:' || NEW.work_date::text, 0));
  PERFORM pg_advisory_xact_lock(hashtextextended(
    NEW.tenant_id::text || ':' || NEW.employee_id::text || ':W:' || v_week_start::text, 0));
  PERFORM pg_advisory_xact_lock(hashtextextended(
    NEW.tenant_id::text || ':' || NEW.employee_id::text || ':M:' || v_month_start::text, 0));
  SELECT COALESCE(SUM(COALESCE(r.estimated_minutes, r.duration_minutes, 0)), 0)::integer
    INTO v_daily_used
  FROM public.overtime_requests r
  WHERE r.tenant_id = NEW.tenant_id AND r.employee_id = NEW.employee_id
    AND r.work_date = NEW.work_date
    AND r.status NOT IN ('DRAFT', 'CANCELLED', 'CANCELED', 'REJECTED');
  IF v_daily_used + v_duration > v_daily_limit THEN
    RAISE EXCEPTION 'Total lembur harian melebihi batas kebijakan tenant.';
  END IF;
  SELECT COALESCE(SUM(COALESCE(r.estimated_minutes, r.duration_minutes, 0)), 0)::integer
    INTO v_weekly_used
  FROM public.overtime_requests r
  WHERE r.tenant_id = NEW.tenant_id AND r.employee_id = NEW.employee_id
    AND r.work_date >= v_week_start AND r.work_date < v_week_start + 7
    AND r.status NOT IN ('DRAFT', 'CANCELLED', 'CANCELED', 'REJECTED');
  IF v_weekly_used + v_duration > v_rule.statutory_weekly_max_minutes THEN
    RAISE EXCEPTION 'Total lembur mingguan melebihi batas kebijakan tenant.';
  END IF;
  IF v_rule.company_monthly_max_minutes IS NOT NULL THEN
    SELECT COALESCE(SUM(COALESCE(r.estimated_minutes, r.duration_minutes, 0)), 0)::integer
      INTO v_monthly_used
    FROM public.overtime_requests r
    WHERE r.tenant_id = NEW.tenant_id AND r.employee_id = NEW.employee_id
      AND r.work_date >= v_month_start
      AND r.work_date < (v_month_start + interval '1 month')::date
      AND r.status NOT IN ('DRAFT', 'CANCELLED', 'CANCELED', 'REJECTED');
    IF v_monthly_used + v_duration > v_rule.company_monthly_max_minutes THEN
      RAISE EXCEPTION 'Total lembur bulanan melebihi batas kebijakan perusahaan.';
    END IF;
  END IF;
  SELECT b.* INTO v_budget FROM public.overtime_budgets b
  WHERE b.tenant_id = NEW.tenant_id AND b.is_active = true
    AND b.block_on_budget_exceeded = true
    AND b.period_month = to_char(NEW.work_date, 'YYYY-MM')
    AND (b.scope_type = 'COMPANY'
      OR (b.scope_type = 'BRANCH' AND b.branch_id = NEW.branch_id)
      OR (b.scope_type = 'DEPARTMENT' AND b.department_id = NEW.department_id))
  ORDER BY CASE b.scope_type WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 2 ELSE 1 END DESC
  LIMIT 1;
  v_has_budget := FOUND;
  IF v_has_budget THEN
    v_budget_scope_key := CASE v_budget.scope_type
      WHEN 'COMPANY' THEN NEW.tenant_id::text
      WHEN 'BRANCH' THEN COALESCE(v_budget.branch_id::text, '')
      ELSE COALESCE(v_budget.department_id::text, '')
    END;
    PERFORM pg_advisory_xact_lock(hashtextextended(
      NEW.tenant_id::text || ':B:' || v_budget.scope_type || ':' ||
      v_budget_scope_key || ':' || v_budget.period_month, 0));
    SELECT COALESCE(SUM(COALESCE(r.estimated_minutes, r.duration_minutes, 0)), 0)::integer
      INTO v_budget_used
    FROM public.overtime_requests r
    WHERE r.tenant_id = NEW.tenant_id
      AND r.work_date >= v_month_start
      AND r.work_date < (v_month_start + interval '1 month')::date
      AND r.status NOT IN ('DRAFT', 'CANCELLED', 'CANCELED', 'REJECTED')
      AND (v_budget.scope_type = 'COMPANY'
        OR (v_budget.scope_type = 'BRANCH' AND r.branch_id = v_budget.branch_id)
        OR (v_budget.scope_type = 'DEPARTMENT' AND r.department_id = v_budget.department_id));
    IF v_budget_used + v_duration > CEIL(v_budget.max_hours_quota * 60)::integer THEN
      RAISE EXCEPTION 'Kuota jam lembur pada anggaran periode ini telah terlampaui.';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;
