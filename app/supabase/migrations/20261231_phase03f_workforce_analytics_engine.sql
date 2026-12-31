-- =============================================================================
-- NEXHR PHASE 03F — WORKFORCE ANALYTICS & REPORTING ENGINE
-- Migration #59 | Strictly Additive & Idempotent | Zero Hardcoded Operational Data
--
-- Reuses existing Phase 00–03E tables:
--   employees, branches, departments, divisions, positions, job_levels,
--   employee_movements, employee_lifecycle_events, employee_org_assignments,
--   attendance_daily_summaries, attendance_records, overtime_requests,
--   overtime_execution_records, leave_requests, leave_types, leave_transactions,
--   leave_request_balance_references, work_schedules, schedule_assignments,
--   schedule_conflicts, holiday_calendars, working_day_policies,
--   employee_availability_overrides, workforce_demand_plans,
--   workforce_capacity_snapshots, workforce_gap_analyses, workforce_forecasts,
--   workforce_planning_scenarios, workforce_headcount_snapshots.
--
-- Security & Privacy Guarantees:
--   - RLS enabled on all 7 new tables; ZERO policies for anon.
--   - Direct client INSERT blocked (WITH CHECK (false)); mutations only via RPC.
--   - All SECURITY DEFINER RPCs pin search_path and REVOKE EXECUTE from PUBLIC/anon.
--   - ZERO arbitrary SQL execution from client. Strict server-side field allowlist.
--   - Medical leave types & restricted reasons masked unless caller has permission.
--   - Small-group suppression (default < 5) on turnover & retention breakdowns.
--   - Immutable audit log table (workforce_analytics_events).
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Seed Granular Analytics & Reporting Permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('analytics.view.self', 'analytics', 'Lihat analitik kehadiran dan cuti pribadi', FALSE),
  ('analytics.view.team', 'analytics', 'Lihat analitik workforce sesuai cakupan tim/departemen/cabang', FALSE),
  ('analytics.view.company', 'analytics', 'Lihat analitik workforce seluruh perusahaan', TRUE),
  ('analytics.sensitive.view', 'analytics', 'Lihat metrik sensitif turnover, retensi, dan pergerakan', TRUE),
  ('analytics.medical.view', 'analytics', 'Lihat klasifikasi cuti medis/sakit pada analitik dan laporan', TRUE),
  ('analytics.report.build', 'analytics', 'Buat dan simpan konfigurasi Custom Report Builder', FALSE),
  ('analytics.report.export', 'analytics', 'Ekspor laporan analitik ke CSV, XLSX, atau PDF', TRUE),
  ('analytics.policy.manage', 'analytics', 'Kelola threshold alert dan preferensi analitik tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Tenant-Configurable Analytics Preferences & Alert Thresholds
CREATE TABLE IF NOT EXISTS public.workforce_analytics_preferences (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  default_timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (default_timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  min_attendance_rate_pct numeric(5,2) NOT NULL DEFAULT 90.00 CHECK (min_attendance_rate_pct BETWEEN 0 AND 100),
  max_late_rate_pct numeric(5,2) NOT NULL DEFAULT 10.00 CHECK (max_late_rate_pct BETWEEN 0 AND 100),
  max_overtime_hours_per_employee numeric(6,2) NOT NULL DEFAULT 40.00 CHECK (max_overtime_hours_per_employee >= 0),
  max_leave_utilization_pct numeric(5,2) NOT NULL DEFAULT 80.00 CHECK (max_leave_utilization_pct BETWEEN 0 AND 100),
  max_monthly_turnover_pct numeric(5,2) NOT NULL DEFAULT 5.00 CHECK (max_monthly_turnover_pct BETWEEN 0 AND 100),
  shortage_alert_gap_pct numeric(5,2) NOT NULL DEFAULT -5.00 CHECK (shortage_alert_gap_pct <= 0),
  min_shift_coverage_pct numeric(5,2) NOT NULL DEFAULT 90.00 CHECK (min_shift_coverage_pct BETWEEN 0 AND 100),
  small_group_min_size integer NOT NULL DEFAULT 5 CHECK (small_group_min_size >= 3),
  new_hire_retention_days integer NOT NULL DEFAULT 90 CHECK (new_hire_retention_days BETWEEN 30 AND 365),
  updated_by uuid NULL REFERENCES auth.users(id),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Persisted Cross-Module Analytics Snapshots
CREATE TABLE IF NOT EXISTS public.workforce_analytics_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta',
  data_nature text NOT NULL DEFAULT 'CURRENT_MEASUREMENT'
    CHECK (data_nature IN ('HISTORICAL_FACT', 'CURRENT_MEASUREMENT', 'STATISTICAL_ESTIMATE')),
  formula_version text NOT NULL DEFAULT 'phase03f-v1',
  metrics_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  computed_by uuid NULL REFERENCES auth.users(id),
  computed_at timestamptz NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start)
);

CREATE INDEX IF NOT EXISTS idx_wfa_snapshots_tenant_period
  ON public.workforce_analytics_snapshots (tenant_id, period_start DESC, period_end DESC);

-- 4. Custom Report Builder Definitions (allowlisted fields only, zero raw SQL)
CREATE TABLE IF NOT EXISTS public.workforce_report_definitions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  report_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  category text NOT NULL CHECK (category IN (
    'WORKFORCE', 'ATTENDANCE', 'LEAVE', 'SCHEDULING', 'PLANNING', 'MOVEMENTS', 'RETENTION'
  )),
  selected_fields text[] NOT NULL DEFAULT ARRAY[]::text[],
  filters jsonb NOT NULL DEFAULT '{}'::jsonb,
  date_range_start date NULL,
  date_range_end date NULL,
  group_by text NULL,
  sort_by text NULL,
  sort_direction text NOT NULL DEFAULT 'DESC' CHECK (sort_direction IN ('ASC', 'DESC')),
  is_shared boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  owner_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, report_code),
  CHECK (date_range_end IS NULL OR date_range_start IS NULL OR date_range_end >= date_range_start)
);

CREATE INDEX IF NOT EXISTS idx_wfa_report_defs_tenant
  ON public.workforce_report_definitions (tenant_id, category, updated_at DESC);

-- 5. Report Execution History
CREATE TABLE IF NOT EXISTS public.workforce_report_runs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  report_definition_id uuid NULL REFERENCES public.workforce_report_definitions(id) ON DELETE SET NULL,
  category text NOT NULL,
  parameters_snapshot jsonb NOT NULL DEFAULT '{}'::jsonb,
  fields_returned text[] NOT NULL DEFAULT ARRAY[]::text[],
  row_count integer NOT NULL DEFAULT 0 CHECK (row_count >= 0),
  duration_ms integer NOT NULL DEFAULT 0 CHECK (duration_ms >= 0),
  status text NOT NULL DEFAULT 'COMPLETED' CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED', 'DENIED')),
  error_message text NULL,
  executed_by uuid NOT NULL REFERENCES auth.users(id),
  executed_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfa_report_runs_tenant_time
  ON public.workforce_report_runs (tenant_id, executed_at DESC);

-- 6. Export Audit Center (CSV / XLSX / PDF)
CREATE TABLE IF NOT EXISTS public.workforce_report_exports (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  report_run_id uuid NULL REFERENCES public.workforce_report_runs(id) ON DELETE SET NULL,
  report_definition_id uuid NULL REFERENCES public.workforce_report_definitions(id) ON DELETE SET NULL,
  category text NOT NULL,
  export_format text NOT NULL CHECK (export_format IN ('CSV', 'XLSX', 'PDF')),
  file_name text NOT NULL,
  exported_fields text[] NOT NULL DEFAULT ARRAY[]::text[],
  row_count integer NOT NULL DEFAULT 0 CHECK (row_count >= 0),
  file_size_bytes bigint NOT NULL DEFAULT 0 CHECK (file_size_bytes >= 0),
  sha256_checksum text NULL,
  contains_sensitive_fields boolean NOT NULL DEFAULT false,
  storage_path text NULL,
  expires_at timestamptz NULL,
  status text NOT NULL DEFAULT 'GENERATED' CHECK (status IN ('PENDING', 'GENERATED', 'DOWNLOADED', 'EXPIRED', 'FAILED')),
  exported_by uuid NOT NULL REFERENCES auth.users(id),
  exported_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfa_report_exports_tenant_time
  ON public.workforce_report_exports (tenant_id, exported_at DESC);

-- 7. Rule-Based Workforce Insights (Data-Backed, Zero Subjective Individual Scoring)
CREATE TABLE IF NOT EXISTS public.workforce_insights (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  insight_code text NOT NULL,
  source_module text NOT NULL CHECK (source_module IN (
    'ATTENDANCE', 'LEAVE', 'SCHEDULING', 'PLANNING', 'MOVEMENTS', 'RETENTION'
  )),
  severity text NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
  title text NOT NULL,
  explanation text NOT NULL,
  metric_key text NOT NULL,
  metric_value numeric(12,2) NOT NULL,
  threshold_value numeric(12,2) NOT NULL,
  unit text NOT NULL DEFAULT '',
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  data_source text NOT NULL,
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ACKNOWLEDGED', 'RESOLVED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, insight_code, period_start, period_end)
);

CREATE INDEX IF NOT EXISTS idx_wfa_insights_tenant_active
  ON public.workforce_insights (tenant_id, status, severity, created_at DESC);

-- 8. Immutable Analytics Audit Trail
CREATE TABLE IF NOT EXISTS public.workforce_analytics_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  event_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfa_events_tenant_time
  ON public.workforce_analytics_events (tenant_id, recorded_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_workforce_analytics_events_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'workforce_analytics_events bersifat immutable dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_workforce_analytics_events_mutation ON public.workforce_analytics_events;
CREATE TRIGGER trg_block_workforce_analytics_events_mutation
  BEFORE UPDATE OR DELETE ON public.workforce_analytics_events
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_workforce_analytics_events_mutation();

-- 9. Privacy-Safe Aggregate View (security_invoker = true, ZERO PII)
CREATE OR REPLACE VIEW public.v_wfa_org_headcount_current
WITH (security_invoker = true) AS
SELECT
  e.tenant_id,
  e.branch_id,
  e.department_id,
  e.division_id,
  e.position_id,
  e.job_level_id,
  e.employment_status,
  COALESCE(e.employment_type, 'FULL_TIME') AS employment_type,
  COUNT(*)::integer AS total_headcount,
  COUNT(*) FILTER (WHERE e.is_active = true AND e.lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD', 'RESIGNATION_SUBMITTED'))::integer AS active_headcount,
  COUNT(*) FILTER (WHERE e.is_active = false OR e.lifecycle_state IN ('SUSPENDED', 'RESIGNED', 'TERMINATED', 'ARCHIVED'))::integer AS inactive_headcount
FROM public.employees e
GROUP BY
  e.tenant_id,
  e.branch_id,
  e.department_id,
  e.division_id,
  e.position_id,
  e.job_level_id,
  e.employment_status,
  COALESCE(e.employment_type, 'FULL_TIME');

-- 10. Zero-Trust RLS on ALL 7 Phase 03F Tables (ZERO policies for anon, direct writes blocked)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'workforce_analytics_preferences',
    'workforce_analytics_snapshots',
    'workforce_report_definitions',
    'workforce_report_runs',
    'workforce_report_exports',
    'workforce_insights',
    'workforce_analytics_events'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_read ON public.%I', tbl, tbl);
    EXECUTE format($p$
      CREATE POLICY %I_read ON public.%I
      FOR SELECT TO authenticated
      USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid()
            AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (m.expires_at IS NULL OR m.expires_at > now())
            AND (
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'analytics.view.team', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'analytics.view.company', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'workforce.overview.view_company', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'workforce.overview.view_dept', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'workforce.overview.view_team', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, tbl, tbl, tbl, tbl, tbl, tbl, tbl, tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_write ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_write ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl, tbl);
  END LOOP;
END $$;

-- 11. Helper Functions: Active Membership & Role-Scope Enforcement
CREATE OR REPLACE FUNCTION public.fn_wfa_has_active_membership(p_tenant_id uuid)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Akses ditolak: sesi autentikasi tidak ditemukan.';
  END IF;
  SELECT m.employee_id INTO v_emp_id
  FROM public.memberships m
  WHERE m.user_id = auth.uid()
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;
  RETURN v_emp_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.fn_wfa_is_medical_leave(p_code text, p_name text)
RETURNS boolean
LANGUAGE sql
IMMUTABLE
SET search_path = pg_catalog, public, pg_temp
AS $$
  SELECT (
    upper(COALESCE(p_code, '')) LIKE '%SICK%'
    OR upper(COALESCE(p_code, '')) LIKE '%SAKIT%'
    OR upper(COALESCE(p_code, '')) LIKE '%MED%'
    OR lower(COALESCE(p_name, '')) LIKE '%sakit%'
    OR lower(COALESCE(p_name, '')) LIKE '%medis%'
    OR lower(COALESCE(p_name, '')) LIKE '%dokter%'
  );
$$;

CREATE OR REPLACE FUNCTION public.fn_wfa_caller_scope(p_tenant_id uuid)
RETURNS TABLE (
  employee_id uuid,
  branch_id uuid,
  department_id uuid,
  can_view_company boolean,
  can_view_team boolean,
  can_view_sensitive boolean,
  can_view_medical boolean,
  can_build_report boolean,
  can_export_report boolean,
  can_manage_policy boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_branch_id uuid;
  v_dept_id uuid;
BEGIN
  v_emp_id := public.fn_wfa_has_active_membership(p_tenant_id);
  IF v_emp_id IS NOT NULL THEN
    SELECT e.branch_id, e.department_id INTO v_branch_id, v_dept_id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id AND e.id = v_emp_id;
  END IF;

  RETURN QUERY SELECT
    v_emp_id,
    v_branch_id,
    v_dept_id,
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.overview.view_company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.team', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.overview.view_dept', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.overview.view_team', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.team', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.sensitive.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.turnover.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.medical.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.medical.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.report.build', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.overview.view_company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.report.export', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.analytics.export', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ),
    (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.policy.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    );
END;
$$;

-- 12. RPC: Upsert Tenant Analytics Preferences
CREATE OR REPLACE FUNCTION public.rpc_upsert_analytics_preferences_v1(
  p_tenant_id uuid,
  p_default_timezone_id text DEFAULT 'Asia/Jakarta',
  p_min_attendance_rate_pct numeric DEFAULT 90.0,
  p_max_late_rate_pct numeric DEFAULT 10.0,
  p_max_overtime_hours_per_employee numeric DEFAULT 40.0,
  p_max_leave_utilization_pct numeric DEFAULT 80.0,
  p_max_monthly_turnover_pct numeric DEFAULT 5.0,
  p_shortage_alert_gap_pct numeric DEFAULT -5.0,
  p_min_shift_coverage_pct numeric DEFAULT 90.0,
  p_small_group_min_size integer DEFAULT 5,
  p_new_hire_retention_days integer DEFAULT 90
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_row public.workforce_analytics_preferences%ROWTYPE;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_manage_policy THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin analytics.policy.manage.';
  END IF;
  IF p_default_timezone_id NOT IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura') THEN
    RAISE EXCEPTION 'Timezone tidak valid: gunakan Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura.';
  END IF;
  IF p_small_group_min_size < 3 THEN
    RAISE EXCEPTION 'Batas privasi kelompok kecil minimal 3 karyawan.';
  END IF;

  INSERT INTO public.workforce_analytics_preferences (
    tenant_id, default_timezone_id, min_attendance_rate_pct, max_late_rate_pct,
    max_overtime_hours_per_employee, max_leave_utilization_pct, max_monthly_turnover_pct,
    shortage_alert_gap_pct, min_shift_coverage_pct, small_group_min_size,
    new_hire_retention_days, updated_by, updated_at
  )
  VALUES (
    p_tenant_id, p_default_timezone_id, p_min_attendance_rate_pct, p_max_late_rate_pct,
    p_max_overtime_hours_per_employee, p_max_leave_utilization_pct, p_max_monthly_turnover_pct,
    p_shortage_alert_gap_pct, p_min_shift_coverage_pct, p_small_group_min_size,
    p_new_hire_retention_days, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    default_timezone_id = EXCLUDED.default_timezone_id,
    min_attendance_rate_pct = EXCLUDED.min_attendance_rate_pct,
    max_late_rate_pct = EXCLUDED.max_late_rate_pct,
    max_overtime_hours_per_employee = EXCLUDED.max_overtime_hours_per_employee,
    max_leave_utilization_pct = EXCLUDED.max_leave_utilization_pct,
    max_monthly_turnover_pct = EXCLUDED.max_monthly_turnover_pct,
    shortage_alert_gap_pct = EXCLUDED.shortage_alert_gap_pct,
    min_shift_coverage_pct = EXCLUDED.min_shift_coverage_pct,
    small_group_min_size = EXCLUDED.small_group_min_size,
    new_hire_retention_days = EXCLUDED.new_hire_retention_days,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.workforce_analytics_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'PREFERENCES_UPDATED', 'PREFERENCES', v_row.id, auth.uid(), to_jsonb(v_row));

  RETURN jsonb_build_object('preferences', to_jsonb(v_row));
END;
$$;

-- 13. RPC: Unified Cross-Module Workforce Analytics Dashboard (Live Supabase Aggregation)
CREATE OR REPLACE FUNCTION public.rpc_get_workforce_analytics_dashboard_v1(
  p_tenant_id uuid,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL,
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_division_id uuid DEFAULT NULL,
  p_position_id uuid DEFAULT NULL,
  p_job_level_id uuid DEFAULT NULL,
  p_employment_status text DEFAULT NULL,
  p_employment_type text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_pref public.workforce_analytics_preferences%ROWTYPE;
  v_start date;
  v_end date;
  v_tz text;
  v_eff_branch_id uuid;
  v_eff_dept_id uuid;
  v_min_group integer;
  v_retention_days integer;

  v_overview jsonb;
  v_distribution jsonb;
  v_attendance jsonb;
  v_leave jsonb;
  v_scheduling jsonb;
  v_planning jsonb;
  v_movements jsonb;
  v_retention jsonb;
  v_insights jsonb;
  v_filters_meta jsonb;
  v_formulas jsonb;

  v_opening_hc integer := 0;
  v_closing_hc integer := 0;
  v_avg_hc numeric := 0;
  v_separations integer := 0;
  v_voluntary_sep integer := 0;
  v_involuntary_sep integer := 0;
  v_new_hires integer := 0;
  v_cohort_total integer := 0;
  v_cohort_retained integer := 0;
  v_turnover_rate numeric := NULL;
  v_retention_rate numeric := NULL;
  v_new_hire_ret_rate numeric := NULL;
  v_suppress_turnover boolean := false;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_view_company AND NOT v_scope.can_view_team THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin melihat analitik workforce perusahaan/tim.';
  END IF;

  SELECT * INTO v_pref
  FROM public.workforce_analytics_preferences
  WHERE tenant_id = p_tenant_id;

  v_tz := COALESCE(NULLIF(trim(p_timezone_id), ''), v_pref.default_timezone_id, 'Asia/Jakarta');
  IF v_tz NOT IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura') THEN
    v_tz := 'Asia/Jakarta';
  END IF;

  v_end := COALESCE(p_end_date, (now() AT TIME ZONE v_tz)::date);
  v_start := COALESCE(p_start_date, v_end - 29);
  IF v_end < v_start THEN
    RAISE EXCEPTION 'Tanggal akhir harus lebih besar atau sama dengan tanggal awal.';
  END IF;
  IF (v_end - v_start) > 366 THEN
    RAISE EXCEPTION 'Rentang analisis maksimal 366 hari per permintaan.';
  END IF;

  -- Enforce server-side organizational scope for Managers / Supervisors
  IF v_scope.can_view_company THEN
    v_eff_branch_id := p_branch_id;
    v_eff_dept_id := p_department_id;
  ELSE
    IF p_branch_id IS NOT NULL AND v_scope.branch_id IS NOT NULL AND p_branch_id <> v_scope.branch_id THEN
      RAISE EXCEPTION 'Akses ditolak: cabang di luar cakupan tanggung jawab Anda.';
    END IF;
    IF p_department_id IS NOT NULL AND v_scope.department_id IS NOT NULL AND p_department_id <> v_scope.department_id THEN
      RAISE EXCEPTION 'Akses ditolak: departemen di luar cakupan tanggung jawab Anda.';
    END IF;
    v_eff_branch_id := COALESCE(p_branch_id, v_scope.branch_id);
    v_eff_dept_id := COALESCE(p_department_id, v_scope.department_id);
  END IF;

  v_min_group := COALESCE(v_pref.small_group_min_size, 5);
  v_retention_days := COALESCE(v_pref.new_hire_retention_days, 90);

  -- A. Workforce Overview & Historical Opening/Closing Headcount
  WITH filtered_emp AS (
    SELECT e.*
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_status, '')), '') IS NULL OR e.employment_status = upper(trim(p_employment_status)))
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  )
  SELECT
    COUNT(*) FILTER (WHERE fe.join_date < v_start AND (fe.resignation_date IS NULL OR fe.resignation_date >= v_start) AND (fe.termination_date IS NULL OR fe.termination_date >= v_start))::integer,
    COUNT(*) FILTER (WHERE fe.join_date <= v_end AND (fe.resignation_date IS NULL OR fe.resignation_date > v_end) AND (fe.termination_date IS NULL OR fe.termination_date > v_end))::integer,
    COUNT(*) FILTER (WHERE fe.join_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE (fe.resignation_date BETWEEN v_start AND v_end) OR (fe.termination_date BETWEEN v_start AND v_end))::integer,
    COUNT(*) FILTER (WHERE fe.resignation_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE fe.termination_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE fe.join_date <= (v_end - v_retention_days))::integer,
    COUNT(*) FILTER (WHERE fe.join_date <= (v_end - v_retention_days) AND fe.is_active = true AND fe.lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD', 'RESIGNATION_SUBMITTED'))::integer
  INTO v_opening_hc, v_closing_hc, v_new_hires, v_separations, v_voluntary_sep, v_involuntary_sep, v_cohort_total, v_cohort_retained
  FROM filtered_emp fe;

  v_avg_hc := (v_opening_hc + v_closing_hc)::numeric / 2.0;
  v_suppress_turnover := (v_closing_hc > 0 AND v_closing_hc < v_min_group) OR NOT v_scope.can_view_sensitive;

  IF NOT v_suppress_turnover AND v_avg_hc > 0 THEN
    v_turnover_rate := round((v_separations::numeric / v_avg_hc) * 100.0, 2);
  END IF;
  IF NOT v_suppress_turnover AND v_opening_hc > 0 THEN
    v_retention_rate := round(GREATEST(0, (v_opening_hc - v_separations)::numeric / v_opening_hc::numeric) * 100.0, 2);
  END IF;
  IF NOT v_suppress_turnover AND v_cohort_total >= v_min_group THEN
    v_new_hire_ret_rate := round((v_cohort_retained::numeric / v_cohort_total::numeric) * 100.0, 2);
  END IF;

  WITH filtered_emp AS (
    SELECT e.*
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_status, '')), '') IS NULL OR e.employment_status = upper(trim(p_employment_status)))
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  ),
  latest_gap AS (
    SELECT
      COALESCE(SUM(CASE WHEN g.headcount_gap < 0 THEN ABS(g.headcount_gap) ELSE 0 END), 0)::integer AS shortage_hc,
      COALESCE(SUM(CASE WHEN g.headcount_gap > 0 THEN g.headcount_gap ELSE 0 END), 0)::integer AS surplus_hc,
      ROUND(COALESCE(AVG(g.utilization_pct), 0), 2) AS avg_util_pct
    FROM (
      SELECT DISTINCT ON (COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid), COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid))
        ga.headcount_gap, ga.utilization_pct
      FROM public.workforce_gap_analyses ga
      WHERE ga.tenant_id = p_tenant_id
        AND (v_eff_branch_id IS NULL OR ga.branch_id = v_eff_branch_id)
        AND (v_eff_dept_id IS NULL OR ga.department_id = v_eff_dept_id)
        AND ga.period_start <= v_end AND ga.period_end >= v_start
      ORDER BY COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
               COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid),
               ga.computed_at DESC
    ) g
  ),
  latest_cap AS (
    SELECT COALESCE(SUM(c.available_headcount), 0)::integer AS avail_hc
    FROM (
      SELECT DISTINCT ON (COALESCE(cs.branch_id, '00000000-0000-0000-0000-000000000000'::uuid), COALESCE(cs.department_id, '00000000-0000-0000-0000-000000000000'::uuid))
        cs.available_headcount
      FROM public.workforce_capacity_snapshots cs
      WHERE cs.tenant_id = p_tenant_id
        AND (v_eff_branch_id IS NULL OR cs.branch_id = v_eff_branch_id)
        AND (v_eff_dept_id IS NULL OR cs.department_id = v_eff_dept_id)
        AND cs.period_start <= v_end AND cs.period_end >= v_start
      ORDER BY COALESCE(cs.branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
               COALESCE(cs.department_id, '00000000-0000-0000-0000-000000000000'::uuid),
               cs.computed_at DESC
    ) c
  )
  SELECT jsonb_build_object(
    'total_workforce', (SELECT COUNT(*)::integer FROM filtered_emp),
    'active_employees', (SELECT COUNT(*) FILTER (WHERE is_active = true AND lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD', 'RESIGNATION_SUBMITTED'))::integer FROM filtered_emp),
    'inactive_employees', (SELECT COUNT(*) FILTER (WHERE is_active = false OR lifecycle_state IN ('SUSPENDED', 'RESIGNED', 'TERMINATED', 'ARCHIVED'))::integer FROM filtered_emp),
    'new_hires', v_new_hires,
    'resigned_employees', CASE WHEN v_suppress_turnover THEN NULL ELSE v_voluntary_sep END,
    'terminated_employees', CASE WHEN v_suppress_turnover THEN NULL ELSE v_involuntary_sep END,
    'turnover_rate_pct', v_turnover_rate,
    'turnover_suppressed_for_privacy', v_suppress_turnover,
    'workforce_growth_pct', CASE WHEN v_opening_hc > 0 THEN round(((v_closing_hc - v_opening_hc)::numeric / v_opening_hc::numeric) * 100.0, 2) ELSE NULL END,
    'opening_headcount', v_opening_hc,
    'closing_headcount', v_closing_hc,
    'available_workforce', (SELECT avail_hc FROM latest_cap),
    'utilization_pct', (SELECT avg_util_pct FROM latest_gap),
    'shortage_headcount', (SELECT shortage_hc FROM latest_gap),
    'surplus_headcount', (SELECT surplus_hc FROM latest_gap)
  ) INTO v_overview;

  -- Distribution by department (active headcount)
  SELECT COALESCE(jsonb_agg(row_to_json(d)), '[]'::jsonb) INTO v_distribution
  FROM (
    SELECT
      COALESCE(dep.name, 'Tanpa Departemen') AS label,
      COUNT(*)::integer AS count
    FROM public.employees e
    LEFT JOIN public.departments dep ON dep.id = e.department_id
    WHERE e.tenant_id = p_tenant_id
      AND e.is_active = true
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_status, '')), '') IS NULL OR e.employment_status = upper(trim(p_employment_status)))
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
    GROUP BY COALESCE(dep.name, 'Tanpa Departemen')
    ORDER BY count DESC, label ASC
    LIMIT 12
  ) d;

  -- B. Attendance Analytics (unique employee+work_date daily summaries; NEVER counts holidays/rest/leave as absent)
  WITH scoped_emp AS (
    SELECT e.id, e.department_id, e.branch_id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_status, '')), '') IS NULL OR e.employment_status = upper(trim(p_employment_status)))
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  ),
  att AS (
    SELECT s.*, se.department_id, se.branch_id
    FROM public.attendance_daily_summaries s
    JOIN scoped_emp se ON se.id = s.employee_id
    WHERE s.tenant_id = p_tenant_id
      AND s.work_date BETWEEN v_start AND v_end
  ),
  ot AS (
    SELECT
      COALESCE(SUM(COALESCE(er.verified_minutes, er.actual_minutes, orq.approved_minutes, 0)), 0)::numeric AS approved_ot_minutes,
      COUNT(DISTINCT orq.id)::integer AS approved_ot_count
    FROM public.overtime_requests orq
    JOIN scoped_emp se ON se.id = orq.employee_id
    LEFT JOIN public.overtime_execution_records er ON er.overtime_request_id = orq.id AND er.tenant_id = p_tenant_id
    WHERE orq.tenant_id = p_tenant_id
      AND orq.work_date BETWEEN v_start AND v_end
      AND orq.status IN ('APPROVED', 'COMPLETED', 'PENDING_VERIFICATION', 'VERIFIED')
  ),
  trends AS (
    SELECT
      a.work_date::text AS date_label,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::integer AS present_count,
      COUNT(*) FILTER (WHERE a.daily_status = 'LATE')::integer AS late_count,
      COUNT(*) FILTER (WHERE a.daily_status = 'ABSENT')::integer AS absent_count,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE'))::integer AS workday_records
    FROM att a
    GROUP BY a.work_date
    ORDER BY a.work_date ASC
    LIMIT 90
  ),
  by_dept AS (
    SELECT
      COALESCE(d.name, 'Tanpa Departemen') AS label,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::integer AS attended,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE'))::integer AS scheduled_workdays,
      COUNT(*) FILTER (WHERE a.daily_status = 'LATE')::integer AS late_count,
      COUNT(*) FILTER (WHERE a.daily_status = 'ABSENT')::integer AS absent_count
    FROM att a
    LEFT JOIN public.departments d ON d.id = a.department_id
    GROUP BY COALESCE(d.name, 'Tanpa Departemen')
    ORDER BY label ASC
    LIMIT 12
  )
  SELECT jsonb_build_object(
    'total_workday_records', COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE'))::integer,
    'present_count', COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::integer,
    'late_count', COUNT(*) FILTER (WHERE daily_status = 'LATE')::integer,
    'early_departure_count', COUNT(*) FILTER (WHERE daily_status = 'EARLY_DEPARTURE')::integer,
    'absent_count', COUNT(*) FILTER (WHERE daily_status = 'ABSENT')::integer,
    'missed_check_in_count', COUNT(*) FILTER (WHERE first_check_in_at IS NULL AND daily_status IN ('INCOMPLETE', 'ABSENT'))::integer,
    'missed_check_out_count', COUNT(*) FILTER (WHERE first_check_in_at IS NOT NULL AND (last_check_out_at IS NULL OR has_open_session = true) AND daily_status NOT IN ('ON_LEAVE', 'HOLIDAY', 'REST_DAY'))::integer,
    'on_leave_days', COUNT(*) FILTER (WHERE daily_status = 'ON_LEAVE')::integer,
    'holiday_days', COUNT(*) FILTER (WHERE daily_status = 'HOLIDAY')::integer,
    'rest_days', COUNT(*) FILTER (WHERE daily_status = 'REST_DAY')::integer,
    'attendance_rate_pct', CASE
      WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE'))::numeric) * 100.0, 2)
      ELSE NULL END,
    'late_rate_pct', CASE
      WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status = 'LATE')::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::numeric) * 100.0, 2)
      ELSE NULL END,
    'approved_overtime_hours', round((SELECT approved_ot_minutes FROM ot) / 60.0, 2),
    'approved_overtime_requests', (SELECT approved_ot_count FROM ot),
    'trends', COALESCE((SELECT jsonb_agg(row_to_json(t)) FROM trends t), '[]'::jsonb),
    'by_department', COALESCE((SELECT jsonb_agg(row_to_json(bd)) FROM by_dept bd), '[]'::jsonb)
  ) INTO v_attendance
  FROM att;

  -- C. Leave Analytics (separates APPROVED vs PENDING vs CANCELLED; masks medical types unless authorized)
  WITH scoped_emp AS (
    SELECT e.id, e.department_id, e.branch_id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_status, '')), '') IS NULL OR e.employment_status = upper(trim(p_employment_status)))
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  ),
  lr AS (
    SELECT
      r.id, r.status, r.duration_units, r.start_date, se.department_id, se.branch_id,
      CASE
        WHEN NOT v_scope.can_view_medical AND public.fn_wfa_is_medical_leave(lt.code, lt.name) THEN 'Cuti Medis (Disamarkan)'
        ELSE COALESCE(lt.name, 'Cuti Lainnya')
      END AS masked_type_name
    FROM public.leave_requests r
    JOIN scoped_emp se ON se.id = r.employee_id
    LEFT JOIN public.leave_types lt ON lt.id = r.leave_type_id
    WHERE r.tenant_id = p_tenant_id
      AND r.start_date <= v_end AND r.end_date >= v_start
  ),
  ledger AS (
    SELECT
      COALESCE(SUM(CASE WHEN t.transaction_type IN ('OPENING_BALANCE', 'ACCRUAL', 'CARRY_OVER', 'ADJUSTMENT') AND t.quantity > 0 THEN t.quantity ELSE 0 END), 0)::numeric AS total_credited,
      COALESCE(SUM(CASE WHEN t.transaction_type = 'USAGE' THEN ABS(t.quantity) ELSE 0 END), 0)::numeric AS total_consumed,
      COALESCE(SUM(CASE WHEN t.transaction_type = 'RESERVATION' THEN ABS(t.quantity) ELSE 0 END), 0)::numeric AS total_reserved_raw,
      COALESCE(SUM(CASE WHEN t.transaction_type = 'RESERVATION_RELEASE' THEN ABS(t.quantity) ELSE 0 END), 0)::numeric AS total_released
    FROM public.leave_transactions t
    JOIN scoped_emp se ON se.id = t.employee_id
    WHERE t.tenant_id = p_tenant_id
      AND t.effective_date <= v_end
  ),
  by_type AS (
    SELECT
      masked_type_name AS label,
      COUNT(*) FILTER (WHERE status = 'APPROVED')::integer AS approved_count,
      COALESCE(SUM(duration_units) FILTER (WHERE status = 'APPROVED'), 0)::numeric AS approved_units
    FROM lr
    GROUP BY masked_type_name
    ORDER BY approved_units DESC, label ASC
    LIMIT 12
  ),
  by_dept AS (
    SELECT
      COALESCE(d.name, 'Tanpa Departemen') AS label,
      COUNT(*) FILTER (WHERE lr.status = 'APPROVED')::integer AS approved_count,
      COALESCE(SUM(lr.duration_units) FILTER (WHERE lr.status = 'APPROVED'), 0)::numeric AS approved_units
    FROM lr
    LEFT JOIN public.departments d ON d.id = lr.department_id
    GROUP BY COALESCE(d.name, 'Tanpa Departemen')
    ORDER BY approved_units DESC
    LIMIT 12
  )
  SELECT jsonb_build_object(
    'total_requests', COUNT(*)::integer,
    'approved_count', COUNT(*) FILTER (WHERE status = 'APPROVED')::integer,
    'pending_count', COUNT(*) FILTER (WHERE status IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL', 'AWAITING_DOCUMENT'))::integer,
    'rejected_count', COUNT(*) FILTER (WHERE status = 'REJECTED')::integer,
    'cancelled_count', COUNT(*) FILTER (WHERE status IN ('CANCELLED', 'WITHDRAWN'))::integer,
    'approved_units', COALESCE(SUM(duration_units) FILTER (WHERE status = 'APPROVED'), 0)::numeric,
    'pending_units_not_consumed', COALESCE(SUM(duration_units) FILTER (WHERE status IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL', 'AWAITING_DOCUMENT')), 0)::numeric,
    'ledger_total_credited', (SELECT total_credited FROM ledger),
    'ledger_total_consumed', (SELECT total_consumed FROM ledger),
    'ledger_net_reserved', GREATEST(0, (SELECT total_reserved_raw - total_released FROM ledger)),
    'utilization_pct', CASE
      WHEN (SELECT total_credited FROM ledger) > 0
      THEN round(((SELECT total_consumed FROM ledger) / (SELECT total_credited FROM ledger)) * 100.0, 2)
      ELSE NULL END,
    'medical_masked', NOT v_scope.can_view_medical,
    'by_type', COALESCE((SELECT jsonb_agg(row_to_json(bt)) FROM by_type bt), '[]'::jsonb),
    'by_department', COALESCE((SELECT jsonb_agg(row_to_json(bd)) FROM by_dept bd), '[]'::jsonb)
  ) INTO v_leave
  FROM lr;

  -- D. Scheduling & Availability Analytics (scoped & separates DRAFT / PENDING_APPROVAL / PUBLISHED / CANCELLED)
  WITH scoped_sa AS (
    SELECT sa.id, sa.status, sa.shift_id, sa.scope_type, sa.scope_target_id
    FROM public.schedule_assignments sa
    LEFT JOIN public.employees emp ON sa.scope_type = 'EMPLOYEE' AND emp.id = sa.scope_target_id AND emp.tenant_id = p_tenant_id
    LEFT JOIN public.work_schedules ws ON ws.id = sa.work_schedule_id AND ws.tenant_id = p_tenant_id
    WHERE sa.tenant_id = p_tenant_id
      AND sa.is_active = true
      AND sa.effective_from <= v_end
      AND (sa.effective_to IS NULL OR sa.effective_to >= v_start)
      AND (
        v_eff_branch_id IS NULL
        OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = v_eff_branch_id)
        OR emp.branch_id = v_eff_branch_id
        OR ws.branch_id = v_eff_branch_id
      )
      AND (
        v_eff_dept_id IS NULL
        OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = v_eff_dept_id)
        OR emp.department_id = v_eff_dept_id
        OR ws.department_id = v_eff_dept_id
      )
  ),
  conflicts AS (
    SELECT
      COUNT(*) FILTER (WHERE sc.status = 'OPEN')::integer AS open_conflicts,
      COUNT(*) FILTER (WHERE sc.status = 'OPEN' AND sc.severity IN ('ERROR', 'BLOCKING'))::integer AS blocking_conflicts
    FROM public.schedule_conflicts sc
    LEFT JOIN public.employees emp ON emp.id = sc.employee_id AND emp.tenant_id = p_tenant_id
    WHERE sc.tenant_id = p_tenant_id
      AND sc.conflict_date BETWEEN v_start AND v_end
      AND (v_eff_branch_id IS NULL OR emp.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR emp.department_id = v_eff_dept_id)
  ),
  hols AS (
    SELECT COUNT(*)::integer AS holiday_count
    FROM public.holiday_calendars hc
    WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
      AND hc.is_active = true AND hc.is_archived = false
      AND hc.validation_status IN ('VERIFIED', 'PUBLISHED')
      AND hc.holiday_date BETWEEN v_start AND v_end
  ),
  shift_dist AS (
    SELECT
      COALESCE(sh.name, 'Shift Tidak Diketahui') AS label,
      COUNT(*)::integer AS count
    FROM scoped_sa s
    LEFT JOIN public.shifts sh ON sh.id = s.shift_id
    WHERE s.status = 'PUBLISHED'
    GROUP BY COALESCE(sh.name, 'Shift Tidak Diketahui')
    ORDER BY count DESC
    LIMIT 10
  )
  SELECT jsonb_build_object(
    'published_assignments', COUNT(*) FILTER (WHERE status = 'PUBLISHED')::integer,
    'draft_assignments', COUNT(*) FILTER (WHERE status = 'DRAFT')::integer,
    'pending_approval_assignments', COUNT(*) FILTER (WHERE status = 'PENDING_APPROVAL')::integer,
    'cancelled_assignments', COUNT(*) FILTER (WHERE status = 'CANCELLED')::integer,
    'open_conflicts', (SELECT open_conflicts FROM conflicts),
    'blocking_conflicts', (SELECT blocking_conflicts FROM conflicts),
    'holiday_count_in_period', (SELECT holiday_count FROM hols),
    'shift_distribution', COALESCE((SELECT jsonb_agg(row_to_json(sd)) FROM shift_dist sd), '[]'::jsonb),
    'planned_vs_actual_ratio_pct', CASE
      WHEN COUNT(*) FILTER (WHERE status = 'PUBLISHED') > 0
      THEN round(LEAST(100.0, (COALESCE((v_attendance->>'present_count')::numeric, 0) / COUNT(*) FILTER (WHERE status = 'PUBLISHED')::numeric) * 100.0), 2)
      ELSE NULL END
  ) INTO v_scheduling
  FROM scoped_sa;

  -- E. Workforce Planning Analytics (Phase 03E integration — forecasts clearly separated from actuals)
  SELECT jsonb_build_object(
    'required_headcount', COALESCE(SUM(g.required_headcount), 0)::integer,
    'available_headcount', COALESCE(SUM(g.available_headcount), 0)::integer,
    'assigned_headcount', COALESCE(SUM(g.assigned_headcount), 0)::integer,
    'actual_active_headcount', COALESCE((v_overview->>'active_employees')::integer, 0),
    'headcount_gap', COALESCE(SUM(g.headcount_gap), 0)::integer,
    'shortage_count', COUNT(*) FILTER (WHERE g.headcount_gap < 0)::integer,
    'surplus_count', COUNT(*) FILTER (WHERE g.headcount_gap > 0)::integer,
    'avg_utilization_pct', ROUND(COALESCE(AVG(g.utilization_pct), 0), 2),
    'latest_forecast', (
      SELECT jsonb_build_object(
        'status', f.status,
        'method', f.method,
        'horizon_months', f.horizon_months,
        'predicted_headcount', f.predicted_headcount,
        'data_completeness_pct', f.data_completeness_pct,
        'confidence_level', f.confidence_level,
        'missing_data_note', f.missing_data_note,
        'is_estimate_not_actual', true,
        'created_at', f.created_at
      )
      FROM public.workforce_forecasts f
      WHERE f.tenant_id = p_tenant_id
        AND (v_eff_dept_id IS NULL OR f.department_id = v_eff_dept_id)
      ORDER BY f.created_at DESC
      LIMIT 1
    ),
    'active_scenarios_count', (
      SELECT COUNT(*)::integer FROM public.workforce_planning_scenarios s
      WHERE s.tenant_id = p_tenant_id AND s.status <> 'ARCHIVED'
    ),
    'gap_by_department', COALESCE((
      SELECT jsonb_agg(row_to_json(gd))
      FROM (
        SELECT
          COALESCE(dep.name, 'Semua Departemen') AS label,
          g2.required_headcount,
          g2.available_headcount,
          g2.headcount_gap,
          g2.utilization_pct,
          g2.classification
        FROM (
          SELECT DISTINCT ON (COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid), COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid))
            ga.*
          FROM public.workforce_gap_analyses ga
          WHERE ga.tenant_id = p_tenant_id
            AND (v_eff_branch_id IS NULL OR ga.branch_id = v_eff_branch_id)
            AND (v_eff_dept_id IS NULL OR ga.department_id = v_eff_dept_id)
          ORDER BY COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
                   COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid),
                   ga.computed_at DESC
        ) g2
        LEFT JOIN public.departments dep ON dep.id = g2.department_id
        ORDER BY g2.headcount_gap ASC
        LIMIT 12
      ) gd
    ), '[]'::jsonb)
  ) INTO v_planning
  FROM (
    SELECT DISTINCT ON (COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid), COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid))
      ga.required_headcount, ga.available_headcount, ga.assigned_headcount, ga.headcount_gap, ga.utilization_pct
    FROM public.workforce_gap_analyses ga
    WHERE ga.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR ga.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR ga.department_id = v_eff_dept_id)
    ORDER BY COALESCE(ga.branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
             COALESCE(ga.department_id, '00000000-0000-0000-0000-000000000000'::uuid),
             ga.computed_at DESC
  ) g;

  -- F. Employee Movement Analytics (unique employee_movements rows + hire/resign/terminate counts)
  WITH scoped_emp AS (
    SELECT e.id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_position_id IS NULL OR e.position_id = p_position_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
  ),
  mv AS (
    SELECT m.movement_type, COUNT(DISTINCT m.id)::integer AS cnt
    FROM public.employee_movements m
    JOIN scoped_emp se ON se.id = m.employee_id
    WHERE m.tenant_id = p_tenant_id
      AND m.effective_date BETWEEN v_start AND v_end
    GROUP BY m.movement_type
  )
  SELECT jsonb_build_object(
    'new_hires', v_new_hires,
    'resignations', CASE WHEN v_suppress_turnover THEN NULL ELSE v_voluntary_sep END,
    'terminations', CASE WHEN v_suppress_turnover THEN NULL ELSE v_involuntary_sep END,
    'promotions', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'PROMOTION'), 0),
    'demotions', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'DEMOTION'), 0),
    'department_transfers', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'DEPARTMENT_TRANSFER'), 0),
    'branch_transfers', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'BRANCH_TRANSFER'), 0),
    'position_changes', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'POSITION_CHANGE'), 0),
    'status_changes', COALESCE((SELECT cnt FROM mv WHERE movement_type = 'STATUS_CHANGE'), 0),
    'privacy_suppressed', v_suppress_turnover
  ) INTO v_movements;

  -- G. Retention & Turnover Analytics (explicit formula, denominator, tenure distribution, small-group suppression)
  WITH tenure_bands AS (
    SELECT
      CASE
        WHEN (v_end - e.join_date) < 90 THEN '< 3 Bulan'
        WHEN (v_end - e.join_date) < 365 THEN '3–12 Bulan'
        WHEN (v_end - e.join_date) < 1095 THEN '1–3 Tahun'
        WHEN (v_end - e.join_date) < 1825 THEN '3–5 Tahun'
        ELSE '> 5 Tahun'
      END AS band,
      COUNT(*)::integer AS count
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND e.is_active = true
      AND e.join_date <= v_end
      AND (v_eff_branch_id IS NULL OR e.branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR e.department_id = v_eff_dept_id)
    GROUP BY 1
  )
  SELECT jsonb_build_object(
    'turnover_rate_pct', v_turnover_rate,
    'retention_rate_pct', v_retention_rate,
    'new_hire_retention_rate_pct', v_new_hire_ret_rate,
    'new_hire_retention_window_days', v_retention_days,
    'numerator_separations', CASE WHEN v_suppress_turnover THEN NULL ELSE v_separations END,
    'voluntary_separations', CASE WHEN v_suppress_turnover THEN NULL ELSE v_voluntary_sep END,
    'involuntary_separations', CASE WHEN v_suppress_turnover THEN NULL ELSE v_involuntary_sep END,
    'denominator_avg_headcount', round(v_avg_hc, 2),
    'opening_headcount', v_opening_hc,
    'closing_headcount', v_closing_hc,
    'privacy_suppressed', v_suppress_turnover,
    'small_group_min_size', v_min_group,
    'formula_note', '(Separations / ((Opening HC + Closing HC) / 2)) × 100%. Transfer internal tidak dihitung sebagai turnover. Kelompok < ' || v_min_group || ' disamarkan.',
    'tenure_distribution', COALESCE((SELECT jsonb_agg(row_to_json(tb)) FROM tenure_bands tb), '[]'::jsonb)
  ) INTO v_retention;

  -- H. Active Insights
  SELECT COALESCE(jsonb_agg(to_jsonb(i) ORDER BY CASE i.severity WHEN 'CRITICAL' THEN 1 WHEN 'WARNING' THEN 2 ELSE 3 END, i.created_at DESC), '[]'::jsonb)
  INTO v_insights
  FROM (
    SELECT * FROM public.workforce_insights
    WHERE tenant_id = p_tenant_id
      AND status = 'ACTIVE'
      AND (v_eff_branch_id IS NULL OR branch_id IS NULL OR branch_id = v_eff_branch_id)
      AND (v_eff_dept_id IS NULL OR department_id IS NULL OR department_id = v_eff_dept_id)
    ORDER BY created_at DESC
    LIMIT 30
  ) i;

  -- I. Org Filter Options (tenant-scoped)
  v_filters_meta := jsonb_build_object(
    'branches', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.branches WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'departments', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.departments WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'divisions', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.divisions WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'positions', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', title) ORDER BY title) FROM public.positions WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'job_levels', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.job_levels WHERE tenant_id = p_tenant_id), '[]'::jsonb)
  );

  v_formulas := jsonb_build_array(
    jsonb_build_object('metric', 'Attendance Rate', 'formula', '(Present + Late + Early Departure) / (Workday Records excl. Holiday, Rest, Leave) × 100%', 'source', 'attendance_daily_summaries'),
    jsonb_build_object('metric', 'Leave Utilization', 'formula', 'USAGE Ledger / (OPENING + ACCRUAL + CARRY_OVER + ADJUSTMENT+) × 100%. Reservasi tidak dihitung sebagai konsumsi final.', 'source', 'leave_transactions'),
    jsonb_build_object('metric', 'Turnover Rate', 'formula', 'Separations / Avg Headcount × 100%. Transfer internal dikecualikan.', 'source', 'employees, employee_movements'),
    jsonb_build_object('metric', 'Retention Rate', 'formula', '(Opening HC − Separations) / Opening HC × 100%', 'source', 'employees'),
    jsonb_build_object('metric', 'Workforce Gap', 'formula', 'Available Headcount − Required Headcount (berbasis rencana demand terbaru)', 'source', 'workforce_gap_analyses')
  );

  RETURN jsonb_build_object(
    'period_start', v_start::text,
    'period_end', v_end::text,
    'timezone_id', v_tz,
    'scope_level', CASE WHEN v_scope.can_view_company THEN 'COMPANY' ELSE 'TEAM' END,
    'data_nature', 'CURRENT_MEASUREMENT',
    'computed_at', now(),
    'overview', v_overview,
    'distribution_by_department', v_distribution,
    'attendance', v_attendance,
    'leave', v_leave,
    'scheduling', v_scheduling,
    'planning', v_planning,
    'movements', v_movements,
    'retention', v_retention,
    'insights', v_insights,
    'filters_meta', v_filters_meta,
    'formulas', v_formulas,
    'permissions', jsonb_build_object(
      'can_view_company', v_scope.can_view_company,
      'can_view_sensitive', v_scope.can_view_sensitive,
      'can_view_medical', v_scope.can_view_medical,
      'can_build_report', v_scope.can_build_report,
      'can_export_report', v_scope.can_export_report,
      'can_manage_policy', v_scope.can_manage_policy
    )
  );
END;
$$;

-- 14. RPC: Rule-Based Workforce Insight Evaluator (Zero Fake Insights)
CREATE OR REPLACE FUNCTION public.rpc_evaluate_workforce_insights_v1(
  p_tenant_id uuid,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_pref public.workforce_analytics_preferences%ROWTYPE;
  v_dash jsonb;
  v_tz text;
  v_start date;
  v_end date;
  v_att_rate numeric;
  v_late_rate numeric;
  v_leave_util numeric;
  v_turnover numeric;
  v_shortage integer;
  v_blocking_conflicts integer;
  v_generated integer := 0;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_view_company AND NOT v_scope.can_manage_policy THEN
    RAISE EXCEPTION 'Akses ditolak: evaluasi insight memerlukan izin analytics.view.company atau analytics.policy.manage.';
  END IF;

  SELECT * INTO v_pref FROM public.workforce_analytics_preferences WHERE tenant_id = p_tenant_id;
  v_tz := COALESCE(v_pref.default_timezone_id, 'Asia/Jakarta');
  v_end := COALESCE(p_end_date, (now() AT TIME ZONE v_tz)::date);
  v_start := COALESCE(p_start_date, v_end - 29);

  v_dash := public.rpc_get_workforce_analytics_dashboard_v1(p_tenant_id, v_start, v_end, v_tz);

  -- 1) Attendance rate below threshold (only if workday records exist)
  v_att_rate := NULLIF(v_dash->'attendance'->>'attendance_rate_pct', '')::numeric;
  IF v_att_rate IS NOT NULL AND v_att_rate < COALESCE(v_pref.min_attendance_rate_pct, 90.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'ATT_RATE_LOW', 'ATTENDANCE',
      CASE WHEN v_att_rate < COALESCE(v_pref.min_attendance_rate_pct, 90.0) - 10 THEN 'CRITICAL' ELSE 'WARNING' END,
      'Tingkat Kehadiran di Bawah Target',
      'Attendance rate periode ini berada di bawah batas minimum kebijakan perusahaan berdasarkan ringkasan kehadiran aktual.',
      'attendance_rate_pct', v_att_rate, COALESCE(v_pref.min_attendance_rate_pct, 90.0), '%', v_start, v_end, 'attendance_daily_summaries'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, threshold_value = EXCLUDED.threshold_value, severity = EXCLUDED.severity, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  -- 2) Late rate above threshold
  v_late_rate := NULLIF(v_dash->'attendance'->>'late_rate_pct', '')::numeric;
  IF v_late_rate IS NOT NULL AND v_late_rate > COALESCE(v_pref.max_late_rate_pct, 10.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'LATE_RATE_HIGH', 'ATTENDANCE', 'WARNING',
      'Keterlambatan Melebihi Batas',
      'Persentase keterlambatan karyawan melebihi ambang kebijakan tenant pada periode analisis.',
      'late_rate_pct', v_late_rate, COALESCE(v_pref.max_late_rate_pct, 10.0), '%', v_start, v_end, 'attendance_daily_summaries'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, threshold_value = EXCLUDED.threshold_value, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  -- 3) Workforce shortage detected in Phase 03E gap analyses
  v_shortage := COALESCE((v_dash->'overview'->>'shortage_headcount')::integer, 0);
  IF v_shortage > 0 THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'WFP_SHORTAGE_DETECTED', 'PLANNING',
      CASE WHEN v_shortage >= 5 THEN 'CRITICAL' ELSE 'WARNING' END,
      'Kekurangan Kapasitas Tenaga Kerja',
      'Terdapat kekurangan tenaga kerja dibanding kebutuhan rencana demand terbaru. Evaluasi redistribusi atau rekrutmen.',
      'shortage_headcount', v_shortage, 0, 'orang', v_start, v_end, 'workforce_gap_analyses'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, severity = EXCLUDED.severity, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  -- 4) Blocking schedule conflicts
  v_blocking_conflicts := COALESCE((v_dash->'scheduling'->>'blocking_conflicts')::integer, 0);
  IF v_blocking_conflicts > 0 THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'SCHED_BLOCKING_CONFLICTS', 'SCHEDULING', 'CRITICAL',
      'Konflik Jadwal Memerlukan Tindakan',
      'Terdapat konflik jadwal tingkat ERROR/BLOCKING yang masih terbuka pada periode ini.',
      'blocking_conflicts', v_blocking_conflicts, 0, 'konflik', v_start, v_end, 'schedule_conflicts'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  -- 5) Leave utilization elevated
  v_leave_util := NULLIF(v_dash->'leave'->>'utilization_pct', '')::numeric;
  IF v_leave_util IS NOT NULL AND v_leave_util > COALESCE(v_pref.max_leave_utilization_pct, 80.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'LEAVE_UTIL_HIGH', 'LEAVE', 'INFO',
      'Utilisasi Cuti Tinggi',
      'Konsumsi cuti aktual berdasarkan ledger telah melewati ambang perhatian kebijakan tenant.',
      'leave_utilization_pct', v_leave_util, COALESCE(v_pref.max_leave_utilization_pct, 80.0), '%', v_start, v_end, 'leave_transactions'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  -- 6) Turnover elevated (only when not privacy-suppressed)
  v_turnover := NULLIF(v_dash->'retention'->>'turnover_rate_pct', '')::numeric;
  IF v_turnover IS NOT NULL AND v_turnover > COALESCE(v_pref.max_monthly_turnover_pct, 5.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'TURNOVER_HIGH', 'RETENTION', 'WARNING',
      'Turnover Karyawan Meningkat',
      'Tingkat turnover pada periode analisis melampaui ambang kebijakan tenant (tidak mencakup transfer internal).',
      'turnover_rate_pct', v_turnover, COALESCE(v_pref.max_monthly_turnover_pct, 5.0), '%', v_start, v_end, 'employees'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, status = 'ACTIVE';
    v_generated := v_generated + 1;
  END IF;

  INSERT INTO public.workforce_analytics_events (tenant_id, event_type, entity_type, actor_user_id, payload)
  VALUES (p_tenant_id, 'INSIGHTS_EVALUATED', 'INSIGHT_RUN', auth.uid(), jsonb_build_object('period_start', v_start, 'period_end', v_end, 'generated_count', v_generated));

  RETURN jsonb_build_object(
    'generated_count', v_generated,
    'insights', COALESCE((
      SELECT jsonb_agg(to_jsonb(i) ORDER BY i.created_at DESC)
      FROM public.workforce_insights i
      WHERE i.tenant_id = p_tenant_id AND i.status = 'ACTIVE'
    ), '[]'::jsonb)
  );
END;
$$;

-- 15. RPC: Save Custom Report Builder Definition (strict category & field allowlist)
CREATE OR REPLACE FUNCTION public.rpc_upsert_report_definition_v1(
  p_tenant_id uuid,
  p_report_code text,
  p_title text,
  p_category text,
  p_selected_fields text[],
  p_filters jsonb DEFAULT '{}'::jsonb,
  p_date_range_start date DEFAULT NULL,
  p_date_range_end date DEFAULT NULL,
  p_group_by text DEFAULT NULL,
  p_sort_by text DEFAULT NULL,
  p_sort_direction text DEFAULT 'DESC',
  p_description text DEFAULT '',
  p_is_shared boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_cat text := upper(trim(COALESCE(p_category, '')));
  v_allowed text[];
  v_clean_fields text[];
  v_dir text := upper(trim(COALESCE(p_sort_direction, 'DESC')));
  v_row public.workforce_report_definitions%ROWTYPE;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_build_report THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin analytics.report.build.';
  END IF;
  IF NULLIF(trim(COALESCE(p_report_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_title, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Kode dan judul laporan wajib diisi.';
  END IF;
  IF v_cat IN ('MOVEMENTS', 'RETENTION') AND NOT v_scope.can_view_sensitive THEN
    RAISE EXCEPTION 'Akses ditolak: kategori % memerlukan izin analytics.sensitive.view.', v_cat;
  END IF;
  IF v_dir NOT IN ('ASC', 'DESC') THEN
    v_dir := 'DESC';
  END IF;

  v_allowed := CASE v_cat
    WHEN 'WORKFORCE' THEN ARRAY['employee_code', 'full_name', 'department', 'branch', 'position', 'employment_status', 'employment_type', 'lifecycle_state', 'join_date']
    WHEN 'ATTENDANCE' THEN ARRAY['work_date', 'employee_code', 'full_name', 'department', 'daily_status', 'total_work_minutes', 'late_minutes', 'early_departure_minutes']
    WHEN 'LEAVE' THEN ARRAY['request_number', 'employee_code', 'full_name', 'department', 'leave_type', 'start_date', 'end_date', 'duration_units', 'status']
    WHEN 'SCHEDULING' THEN ARRAY['scope_type', 'shift_name', 'status', 'effective_from', 'effective_to', 'timezone_id']
    WHEN 'PLANNING' THEN ARRAY['department', 'period_start', 'period_end', 'required_headcount', 'available_headcount', 'headcount_gap', 'utilization_pct', 'classification']
    WHEN 'MOVEMENTS' THEN ARRAY['effective_date', 'employee_code', 'full_name', 'movement_type', 'from_department', 'to_department', 'from_branch', 'to_branch']
    WHEN 'RETENTION' THEN ARRAY['department', 'tenure_band', 'headcount']
    ELSE NULL
  END;

  IF v_allowed IS NULL THEN
    RAISE EXCEPTION 'Kategori laporan tidak valid: %', v_cat;
  END IF;

  SELECT ARRAY(
    SELECT DISTINCT f FROM unnest(COALESCE(p_selected_fields, ARRAY[]::text[])) f
    WHERE f = ANY(v_allowed)
  ) INTO v_clean_fields;

  IF COALESCE(array_length(v_clean_fields, 1), 0) = 0 THEN
    v_clean_fields := v_allowed[1:LEAST(5, array_length(v_allowed, 1))];
  END IF;

  INSERT INTO public.workforce_report_definitions (
    tenant_id, report_code, title, description, category, selected_fields,
    filters, date_range_start, date_range_end, group_by, sort_by, sort_direction,
    is_shared, owner_user_id, updated_at
  ) VALUES (
    p_tenant_id, upper(trim(p_report_code)), trim(p_title), COALESCE(p_description, ''),
    v_cat, v_clean_fields, COALESCE(p_filters, '{}'::jsonb), p_date_range_start, p_date_range_end,
    NULLIF(trim(COALESCE(p_group_by, '')), ''), NULLIF(trim(COALESCE(p_sort_by, '')), ''), v_dir,
    COALESCE(p_is_shared, false), auth.uid(), now()
  )
  ON CONFLICT (tenant_id, report_code) DO UPDATE SET
    title = EXCLUDED.title,
    description = EXCLUDED.description,
    category = EXCLUDED.category,
    selected_fields = EXCLUDED.selected_fields,
    filters = EXCLUDED.filters,
    date_range_start = EXCLUDED.date_range_start,
    date_range_end = EXCLUDED.date_range_end,
    group_by = EXCLUDED.group_by,
    sort_by = EXCLUDED.sort_by,
    sort_direction = EXCLUDED.sort_direction,
    is_shared = EXCLUDED.is_shared,
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.workforce_analytics_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'REPORT_DEFINITION_SAVED', 'REPORT_DEFINITION', v_row.id, auth.uid(), jsonb_build_object('report_code', v_row.report_code, 'category', v_row.category));

  RETURN jsonb_build_object('definition', to_jsonb(v_row));
END;
$$;

-- 16. RPC: Execute Custom Report (Parameterized, Allowlisted, Zero Arbitrary SQL, Scoped)
CREATE OR REPLACE FUNCTION public.rpc_run_custom_report_v1(
  p_tenant_id uuid,
  p_category text,
  p_selected_fields text[] DEFAULT NULL,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_report_definition_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 200,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_cat text := upper(trim(COALESCE(p_category, 'WORKFORCE')));
  v_start date := COALESCE(p_start_date, CURRENT_DATE - 29);
  v_end date := COALESCE(p_end_date, CURRENT_DATE);
  v_eff_branch uuid;
  v_eff_dept uuid;
  v_lim integer := LEAST(GREATEST(COALESCE(p_limit, 200), 1), 500);
  v_off integer := GREATEST(COALESCE(p_offset, 0), 0);
  v_t0 timestamptz := clock_timestamp();
  v_rows jsonb := '[]'::jsonb;
  v_cols text[];
  v_row_count integer := 0;
  v_run_id uuid;
  v_dur_ms integer;
  v_allowed text[];
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_view_company AND NOT v_scope.can_view_team THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin menjalankan laporan analitik.';
  END IF;
  IF v_end < v_start THEN
    RAISE EXCEPTION 'Tanggal akhir tidak boleh lebih kecil dari tanggal awal.';
  END IF;

  IF v_scope.can_view_company THEN
    v_eff_branch := p_branch_id;
    v_eff_dept := p_department_id;
  ELSE
    IF p_branch_id IS NOT NULL AND v_scope.branch_id IS NOT NULL AND p_branch_id <> v_scope.branch_id THEN
      RAISE EXCEPTION 'Akses ditolak: cabang laporan di luar cakupan tanggung jawab Anda.';
    END IF;
    IF p_department_id IS NOT NULL AND v_scope.department_id IS NOT NULL AND p_department_id <> v_scope.department_id THEN
      RAISE EXCEPTION 'Akses ditolak: departemen laporan di luar cakupan tanggung jawab Anda.';
    END IF;
    v_eff_branch := COALESCE(p_branch_id, v_scope.branch_id);
    v_eff_dept := COALESCE(p_department_id, v_scope.department_id);
  END IF;

  IF v_cat IN ('MOVEMENTS', 'RETENTION') AND NOT v_scope.can_view_sensitive THEN
    RAISE EXCEPTION 'Akses ditolak: kategori % memerlukan izin analytics.sensitive.view.', v_cat;
  END IF;

  v_allowed := CASE v_cat
    WHEN 'WORKFORCE' THEN ARRAY['employee_code', 'full_name', 'department', 'branch', 'position', 'employment_status', 'employment_type', 'lifecycle_state', 'join_date']
    WHEN 'ATTENDANCE' THEN ARRAY['work_date', 'employee_code', 'full_name', 'department', 'daily_status', 'total_work_minutes', 'late_minutes', 'early_departure_minutes']
    WHEN 'LEAVE' THEN ARRAY['request_number', 'employee_code', 'full_name', 'department', 'leave_type', 'start_date', 'end_date', 'duration_units', 'status']
    WHEN 'SCHEDULING' THEN ARRAY['scope_type', 'shift_name', 'status', 'effective_from', 'effective_to', 'timezone_id']
    WHEN 'PLANNING' THEN ARRAY['department', 'period_start', 'period_end', 'required_headcount', 'available_headcount', 'headcount_gap', 'utilization_pct', 'classification']
    WHEN 'MOVEMENTS' THEN ARRAY['effective_date', 'employee_code', 'full_name', 'movement_type', 'from_department', 'to_department', 'from_branch', 'to_branch']
    WHEN 'RETENTION' THEN ARRAY['department', 'tenure_band', 'headcount']
    ELSE NULL
  END;
  IF v_allowed IS NULL THEN
    RAISE EXCEPTION 'Kategori laporan tidak valid: %', v_cat;
  END IF;

  IF p_selected_fields IS NOT NULL AND array_length(p_selected_fields, 1) > 0 THEN
    SELECT ARRAY(SELECT DISTINCT f FROM unnest(p_selected_fields) f WHERE f = ANY(v_allowed)) INTO v_cols;
  END IF;
  IF v_cols IS NULL OR array_length(v_cols, 1) IS NULL THEN
    v_cols := v_allowed;
  END IF;

  IF v_cat = 'WORKFORCE' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'employee_code', e.employee_code,
        'full_name', e.full_name,
        'department', COALESCE(d.name, '-'),
        'branch', COALESCE(b.name, '-'),
        'position', COALESCE(p.title, '-'),
        'employment_status', e.employment_status,
        'employment_type', COALESCE(e.employment_type, 'FULL_TIME'),
        'lifecycle_state', e.lifecycle_state,
        'join_date', e.join_date::text
      ) AS r
      FROM public.employees e
      LEFT JOIN public.departments d ON d.id = e.department_id
      LEFT JOIN public.branches b ON b.id = e.branch_id
      LEFT JOIN public.positions p ON p.id = e.position_id
      WHERE e.tenant_id = p_tenant_id
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      ORDER BY e.full_name ASC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'ATTENDANCE' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'work_date', s.work_date::text,
        'employee_code', e.employee_code,
        'full_name', e.full_name,
        'department', COALESCE(d.name, '-'),
        'daily_status', s.daily_status,
        'total_work_minutes', s.total_work_minutes,
        'late_minutes', s.late_minutes,
        'early_departure_minutes', s.early_departure_minutes
      ) AS r
      FROM public.attendance_daily_summaries s
      JOIN public.employees e ON e.id = s.employee_id
      LEFT JOIN public.departments d ON d.id = e.department_id
      WHERE s.tenant_id = p_tenant_id
        AND s.work_date BETWEEN v_start AND v_end
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      ORDER BY s.work_date DESC, e.full_name ASC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'LEAVE' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'request_number', lr.request_number,
        'employee_code', e.employee_code,
        'full_name', e.full_name,
        'department', COALESCE(d.name, '-'),
        'leave_type', CASE
          WHEN NOT v_scope.can_view_medical AND public.fn_wfa_is_medical_leave(lt.code, lt.name) THEN 'Cuti Medis (Disamarkan)'
          ELSE COALESCE(lt.name, '-')
        END,
        'start_date', lr.start_date::text,
        'end_date', lr.end_date::text,
        'duration_units', lr.duration_units,
        'status', lr.status
      ) AS r
      FROM public.leave_requests lr
      JOIN public.employees e ON e.id = lr.employee_id
      LEFT JOIN public.leave_types lt ON lt.id = lr.leave_type_id
      LEFT JOIN public.departments d ON d.id = e.department_id
      WHERE lr.tenant_id = p_tenant_id
        AND lr.start_date <= v_end AND lr.end_date >= v_start
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      ORDER BY lr.start_date DESC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'SCHEDULING' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'scope_type', sa.scope_type,
        'shift_name', COALESCE(sh.name, '-'),
        'status', sa.status,
        'effective_from', sa.effective_from::text,
        'effective_to', COALESCE(sa.effective_to::text, '-'),
        'timezone_id', sa.timezone_id
      ) AS r
      FROM public.schedule_assignments sa
      LEFT JOIN public.shifts sh ON sh.id = sa.shift_id
      LEFT JOIN public.employees emp ON sa.scope_type = 'EMPLOYEE' AND emp.id = sa.scope_target_id AND emp.tenant_id = p_tenant_id
      LEFT JOIN public.work_schedules ws ON ws.id = sa.work_schedule_id AND ws.tenant_id = p_tenant_id
      WHERE sa.tenant_id = p_tenant_id
        AND sa.is_active = true
        AND sa.effective_from <= v_end AND (sa.effective_to IS NULL OR sa.effective_to >= v_start)
        AND (
          v_eff_branch IS NULL
          OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = v_eff_branch)
          OR emp.branch_id = v_eff_branch
          OR ws.branch_id = v_eff_branch
        )
        AND (
          v_eff_dept IS NULL
          OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = v_eff_dept)
          OR emp.department_id = v_eff_dept
          OR ws.department_id = v_eff_dept
        )
      ORDER BY sa.effective_from DESC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'PLANNING' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'department', COALESCE(d.name, 'Semua Departemen'),
        'period_start', ga.period_start::text,
        'period_end', ga.period_end::text,
        'required_headcount', ga.required_headcount,
        'available_headcount', ga.available_headcount,
        'headcount_gap', ga.headcount_gap,
        'utilization_pct', ga.utilization_pct,
        'classification', ga.classification
      ) AS r
      FROM public.workforce_gap_analyses ga
      LEFT JOIN public.departments d ON d.id = ga.department_id
      WHERE ga.tenant_id = p_tenant_id
        AND ga.period_start <= v_end AND ga.period_end >= v_start
        AND (v_eff_branch IS NULL OR ga.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR ga.department_id = v_eff_dept)
      ORDER BY ga.computed_at DESC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'MOVEMENTS' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'effective_date', m.effective_date::text,
        'employee_code', e.employee_code,
        'full_name', e.full_name,
        'movement_type', m.movement_type,
        'from_department', COALESCE(fd.name, '-'),
        'to_department', COALESCE(td.name, '-'),
        'from_branch', COALESCE(fb.name, '-'),
        'to_branch', COALESCE(tb.name, '-')
      ) AS r
      FROM public.employee_movements m
      JOIN public.employees e ON e.id = m.employee_id
      LEFT JOIN public.departments fd ON fd.id = m.from_department_id
      LEFT JOIN public.departments td ON td.id = m.to_department_id
      LEFT JOIN public.branches fb ON fb.id = m.from_branch_id
      LEFT JOIN public.branches tb ON tb.id = m.to_branch_id
      WHERE m.tenant_id = p_tenant_id
        AND m.effective_date BETWEEN v_start AND v_end
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      ORDER BY m.effective_date DESC
      LIMIT v_lim OFFSET v_off
    ) q;
  ELSIF v_cat = 'RETENTION' THEN
    SELECT COALESCE(jsonb_agg(r), '[]'::jsonb) INTO v_rows FROM (
      SELECT jsonb_build_object(
        'department', COALESCE(d.name, 'Tanpa Departemen'),
        'tenure_band', CASE
          WHEN (v_end - e.join_date) < 90 THEN '< 3 Bulan'
          WHEN (v_end - e.join_date) < 365 THEN '3–12 Bulan'
          WHEN (v_end - e.join_date) < 1095 THEN '1–3 Tahun'
          WHEN (v_end - e.join_date) < 1825 THEN '3–5 Tahun'
          ELSE '> 5 Tahun'
        END,
        'headcount', COUNT(*)::integer
      ) AS r
      FROM public.employees e
      LEFT JOIN public.departments d ON d.id = e.department_id
      WHERE e.tenant_id = p_tenant_id
        AND e.is_active = true AND e.join_date <= v_end
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      GROUP BY 1, 2
      HAVING COUNT(*) >= COALESCE((SELECT small_group_min_size FROM public.workforce_analytics_preferences WHERE tenant_id = p_tenant_id), 5)
      ORDER BY 1 ASC, 2 ASC
      LIMIT v_lim OFFSET v_off
    ) q;
  END IF;

  -- Project strictly to allowlisted selected columns so unrequested fields never leave DB
  SELECT COALESCE(
    jsonb_agg(
      COALESCE(
        (SELECT jsonb_object_agg(kv.key, kv.value) FROM jsonb_each(elem) kv WHERE kv.key = ANY(v_cols)),
        '{}'::jsonb
      )
    ),
    '[]'::jsonb
  ) INTO v_rows
  FROM jsonb_array_elements(COALESCE(v_rows, '[]'::jsonb)) elem;

  v_row_count := COALESCE(jsonb_array_length(v_rows), 0);
  v_dur_ms := GREATEST(0, floor(extract(epoch FROM (clock_timestamp() - v_t0)) * 1000)::integer);

  INSERT INTO public.workforce_report_runs (
    tenant_id, report_definition_id, category, parameters_snapshot, fields_returned,
    row_count, duration_ms, status, executed_by
  ) VALUES (
    p_tenant_id, p_report_definition_id, v_cat,
    jsonb_build_object('start_date', v_start, 'end_date', v_end, 'branch_id', v_eff_branch, 'department_id', v_eff_dept, 'limit', v_lim, 'offset', v_off),
    v_cols, v_row_count, v_dur_ms, 'COMPLETED', auth.uid()
  ) RETURNING id INTO v_run_id;

  INSERT INTO public.workforce_analytics_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'REPORT_EXECUTED', 'REPORT_RUN', v_run_id, auth.uid(), jsonb_build_object('category', v_cat, 'row_count', v_row_count));

  RETURN jsonb_build_object(
    'run_id', v_run_id,
    'category', v_cat,
    'columns', to_jsonb(v_cols),
    'rows', v_rows,
    'row_count', v_row_count,
    'duration_ms', v_dur_ms,
    'period_start', v_start::text,
    'period_end', v_end::text,
    'medical_masked', NOT v_scope.can_view_medical,
    'executed_at', now()
  );
END;
$$;

-- 17. RPC: Record Report Export Audit Entry (CSV / XLSX / PDF)
CREATE OR REPLACE FUNCTION public.rpc_record_report_export_v1(
  p_tenant_id uuid,
  p_category text,
  p_export_format text,
  p_file_name text,
  p_exported_fields text[],
  p_row_count integer,
  p_file_size_bytes bigint,
  p_sha256_checksum text DEFAULT NULL,
  p_report_run_id uuid DEFAULT NULL,
  p_report_definition_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
  v_fmt text := upper(trim(COALESCE(p_export_format, '')));
  v_row public.workforce_report_exports%ROWTYPE;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_export_report THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin analytics.report.export.';
  END IF;
  IF v_fmt NOT IN ('CSV', 'XLSX', 'PDF') THEN
    RAISE EXCEPTION 'Format ekspor tidak didukung: %', v_fmt;
  END IF;

  INSERT INTO public.workforce_report_exports (
    tenant_id, report_run_id, report_definition_id, category, export_format,
    file_name, exported_fields, row_count, file_size_bytes, sha256_checksum,
    contains_sensitive_fields, expires_at, status, exported_by
  ) VALUES (
    p_tenant_id, p_report_run_id, p_report_definition_id, upper(trim(COALESCE(p_category, 'WORKFORCE'))), v_fmt,
    left(COALESCE(NULLIF(trim(p_file_name), ''), 'nexhr_report.' || lower(v_fmt)), 180),
    COALESCE(p_exported_fields, ARRAY[]::text[]),
    GREATEST(0, COALESCE(p_row_count, 0)),
    GREATEST(0, COALESCE(p_file_size_bytes, 0)),
    NULLIF(trim(COALESCE(p_sha256_checksum, '')), ''),
    (upper(trim(COALESCE(p_category, ''))) IN ('MOVEMENTS', 'RETENTION')),
    now() + interval '7 days',
    'GENERATED',
    auth.uid()
  ) RETURNING * INTO v_row;

  INSERT INTO public.workforce_analytics_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'REPORT_EXPORTED', 'REPORT_EXPORT', v_row.id, auth.uid(), jsonb_build_object('format', v_fmt, 'category', v_row.category, 'row_count', v_row.row_count));

  RETURN jsonb_build_object('export', to_jsonb(v_row));
END;
$$;

-- 18. RPC: Analytics Hub Bootstrap (preferences, saved reports, run history, export center, insights)
CREATE OR REPLACE FUNCTION public.rpc_get_analytics_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_scope record;
BEGIN
  SELECT * INTO v_scope FROM public.fn_wfa_caller_scope(p_tenant_id);
  IF NOT v_scope.can_view_company AND NOT v_scope.can_view_team THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin melihat pusat analitik workforce.';
  END IF;

  RETURN jsonb_build_object(
    'preferences', (SELECT to_jsonb(p) FROM public.workforce_analytics_preferences p WHERE p.tenant_id = p_tenant_id),
    'report_definitions', COALESCE((
      SELECT jsonb_agg(to_jsonb(d) ORDER BY d.updated_at DESC)
      FROM public.workforce_report_definitions d
      WHERE d.tenant_id = p_tenant_id
        AND d.is_active = true
        AND (d.is_shared = true OR d.owner_user_id = auth.uid() OR v_scope.can_view_company)
    ), '[]'::jsonb),
    'report_runs', COALESCE((
      SELECT jsonb_agg(to_jsonb(r) ORDER BY r.executed_at DESC)
      FROM (
        SELECT * FROM public.workforce_report_runs
        WHERE tenant_id = p_tenant_id
          AND (v_scope.can_view_company OR executed_by = auth.uid())
        ORDER BY executed_at DESC LIMIT 30
      ) r
    ), '[]'::jsonb),
    'exports', COALESCE((
      SELECT jsonb_agg(to_jsonb(x) ORDER BY x.exported_at DESC)
      FROM (
        SELECT * FROM public.workforce_report_exports
        WHERE tenant_id = p_tenant_id
          AND (v_scope.can_view_company OR exported_by = auth.uid())
        ORDER BY exported_at DESC LIMIT 30
      ) x
    ), '[]'::jsonb),
    'insights', COALESCE((
      SELECT jsonb_agg(to_jsonb(i) ORDER BY i.created_at DESC)
      FROM public.workforce_insights i
      WHERE i.tenant_id = p_tenant_id
        AND i.status = 'ACTIVE'
        AND (v_scope.can_view_company OR i.branch_id = v_scope.branch_id OR i.department_id = v_scope.department_id)
    ), '[]'::jsonb)
  );
END;
$$;

-- 19. Revoke PUBLIC / anon EXECUTE on all Phase 03F RPCs
REVOKE EXECUTE ON FUNCTION public.fn_wfa_has_active_membership(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_wfa_caller_scope(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_analytics_preferences_v1(uuid, text, numeric, numeric, numeric, numeric, numeric, numeric, numeric, integer, integer) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_get_workforce_analytics_dashboard_v1(uuid, date, date, text, uuid, uuid, uuid, uuid, uuid, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_evaluate_workforce_insights_v1(uuid, date, date) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_report_definition_v1(uuid, text, text, text, text[], jsonb, date, date, text, text, text, text, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_run_custom_report_v1(uuid, text, text[], date, date, uuid, uuid, uuid, integer, integer) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_record_report_export_v1(uuid, text, text, text, text[], integer, bigint, text, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_get_analytics_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_upsert_analytics_preferences_v1(uuid, text, numeric, numeric, numeric, numeric, numeric, numeric, numeric, integer, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_get_workforce_analytics_dashboard_v1(uuid, date, date, text, uuid, uuid, uuid, uuid, uuid, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_evaluate_workforce_insights_v1(uuid, date, date) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_report_definition_v1(uuid, text, text, text, text[], jsonb, date, date, text, text, text, text, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_run_custom_report_v1(uuid, text, text[], date, date, uuid, uuid, uuid, integer, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_record_report_export_v1(uuid, text, text, text, text[], integer, bigint, text, uuid, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_get_analytics_bootstrap_v1(uuid) TO authenticated;

-- 20. Realtime Publication Enrollment (idempotent)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'workforce_analytics_preferences',
    'workforce_analytics_snapshots',
    'workforce_report_definitions',
    'workforce_report_runs',
    'workforce_report_exports',
    'workforce_insights',
    'workforce_analytics_events'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', tbl);
    BEGIN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
    EXCEPTION WHEN duplicate_object THEN NULL;
    END;
  END LOOP;
END $$;
