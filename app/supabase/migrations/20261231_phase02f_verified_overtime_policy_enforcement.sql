-- Phase 02F: verified tenant overtime policy read + server-side enforcement.
-- Drafts may be saved before policy setup. Submitted requests fail closed until HR verifies a rule.
CREATE OR REPLACE FUNCTION public.rpc_get_overtime_policy(
  p_tenant_id uuid,
  p_work_date date DEFAULT CURRENT_DATE,
  p_work_system text DEFAULT 'FIVE_DAY'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_employee record;
  v_rule record;
  v_budget record;
  v_has_employee boolean := false;
  v_has_budget boolean := false;
  v_can_view_budget boolean := false;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE' AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Keanggotaan tenant aktif tidak ditemukan.'; END IF;

  IF v_membership.employee_id IS NOT NULL THEN
    SELECT e.* INTO v_employee FROM public.employees e
    WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id LIMIT 1;
    v_has_employee := FOUND;
  END IF;

  SELECT r.* INTO v_rule FROM public.overtime_calculation_rules r
  WHERE r.tenant_id = p_tenant_id AND r.is_active = true
    AND r.legal_verification_status = 'VERIFIED' AND r.verified_at IS NOT NULL
    AND r.work_system = p_work_system AND r.workday_type = 'WORKDAY'
    AND r.effective_date <= p_work_date
    AND (r.expiration_date IS NULL OR r.expiration_date >= p_work_date)
  ORDER BY r.effective_date DESC, r.updated_at DESC LIMIT 1;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('configured', false,
      'message', 'Kebijakan lembur WORKDAY belum dikonfigurasi dan diverifikasi HR tenant.');
  END IF;

  IF v_has_employee THEN
    v_can_view_budget :=
      public.rpc_check_tenant_permission_v2(
        p_tenant_id, 'overtime.budget.manage', v_employee.branch_id,
        v_employee.department_id, v_employee.id
      )
      OR public.rpc_check_tenant_permission_v2(
        p_tenant_id, 'overtime.view.team', v_employee.branch_id,
        v_employee.department_id, v_employee.id
      );
    IF v_can_view_budget THEN
      SELECT b.* INTO v_budget FROM public.overtime_budgets b
      WHERE b.tenant_id = p_tenant_id AND b.is_active = true
        AND b.period_month = to_char(p_work_date, 'YYYY-MM')
        AND (
          b.scope_type = 'COMPANY'
          OR (b.scope_type = 'BRANCH' AND b.branch_id = v_employee.branch_id)
          OR (b.scope_type = 'DEPARTMENT' AND b.department_id = v_employee.department_id)
        )
      ORDER BY CASE b.scope_type WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 2 ELSE 1 END DESC
      LIMIT 1;
      v_has_budget := FOUND;
    END IF;
  END IF;

  RETURN jsonb_build_object(
    'configured', true,
    'rule', to_jsonb(v_rule),
    'budget', CASE WHEN v_has_budget THEN to_jsonb(v_budget) ELSE NULL END
  );
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_get_overtime_policy(uuid,date,text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_overtime_policy(uuid,date,text) TO authenticated;

CREATE OR REPLACE FUNCTION public.enforce_verified_overtime_policy_before_insert()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_rule record;
  v_budget record;
  v_duration integer;
  v_daily_limit integer;
  v_weekly_used integer;
  v_monthly_used integer;
  v_budget_used integer;
  v_week_start date;
  v_month_start date;
BEGIN
  IF NEW.status = 'DRAFT' THEN RETURN NEW; END IF;
  IF NEW.workday_type <> 'WORKDAY' THEN
    RAISE EXCEPTION 'Pengajuan lembur hari libur/istirahat belum didukung oleh alur aplikasi ini.';
  END IF;

  SELECT r.* INTO v_rule FROM public.overtime_calculation_rules r
  WHERE r.tenant_id = NEW.tenant_id AND r.is_active = true
    AND r.legal_verification_status = 'VERIFIED' AND r.verified_at IS NOT NULL
    AND r.work_system = NEW.work_system AND r.workday_type = 'WORKDAY'
    AND r.effective_date <= NEW.work_date
    AND (r.expiration_date IS NULL OR r.expiration_date >= NEW.work_date)
  ORDER BY r.effective_date DESC, r.updated_at DESC LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur ditolak: kebijakan lembur tenant belum dikonfigurasi dan diverifikasi HR.';
  END IF;

  v_duration := COALESCE(NEW.estimated_minutes, NEW.duration_minutes, 0);
  IF v_duration <= 0 THEN RAISE EXCEPTION 'Durasi lembur tidak valid.'; END IF;
  v_daily_limit := LEAST(
    v_rule.statutory_daily_max_minutes,
    COALESCE(v_rule.company_daily_max_minutes, v_rule.statutory_daily_max_minutes)
  );
  IF v_duration > v_daily_limit THEN
    RAISE EXCEPTION 'Durasi lembur melebihi batas harian pada kebijakan tenant.';
  END IF;

  v_week_start := date_trunc('week', NEW.work_date::timestamp)::date;
  v_month_start := date_trunc('month', NEW.work_date::timestamp)::date;
  PERFORM pg_advisory_xact_lock(hashtextextended(
    NEW.tenant_id::text || ':' || NEW.employee_id::text || ':' || v_week_start::text, 0
  ));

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
    AND (
      b.scope_type = 'COMPANY'
      OR (b.scope_type = 'BRANCH' AND b.branch_id = NEW.branch_id)
      OR (b.scope_type = 'DEPARTMENT' AND b.department_id = NEW.department_id)
    )
  ORDER BY CASE b.scope_type WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 2 ELSE 1 END DESC
  LIMIT 1;
  IF FOUND AND v_budget.max_hours_quota > 0 THEN
    SELECT COALESCE(SUM(COALESCE(r.estimated_minutes, r.duration_minutes, 0)), 0)::integer
      INTO v_budget_used
    FROM public.overtime_requests r
    WHERE r.tenant_id = NEW.tenant_id
      AND r.work_date >= v_month_start
      AND r.work_date < (v_month_start + interval '1 month')::date
      AND r.status NOT IN ('DRAFT', 'CANCELLED', 'CANCELED', 'REJECTED')
      AND (
        v_budget.scope_type = 'COMPANY'
        OR (v_budget.scope_type = 'BRANCH' AND r.branch_id = v_budget.branch_id)
        OR (v_budget.scope_type = 'DEPARTMENT' AND r.department_id = v_budget.department_id)
      );
    IF v_budget_used + v_duration > CEIL(v_budget.max_hours_quota * 60)::integer THEN
      RAISE EXCEPTION 'Kuota jam lembur pada anggaran periode ini telah terlampaui.';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

REVOKE ALL ON FUNCTION public.enforce_verified_overtime_policy_before_insert() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_enforce_verified_overtime_policy_before_insert ON public.overtime_requests;
CREATE TRIGGER trg_enforce_verified_overtime_policy_before_insert
BEFORE INSERT ON public.overtime_requests
FOR EACH ROW EXECUTE FUNCTION public.enforce_verified_overtime_policy_before_insert();
