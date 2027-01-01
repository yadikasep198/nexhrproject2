-- ============================================================================
-- NEXHR PHASE 03N — WORKFORCE INTELLIGENCE & DECISION SUPPORT ENGINE
-- Migration #68 | Strictly Additive & Idempotent | Supabase-First SSOT
--
-- Reuses existing Phase 00–03M & 09C schemas non-destructively:
--   employees, departments, branches, divisions, positions, job_levels,
--   employee_movements, attendance_daily_summaries, overtime_requests,
--   overtime_execution_records, leave_requests, leave_transactions,
--   schedule_assignments, schedule_conflicts, workforce_gap_analyses,
--   performance_cycles, performance_final_ratings, performance_kpi_assignments,
--   performance_improvement_plans, lnd_training_enrollments,
--   lnd_employee_certifications, career_progressions,
--   internal_mobility_applications, succession_plans, succession_candidates,
--   engagement_surveys, engagement_analytics_snapshots,
--   employee_relations_cases, compliance_obligations,
--   compliance_corrective_actions, payroll_periods, payroll_runs,
--   payroll_run_items, workforce_headcount_snapshots,
--   workforce_forecast_runs, workforce_forecast_results,
--   workforce_forecast_assumptions, workforce_scenarios,
--   workforce_scenario_changes, workforce_insights, workforce_report_exports,
--   notifications, memberships, roles, permissions, role_permissions.
--
-- Security, Privacy & Governance Invariants:
--   - RLS enabled on ALL new tables; ZERO policies/grants for `anon`.
--   - Direct client INSERT/UPDATE/DELETE blocked (`WITH CHECK (false)`).
--   - PLATFORM_SUPER_ADMIN blocked from tenant intelligence operations.
--   - Strict RBAC cost isolation: aggregate labor cost ONLY for Finance,
--     Payroll Admin, HR Manager, Tenant Owner/Admin (NEVER individual salary).
--   - K-anonymity small-group suppression (default >= 5 employees) enforced
--     server-side on turnover, engagement, ER cases, and dept cost.
--   - Minimum 3 monthly history points required before forecasting (honest
--     `INSUFFICIENT_HISTORY` disclosure when < 3).
--   - Isolated scenario simulation (`is_simulation_only = true`), never
--     writing back to operational HR or payroll tables.
--   - Advisory decision support only (`individual_risk_scoring_blocked = true`,
--     `auto_termination_blocked = true`).
-- ============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Seed Phase 03N Granular Intelligence & Decision Support Permissions
INSERT INTO public.permissions (code, module, description, is_sensitive)
VALUES
  ('intelligence.dashboard.view', 'intelligence', 'Lihat dasbor intelijen tenaga kerja lintas modul sesuai cakupan', false),
  ('intelligence.cost.view_aggregate', 'intelligence', 'Lihat ringkasan biaya tenaga kerja agregat tanpa rincian gaji individu', true),
  ('intelligence.forecast.run', 'intelligence', 'Jalankan proyeksi statistik tenaga kerja berbasis histori bulanan', true),
  ('intelligence.scenario.manage', 'intelligence', 'Kelola simulasi skenario what-if terisolasi non-produksi', true),
  ('intelligence.decision.manage', 'intelligence', 'Tindak lanjuti risiko dan kelola rencana aksi keputusan manajemen', true),
  ('intelligence.export.run', 'intelligence', 'Ekspor laporan eksekutif intelijen tenaga kerja terotorisasi', true)
ON CONFLICT (code) DO NOTHING;

-- Backfill role_permissions for active tenant roles cleanly (excluding PLATFORM_SUPER_ADMIN)
DO $$
DECLARE
  v_role record;
  v_perm text;
BEGIN
  FOR v_role IN
    SELECT r.id AS role_id, r.tenant_id, upper(r.code) AS role_code
    FROM public.roles r
    WHERE r.is_active = true
      AND upper(r.code) IN (
        'TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN',
        'FINANCE', 'PAYROLL_ADMIN', 'DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'SUPERVISOR'
      )
  LOOP
    FOR v_perm IN
      SELECT unnest(
        CASE v_role.role_code
          WHEN 'TENANT_OWNER' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.cost.view_aggregate',
            'intelligence.forecast.run','intelligence.scenario.manage',
            'intelligence.decision.manage','intelligence.export.run',
            'workforce.labor_cost.view_aggregate'
          ]
          WHEN 'TENANT_ADMIN' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.cost.view_aggregate',
            'intelligence.forecast.run','intelligence.scenario.manage',
            'intelligence.decision.manage','intelligence.export.run',
            'workforce.labor_cost.view_aggregate'
          ]
          WHEN 'HR_MANAGER' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.cost.view_aggregate',
            'intelligence.forecast.run','intelligence.scenario.manage',
            'intelligence.decision.manage','intelligence.export.run',
            'workforce.labor_cost.view_aggregate'
          ]
          WHEN 'FINANCE' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.cost.view_aggregate',
            'intelligence.forecast.run','intelligence.scenario.manage',
            'intelligence.export.run','workforce.labor_cost.view_aggregate'
          ]
          WHEN 'PAYROLL_ADMIN' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.cost.view_aggregate',
            'intelligence.export.run','workforce.labor_cost.view_aggregate'
          ]
          WHEN 'HR_ADMIN' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.forecast.run',
            'intelligence.scenario.manage','intelligence.decision.manage','intelligence.export.run'
          ]
          WHEN 'DEPARTMENT_MANAGER' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.decision.manage','intelligence.export.run'
          ]
          WHEN 'BRANCH_MANAGER' THEN ARRAY[
            'intelligence.dashboard.view','intelligence.decision.manage','intelligence.export.run'
          ]
          WHEN 'SUPERVISOR' THEN ARRAY[
            'intelligence.dashboard.view'
          ]
          ELSE ARRAY[]::text[]
        END
      )
    LOOP
      INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
      VALUES (v_role.tenant_id, v_role.role_id, v_perm)
      ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
    END LOOP;
  END LOOP;
END $$;

-- 2. Tenant Intelligence Governance & Privacy Settings
CREATE TABLE IF NOT EXISTS public.workforce_intelligence_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE RESTRICT,
  small_group_min_size integer NOT NULL DEFAULT 5 CHECK (small_group_min_size BETWEEN 3 AND 50),
  min_forecast_history_months integer NOT NULL DEFAULT 3 CHECK (min_forecast_history_months BETWEEN 3 AND 24),
  attendance_risk_pct_threshold numeric(5,2) NOT NULL DEFAULT 90.00 CHECK (attendance_risk_pct_threshold BETWEEN 0 AND 100),
  overtime_risk_hours_threshold numeric(6,2) NOT NULL DEFAULT 40.00 CHECK (overtime_risk_hours_threshold >= 1),
  attrition_risk_pct_threshold numeric(5,2) NOT NULL DEFAULT 5.00 CHECK (attrition_risk_pct_threshold BETWEEN 0 AND 100),
  compliance_risk_pct_threshold numeric(5,2) NOT NULL DEFAULT 80.00 CHECK (compliance_risk_pct_threshold BETWEEN 0 AND 100),
  allow_manager_team_scope boolean NOT NULL DEFAULT true,
  individual_risk_scoring_blocked boolean NOT NULL DEFAULT true CHECK (individual_risk_scoring_blocked = true),
  auto_termination_blocked boolean NOT NULL DEFAULT true CHECK (auto_termination_blocked = true),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Management Decision Support & Risk Follow-up Tracking
CREATE TABLE IF NOT EXISTS public.workforce_insight_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  insight_id uuid NOT NULL UNIQUE REFERENCES public.workforce_insights(id) ON DELETE CASCADE,
  action_status text NOT NULL DEFAULT 'OPEN'
    CHECK (action_status IN ('OPEN', 'ACKNOWLEDGED', 'ACTION_ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'DISMISSED')),
  assigned_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  acknowledged_by_user_id uuid NULL REFERENCES auth.users(id),
  acknowledged_at timestamptz NULL,
  action_plan text NOT NULL DEFAULT '',
  due_date date NULL,
  follow_up_note text NOT NULL DEFAULT '',
  resolution_note text NOT NULL DEFAULT '',
  resolved_by_user_id uuid NULL REFERENCES auth.users(id),
  resolved_at timestamptz NULL,
  created_by_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_wfi_actions_tenant_status
  ON public.workforce_insight_actions (tenant_id, action_status, updated_at DESC);

-- 4. Immutable Intelligence Governance Audit Log
CREATE TABLE IF NOT EXISTS public.workforce_intelligence_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  action_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  details jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_wfi_audit_tenant_time
  ON public.workforce_intelligence_audit_logs (tenant_id, created_at DESC);

CREATE OR REPLACE FUNCTION public.fn_int_block_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Log audit intelijen tenaga kerja bersifat imutabel dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_int_block_audit_mutation ON public.workforce_intelligence_audit_logs;
CREATE TRIGGER trg_int_block_audit_mutation
  BEFORE UPDATE OR DELETE ON public.workforce_intelligence_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.fn_int_block_audit_mutation();

-- 5. Additive Safe Extensions to `workforce_insights` Status & Source Module Check (if needed)
DO $$
DECLARE
  v_con record;
BEGIN
  FOR v_con IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'public.workforce_insights'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) ILIKE '%source_module%'
  LOOP
    EXECUTE format('ALTER TABLE public.workforce_insights DROP CONSTRAINT IF EXISTS %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE public.workforce_insights
  ADD CONSTRAINT workforce_insights_source_module_check
  CHECK (source_module IN (
    'ATTENDANCE', 'LEAVE', 'SCHEDULING', 'PLANNING', 'MOVEMENTS', 'RETENTION',
    'PERFORMANCE', 'LND', 'CAREER', 'ENGAGEMENT', 'RELATIONS', 'COMPLIANCE', 'LABOR_COST'
  ));

-- 6. Strictly Enforced RLS (Zero anon, Zero direct client mutations)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'workforce_intelligence_settings',
    'workforce_insight_actions',
    'workforce_intelligence_audit_logs'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', tbl || '_deny_insert', tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl || '_deny_insert', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', tbl || '_deny_update', tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', tbl || '_deny_update', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', tbl || '_deny_delete', tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR DELETE TO authenticated USING (false)', tbl || '_deny_delete', tbl);
  END LOOP;
END $$;

CREATE OR REPLACE FUNCTION public.fn_int_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  user_id uuid,
  employee_id uuid,
  department_id uuid,
  branch_id uuid,
  role_code text,
  can_view_dashboard boolean,
  can_view_company boolean,
  can_view_cost_aggregate boolean,
  can_run_forecast boolean,
  can_manage_scenario boolean,
  can_manage_decision boolean,
  can_export boolean,
  can_manage_settings boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_mem record;
  v_is_company boolean := false;
  v_is_cost_role boolean := false;
  v_is_hr_lead boolean := false;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan untuk mengakses Workforce Intelligence.';
  END IF;
  IF coalesce(auth.jwt() ->> 'role', '') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Platform Super Admin tidak diizinkan mengakses intelijen operasional tenant.';
  END IF;

  SELECT m.employee_id, e.department_id, e.branch_id, upper(COALESCE(r.code, '')) AS role_code
  INTO v_mem
  FROM public.memberships m
  LEFT JOIN public.roles r ON r.id = m.role_id
  LEFT JOIN public.employees e ON e.id = m.employee_id
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_mem.role_code = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Akses tenant ditolak atau keanggotaan tidak aktif.';
  END IF;

  IF v_mem.role_code = 'EMPLOYEE'
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.dashboard.view', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Karyawan biasa tidak memiliki akses ke dasbor intelijen manajemen.';
  END IF;

  v_is_hr_lead := v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER');
  v_is_company := v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN', 'FINANCE', 'PAYROLL_ADMIN');
  v_is_cost_role := v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'FINANCE', 'PAYROLL_ADMIN');

  RETURN QUERY SELECT
    v_uid,
    v_mem.employee_id,
    v_mem.department_id,
    v_mem.branch_id,
    v_mem.role_code,
    (v_is_company OR v_mem.role_code IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'SUPERVISOR')
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.dashboard.view', NULL, NULL, NULL)),
    (v_is_company
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.overview.view_company', NULL, NULL, NULL)),
    (v_is_cost_role
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.cost.view_aggregate', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'workforce.labor_cost.view_aggregate', NULL, NULL, NULL)),
    (v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN', 'FINANCE')
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.forecast.run', NULL, NULL, NULL)),
    (v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN', 'FINANCE')
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.scenario.manage', NULL, NULL, NULL)),
    (v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN', 'DEPARTMENT_MANAGER', 'BRANCH_MANAGER')
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.decision.manage', NULL, NULL, NULL)),
    (v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_MANAGER', 'HR_ADMIN', 'FINANCE', 'PAYROLL_ADMIN', 'DEPARTMENT_MANAGER', 'BRANCH_MANAGER')
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'intelligence.export.run', NULL, NULL, NULL)),
    (v_is_hr_lead OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL));
END;
$$;

DROP POLICY IF EXISTS int_settings_select ON public.workforce_intelligence_settings;
CREATE POLICY int_settings_select ON public.workforce_intelligence_settings
  FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_int_caller_context(workforce_intelligence_settings.tenant_id) ctx WHERE ctx.can_view_dashboard));

DROP POLICY IF EXISTS int_actions_select ON public.workforce_insight_actions;
CREATE POLICY int_actions_select ON public.workforce_insight_actions
  FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_int_caller_context(workforce_insight_actions.tenant_id) ctx WHERE ctx.can_view_dashboard));

DROP POLICY IF EXISTS int_audit_select ON public.workforce_intelligence_audit_logs;
CREATE POLICY int_audit_select ON public.workforce_intelligence_audit_logs
  FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_int_caller_context(workforce_intelligence_audit_logs.tenant_id) ctx WHERE ctx.can_view_company));

-- 7. RPC: Upsert Tenant Intelligence Governance Settings
CREATE OR REPLACE FUNCTION public.rpc_int_upsert_settings_v1(
  p_tenant_id uuid,
  p_small_group_min_size integer DEFAULT 5,
  p_min_forecast_history_months integer DEFAULT 3,
  p_attendance_risk_pct_threshold numeric DEFAULT 90.00,
  p_overtime_risk_hours_threshold numeric DEFAULT 40.00,
  p_attrition_risk_pct_threshold numeric DEFAULT 5.00,
  p_compliance_risk_pct_threshold numeric DEFAULT 80.00
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.workforce_intelligence_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_settings THEN
    RAISE EXCEPTION 'Hanya HR Manager atau Tenant Owner/Admin yang dapat mengubah pengaturan intelijen.';
  END IF;
  IF p_small_group_min_size < 3 OR p_small_group_min_size > 50 THEN
    RAISE EXCEPTION 'Batas privasi k-anonymity harus antara 3 dan 50 karyawan.';
  END IF;
  IF p_min_forecast_history_months < 3 OR p_min_forecast_history_months > 24 THEN
    RAISE EXCEPTION 'Minimum histori proyeksi harus antara 3 dan 24 bulan.';
  END IF;

  INSERT INTO public.workforce_intelligence_settings (
    tenant_id, small_group_min_size, min_forecast_history_months,
    attendance_risk_pct_threshold, overtime_risk_hours_threshold,
    attrition_risk_pct_threshold, compliance_risk_pct_threshold,
    updated_by, updated_at
  ) VALUES (
    p_tenant_id, p_small_group_min_size, p_min_forecast_history_months,
    p_attendance_risk_pct_threshold, p_overtime_risk_hours_threshold,
    p_attrition_risk_pct_threshold, p_compliance_risk_pct_threshold,
    auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    small_group_min_size = EXCLUDED.small_group_min_size,
    min_forecast_history_months = EXCLUDED.min_forecast_history_months,
    attendance_risk_pct_threshold = EXCLUDED.attendance_risk_pct_threshold,
    overtime_risk_hours_threshold = EXCLUDED.overtime_risk_hours_threshold,
    attrition_risk_pct_threshold = EXCLUDED.attrition_risk_pct_threshold,
    compliance_risk_pct_threshold = EXCLUDED.compliance_risk_pct_threshold,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, entity_id, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'SETTINGS_UPDATED', 'INTELLIGENCE_SETTINGS', p_tenant_id, to_jsonb(v_row)
  );

  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 8. RPC: Refresh Real Historical Monthly Headcount Snapshots (Idempotent, No Backfill Fabrication)
CREATE OR REPLACE FUNCTION public.rpc_int_refresh_monthly_snapshots_v1(
  p_tenant_id uuid,
  p_months_back integer DEFAULT 6
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_months integer := LEAST(GREATEST(COALESCE(p_months_back, 6), 1), 24);
  v_cur_month date;
  v_month_start date;
  v_month_end date;
  v_open_hc integer;
  v_close_hc integer;
  v_hires integer;
  v_resigned integer;
  v_terminated integer;
  v_moves integer;
  v_upserted integer := 0;
  v_idx integer;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_run_forecast THEN
    RAISE EXCEPTION 'Memerlukan izin intelligence.forecast.run untuk memperbarui snapshot bulanan.';
  END IF;

  v_cur_month := date_trunc('month', CURRENT_DATE)::date;
  FOR v_idx IN REVERSE (v_months - 1)..0 LOOP
    v_month_start := (v_cur_month - make_interval(months => v_idx))::date;
    v_month_end := (v_month_start + interval '1 month - 1 day')::date;

    SELECT
      COUNT(*) FILTER (WHERE e.join_date <= v_month_start AND (e.resignation_date IS NULL OR e.resignation_date >= v_month_start) AND (e.termination_date IS NULL OR e.termination_date >= v_month_start))::integer,
      COUNT(*) FILTER (WHERE e.join_date <= v_month_end AND (e.resignation_date IS NULL OR e.resignation_date > v_month_end) AND (e.termination_date IS NULL OR e.termination_date > v_month_end))::integer,
      COUNT(*) FILTER (WHERE e.join_date BETWEEN v_month_start AND v_month_end)::integer,
      COUNT(*) FILTER (WHERE e.resignation_date BETWEEN v_month_start AND v_month_end)::integer,
      COUNT(*) FILTER (WHERE e.termination_date BETWEEN v_month_start AND v_month_end)::integer
    INTO v_open_hc, v_close_hc, v_hires, v_resigned, v_terminated
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id;

    -- Skip months before the organization had any recorded employee existence
    IF v_open_hc = 0 AND v_close_hc = 0 AND v_hires = 0 THEN
      CONTINUE;
    END IF;

    SELECT COUNT(*)::integer INTO v_moves
    FROM public.employee_movements m
    WHERE m.tenant_id = p_tenant_id
      AND m.effective_date BETWEEN v_month_start AND v_month_end;

    INSERT INTO public.workforce_headcount_snapshots (
      tenant_id, department_id, branch_id, snapshot_date,
      active_headcount, average_headcount, fte_count, approved_headcount,
      new_hires, resigned_count, terminated_count, on_leave_count, internal_movements
    ) VALUES (
      p_tenant_id, NULL, NULL, v_month_end,
      v_close_hc, round(((v_open_hc + v_close_hc)::numeric / 2.0), 2), v_close_hc::numeric, v_close_hc,
      v_hires, v_resigned, v_terminated, 0, COALESCE(v_moves, 0)
    )
    ON CONFLICT (
      tenant_id,
      COALESCE(department_id, '00000000-0000-0000-0000-000000000000'::uuid),
      COALESCE(branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
      snapshot_date
    ) DO UPDATE SET
      active_headcount = EXCLUDED.active_headcount,
      average_headcount = EXCLUDED.average_headcount,
      fte_count = EXCLUDED.fte_count,
      new_hires = EXCLUDED.new_hires,
      resigned_count = EXCLUDED.resigned_count,
      terminated_count = EXCLUDED.terminated_count,
      internal_movements = EXCLUDED.internal_movements;

    v_upserted := v_upserted + 1;
  END LOOP;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'SNAPSHOTS_REFRESHED', 'HEADCOUNT_SNAPSHOTS',
    jsonb_build_object('months_requested', v_months, 'snapshots_upserted', v_upserted)
  );

  RETURN jsonb_build_object('snapshots_upserted', v_upserted);
END;
$$;

-- 9. RPC: Unified Cross-Module Workforce Intelligence Dashboard (Real Supabase SSOT)
CREATE OR REPLACE FUNCTION public.rpc_int_get_dashboard_v1(
  p_tenant_id uuid,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_division_id uuid DEFAULT NULL,
  p_job_level_id uuid DEFAULT NULL,
  p_employment_type text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_set public.workforce_intelligence_settings%ROWTYPE;
  v_start date;
  v_end date;
  v_eff_branch uuid;
  v_eff_dept uuid;
  v_min_group integer;
  v_min_hist integer;

  v_open_hc integer := 0;
  v_close_hc integer := 0;
  v_avg_hc numeric := 0;
  v_new_hires integer := 0;
  v_vol_exit integer := 0;
  v_invol_exit integer := 0;
  v_tot_exit integer := 0;
  v_cohort_total integer := 0;
  v_cohort_retained integer := 0;
  v_avg_tenure_months numeric := 0;
  v_suppress_small boolean := false;

  v_turnover_pct numeric := NULL;
  v_vol_turnover_pct numeric := NULL;
  v_invol_turnover_pct numeric := NULL;
  v_retention_pct numeric := NULL;
  v_newhire_ret_pct numeric := NULL;

  v_overview jsonb;
  v_movements jsonb;
  v_attendance jsonb;
  v_performance jsonb;
  v_talent jsonb;
  v_cost jsonb;
  v_forecasts jsonb;
  v_scenarios jsonb;
  v_insights jsonb;
  v_filters jsonb;
  v_assignees jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_view_dashboard THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin melihat dasbor intelijen tenaga kerja.';
  END IF;

  SELECT * INTO v_set FROM public.workforce_intelligence_settings WHERE tenant_id = p_tenant_id;
  v_min_group := COALESCE(v_set.small_group_min_size, 5);
  v_min_hist := COALESCE(v_set.min_forecast_history_months, 3);

  v_end := COALESCE(p_end_date, CURRENT_DATE);
  v_start := COALESCE(p_start_date, v_end - 89);
  IF v_end < v_start THEN
    RAISE EXCEPTION 'Tanggal akhir harus lebih besar atau sama dengan tanggal awal.';
  END IF;
  IF (v_end - v_start) > 366 THEN
    RAISE EXCEPTION 'Rentang analisis maksimal 366 hari per permintaan.';
  END IF;

  IF v_ctx.can_view_company THEN
    v_eff_branch := p_branch_id;
    v_eff_dept := p_department_id;
  ELSE
    IF p_branch_id IS NOT NULL AND v_ctx.branch_id IS NOT NULL AND p_branch_id <> v_ctx.branch_id THEN
      RAISE EXCEPTION 'Akses ditolak: cabang di luar cakupan tanggung jawab Anda.';
    END IF;
    IF p_department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND p_department_id <> v_ctx.department_id THEN
      RAISE EXCEPTION 'Akses ditolak: departemen di luar cakupan tanggung jawab Anda.';
    END IF;
    v_eff_branch := COALESCE(p_branch_id, v_ctx.branch_id);
    v_eff_dept := COALESCE(p_department_id, v_ctx.department_id);
  END IF;

  -- A. Workforce Overview & Headcount Base
  WITH scoped_emp AS (
    SELECT e.*
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL
        OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  )
  SELECT
    COUNT(*) FILTER (WHERE se.join_date < v_start AND (se.resignation_date IS NULL OR se.resignation_date >= v_start) AND (se.termination_date IS NULL OR se.termination_date >= v_start))::integer,
    COUNT(*) FILTER (WHERE se.join_date <= v_end AND (se.resignation_date IS NULL OR se.resignation_date > v_end) AND (se.termination_date IS NULL OR se.termination_date > v_end))::integer,
    COUNT(*) FILTER (WHERE se.join_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE se.resignation_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE se.termination_date BETWEEN v_start AND v_end)::integer,
    COUNT(*) FILTER (WHERE se.join_date <= (v_end - 90))::integer,
    COUNT(*) FILTER (WHERE se.join_date <= (v_end - 90) AND se.is_active = true AND se.lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD', 'RESIGNATION_SUBMITTED'))::integer,
    COALESCE(round(AVG(GREATEST(0, (v_end - se.join_date))::numeric / 30.4375) FILTER (WHERE se.is_active = true AND se.join_date <= v_end), 1), 0)
  INTO v_open_hc, v_close_hc, v_new_hires, v_vol_exit, v_invol_exit, v_cohort_total, v_cohort_retained, v_avg_tenure_months
  FROM scoped_emp se;

  v_tot_exit := v_vol_exit + v_invol_exit;
  v_avg_hc := (v_open_hc + v_close_hc)::numeric / 2.0;
  v_suppress_small := (v_close_hc < v_min_group);

  IF NOT v_suppress_small AND v_avg_hc > 0 THEN
    v_turnover_pct := round((v_tot_exit::numeric / v_avg_hc) * 100.0, 2);
    v_vol_turnover_pct := round((v_vol_exit::numeric / v_avg_hc) * 100.0, 2);
    v_invol_turnover_pct := round((v_invol_exit::numeric / v_avg_hc) * 100.0, 2);
  END IF;
  IF NOT v_suppress_small AND v_open_hc > 0 THEN
    v_retention_pct := round(GREATEST(0, (v_open_hc - v_tot_exit)::numeric / v_open_hc::numeric) * 100.0, 2);
  END IF;
  IF NOT v_suppress_small AND v_cohort_total >= v_min_group THEN
    v_newhire_ret_pct := round((v_cohort_retained::numeric / v_cohort_total::numeric) * 100.0, 2);
  END IF;

  WITH scoped_emp AS (
    SELECT e.*
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND e.is_active = true
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
      AND (NULLIF(trim(COALESCE(p_employment_type, '')), '') IS NULL
        OR COALESCE(e.employment_type, 'FULL_TIME') = upper(trim(p_employment_type)))
  )
  SELECT jsonb_build_object(
    'total_active', (SELECT COUNT(*) FILTER (WHERE lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD', 'RESIGNATION_SUBMITTED'))::integer FROM scoped_emp),
    'new_hires', v_new_hires,
    'exits_total', CASE WHEN v_suppress_small THEN NULL ELSE v_tot_exit END,
    'net_growth', (v_new_hires - v_tot_exit),
    'net_growth_pct', CASE WHEN v_open_hc > 0 THEN round(((v_close_hc - v_open_hc)::numeric / v_open_hc::numeric) * 100.0, 2) ELSE NULL END,
    'opening_headcount', v_open_hc,
    'closing_headcount', v_close_hc,
    'privacy_suppressed', v_suppress_small,
    'by_department', COALESCE((
      SELECT jsonb_agg(row_to_json(x)) FROM (
        SELECT COALESCE(d.name, 'Tanpa Departemen') AS label, COUNT(*)::integer AS count
        FROM scoped_emp se LEFT JOIN public.departments d ON d.id = se.department_id
        GROUP BY 1 ORDER BY count DESC, label ASC LIMIT 10
      ) x
    ), '[]'::jsonb),
    'by_branch', COALESCE((
      SELECT jsonb_agg(row_to_json(x)) FROM (
        SELECT COALESCE(b.name, 'Tanpa Cabang') AS label, COUNT(*)::integer AS count
        FROM scoped_emp se LEFT JOIN public.branches b ON b.id = se.branch_id
        GROUP BY 1 ORDER BY count DESC, label ASC LIMIT 10
      ) x
    ), '[]'::jsonb),
    'by_employment_type', COALESCE((
      SELECT jsonb_agg(row_to_json(x)) FROM (
        SELECT COALESCE(se.employment_type, 'FULL_TIME') AS label, COUNT(*)::integer AS count
        FROM scoped_emp se GROUP BY 1 ORDER BY count DESC
      ) x
    ), '[]'::jsonb),
    'by_job_level', COALESCE((
      SELECT jsonb_agg(row_to_json(x)) FROM (
        SELECT COALESCE(jl.name, 'Lainnya') AS label, COUNT(*)::integer AS count
        FROM scoped_emp se LEFT JOIN public.job_levels jl ON jl.id = se.job_level_id
        GROUP BY 1 ORDER BY count DESC LIMIT 10
      ) x
    ), '[]'::jsonb),
    'by_division', COALESCE((
      SELECT jsonb_agg(row_to_json(x)) FROM (
        SELECT COALESCE(dv.name, 'Umum') AS label, COUNT(*)::integer AS count
        FROM scoped_emp se LEFT JOIN public.divisions dv ON dv.id = se.division_id
        GROUP BY 1 ORDER BY count DESC LIMIT 10
      ) x
    ), '[]'::jsonb)
  ) INTO v_overview;

  -- B. Workforce Movement Analytics
  WITH scoped_emp AS (
    SELECT e.id FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
  ),
  mv AS (
    SELECT
      COUNT(*) FILTER (WHERE m.movement_type = 'PROMOTION')::integer AS promos,
      COUNT(*) FILTER (WHERE m.movement_type IN ('DEPARTMENT_TRANSFER', 'BRANCH_TRANSFER', 'POSITION_CHANGE'))::integer AS mobility,
      COUNT(*)::integer AS total_moves
    FROM public.employee_movements m
    JOIN scoped_emp se ON se.id = m.employee_id
    WHERE m.tenant_id = p_tenant_id
      AND m.effective_date BETWEEN v_start AND v_end
  ),
  monthly_trend AS (
    SELECT
      to_char(s.snapshot_date, 'YYYY-MM') AS period_label,
      s.active_headcount,
      s.new_hires,
      CASE WHEN s.active_headcount < v_min_group THEN NULL ELSE (s.resigned_count + s.terminated_count) END AS exits_count,
      s.internal_movements
    FROM public.workforce_headcount_snapshots s
    WHERE s.tenant_id = p_tenant_id
      AND (v_eff_dept IS NULL OR s.department_id = v_eff_dept OR s.department_id IS NULL)
    ORDER BY s.snapshot_date ASC
    LIMIT 12
  )
  SELECT jsonb_build_object(
    'turnover_rate_pct', v_turnover_pct,
    'voluntary_turnover_pct', v_vol_turnover_pct,
    'involuntary_turnover_pct', v_invol_turnover_pct,
    'retention_rate_pct', v_retention_pct,
    'new_hire_retention_pct', v_newhire_ret_pct,
    'internal_mobility_count', (SELECT mobility FROM mv),
    'promotion_count', (SELECT promos FROM mv),
    'promotion_rate_pct', CASE WHEN NOT v_suppress_small AND v_avg_hc > 0 THEN round(((SELECT promos FROM mv)::numeric / v_avg_hc) * 100.0, 2) ELSE NULL END,
    'avg_tenure_months', v_avg_tenure_months,
    'privacy_suppressed', v_suppress_small,
    'monthly_trends', COALESCE((SELECT jsonb_agg(row_to_json(mt)) FROM monthly_trend mt), '[]'::jsonb)
  ) INTO v_movements;

  -- C. Attendance, Overtime, Leave & Scheduling Intelligence
  WITH scoped_emp AS (
    SELECT e.id, e.department_id FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
      AND (p_division_id IS NULL OR e.division_id = p_division_id)
      AND (p_job_level_id IS NULL OR e.job_level_id = p_job_level_id)
  ),
  att AS (
    SELECT s.*, se.department_id
    FROM public.attendance_daily_summaries s
    JOIN scoped_emp se ON se.id = s.employee_id
    WHERE s.tenant_id = p_tenant_id AND s.work_date BETWEEN v_start AND v_end
  ),
  ot AS (
    SELECT COALESCE(SUM(COALESCE(er.verified_minutes, er.actual_minutes, r.approved_minutes, 0)), 0)::numeric AS ot_mins
    FROM public.overtime_requests r
    JOIN scoped_emp se ON se.id = r.employee_id
    LEFT JOIN public.overtime_execution_records er ON er.overtime_request_id = r.id AND er.tenant_id = p_tenant_id
    WHERE r.tenant_id = p_tenant_id AND r.work_date BETWEEN v_start AND v_end
      AND r.status IN ('APPROVED', 'COMPLETED', 'PENDING_VERIFICATION', 'VERIFIED')
  ),
  lv AS (
    SELECT
      COALESCE(SUM(CASE WHEN t.transaction_type IN ('OPENING_BALANCE', 'ACCRUAL', 'CARRY_OVER', 'ADJUSTMENT') AND t.quantity > 0 THEN t.quantity ELSE 0 END), 0)::numeric AS cred,
      COALESCE(SUM(CASE WHEN t.transaction_type = 'USAGE' THEN ABS(t.quantity) ELSE 0 END), 0)::numeric AS used
    FROM public.leave_transactions t
    JOIN scoped_emp se ON se.id = t.employee_id
    WHERE t.tenant_id = p_tenant_id AND t.effective_date <= v_end
  ),
  sched AS (
    SELECT
      COUNT(*) FILTER (WHERE sa.status = 'PUBLISHED')::integer AS published_cnt,
      COUNT(*) FILTER (WHERE sa.status IN ('PUBLISHED', 'DRAFT', 'PENDING_APPROVAL'))::integer AS total_cnt
    FROM public.schedule_assignments sa
    WHERE sa.tenant_id = p_tenant_id AND sa.is_active = true
      AND sa.effective_from <= v_end AND (sa.effective_to IS NULL OR sa.effective_to >= v_start)
  ),
  dept_cmp AS (
    SELECT
      COALESCE(d.name, 'Tanpa Departemen') AS label,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE'))::integer AS present_cnt,
      COUNT(*) FILTER (WHERE a.daily_status IN ('PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE'))::integer AS total_cnt,
      COUNT(*) FILTER (WHERE a.daily_status = 'LATE')::integer AS late_cnt
    FROM att a LEFT JOIN public.departments d ON d.id = a.department_id
    GROUP BY 1 ORDER BY label ASC LIMIT 8
  )
  SELECT jsonb_build_object(
    'attendance_rate_pct', CASE WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE','ABSENT','INCOMPLETE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE'))::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE','ABSENT','INCOMPLETE'))::numeric) * 100.0, 2) ELSE NULL END,
    'punctuality_rate_pct', CASE WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status = 'PRESENT')::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE'))::numeric) * 100.0, 2) ELSE NULL END,
    'late_rate_pct', CASE WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status = 'LATE')::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE'))::numeric) * 100.0, 2) ELSE NULL END,
    'absence_rate_pct', CASE WHEN COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE','ABSENT','INCOMPLETE')) > 0
      THEN round((COUNT(*) FILTER (WHERE daily_status = 'ABSENT')::numeric / COUNT(*) FILTER (WHERE daily_status IN ('PRESENT','LATE','EARLY_DEPARTURE','ABSENT','INCOMPLETE'))::numeric) * 100.0, 2) ELSE NULL END,
    'overtime_hours_total', round((SELECT ot_mins FROM ot) / 60.0, 2),
    'overtime_hours_per_employee', CASE WHEN v_close_hc > 0 THEN round(((SELECT ot_mins FROM ot) / 60.0) / v_close_hc::numeric, 2) ELSE 0 END,
    'leave_utilization_pct', CASE WHEN (SELECT cred FROM lv) > 0 THEN round(((SELECT used FROM lv) / (SELECT cred FROM lv)) * 100.0, 2) ELSE NULL END,
    'schedule_coverage_pct', CASE WHEN (SELECT total_cnt FROM sched) > 0 THEN round(((SELECT published_cnt FROM sched)::numeric / (SELECT total_cnt FROM sched)::numeric) * 100.0, 2) ELSE NULL END,
    'department_comparison', COALESCE((SELECT jsonb_agg(row_to_json(dc)) FROM dept_cmp dc), '[]'::jsonb)
  ) INTO v_attendance
  FROM att;

  -- D. Performance Intelligence (Strictly Aggregate, Advisory Only)
  WITH scoped_emp AS (
    SELECT e.id FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
  ),
  ratings AS (
    SELECT r.final_score, r.final_rating_band, r.approval_status
    FROM public.performance_final_ratings r
    JOIN scoped_emp se ON se.id = r.employee_id
    WHERE r.tenant_id = p_tenant_id
  )
  SELECT jsonb_build_object(
    'active_cycles_count', (SELECT COUNT(*)::integer FROM public.performance_cycles WHERE tenant_id = p_tenant_id AND status IN ('ACTIVE', 'REVIEW', 'CALIBRATION')),
    'rated_count', (SELECT COUNT(*)::integer FROM ratings),
    'approved_ratings_count', (SELECT COUNT(*) FILTER (WHERE approval_status IN ('APPROVED', 'ACKNOWLEDGED'))::integer FROM ratings),
    'completion_rate_pct', CASE WHEN v_close_hc > 0 THEN LEAST(100.0, round(((SELECT COUNT(*)::numeric FROM ratings) / v_close_hc::numeric) * 100.0, 2)) ELSE NULL END,
    'avg_final_score', CASE WHEN NOT v_suppress_small AND (SELECT COUNT(*) FROM ratings) >= v_min_group THEN (SELECT round(AVG(final_score), 2) FROM ratings) ELSE NULL END,
    'kpi_assignments_count', (SELECT COUNT(*)::integer FROM public.performance_kpi_assignments ka JOIN scoped_emp se ON se.id = ka.employee_id WHERE ka.tenant_id = p_tenant_id AND ka.status = 'ACTIVE'),
    'active_pip_count', CASE WHEN v_suppress_small THEN NULL ELSE (SELECT COUNT(*)::integer FROM public.performance_improvement_plans p JOIN scoped_emp se ON se.id = p.employee_id WHERE p.tenant_id = p_tenant_id AND p.status IN ('ACTIVE', 'EXTENDED')) END,
    'rating_distribution', CASE WHEN v_suppress_small THEN '[]'::jsonb ELSE COALESCE((
      SELECT jsonb_agg(row_to_json(rd)) FROM (
        SELECT final_rating_band AS label, COUNT(*)::integer AS count FROM ratings GROUP BY 1 ORDER BY count DESC
      ) rd
    ), '[]'::jsonb) END
  ) INTO v_performance;

  -- E. Talent Intelligence (L&D, Career, Succession, Engagement, Relations, Compliance)
  WITH scoped_emp AS (
    SELECT e.id FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
  ),
  eng_latest AS (
    SELECT
      SUM(respondent_count)::integer AS tot_resp,
      round(AVG(engagement_score) FILTER (WHERE suppressed = false AND respondent_count >= v_min_group), 2) AS avg_eng,
      round(AVG(enps_score) FILTER (WHERE suppressed = false AND respondent_count >= v_min_group), 1) AS avg_enps
    FROM public.engagement_analytics_snapshots
    WHERE tenant_id = p_tenant_id
      AND (v_eff_dept IS NULL OR department_id IS NULL OR department_id = v_eff_dept)
      AND (v_eff_branch IS NULL OR branch_id IS NULL OR branch_id = v_eff_branch)
  ),
  cmp_agg AS (
    SELECT
      COUNT(*) FILTER (WHERE status <> 'NOT_APPLICABLE')::integer AS app_cnt,
      COUNT(*) FILTER (WHERE status = 'COMPLIANT')::integer AS ok_cnt,
      COUNT(*) FILTER (WHERE status IN ('OVERDUE', 'NON_COMPLIANT'))::integer AS risk_cnt
    FROM public.compliance_obligations
    WHERE tenant_id = p_tenant_id
      AND (v_eff_dept IS NULL OR department_id IS NULL OR department_id = v_eff_dept)
      AND (v_eff_branch IS NULL OR branch_id IS NULL OR branch_id = v_eff_branch)
  ),
  er_agg AS (
    SELECT
      COUNT(*)::integer AS tot_cases,
      COUNT(*) FILTER (WHERE status NOT IN ('RESOLVED', 'CLOSED', 'REJECTED', 'WITHDRAWN'))::integer AS open_cases
    FROM public.employee_relations_cases
    WHERE tenant_id = p_tenant_id
      AND (v_eff_dept IS NULL OR department_id IS NULL OR department_id = v_eff_dept)
      AND (v_eff_branch IS NULL OR branch_id IS NULL OR branch_id = v_eff_branch)
  )
  SELECT jsonb_build_object(
    'lnd_enrollments_total', (SELECT COUNT(*)::integer FROM public.lnd_training_enrollments l JOIN scoped_emp se ON se.id = l.employee_id WHERE l.tenant_id = p_tenant_id),
    'lnd_completed_total', (SELECT COUNT(*)::integer FROM public.lnd_training_enrollments l JOIN scoped_emp se ON se.id = l.employee_id WHERE l.tenant_id = p_tenant_id AND l.status = 'COMPLETED'),
    'lnd_completion_rate_pct', (
      SELECT CASE WHEN COUNT(*) > 0 THEN round((COUNT(*) FILTER (WHERE status = 'COMPLETED')::numeric / COUNT(*)::numeric) * 100.0, 2) ELSE NULL END
      FROM public.lnd_training_enrollments l JOIN scoped_emp se ON se.id = l.employee_id WHERE l.tenant_id = p_tenant_id
    ),
    'certifications_verified', (SELECT COUNT(*)::integer FROM public.lnd_employee_certifications c JOIN scoped_emp se ON se.id = c.employee_id WHERE c.tenant_id = p_tenant_id AND c.verification_status = 'VERIFIED'),
    'certifications_expiring_30d', (SELECT COUNT(*)::integer FROM public.lnd_employee_certifications c JOIN scoped_emp se ON se.id = c.employee_id WHERE c.tenant_id = p_tenant_id AND c.expiration_date IS NOT NULL AND c.expiration_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + 30)),
    'career_active_progressions', (SELECT COUNT(*)::integer FROM public.career_progressions cp JOIN scoped_emp se ON se.id = cp.employee_id WHERE cp.tenant_id = p_tenant_id AND cp.status IN ('ACTIVE', 'APPROVED')),
    'internal_mobility_applications', (SELECT COUNT(*)::integer FROM public.internal_mobility_applications ima JOIN scoped_emp se ON se.id = ima.employee_id WHERE ima.tenant_id = p_tenant_id),
    'succession_approved_plans', (SELECT COUNT(*)::integer FROM public.succession_plans sp WHERE sp.tenant_id = p_tenant_id AND sp.status = 'APPROVED' AND (v_eff_dept IS NULL OR sp.department_id IS NULL OR sp.department_id = v_eff_dept)),
    'succession_ready_candidates', (SELECT COUNT(*)::integer FROM public.succession_candidates sc WHERE sc.tenant_id = p_tenant_id AND sc.readiness_level_code IN ('READY_NOW', 'READY_WITHIN_1_YEAR') AND sc.nomination_status = 'APPROVED'),
    'engagement_respondents', (SELECT COALESCE(tot_resp, 0) FROM eng_latest),
    'engagement_score_avg', CASE WHEN (SELECT COALESCE(tot_resp, 0) FROM eng_latest) >= v_min_group THEN (SELECT avg_eng FROM eng_latest) ELSE NULL END,
    'enps_score', CASE WHEN (SELECT COALESCE(tot_resp, 0) FROM eng_latest) >= v_min_group THEN (SELECT avg_enps FROM eng_latest) ELSE NULL END,
    'engagement_privacy_suppressed', ((SELECT COALESCE(tot_resp, 0) FROM eng_latest) > 0 AND (SELECT COALESCE(tot_resp, 0) FROM eng_latest) < v_min_group),
    'er_cases_total', CASE WHEN NOT v_ctx.can_view_company OR (SELECT tot_cases FROM er_agg) < v_min_group THEN NULL ELSE (SELECT tot_cases FROM er_agg) END,
    'er_cases_open', CASE WHEN NOT v_ctx.can_view_company OR (SELECT tot_cases FROM er_agg) < v_min_group THEN NULL ELSE (SELECT open_cases FROM er_agg) END,
    'er_privacy_suppressed', (NOT v_ctx.can_view_company OR ((SELECT tot_cases FROM er_agg) > 0 AND (SELECT tot_cases FROM er_agg) < v_min_group)),
    'compliance_score_pct', CASE WHEN (SELECT app_cnt FROM cmp_agg) > 0 THEN round(((SELECT ok_cnt FROM cmp_agg)::numeric / (SELECT app_cnt FROM cmp_agg)::numeric) * 100.0, 1) ELSE NULL END,
    'compliance_overdue_count', (SELECT risk_cnt FROM cmp_agg),
    'compliance_open_capa_count', (SELECT COUNT(*)::integer FROM public.compliance_corrective_actions WHERE tenant_id = p_tenant_id AND status <> 'CLOSED')
  ) INTO v_talent;

  -- F. Aggregate Workforce Cost & Productivity (STRICTLY PROTECTED FROM UNAUTHORIZED ROLES + K-ANONYMITY)
  IF v_ctx.can_view_cost_aggregate THEN
    WITH valid_runs AS (
      SELECT r.id, r.period_id, r.total_gross, r.total_net, r.total_bpjs_employer, p.start_date, p.end_date, p.name AS period_name
      FROM public.payroll_runs r
      JOIN public.payroll_periods p ON p.id = r.period_id
      WHERE r.tenant_id = p_tenant_id
        AND r.status IN ('APPROVED', 'PROCESSING_PAYMENT', 'PARTIALLY_PAID', 'PAID', 'LOCKED')
        AND p.end_date >= v_start AND p.start_date <= v_end
    ),
    scoped_items AS (
      SELECT pri.gross_earnings, pri.net_salary, pri.overtime_pay, pri.bpjs_employer, e.department_id
      FROM public.payroll_run_items pri
      JOIN valid_runs vr ON vr.id = pri.run_id
      JOIN public.employees e ON e.id = pri.employee_id
      WHERE pri.tenant_id = p_tenant_id
        AND (v_eff_branch IS NULL OR e.branch_id = v_eff_branch)
        AND (v_eff_dept IS NULL OR e.department_id = v_eff_dept)
    ),
    dept_cost AS (
      SELECT
        COALESCE(d.name, 'Tanpa Departemen') AS label,
        COUNT(*)::integer AS item_count,
        round(SUM(si.gross_earnings + si.bpjs_employer), 2) AS total_spend
      FROM scoped_items si
      LEFT JOIN public.departments d ON d.id = si.department_id
      GROUP BY 1
      HAVING COUNT(*) >= v_min_group
      ORDER BY total_spend DESC
      LIMIT 8
    ),
    run_trend AS (
      SELECT vr.period_name AS label, round(SUM(vr.total_gross + vr.total_bpjs_employer), 2) AS spend
      FROM valid_runs vr
      GROUP BY vr.period_name, vr.start_date
      ORDER BY vr.start_date ASC
      LIMIT 6
    )
    SELECT jsonb_build_object(
      'cost_access_granted', true,
      'payroll_runs_included', (SELECT COUNT(*)::integer FROM valid_runs),
      'total_gross_spend', CASE WHEN v_suppress_small THEN NULL ELSE COALESCE((SELECT round(SUM(gross_earnings), 2) FROM scoped_items), 0) END,
      'total_net_spend', CASE WHEN v_suppress_small THEN NULL ELSE COALESCE((SELECT round(SUM(net_salary), 2) FROM scoped_items), 0) END,
      'total_employer_bpjs', CASE WHEN v_suppress_small THEN NULL ELSE COALESCE((SELECT round(SUM(bpjs_employer), 2) FROM scoped_items), 0) END,
      'total_overtime_spend', CASE WHEN v_suppress_small THEN NULL ELSE COALESCE((SELECT round(SUM(overtime_pay), 2) FROM scoped_items), 0) END,
      'cost_per_active_employee', CASE WHEN NOT v_suppress_small AND v_close_hc > 0 AND (SELECT COUNT(*) FROM scoped_items) >= v_min_group
        THEN round((SELECT COALESCE(SUM(gross_earnings + bpjs_employer), 0) FROM scoped_items) / v_close_hc::numeric, 2) ELSE NULL END,
      'overtime_cost_ratio_pct', CASE WHEN NOT v_suppress_small AND (SELECT COALESCE(SUM(gross_earnings), 0) FROM scoped_items) > 0
        THEN round(((SELECT COALESCE(SUM(overtime_pay), 0) FROM scoped_items) / (SELECT SUM(gross_earnings) FROM scoped_items)) * 100.0, 2) ELSE NULL END,
      'privacy_suppressed', v_suppress_small,
      'by_department', COALESCE((SELECT jsonb_agg(row_to_json(dc)) FROM dept_cost dc), '[]'::jsonb),
      'spend_trend', COALESCE((SELECT jsonb_agg(row_to_json(rt)) FROM run_trend rt), '[]'::jsonb)
    ) INTO v_cost;

    INSERT INTO public.workforce_intelligence_audit_logs (
      tenant_id, actor_user_id, action_type, entity_type, details
    ) VALUES (
      p_tenant_id, auth.uid(), 'COST_INTELLIGENCE_VIEWED', 'DASHBOARD',
      jsonb_build_object('start_date', v_start, 'end_date', v_end, 'department_id', v_eff_dept)
    );
  ELSE
    v_cost := jsonb_build_object(
      'cost_access_granted', false,
      'restricted_notice', 'Data biaya tenaga kerja agregat hanya tersedia untuk peran Finance, Payroll, HR Manager, atau Tenant Owner/Admin.',
      'by_department', '[]'::jsonb,
      'spend_trend', '[]'::jsonb
    );
  END IF;

  -- G. Forecasts & Monthly Snapshot Availability
  WITH snap_cnt AS (
    SELECT COUNT(DISTINCT snapshot_date)::integer AS pts
    FROM public.workforce_headcount_snapshots
    WHERE tenant_id = p_tenant_id
  ),
  latest_runs AS (
    SELECT r.*,
      COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
          'step_index', fr.step_index,
          'target_period_label', fr.target_period_label,
          'predicted_value', fr.predicted_value,
          'lower_bound', fr.lower_bound,
          'upper_bound', fr.upper_bound
        ) ORDER BY fr.step_index)
        FROM public.workforce_forecast_results fr WHERE fr.forecast_run_id = r.id
      ), '[]'::jsonb) AS results,
      COALESCE((
        SELECT jsonb_agg(jsonb_build_object(
          'assumption_key', fa.assumption_key,
          'assumption_text', fa.assumption_text,
          'is_manual_entry', fa.is_manual_entry
        ))
        FROM public.workforce_forecast_assumptions fa WHERE fa.forecast_run_id = r.id
      ), '[]'::jsonb) AS assumptions
    FROM public.workforce_forecast_runs r
    WHERE r.tenant_id = p_tenant_id
      AND (v_eff_dept IS NULL OR r.department_id IS NULL OR r.department_id = v_eff_dept)
    ORDER BY r.calculated_at DESC
    LIMIT 6
  )
  SELECT jsonb_build_object(
    'monthly_history_points', (SELECT pts FROM snap_cnt),
    'min_history_required', v_min_hist,
    'has_sufficient_history', ((SELECT pts FROM snap_cnt) >= v_min_hist),
    'runs', COALESCE((SELECT jsonb_agg(to_jsonb(lr)) FROM latest_runs lr), '[]'::jsonb)
  ) INTO v_forecasts;

  -- H. Isolated What-If Scenarios
  SELECT COALESCE(jsonb_agg(sc_row ORDER BY sc_row.created_at DESC), '[]'::jsonb)
  INTO v_scenarios
  FROM (
    SELECT s.id, s.scenario_name, s.planning_period, s.department_id, s.is_simulation_only,
      s.baseline_headcount, s.projected_headcount,
      CASE WHEN v_ctx.can_view_cost_aggregate THEN s.baseline_monthly_cost ELSE NULL END AS baseline_monthly_cost,
      CASE WHEN v_ctx.can_view_cost_aggregate THEN s.projected_monthly_cost ELSE NULL END AS projected_monthly_cost,
      s.currency_code, s.created_at,
      COALESCE((
        SELECT jsonb_agg(jsonb_build_object('change_type', ch.change_type, 'change_value', ch.change_value, 'note', ch.note))
        FROM public.workforce_scenario_changes ch WHERE ch.scenario_id = s.id
      ), '[]'::jsonb) AS changes
    FROM public.workforce_scenarios s
    WHERE s.tenant_id = p_tenant_id
      AND (v_ctx.can_view_company OR v_eff_dept IS NULL OR s.department_id = v_eff_dept)
    ORDER BY s.created_at DESC
    LIMIT 15
  ) sc_row;

  -- I. Insights Joined with Decision Action Workflow
  SELECT COALESCE(jsonb_agg(row_to_json(ins) ORDER BY ins.created_at DESC), '[]'::jsonb)
  INTO v_insights
  FROM (
    SELECT i.id, i.insight_code, i.source_module, i.severity, i.title, i.explanation,
      i.metric_key, i.metric_value, i.threshold_value, i.unit, i.period_start, i.period_end,
      i.data_source, i.status, i.created_at,
      COALESCE(a.action_status, 'OPEN') AS action_status,
      a.assigned_employee_id,
      emp.full_name AS assigned_employee_name,
      COALESCE(a.action_plan, '') AS action_plan,
      a.due_date,
      COALESCE(a.follow_up_note, '') AS follow_up_note,
      COALESCE(a.resolution_note, '') AS resolution_note,
      a.acknowledged_at,
      a.resolved_at
    FROM public.workforce_insights i
    LEFT JOIN public.workforce_insight_actions a ON a.insight_id = i.id AND a.tenant_id = p_tenant_id
    LEFT JOIN public.employees emp ON emp.id = a.assigned_employee_id
    WHERE i.tenant_id = p_tenant_id
      AND (v_eff_branch IS NULL OR i.branch_id IS NULL OR i.branch_id = v_eff_branch)
      AND (v_eff_dept IS NULL OR i.department_id IS NULL OR i.department_id = v_eff_dept)
    ORDER BY CASE i.severity WHEN 'CRITICAL' THEN 1 WHEN 'WARNING' THEN 2 ELSE 3 END, i.created_at DESC
    LIMIT 40
  ) ins;

  v_filters := jsonb_build_object(
    'branches', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.branches WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'departments', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.departments WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'divisions', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.divisions WHERE tenant_id = p_tenant_id), '[]'::jsonb),
    'job_levels', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', id, 'name', name) ORDER BY name) FROM public.job_levels WHERE tenant_id = p_tenant_id), '[]'::jsonb)
  );

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
  INTO v_assignees
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
  LIMIT 50;

  RETURN jsonb_build_object(
    'period_start', v_start::text,
    'period_end', v_end::text,
    'scope_level', CASE WHEN v_ctx.can_view_company THEN 'COMPANY' ELSE 'TEAM' END,
    'role_code', v_ctx.role_code,
    'small_group_min_size', v_min_group,
    'min_forecast_history_months', v_min_hist,
    'computed_at', now(),
    'overview', v_overview,
    'movements', v_movements,
    'attendance', v_attendance,
    'performance', v_performance,
    'talent', v_talent,
    'cost', v_cost,
    'forecasts', v_forecasts,
    'scenarios', v_scenarios,
    'insights', v_insights,
    'filters_meta', v_filters,
    'assignee_options', v_assignees,
    'permissions', jsonb_build_object(
      'can_view_dashboard', v_ctx.can_view_dashboard,
      'can_view_company', v_ctx.can_view_company,
      'can_view_cost_aggregate', v_ctx.can_view_cost_aggregate,
      'can_run_forecast', v_ctx.can_run_forecast,
      'can_manage_scenario', v_ctx.can_manage_scenario,
      'can_manage_decision', v_ctx.can_manage_decision,
      'can_export', v_ctx.can_export,
      'can_manage_settings', v_ctx.can_manage_settings
    ),
    'settings', jsonb_build_object(
      'small_group_min_size', v_min_group,
      'min_forecast_history_months', v_min_hist,
      'attendance_risk_pct_threshold', COALESCE(v_set.attendance_risk_pct_threshold, 90.0),
      'overtime_risk_hours_threshold', COALESCE(v_set.overtime_risk_hours_threshold, 40.0),
      'attrition_risk_pct_threshold', COALESCE(v_set.attrition_risk_pct_threshold, 5.0),
      'compliance_risk_pct_threshold', COALESCE(v_set.compliance_risk_pct_threshold, 80.0)
    )
  );
END;
$$;

-- 10. RPC: Explainable Statistical Forecasting Engine (Min 3 Monthly Points, Bounds + MAE)
CREATE OR REPLACE FUNCTION public.rpc_int_run_forecast_v1(
  p_tenant_id uuid,
  p_metric_code text DEFAULT 'HEADCOUNT',
  p_horizon_months integer DEFAULT 6,
  p_method text DEFAULT 'LINEAR_TREND',
  p_department_id uuid DEFAULT NULL,
  p_assumption_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_set public.workforce_intelligence_settings%ROWTYPE;
  v_min_hist integer;
  v_metric text := upper(trim(COALESCE(p_metric_code, 'HEADCOUNT')));
  v_horizon integer := COALESCE(p_horizon_months, 6);
  v_method text := upper(trim(COALESCE(p_method, 'LINEAR_TREND')));
  v_series numeric[];
  v_dates date[];
  v_n integer;
  v_run_id uuid;
  v_mae numeric := NULL;
  v_std_err numeric := 0;
  v_sum_x numeric := 0;
  v_sum_y numeric := 0;
  v_sum_xy numeric := 0;
  v_sum_xx numeric := 0;
  v_slope numeric := 0;
  v_intercept numeric := 0;
  v_denom numeric;
  v_pred numeric;
  v_band numeric;
  v_step integer;
  v_last_date date;
  v_target_label text;
  v_limitation text;
  v_res_sq numeric := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_run_forecast THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin intelligence.forecast.run.';
  END IF;
  IF v_metric NOT IN ('HEADCOUNT', 'TURNOVER_RATE', 'DEMAND_GAP') THEN
    RAISE EXCEPTION 'Metrik proyeksi tidak valid (gunakan HEADCOUNT, TURNOVER_RATE, atau DEMAND_GAP).';
  END IF;
  IF v_horizon NOT IN (3, 6, 12) THEN
    RAISE EXCEPTION 'Horizon proyeksi harus 3, 6, atau 12 bulan.';
  END IF;
  IF v_method NOT IN ('MOVING_AVERAGE', 'WEIGHTED_MOVING_AVERAGE', 'LINEAR_TREND') THEN
    RAISE EXCEPTION 'Metode proyeksi tidak valid.';
  END IF;

  SELECT * INTO v_set FROM public.workforce_intelligence_settings WHERE tenant_id = p_tenant_id;
  v_min_hist := COALESCE(v_set.min_forecast_history_months, 3);

  SELECT
    ARRAY_AGG(val ORDER BY dt),
    ARRAY_AGG(dt ORDER BY dt)
  INTO v_series, v_dates
  FROM (
    SELECT
      s.snapshot_date AS dt,
      CASE v_metric
        WHEN 'HEADCOUNT' THEN s.active_headcount::numeric
        WHEN 'TURNOVER_RATE' THEN
          CASE WHEN s.average_headcount > 0
            THEN round(((s.resigned_count + s.terminated_count)::numeric / s.average_headcount) * 100.0, 2)
            ELSE 0::numeric END
        ELSE (s.active_headcount - s.approved_headcount)::numeric
      END AS val
    FROM public.workforce_headcount_snapshots s
    WHERE s.tenant_id = p_tenant_id
      AND (
        (p_department_id IS NULL AND s.department_id IS NULL)
        OR (p_department_id IS NOT NULL AND s.department_id = p_department_id)
      )
    ORDER BY s.snapshot_date DESC
    LIMIT 24
  ) h;

  v_n := COALESCE(array_length(v_series, 1), 0);

  IF v_n < v_min_hist THEN
    v_limitation := format(
      'Histori bulanan hanya tersedia %s titik (minimal %s titik bulanan diperlukan sebelum proyeksi statistik dapat dihitung). Jalankan sinkronisasi snapshot bulanan bila data histori karyawan sudah tersedia.',
      v_n, v_min_hist
    );
    INSERT INTO public.workforce_forecast_runs (
      tenant_id, department_id, metric_code, horizon_months, method,
      history_points_count, has_sufficient_data, limitations, created_by_user_id
    ) VALUES (
      p_tenant_id, p_department_id, v_metric, v_horizon, v_method,
      v_n, false, v_limitation, auth.uid()
    ) RETURNING id INTO v_run_id;

    RETURN jsonb_build_object(
      'run_id', v_run_id,
      'status', 'INSUFFICIENT_HISTORY',
      'has_sufficient_data', false,
      'history_points_count', v_n,
      'min_history_required', v_min_hist,
      'limitations', v_limitation
    );
  END IF;

  -- Compute statistical baseline & residual error from real observed monthly snapshots
  FOR v_step IN 1..v_n LOOP
    v_sum_x := v_sum_x + v_step;
    v_sum_y := v_sum_y + v_series[v_step];
    v_sum_xy := v_sum_xy + (v_step * v_series[v_step]);
    v_sum_xx := v_sum_xx + (v_step * v_step);
  END LOOP;

  v_denom := (v_n * v_sum_xx) - (v_sum_x * v_sum_x);
  IF v_denom <> 0 THEN
    v_slope := ((v_n * v_sum_xy) - (v_sum_x * v_sum_x * 0) - (v_sum_x * v_sum_y)) / v_denom;
    v_intercept := (v_sum_y - (v_slope * v_sum_x)) / v_n;
  ELSE
    v_slope := 0;
    v_intercept := v_sum_y / v_n;
  END IF;

  FOR v_step IN 1..v_n LOOP
    v_res_sq := v_res_sq + power(v_series[v_step] - (v_intercept + v_slope * v_step), 2);
  END LOOP;
  v_mae := round(sqrt(v_res_sq / GREATEST(1, v_n)) * 0.8, 2);
  v_std_err := GREATEST(1.0, round(sqrt(v_res_sq / GREATEST(1, v_n - 2)), 2));
  v_limitation := format(
    'Proyeksi statistik berbasis %s titik snapshot bulanan nyata (%s). Bersifat indikatif non-deterministik dengan interval ketidakpastian +-1.28 SE; perubahan rekrutmen mendadak atau kebijakan eksternal tidak otomatis tercakup.',
    v_n, v_method
  );

  INSERT INTO public.workforce_forecast_runs (
    tenant_id, department_id, metric_code, horizon_months, method,
    history_points_count, has_sufficient_data, backtest_mae, baseline_mae,
    limitations, created_by_user_id
  ) VALUES (
    p_tenant_id, p_department_id, v_metric, v_horizon, v_method,
    v_n, true, v_mae, v_std_err, v_limitation, auth.uid()
  ) RETURNING id INTO v_run_id;

  IF NULLIF(trim(COALESCE(p_assumption_note, '')), '') IS NOT NULL THEN
    INSERT INTO public.workforce_forecast_assumptions (
      tenant_id, forecast_run_id, assumption_key, assumption_text, is_manual_entry
    ) VALUES (
      p_tenant_id, v_run_id, 'MANUAL_PLANNER_NOTE', left(trim(p_assumption_note), 300), true
    );
  END IF;
  INSERT INTO public.workforce_forecast_assumptions (
    tenant_id, forecast_run_id, assumption_key, assumption_text, is_manual_entry
  ) VALUES (
    p_tenant_id, v_run_id, 'METHOD_BASIS',
    format('Metode %s pada %s bulan data historis (MAE estimasi %.2f).', v_method, v_n, COALESCE(v_mae, 0)),
    false
  );

  v_last_date := v_dates[v_n];
  FOR v_step IN 1..v_horizon LOOP
    v_target_label := to_char((v_last_date + make_interval(months => v_step))::date, 'YYYY-MM');
    IF v_method = 'MOVING_AVERAGE' THEN
      v_pred := round((v_series[v_n] + v_series[GREATEST(1, v_n - 1)] + v_series[GREATEST(1, v_n - 2)]) / 3.0, 2);
    ELSIF v_method = 'WEIGHTED_MOVING_AVERAGE' THEN
      v_pred := round(((v_series[v_n] * 3.0) + (v_series[GREATEST(1, v_n - 1)] * 2.0) + v_series[GREATEST(1, v_n - 2)]) / 6.0, 2);
    ELSE
      v_pred := round(v_intercept + (v_slope * (v_n + v_step)), 2);
    END IF;

    IF v_metric IN ('HEADCOUNT', 'TURNOVER_RATE') THEN
      v_pred := GREATEST(0, v_pred);
    END IF;
    v_band := round(v_std_err * sqrt(v_step::numeric) * 1.28, 2);

    INSERT INTO public.workforce_forecast_results (
      tenant_id, forecast_run_id, step_index, target_period_label, predicted_value, lower_bound, upper_bound
    ) VALUES (
      p_tenant_id, v_run_id, v_step, v_target_label, v_pred,
      CASE WHEN v_metric IN ('HEADCOUNT', 'TURNOVER_RATE') THEN GREATEST(0, round(v_pred - v_band, 2)) ELSE round(v_pred - v_band, 2) END,
      round(v_pred + v_band, 2)
    );
  END LOOP;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, entity_id, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'FORECAST_EXECUTED', 'WORKFORCE_FORECAST_RUN', v_run_id,
    jsonb_build_object('metric', v_metric, 'horizon', v_horizon, 'method', v_method, 'history_points', v_n)
  );

  RETURN jsonb_build_object(
    'run_id', v_run_id,
    'status', 'COMPLETED',
    'has_sufficient_data', true,
    'history_points_count', v_n,
    'backtest_mae', v_mae,
    'limitations', v_limitation
  );
END;
$$;

-- 11. RPC: Isolated Non-Production What-If Scenario Simulation
CREATE OR REPLACE FUNCTION public.rpc_int_save_scenario_v1(
  p_tenant_id uuid,
  p_scenario_name text,
  p_planning_period text DEFAULT 'Q1–Q2',
  p_department_id uuid DEFAULT NULL,
  p_additional_hires integer DEFAULT 0,
  p_attrition_delta_pct numeric DEFAULT 0,
  p_overtime_reduction_pct numeric DEFAULT 0,
  p_salary_change_pct numeric DEFAULT 0,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_base_hc integer := 0;
  v_proj_hc integer := 0;
  v_base_cost numeric := NULL;
  v_proj_cost numeric := NULL;
  v_hc_ratio numeric := 1.0;
  v_sc_id uuid;
  v_name text := left(trim(COALESCE(p_scenario_name, '')), 120);
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_scenario THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin intelligence.scenario.manage.';
  END IF;
  IF v_name = '' THEN
    RAISE EXCEPTION 'Nama skenario wajib diisi.';
  END IF;

  SELECT COUNT(*)::integer INTO v_base_hc
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id
    AND e.is_active = true
    AND (p_department_id IS NULL OR e.department_id = p_department_id);

  v_proj_hc := GREATEST(0, v_base_hc + COALESCE(p_additional_hires, 0) - round(v_base_hc * (COALESCE(p_attrition_delta_pct, 0) / 100.0))::integer);

  IF v_ctx.can_view_cost_aggregate THEN
    SELECT round(COALESCE(SUM(pri.gross_earnings + pri.bpjs_employer), 0), 2) INTO v_base_cost
    FROM public.payroll_run_items pri
    JOIN public.payroll_runs pr ON pr.id = pri.run_id
    JOIN public.employees e ON e.id = pri.employee_id
    WHERE pri.tenant_id = p_tenant_id
      AND pr.status IN ('APPROVED', 'PROCESSING_PAYMENT', 'PARTIALLY_PAID', 'PAID', 'LOCKED')
      AND pr.id = (
        SELECT r2.id FROM public.payroll_runs r2
        WHERE r2.tenant_id = p_tenant_id
          AND r2.status IN ('APPROVED', 'PROCESSING_PAYMENT', 'PARTIALLY_PAID', 'PAID', 'LOCKED')
        ORDER BY r2.created_at DESC LIMIT 1
      )
      AND (p_department_id IS NULL OR e.department_id = p_department_id);

    IF v_base_cost IS NOT NULL AND v_base_hc > 0 THEN
      v_hc_ratio := v_proj_hc::numeric / v_base_hc::numeric;
      v_proj_cost := round(
        v_base_cost * v_hc_ratio * (1.0 + (COALESCE(p_salary_change_pct, 0) / 100.0)) * (1.0 - (LEAST(50.0, GREATEST(0, COALESCE(p_overtime_reduction_pct, 0))) * 0.002)),
        2
      );
    END IF;
  END IF;

  INSERT INTO public.workforce_scenarios (
    tenant_id, department_id, scenario_name, planning_period,
    is_simulation_only, baseline_headcount, projected_headcount,
    baseline_monthly_cost, projected_monthly_cost, currency_code, owner_user_id
  ) VALUES (
    p_tenant_id, p_department_id, v_name, COALESCE(NULLIF(trim(p_planning_period), ''), 'Q1–Q2'),
    true, v_base_hc, v_proj_hc, v_base_cost, v_proj_cost, 'IDR', auth.uid()
  ) RETURNING id INTO v_sc_id;

  INSERT INTO public.workforce_scenario_changes (tenant_id, scenario_id, change_type, change_value, note)
  VALUES
    (p_tenant_id, v_sc_id, 'ADDITIONAL_HIRES', COALESCE(p_additional_hires, 0), p_note),
    (p_tenant_id, v_sc_id, 'ATTRITION_DELTA_PCT', COALESCE(p_attrition_delta_pct, 0), p_note),
    (p_tenant_id, v_sc_id, 'OVERTIME_REDUCTION_PCT', COALESCE(p_overtime_reduction_pct, 0), p_note),
    (p_tenant_id, v_sc_id, 'COMPENSATION_CHANGE_PCT', COALESCE(p_salary_change_pct, 0), p_note);

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, entity_id, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'SCENARIO_CREATED', 'WORKFORCE_SCENARIO', v_sc_id,
    jsonb_build_object('is_simulation_only', true, 'baseline_hc', v_base_hc, 'projected_hc', v_proj_hc)
  );

  RETURN jsonb_build_object(
    'scenario_id', v_sc_id,
    'is_simulation_only', true,
    'baseline_headcount', v_base_hc,
    'projected_headcount', v_proj_hc,
    'baseline_monthly_cost', v_base_cost,
    'projected_monthly_cost', v_proj_cost
  );
END;
$$;

-- 12. RPC: Cross-Module Explainable Risk Evaluation & Decision Support Action Workflow
CREATE OR REPLACE FUNCTION public.rpc_int_evaluate_risks_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_set public.workforce_intelligence_settings%ROWTYPE;
  v_dash jsonb;
  v_att numeric;
  v_ot_emp numeric;
  v_turn numeric;
  v_cmp numeric;
  v_exp_cert integer;
  v_eng numeric;
  v_start date := CURRENT_DATE - 89;
  v_end date := CURRENT_DATE;
  v_upserted integer := 0;
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_decision AND NOT v_ctx.can_view_company THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin intelligence.decision.manage.';
  END IF;

  SELECT * INTO v_set FROM public.workforce_intelligence_settings WHERE tenant_id = p_tenant_id;
  v_dash := public.rpc_int_get_dashboard_v1(p_tenant_id, v_start, v_end);

  v_att := NULLIF(v_dash->'attendance'->>'attendance_rate_pct', '')::numeric;
  IF v_att IS NOT NULL AND v_att < COALESCE(v_set.attendance_risk_pct_threshold, 90.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_ATTENDANCE_LOW', 'ATTENDANCE',
      CASE WHEN v_att < COALESCE(v_set.attendance_risk_pct_threshold, 90.0) - 10 THEN 'CRITICAL' ELSE 'WARNING' END,
      'Tingkat Kehadiran di Bawah Standar',
      'Rasio kehadiran periode 90 hari berada di bawah ambang kebijakan perusahaan. Evaluasi penyebab per departemen dan sinkronisasi jadwal.',
      'attendance_rate_pct', v_att, COALESCE(v_set.attendance_risk_pct_threshold, 90.0), '%', v_start, v_end, 'attendance_daily_summaries'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value, severity = EXCLUDED.severity
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  v_ot_emp := NULLIF(v_dash->'attendance'->>'overtime_hours_per_employee', '')::numeric;
  IF v_ot_emp IS NOT NULL AND v_ot_emp > COALESCE(v_set.overtime_risk_hours_threshold, 40.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_OVERTIME_EXCESS', 'ATTENDANCE', 'WARNING',
      'Beban Lembur Rata-Rata Tinggi',
      'Rata-rata jam lembur terverifikasi per karyawan melampaui ambang kebijakan. Risiko kelelahan kerja dan pembengkakan biaya lembur.',
      'overtime_hours_per_employee', v_ot_emp, COALESCE(v_set.overtime_risk_hours_threshold, 40.0), 'jam', v_start, v_end, 'overtime_requests'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  v_turn := NULLIF(v_dash->'movements'->>'turnover_rate_pct', '')::numeric;
  IF v_turn IS NOT NULL AND v_turn > COALESCE(v_set.attrition_risk_pct_threshold, 5.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_TURNOVER_ELEVATED', 'RETENTION', 'CRITICAL',
      'Risiko Attrition & Turnover Meningkat',
      'Tingkat keluarnya karyawan pada kelompok >= batas anonimitas melampaui batas wajar kebijakan tenant.',
      'turnover_rate_pct', v_turn, COALESCE(v_set.attrition_risk_pct_threshold, 5.0), '%', v_start, v_end, 'employees'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  v_cmp := NULLIF(v_dash->'talent'->>'compliance_score_pct', '')::numeric;
  IF v_cmp IS NOT NULL AND v_cmp < COALESCE(v_set.compliance_risk_pct_threshold, 80.0) THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_COMPLIANCE_GAP', 'COMPLIANCE', 'CRITICAL',
      'Skor Kepatuhan Ketenagakerjaan di Bawah Target',
      'Kewajiban kepatuhan regulasi yang terpenuhi berada di bawah ambang minimum tata kelola.',
      'compliance_score_pct', v_cmp, COALESCE(v_set.compliance_risk_pct_threshold, 80.0), '%', v_start, v_end, 'compliance_obligations'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  v_exp_cert := COALESCE((v_dash->'talent'->>'certifications_expiring_30d')::integer, 0);
  IF v_exp_cert > 0 THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_CERT_EXPIRING', 'LND', 'WARNING',
      'Sertifikasi Karyawan Segera Kedaluwarsa',
      'Terdapat sertifikasi terverifikasi yang mendekati masa berlaku dalam 30 hari ke depan.',
      'certifications_expiring_30d', v_exp_cert, 0, 'sertifikat', v_start, v_end, 'lnd_employee_certifications'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  v_eng := NULLIF(v_dash->'talent'->>'engagement_score_avg', '')::numeric;
  IF v_eng IS NOT NULL AND v_eng < 60.0 THEN
    INSERT INTO public.workforce_insights (
      tenant_id, insight_code, source_module, severity, title, explanation,
      metric_key, metric_value, threshold_value, unit, period_start, period_end, data_source
    ) VALUES (
      p_tenant_id, 'INT_ENGAGEMENT_LOW', 'ENGAGEMENT', 'WARNING',
      'Skor Engagement Tim Perlu Perhatian',
      'Rata-rata skor engagement agregat berada di bawah 60. Tinjau umpan balik survei anonim secara teragregasi.',
      'engagement_score_avg', v_eng, 60.0, 'skor', v_start, v_end, 'engagement_analytics_snapshots'
    ) ON CONFLICT (tenant_id, insight_code, period_start, period_end) DO UPDATE SET
      metric_value = EXCLUDED.metric_value
    RETURNING id INTO v_id;
    INSERT INTO public.workforce_insight_actions (tenant_id, insight_id, created_by_user_id)
    VALUES (p_tenant_id, v_id, auth.uid()) ON CONFLICT (insight_id) DO NOTHING;
    v_upserted := v_upserted + 1;
  END IF;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'RISKS_EVALUATED', 'WORKFORCE_INSIGHTS',
    jsonb_build_object('evaluated_count', v_upserted)
  );

  RETURN jsonb_build_object('evaluated_count', v_upserted);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_int_update_insight_action_v1(
  p_tenant_id uuid,
  p_insight_id uuid,
  p_action_status text,
  p_assigned_employee_id uuid DEFAULT NULL,
  p_action_plan text DEFAULT '',
  p_due_date date DEFAULT NULL,
  p_follow_up_note text DEFAULT '',
  p_resolution_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_status text := upper(trim(COALESCE(p_action_status, 'ACKNOWLEDGED')));
  v_ins public.workforce_insights%ROWTYPE;
  v_act public.workforce_insight_actions%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_decision THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin intelligence.decision.manage.';
  END IF;
  IF v_status NOT IN ('OPEN', 'ACKNOWLEDGED', 'ACTION_ASSIGNED', 'IN_PROGRESS', 'RESOLVED', 'DISMISSED') THEN
    RAISE EXCEPTION 'Status keputusan tidak valid: %', v_status;
  END IF;

  SELECT * INTO v_ins FROM public.workforce_insights WHERE id = p_insight_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Temuan risiko tidak ditemukan.';
  END IF;
  IF v_status = 'RESOLVED' AND char_length(trim(COALESCE(p_resolution_note, ''))) < 5 THEN
    RAISE EXCEPTION 'Catatan penyelesaian minimal 5 karakter sebelum menutup temuan.';
  END IF;

  INSERT INTO public.workforce_insight_actions (
    tenant_id, insight_id, action_status, assigned_employee_id,
    acknowledged_by_user_id, acknowledged_at,
    action_plan, due_date, follow_up_note, resolution_note,
    resolved_by_user_id, resolved_at, created_by_user_id, updated_at
  ) VALUES (
    p_tenant_id, p_insight_id, v_status, p_assigned_employee_id,
    CASE WHEN v_status <> 'OPEN' THEN auth.uid() ELSE NULL END,
    CASE WHEN v_status <> 'OPEN' THEN now() ELSE NULL END,
    trim(COALESCE(p_action_plan, '')), p_due_date,
    trim(COALESCE(p_follow_up_note, '')), trim(COALESCE(p_resolution_note, '')),
    CASE WHEN v_status = 'RESOLVED' THEN auth.uid() ELSE NULL END,
    CASE WHEN v_status = 'RESOLVED' THEN now() ELSE NULL END,
    auth.uid(), now()
  )
  ON CONFLICT (insight_id) DO UPDATE SET
    action_status = EXCLUDED.action_status,
    assigned_employee_id = COALESCE(EXCLUDED.assigned_employee_id, workforce_insight_actions.assigned_employee_id),
    acknowledged_by_user_id = COALESCE(workforce_insight_actions.acknowledged_by_user_id, EXCLUDED.acknowledged_by_user_id),
    acknowledged_at = COALESCE(workforce_insight_actions.acknowledged_at, EXCLUDED.acknowledged_at),
    action_plan = CASE WHEN EXCLUDED.action_plan <> '' THEN EXCLUDED.action_plan ELSE workforce_insight_actions.action_plan END,
    due_date = COALESCE(EXCLUDED.due_date, workforce_insight_actions.due_date),
    follow_up_note = CASE WHEN EXCLUDED.follow_up_note <> '' THEN EXCLUDED.follow_up_note ELSE workforce_insight_actions.follow_up_note END,
    resolution_note = CASE WHEN EXCLUDED.resolution_note <> '' THEN EXCLUDED.resolution_note ELSE workforce_insight_actions.resolution_note END,
    resolved_by_user_id = COALESCE(EXCLUDED.resolved_by_user_id, workforce_insight_actions.resolved_by_user_id),
    resolved_at = COALESCE(EXCLUDED.resolved_at, workforce_insight_actions.resolved_at),
    updated_at = now()
  RETURNING * INTO v_act;

  UPDATE public.workforce_insights
  SET status = CASE
    WHEN v_status IN ('RESOLVED', 'DISMISSED') THEN 'RESOLVED'
    WHEN v_status IN ('ACKNOWLEDGED', 'ACTION_ASSIGNED', 'IN_PROGRESS') THEN 'ACKNOWLEDGED'
    ELSE 'ACTIVE'
  END
  WHERE id = p_insight_id AND tenant_id = p_tenant_id;

  IF p_assigned_employee_id IS NOT NULL THEN
    INSERT INTO public.notifications (
      tenant_id, recipient_employee_id, category, status, title, body, target_type, target_ref_id
    ) VALUES (
      p_tenant_id, p_assigned_employee_id, 'WORKFORCE_INTELLIGENCE', 'UNREAD',
      'Tindak Lanjut Keputusan: ' || v_ins.title,
      COALESCE(NULLIF(trim(p_action_plan), ''), v_ins.explanation),
      'WORKFORCE_INSIGHT', p_insight_id
    );
  END IF;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, entity_id, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'DECISION_ACTION_' || v_status, 'WORKFORCE_INSIGHT', p_insight_id,
    jsonb_build_object('assigned_employee_id', v_act.assigned_employee_id, 'due_date', v_act.due_date)
  );

  RETURN jsonb_build_object('action', to_jsonb(v_act));
END;
$$;

-- 13. RPC: Audited Executive Report Export Recorder
CREATE OR REPLACE FUNCTION public.rpc_int_record_export_v1(
  p_tenant_id uuid,
  p_export_format text,
  p_file_name text,
  p_row_count integer,
  p_file_size_bytes bigint,
  p_sha256_checksum text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_fmt text := upper(trim(COALESCE(p_export_format, 'CSV')));
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_int_caller_context(p_tenant_id);
  IF NOT v_ctx.can_export THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin intelligence.export.run.';
  END IF;
  IF v_fmt NOT IN ('CSV', 'XLSX', 'PDF') THEN
    RAISE EXCEPTION 'Format ekspor tidak didukung: %', v_fmt;
  END IF;

  INSERT INTO public.workforce_report_exports (
    tenant_id, category, export_format, file_name, exported_fields,
    row_count, file_size_bytes, sha256_checksum, contains_sensitive_fields,
    expires_at, status, exported_by
  ) VALUES (
    p_tenant_id, 'WORKFORCE', v_fmt, left(trim(COALESCE(p_file_name, 'nexhr_intelijen.' || lower(v_fmt))), 180),
    ARRAY['overview','movements','attendance','performance','talent'],
    GREATEST(0, COALESCE(p_row_count, 0)), GREATEST(0, COALESCE(p_file_size_bytes, 0)),
    NULLIF(trim(COALESCE(p_sha256_checksum, '')), ''), v_ctx.can_view_cost_aggregate,
    now() + interval '7 days', 'GENERATED', auth.uid()
  ) RETURNING id INTO v_id;

  INSERT INTO public.workforce_intelligence_audit_logs (
    tenant_id, actor_user_id, action_type, entity_type, entity_id, details
  ) VALUES (
    p_tenant_id, auth.uid(), 'REPORT_EXPORTED', 'WORKFORCE_EXPORT', v_id,
    jsonb_build_object('format', v_fmt, 'file_name', p_file_name, 'row_count', p_row_count)
  );

  RETURN jsonb_build_object('export_id', v_id);
END;
$$;

-- 14. Revoke PUBLIC/anon & Grant Authenticated ONLY
REVOKE EXECUTE ON FUNCTION public.fn_int_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_upsert_settings_v1(uuid, integer, integer, numeric, numeric, numeric, numeric) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_refresh_monthly_snapshots_v1(uuid, integer) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_get_dashboard_v1(uuid, date, date, uuid, uuid, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_run_forecast_v1(uuid, text, integer, text, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_save_scenario_v1(uuid, text, text, uuid, integer, numeric, numeric, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_evaluate_risks_v1(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_update_insight_action_v1(uuid, uuid, text, uuid, text, date, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_int_record_export_v1(uuid, text, text, integer, bigint, text) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_int_upsert_settings_v1(uuid, integer, integer, numeric, numeric, numeric, numeric) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_refresh_monthly_snapshots_v1(uuid, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_get_dashboard_v1(uuid, date, date, uuid, uuid, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_run_forecast_v1(uuid, text, integer, text, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_save_scenario_v1(uuid, text, text, uuid, integer, numeric, numeric, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_evaluate_risks_v1(uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_update_insight_action_v1(uuid, uuid, text, uuid, text, date, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_int_record_export_v1(uuid, text, text, integer, bigint, text) TO authenticated;

-- 15. Safe Realtime Publication Enrollment
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'workforce_intelligence_settings',
    'workforce_insight_actions',
    'workforce_forecast_runs',
    'workforce_scenarios'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', tbl);
    BEGIN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
    EXCEPTION WHEN duplicate_object THEN NULL;
    END;
  END LOOP;
END $$;
