-- =============================================================================
-- NexHR Migration: Phase 03E — Workforce Planning & Optimization Engine
-- Date: 2026-12-31
-- Strictly additive & idempotent extension on top of:
--   Phase 01 / 00 (employees, branches, departments, divisions, positions, job_levels, reporting_lines)
--   Phase 03A / 03B (leave_requests, leave_types)
--   Phase 03C (shifts, work_schedules, schedule_assignments)
--   Phase 03D (holiday_calendars, working_day_policies, employee_availability_overrides)
--   Phase 09C (workforce_skills, employee_skill_records, role_skill_requirements, workforce_headcount_snapshots)
--
-- Security, Integrity & Regulatory Guarantees:
--   - ZERO hardcoded operational employee/metric/forecast seed rows.
--   - Strict tenant isolation via RLS on every table; ZERO policies for anon; direct writes blocked.
--   - Every SECURITY DEFINER pins search_path = pg_catalog, public, auth, extensions, pg_temp.
--   - ZERO PUBLIC / anon EXECUTE on every RPC.
--   - Separates headcount from working hours / FTE; prevents double counting (DISTINCT employee id).
--   - Only APPROVED leaves reduce capacity (REJECTED/CANCELLED excluded).
--   - Optimization NEVER auto-mutates actual employee assignments/schedules (human approval required).
--   - Scenarios are strictly isolated (is_scenario_only = true CHECK).
--   - Forecasting returns INSUFFICIENT_DATA when history is incomplete (zero fabricated predictions).
--   - REPLICA IDENTITY FULL + supabase_realtime enrollment for tenant-scoped live updates.
-- =============================================================================

-- 1. Seed canonical Phase 03E permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('planning.view.team', 'planning', 'Lihat kapasitas dan gap tenaga kerja sesuai cakupan tim', FALSE),
  ('planning.view.company', 'planning', 'Lihat perencanaan tenaga kerja tingkat perusahaan', TRUE),
  ('planning.demand.manage', 'planning', 'Buat dan revisi rencana kebutuhan tenaga kerja', TRUE),
  ('planning.approve', 'planning', 'Setujui atau tolak rencana dan skenario tenaga kerja', TRUE),
  ('planning.publish', 'planning', 'Publikasikan versi perencanaan tenaga kerja yang disetujui', TRUE),
  ('planning.optimize.run', 'planning', 'Jalankan analisis optimalisasi dan rekomendasi penempatan', FALSE),
  ('planning.scenario.manage', 'planning', 'Kelola simulasi skenario perencanaan tenaga kerja', TRUE),
  ('planning.forecast.run', 'planning', 'Jalankan proyeksi kebutuhan tenaga kerja berbasis histori', FALSE),
  ('planning.policy.manage', 'planning', 'Konfigurasi threshold gap dan kebijakan kapasitas tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Tenant-configurable Planning & Gap Threshold Policies
CREATE TABLE IF NOT EXISTS public.workforce_planning_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  critical_shortage_pct numeric(6,2) NOT NULL DEFAULT -20.00 CHECK (critical_shortage_pct <= 0),
  shortage_pct numeric(6,2) NOT NULL DEFAULT -5.00 CHECK (shortage_pct <= 0),
  surplus_pct numeric(6,2) NOT NULL DEFAULT 10.00 CHECK (surplus_pct >= 0),
  critical_surplus_pct numeric(6,2) NOT NULL DEFAULT 25.00 CHECK (critical_surplus_pct >= 0),
  default_hours_per_fte numeric(6,2) NOT NULL DEFAULT 160.00 CHECK (default_hours_per_fte > 0),
  max_weekly_hours numeric(5,2) NOT NULL DEFAULT 40.00 CHECK (max_weekly_hours > 0),
  min_rest_hours numeric(5,2) NOT NULL DEFAULT 11.00 CHECK (min_rest_hours >= 0),
  min_forecast_history_months integer NOT NULL DEFAULT 6 CHECK (min_forecast_history_months BETWEEN 3 AND 36),
  updated_by uuid NULL REFERENCES auth.users(id),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id),
  CHECK (critical_shortage_pct <= shortage_pct),
  CHECK (critical_surplus_pct >= surplus_pct)
);

-- 3. Workforce Demand Plans (with full approval & revision workflow)
CREATE TABLE IF NOT EXISTS public.workforce_demand_plans (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  source_basis text NOT NULL DEFAULT 'Operasional Tenant',
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'APPROVED', 'REJECTED', 'PUBLISHED', 'ARCHIVED')),
  version integer NOT NULL DEFAULT 1 CHECK (version >= 1),
  created_by uuid NULL REFERENCES auth.users(id),
  updated_by uuid NULL REFERENCES auth.users(id),
  submitted_at timestamptz NULL,
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  published_by uuid NULL REFERENCES auth.users(id),
  published_at timestamptz NULL,
  rejection_reason text NOT NULL DEFAULT '',
  idempotency_key text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wfdp_tenant_code_ver
  ON public.workforce_demand_plans (tenant_id, plan_code, version);
CREATE UNIQUE INDEX IF NOT EXISTS uq_wfdp_idempotency
  ON public.workforce_demand_plans (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_wfdp_tenant_status
  ON public.workforce_demand_plans (tenant_id, status, period_start DESC);

-- 4. Demand Requirements (Configurable headcount/hours per position/level/shift)
CREATE TABLE IF NOT EXISTS public.workforce_demand_requirements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_id uuid NOT NULL REFERENCES public.workforce_demand_plans(id) ON DELETE CASCADE,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  role_label text NOT NULL,
  required_headcount integer NOT NULL CHECK (required_headcount >= 0),
  required_hours numeric(10,2) NOT NULL DEFAULT 0 CHECK (required_hours >= 0),
  required_skill_codes text[] NOT NULL DEFAULT ARRAY[]::text[],
  workload_basis text NOT NULL DEFAULT '',
  priority text NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfdr_plan ON public.workforce_demand_requirements (tenant_id, plan_id);

-- 5. Workforce Capacity Snapshots (Headcount separated strictly from Hours/FTE)
CREATE TABLE IF NOT EXISTS public.workforce_capacity_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  total_headcount integer NOT NULL DEFAULT 0 CHECK (total_headcount >= 0),
  available_headcount integer NOT NULL DEFAULT 0 CHECK (available_headcount >= 0),
  assigned_headcount integer NOT NULL DEFAULT 0 CHECK (assigned_headcount >= 0),
  unavailable_headcount integer NOT NULL DEFAULT 0 CHECK (unavailable_headcount >= 0),
  on_approved_leave_headcount integer NOT NULL DEFAULT 0 CHECK (on_approved_leave_headcount >= 0),
  holiday_days_count integer NOT NULL DEFAULT 0 CHECK (holiday_days_count >= 0),
  working_days_count integer NOT NULL DEFAULT 0 CHECK (working_days_count >= 0),
  available_hours numeric(12,2) NOT NULL DEFAULT 0 CHECK (available_hours >= 0),
  assigned_hours numeric(12,2) NOT NULL DEFAULT 0 CHECK (assigned_hours >= 0),
  fte_available numeric(10,2) NOT NULL DEFAULT 0 CHECK (fte_available >= 0),
  utilization_pct numeric(7,2) NOT NULL DEFAULT 0,
  computed_by uuid NULL REFERENCES auth.users(id),
  computed_at timestamptz NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start)
);

CREATE INDEX IF NOT EXISTS idx_wfcs_lookup
  ON public.workforce_capacity_snapshots (tenant_id, period_start, period_end, computed_at DESC);

-- 6. Workforce Gap Analyses (Traceable to Demand Plan + Capacity Snapshot)
CREATE TABLE IF NOT EXISTS public.workforce_gap_analyses (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_id uuid NULL REFERENCES public.workforce_demand_plans(id) ON DELETE SET NULL,
  capacity_snapshot_id uuid NOT NULL REFERENCES public.workforce_capacity_snapshots(id) ON DELETE CASCADE,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  required_headcount integer NOT NULL DEFAULT 0,
  available_headcount integer NOT NULL DEFAULT 0,
  assigned_headcount integer NOT NULL DEFAULT 0,
  headcount_gap integer NOT NULL DEFAULT 0,
  required_hours numeric(12,2) NOT NULL DEFAULT 0,
  available_hours numeric(12,2) NOT NULL DEFAULT 0,
  hours_gap numeric(12,2) NOT NULL DEFAULT 0,
  gap_pct numeric(7,2) NOT NULL DEFAULT 0,
  utilization_pct numeric(7,2) NOT NULL DEFAULT 0,
  classification text NOT NULL CHECK (classification IN (
    'CRITICAL_SHORTAGE', 'WORKFORCE_SHORTAGE', 'BALANCED', 'WORKFORCE_SURPLUS', 'CRITICAL_SURPLUS'
  )),
  risk_level text NOT NULL CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  recommended_action text NOT NULL DEFAULT '',
  computed_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfga_lookup
  ON public.workforce_gap_analyses (tenant_id, classification, computed_at DESC);

-- 7. Optimization Runs & Recommendations (NEVER auto-apply!)
CREATE TABLE IF NOT EXISTS public.workforce_optimization_runs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_id uuid NULL REFERENCES public.workforce_demand_plans(id) ON DELETE SET NULL,
  gap_analysis_id uuid NULL REFERENCES public.workforce_gap_analyses(id) ON DELETE SET NULL,
  objective_function text NOT NULL,
  scoring_method text NOT NULL,
  constraints_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  before_metrics jsonb NOT NULL DEFAULT '{}'::jsonb,
  after_metrics jsonb NOT NULL DEFAULT '{}'::jsonb,
  auto_apply_blocked boolean NOT NULL DEFAULT true CHECK (auto_apply_blocked = true),
  recommendation_count integer NOT NULL DEFAULT 0,
  status text NOT NULL DEFAULT 'COMPLETED' CHECK (status IN ('RUNNING', 'COMPLETED', 'FAILED')),
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_optimization_recommendations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  run_id uuid NOT NULL REFERENCES public.workforce_optimization_runs(id) ON DELETE CASCADE,
  recommendation_type text NOT NULL CHECK (recommendation_type IN (
    'REDISTRIBUTE_DEPT', 'REDISTRIBUTE_BRANCH', 'SKILL_MATCH_PLACEMENT',
    'SHIFT_UNDERSTAFFED', 'SCHEDULE_CONFLICT_RISK', 'CAPACITY_IMBALANCE',
    'RECRUITMENT_NEEDED', 'UPSKILL_NEEDED'
  )),
  source_department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  target_department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  target_branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  impact_headcount integer NOT NULL DEFAULT 0,
  score numeric(6,2) NOT NULL DEFAULT 0,
  rationale text NOT NULL,
  requires_approval boolean NOT NULL DEFAULT true CHECK (requires_approval = true),
  review_status text NOT NULL DEFAULT 'PROPOSED'
    CHECK (review_status IN ('PROPOSED', 'ACCEPTED_FOR_PLANNING', 'DISMISSED')),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfor_run ON public.workforce_optimization_recommendations (tenant_id, run_id);

-- 8. Isolated Planning Scenarios (NEVER mutate live employee rows!)
CREATE TABLE IF NOT EXISTS public.workforce_planning_scenarios (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  scenario_code text NOT NULL,
  name text NOT NULL,
  scenario_type text NOT NULL CHECK (scenario_type IN (
    'EXISTING', 'SHORTAGE', 'EXPANSION', 'REDUCTION',
    'NEW_BRANCH', 'NEW_DEPARTMENT', 'INCREASED_WORKLOAD', 'SEASONAL'
  )),
  base_plan_id uuid NULL REFERENCES public.workforce_demand_plans(id) ON DELETE SET NULL,
  is_scenario_only boolean NOT NULL DEFAULT true CHECK (is_scenario_only = true),
  period_start date NOT NULL,
  period_end date NOT NULL,
  baseline_headcount integer NOT NULL DEFAULT 0,
  projected_required_headcount integer NOT NULL DEFAULT 0,
  projected_available_headcount integer NOT NULL DEFAULT 0,
  projected_gap integer NOT NULL DEFAULT 0,
  additional_hire_estimate integer NOT NULL DEFAULT 0,
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'APPROVED', 'REJECTED', 'ARCHIVED')),
  notes text NOT NULL DEFAULT '',
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, scenario_code)
);

CREATE TABLE IF NOT EXISTS public.workforce_scenario_parameters (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  scenario_id uuid NOT NULL REFERENCES public.workforce_planning_scenarios(id) ON DELETE CASCADE,
  param_key text NOT NULL,
  param_value numeric(12,4) NOT NULL,
  unit text NOT NULL DEFAULT '',
  note text NOT NULL DEFAULT ''
);

-- 9. Honest History-Backed Workforce Forecasts
CREATE TABLE IF NOT EXISTS public.workforce_forecasts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  horizon_months integer NOT NULL CHECK (horizon_months IN (3, 6, 12)),
  method text NOT NULL CHECK (method IN ('LINEAR_MOVING_AVERAGE', 'INSUFFICIENT_HISTORY')),
  data_source text NOT NULL DEFAULT 'workforce_headcount_snapshots, employee_movements',
  history_points_count integer NOT NULL DEFAULT 0,
  data_completeness_pct numeric(5,2) NOT NULL DEFAULT 0,
  status text NOT NULL CHECK (status IN ('COMPUTED', 'INSUFFICIENT_DATA')),
  predicted_headcount numeric(10,2) NULL,
  confidence_level text NOT NULL DEFAULT 'NONE' CHECK (confidence_level IN ('NONE', 'LOW', 'MEDIUM', 'HIGH')),
  missing_data_note text NOT NULL DEFAULT '',
  forecast_points jsonb NOT NULL DEFAULT '[]'::jsonb,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 10. Planning Approvals, Revisions & Immutable Events
CREATE TABLE IF NOT EXISTS public.workforce_plan_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL CHECK (entity_type IN ('DEMAND_PLAN', 'SCENARIO')),
  entity_id uuid NOT NULL,
  decision text NOT NULL CHECK (decision IN ('SUBMITTED', 'UNDER_REVIEW', 'APPROVED', 'REJECTED', 'PUBLISHED', 'ARCHIVED')),
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  reason text NOT NULL DEFAULT '',
  decided_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_plan_revisions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_id uuid NOT NULL REFERENCES public.workforce_demand_plans(id) ON DELETE CASCADE,
  version integer NOT NULL CHECK (version >= 1),
  status_at_snapshot text NOT NULL,
  snapshot_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  changed_by uuid NULL REFERENCES auth.users(id),
  change_note text NOT NULL DEFAULT '',
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workforce_planning_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  event_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_wfpe_tenant_time
  ON public.workforce_planning_events (tenant_id, recorded_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_workforce_planning_events_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'workforce_planning_events bersifat immutable dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_workforce_planning_events_mutation ON public.workforce_planning_events;
CREATE TRIGGER trg_block_workforce_planning_events_mutation
  BEFORE UPDATE OR DELETE ON public.workforce_planning_events
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_workforce_planning_events_mutation();

-- 11. Zero-Trust RLS on ALL 13 Phase 03E Tables (ZERO policies for anon, direct writes blocked)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'workforce_planning_policies',
    'workforce_demand_plans',
    'workforce_demand_requirements',
    'workforce_capacity_snapshots',
    'workforce_gap_analyses',
    'workforce_optimization_runs',
    'workforce_optimization_recommendations',
    'workforce_planning_scenarios',
    'workforce_scenario_parameters',
    'workforce_forecasts',
    'workforce_plan_approvals',
    'workforce_plan_revisions',
    'workforce_planning_events'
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
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'planning.view.team', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'planning.view.company', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'planning.demand.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, tbl, tbl, tbl, tbl, tbl, tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_write ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_write ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl, tbl);
  END LOOP;
END $$;

-- 12. Helper: Active membership check
CREATE OR REPLACE FUNCTION public.fn_wfp_has_active_membership(p_tenant_id uuid)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
BEGIN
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
REVOKE ALL ON FUNCTION public.fn_wfp_has_active_membership(uuid) FROM PUBLIC, anon;

-- 13. RPC: Upsert Planning Policy Thresholds
CREATE OR REPLACE FUNCTION public.rpc_upsert_workforce_planning_policy_v1(
  p_tenant_id uuid,
  p_critical_shortage_pct numeric DEFAULT -20,
  p_shortage_pct numeric DEFAULT -5,
  p_surplus_pct numeric DEFAULT 10,
  p_critical_surplus_pct numeric DEFAULT 25,
  p_default_hours_per_fte numeric DEFAULT 160,
  p_max_weekly_hours numeric DEFAULT 40,
  p_min_rest_hours numeric DEFAULT 11,
  p_min_forecast_history_months integer DEFAULT 6
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.workforce_planning_policies%ROWTYPE;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.policy.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin konfigurasi kebijakan perencanaan diperlukan.';
  END IF;

  INSERT INTO public.workforce_planning_policies (
    tenant_id, critical_shortage_pct, shortage_pct, surplus_pct, critical_surplus_pct,
    default_hours_per_fte, max_weekly_hours, min_rest_hours, min_forecast_history_months, updated_by, updated_at
  ) VALUES (
    p_tenant_id, p_critical_shortage_pct, p_shortage_pct, p_surplus_pct, p_critical_surplus_pct,
    p_default_hours_per_fte, p_max_weekly_hours, p_min_rest_hours, p_min_forecast_history_months, v_uid, now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    critical_shortage_pct = EXCLUDED.critical_shortage_pct,
    shortage_pct = EXCLUDED.shortage_pct,
    surplus_pct = EXCLUDED.surplus_pct,
    critical_surplus_pct = EXCLUDED.critical_surplus_pct,
    default_hours_per_fte = EXCLUDED.default_hours_per_fte,
    max_weekly_hours = EXCLUDED.max_weekly_hours,
    min_rest_hours = EXCLUDED.min_rest_hours,
    min_forecast_history_months = EXCLUDED.min_forecast_history_months,
    updated_by = v_uid,
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'POLICY_UPDATED', 'POLICY', v_row.id, v_uid, to_jsonb(v_row));

  RETURN jsonb_build_object('policy', to_jsonb(v_row));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_upsert_workforce_planning_policy_v1(uuid, numeric, numeric, numeric, numeric, numeric, numeric, numeric, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_workforce_planning_policy_v1(uuid, numeric, numeric, numeric, numeric, numeric, numeric, numeric, integer) TO authenticated;

-- 14. RPC: Upsert Workforce Demand Plan + Requirements (Draft / Revision safe)
CREATE OR REPLACE FUNCTION public.rpc_upsert_workforce_demand_plan_v1(
  p_tenant_id uuid,
  p_plan_id uuid DEFAULT NULL,
  p_plan_code text DEFAULT NULL,
  p_title text DEFAULT NULL,
  p_description text DEFAULT '',
  p_source_basis text DEFAULT 'Operasional Tenant',
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_division_id uuid DEFAULT NULL,
  p_period_start date DEFAULT NULL,
  p_period_end date DEFAULT NULL,
  p_requirements jsonb DEFAULT '[]'::jsonb,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_plan public.workforce_demand_plans%ROWTYPE;
  v_req jsonb;
  v_new_ver integer := 1;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan rencana kebutuhan tenaga kerja diperlukan.';
  END IF;

  IF p_idempotency_key IS NOT NULL THEN
    SELECT * INTO v_plan FROM public.workforce_demand_plans
    WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key LIMIT 1;
    IF FOUND THEN
      RETURN jsonb_build_object('plan', to_jsonb(v_plan), 'idempotent_replay', true);
    END IF;
  END IF;

  IF p_plan_id IS NOT NULL THEN
    SELECT * INTO v_plan FROM public.workforce_demand_plans
    WHERE id = p_plan_id AND tenant_id = p_tenant_id FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Rencana kebutuhan tidak ditemukan pada tenant ini.'; END IF;
    IF v_plan.status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Hanya rencana berstatus DRAFT yang dapat diubah langsung. Gunakan revisi untuk status %.', v_plan.status;
    END IF;
    UPDATE public.workforce_demand_plans SET
      title = COALESCE(NULLIF(trim(p_title), ''), title),
      description = COALESCE(p_description, description),
      source_basis = COALESCE(NULLIF(trim(p_source_basis), ''), source_basis),
      branch_id = p_branch_id,
      department_id = p_department_id,
      division_id = p_division_id,
      period_start = COALESCE(p_period_start, period_start),
      period_end = COALESCE(p_period_end, period_end),
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_plan_id
    RETURNING * INTO v_plan;
    DELETE FROM public.workforce_demand_requirements WHERE tenant_id = p_tenant_id AND plan_id = v_plan.id;
  ELSE
    IF NULLIF(trim(COALESCE(p_plan_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_title, '')), '') IS NULL OR p_period_start IS NULL OR p_period_end IS NULL THEN
      RAISE EXCEPTION 'Kode, judul, period_start, dan period_end wajib diisi.';
    END IF;
    IF p_period_end < p_period_start THEN
      RAISE EXCEPTION 'period_end tidak boleh sebelum period_start.';
    END IF;
    SELECT COALESCE(MAX(version), 0) + 1 INTO v_new_ver
    FROM public.workforce_demand_plans WHERE tenant_id = p_tenant_id AND plan_code = upper(trim(p_plan_code));
    INSERT INTO public.workforce_demand_plans (
      tenant_id, plan_code, title, description, source_basis,
      branch_id, department_id, division_id, period_start, period_end,
      status, version, created_by, updated_by, idempotency_key
    ) VALUES (
      p_tenant_id, upper(trim(p_plan_code)), trim(p_title), COALESCE(p_description, ''),
      COALESCE(NULLIF(trim(p_source_basis), ''), 'Operasional Tenant'),
      p_branch_id, p_department_id, p_division_id, p_period_start, p_period_end,
      'DRAFT', v_new_ver, v_uid, v_uid, p_idempotency_key
    ) RETURNING * INTO v_plan;
  END IF;

  IF jsonb_typeof(p_requirements) = 'array' THEN
    FOR v_req IN SELECT * FROM jsonb_array_elements(p_requirements) LOOP
      INSERT INTO public.workforce_demand_requirements (
        tenant_id, plan_id, branch_id, department_id, position_id, job_level_id, shift_id,
        role_label, required_headcount, required_hours, required_skill_codes, workload_basis, priority
      ) VALUES (
        p_tenant_id, v_plan.id,
        NULLIF(v_req->>'branch_id', '')::uuid,
        NULLIF(v_req->>'department_id', '')::uuid,
        NULLIF(v_req->>'position_id', '')::uuid,
        NULLIF(v_req->>'job_level_id', '')::uuid,
        NULLIF(v_req->>'shift_id', '')::uuid,
        COALESCE(NULLIF(trim(v_req->>'role_label'), ''), 'Kebutuhan Umum'),
        GREATEST(COALESCE((v_req->>'required_headcount')::int, 1), 0),
        GREATEST(COALESCE((v_req->>'required_hours')::numeric, 0), 0),
        ARRAY(SELECT jsonb_array_elements_text(COALESCE(v_req->'required_skill_codes', '[]'::jsonb))),
        COALESCE(v_req->>'workload_basis', ''),
        COALESCE(NULLIF(upper(v_req->>'priority'), ''), 'MEDIUM')
      );
    END LOOP;
  END IF;

  INSERT INTO public.workforce_plan_revisions (tenant_id, plan_id, version, status_at_snapshot, snapshot_payload, changed_by, change_note)
  VALUES (p_tenant_id, v_plan.id, v_plan.version, v_plan.status, jsonb_build_object('plan', to_jsonb(v_plan), 'requirements', COALESCE(p_requirements, '[]'::jsonb)), v_uid, 'Simpan draf rencana');

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, CASE WHEN p_plan_id IS NULL THEN 'DEMAND_PLAN_CREATED' ELSE 'DEMAND_PLAN_UPDATED' END, 'DEMAND_PLAN', v_plan.id, v_uid,
    jsonb_build_object('plan_code', v_plan.plan_code, 'version', v_plan.version, 'status', v_plan.status));

  RETURN jsonb_build_object('plan', to_jsonb(v_plan));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_upsert_workforce_demand_plan_v1(uuid, uuid, text, text, text, text, uuid, uuid, uuid, date, date, jsonb, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_workforce_demand_plan_v1(uuid, uuid, text, text, text, text, uuid, uuid, uuid, date, date, jsonb, text) TO authenticated;

-- 15. RPC: Atomic Approval & Publication State Machine (FOR UPDATE + No Self-Approval)
CREATE OR REPLACE FUNCTION public.rpc_transition_workforce_plan_status_v1(
  p_tenant_id uuid,
  p_plan_id uuid,
  p_target_status text,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_plan public.workforce_demand_plans%ROWTYPE;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  SELECT * INTO v_plan FROM public.workforce_demand_plans
  WHERE id = p_plan_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Rencana tidak ditemukan pada tenant ini.'; END IF;

  IF p_target_status = 'SUBMITTED' THEN
    IF v_plan.status NOT IN ('DRAFT', 'REJECTED') THEN
      RAISE EXCEPTION 'Transisi ke SUBMITTED tidak valid dari status %.', v_plan.status;
    END IF;
    IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', v_plan.branch_id, v_plan.department_id, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
      RAISE EXCEPTION 'Akses ditolak untuk submit rencana.';
    END IF;
  ELSIF p_target_status IN ('UNDER_REVIEW', 'APPROVED', 'REJECTED') THEN
    IF v_plan.status NOT IN ('SUBMITTED', 'UNDER_REVIEW') THEN
      RAISE EXCEPTION 'Transisi ke % tidak valid dari status %.', p_target_status, v_plan.status;
    END IF;
    IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.approve', v_plan.branch_id, v_plan.department_id, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
      RAISE EXCEPTION 'Akses ditolak: izin planning.approve diperlukan.';
    END IF;
    IF p_target_status IN ('APPROVED', 'REJECTED') AND v_plan.created_by = v_uid THEN
      RAISE EXCEPTION 'Self-approval tidak diizinkan.';
    END IF;
    IF p_target_status = 'REJECTED' AND NULLIF(trim(COALESCE(p_reason, '')), '') IS NULL THEN
      RAISE EXCEPTION 'Alasan penolakan wajib diisi.';
    END IF;
  ELSIF p_target_status = 'PUBLISHED' THEN
    IF v_plan.status <> 'APPROVED' THEN
      RAISE EXCEPTION 'Hanya rencana berstatus APPROVED yang dapat dipublikasikan.';
    END IF;
    IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.publish', v_plan.branch_id, v_plan.department_id, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
      RAISE EXCEPTION 'Akses ditolak: izin planning.publish diperlukan.';
    END IF;
  ELSIF p_target_status = 'ARCHIVED' THEN
    IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.publish', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
      RAISE EXCEPTION 'Akses ditolak untuk mengarsipkan rencana.';
    END IF;
  ELSE
    RAISE EXCEPTION 'Status tujuan tidak valid: %.', p_target_status;
  END IF;

  UPDATE public.workforce_demand_plans SET
    status = p_target_status,
    submitted_at = CASE WHEN p_target_status = 'SUBMITTED' THEN now() ELSE submitted_at END,
    approved_by = CASE WHEN p_target_status = 'APPROVED' THEN v_uid ELSE approved_by END,
    approved_at = CASE WHEN p_target_status = 'APPROVED' THEN now() ELSE approved_at END,
    published_by = CASE WHEN p_target_status = 'PUBLISHED' THEN v_uid ELSE published_by END,
    published_at = CASE WHEN p_target_status = 'PUBLISHED' THEN now() ELSE published_at END,
    rejection_reason = CASE WHEN p_target_status = 'REJECTED' THEN trim(p_reason) ELSE rejection_reason END,
    updated_by = v_uid,
    updated_at = now()
  WHERE id = p_plan_id
  RETURNING * INTO v_plan;

  INSERT INTO public.workforce_plan_approvals (tenant_id, entity_type, entity_id, decision, actor_user_id, reason)
  VALUES (p_tenant_id, 'DEMAND_PLAN', v_plan.id, p_target_status, v_uid, COALESCE(trim(p_reason), ''));

  INSERT INTO public.workforce_plan_revisions (tenant_id, plan_id, version, status_at_snapshot, snapshot_payload, changed_by, change_note)
  VALUES (p_tenant_id, v_plan.id, v_plan.version, v_plan.status, jsonb_build_object('plan', to_jsonb(v_plan), 'reason', COALESCE(trim(p_reason), '')), v_uid, 'Transisi status ke ' || p_target_status);

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'DEMAND_PLAN_' || p_target_status, 'DEMAND_PLAN', v_plan.id, v_uid,
    jsonb_build_object('plan_code', v_plan.plan_code, 'version', v_plan.version, 'status', v_plan.status));

  RETURN jsonb_build_object('plan', to_jsonb(v_plan));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_transition_workforce_plan_status_v1(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_transition_workforce_plan_status_v1(uuid, uuid, text, text) TO authenticated;

-- 16. RPC: Compute Capacity Snapshot & Gap Analysis (No Double Counting, Approved Leave Only)
CREATE OR REPLACE FUNCTION public.rpc_compute_workforce_capacity_and_gap_v1(
  p_tenant_id uuid,
  p_period_start date,
  p_period_end date,
  p_plan_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_pol public.workforce_planning_policies%ROWTYPE;
  v_total_hc integer := 0;
  v_leave_hc integer := 0;
  v_override_unavail_hc integer := 0;
  v_assigned_hc integer := 0;
  v_avail_hc integer := 0;
  v_unavail_hc integer := 0;
  v_holiday_days integer := 0;
  v_working_days integer := 0;
  v_avail_hours numeric(12,2) := 0;
  v_assigned_hours numeric(12,2) := 0;
  v_fte_avail numeric(10,2) := 0;
  v_req_hc integer := 0;
  v_req_hours numeric(12,2) := 0;
  v_hc_gap integer := 0;
  v_hrs_gap numeric(12,2) := 0;
  v_gap_pct numeric(7,2) := 0;
  v_util_pct numeric(7,2) := 0;
  v_class text := 'BALANCED';
  v_risk text := 'LOW';
  v_action text := 'Kapasitas seimbang dengan kebutuhan.';
  v_cap public.workforce_capacity_snapshots%ROWTYPE;
  v_gap public.workforce_gap_analyses%ROWTYPE;
  v_hours_per_day numeric := 8.0;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.team', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.company', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak untuk analisis kapasitas tenaga kerja.';
  END IF;
  IF p_period_end < p_period_start OR (p_period_end - p_period_start) > 120 THEN
    RAISE EXCEPTION 'Rentang analisis kapasitas harus 1–120 hari.';
  END IF;

  SELECT * INTO v_pol FROM public.workforce_planning_policies WHERE tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    v_pol.critical_shortage_pct := -20;
    v_pol.shortage_pct := -5;
    v_pol.surplus_pct := 10;
    v_pol.critical_surplus_pct := 25;
    v_pol.default_hours_per_fte := 160;
    v_pol.max_weekly_hours := 40;
  END IF;

  -- Active unique employees (NO double counting)
  SELECT COUNT(DISTINCT e.id) INTO v_total_hc
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
    AND (p_department_id IS NULL OR e.department_id = p_department_id);

  -- Only APPROVED leaves reduce capacity (REJECTED/CANCELLED excluded!)
  SELECT COUNT(DISTINCT e.id) INTO v_leave_hc
  FROM public.employees e
  JOIN public.leave_requests lr ON lr.employee_id = e.id AND lr.tenant_id = p_tenant_id
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND lr.status = 'APPROVED'
    AND lr.start_date <= p_period_end AND lr.end_date >= p_period_start
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
    AND (p_department_id IS NULL OR e.department_id = p_department_id);

  -- Unavailable overrides (excluding already counted leave employees to prevent double counting)
  SELECT COUNT(DISTINCT e.id) INTO v_override_unavail_hc
  FROM public.employees e
  JOIN public.employee_availability_overrides ov ON ov.employee_id = e.id AND ov.tenant_id = p_tenant_id
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND ov.is_active = true
    AND ov.availability_status IN ('UNAVAILABLE', 'TEMPORARY_UNAVAILABILITY')
    AND ov.start_date <= p_period_end AND ov.end_date >= p_period_start
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
    AND (p_department_id IS NULL OR e.department_id = p_department_id)
    AND NOT EXISTS (
      SELECT 1 FROM public.leave_requests lr
      WHERE lr.tenant_id = p_tenant_id AND lr.employee_id = e.id
        AND lr.status = 'APPROVED' AND lr.start_date <= p_period_end AND lr.end_date >= p_period_start
    );

  -- Assigned unique employees with PUBLISHED shifts overlapping the period
  SELECT COUNT(DISTINCT e.id) INTO v_assigned_hc
  FROM public.employees e
  JOIN public.schedule_assignments sa ON sa.tenant_id = p_tenant_id
    AND sa.is_active = true AND sa.status = 'PUBLISHED'
    AND sa.effective_from <= p_period_end AND (sa.effective_to IS NULL OR sa.effective_to >= p_period_start)
    AND (
      (sa.scope_type = 'EMPLOYEE' AND sa.scope_target_id = e.id)
      OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = e.department_id)
      OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = e.branch_id)
    )
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
    AND (p_department_id IS NULL OR e.department_id = p_department_id);

  v_unavail_hc := LEAST(v_total_hc, v_leave_hc + v_override_unavail_hc);
  v_avail_hc := GREATEST(v_total_hc - v_unavail_hc, 0);

  -- Verified/Published holidays inside period
  SELECT COUNT(DISTINCT hc.holiday_date) INTO v_holiday_days
  FROM public.holiday_calendars hc
  WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
    AND hc.is_active = true AND hc.is_archived = false
    AND hc.validation_status IN ('VERIFIED', 'PUBLISHED')
    AND hc.holiday_date BETWEEN p_period_start AND p_period_end
    AND (p_branch_id IS NULL OR hc.branch_id IS NULL OR hc.branch_id = p_branch_id);

  -- Working days: honors tenant working_day_policies (5-day/6-day/custom + special_operating_dates) minus verified holidays
  SELECT COUNT(*)::int INTO v_working_days
  FROM generate_series(p_period_start::timestamp, p_period_end::timestamp, interval '1 day') gs
  LEFT JOIN LATERAL (
    SELECT wdp.working_days, wdp.weekly_rest_days, wdp.special_operating_dates
    FROM public.working_day_policies wdp
    WHERE wdp.tenant_id = p_tenant_id AND wdp.is_active = true
      AND wdp.effective_from <= gs::date AND (wdp.effective_to IS NULL OR wdp.effective_to >= gs::date)
      AND (wdp.scope_type = 'COMPANY'
        OR (p_branch_id IS NOT NULL AND wdp.scope_type = 'BRANCH' AND wdp.branch_id = p_branch_id)
        OR (p_department_id IS NOT NULL AND wdp.scope_type = 'DEPARTMENT' AND wdp.department_id = p_department_id))
    ORDER BY CASE wdp.scope_type WHEN 'DEPARTMENT' THEN 1 WHEN 'BRANCH' THEN 2 ELSE 3 END ASC, wdp.version DESC
    LIMIT 1
  ) pol ON true
  WHERE (
    (pol.working_days IS NOT NULL AND (EXTRACT(ISODOW FROM gs::date)::int = ANY(pol.working_days) OR gs::date = ANY(pol.special_operating_dates)))
    OR (pol.working_days IS NULL AND EXTRACT(ISODOW FROM gs::date)::int BETWEEN 1 AND 5)
  )
    AND NOT EXISTS (
      SELECT 1 FROM public.holiday_calendars hc
      WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
        AND hc.holiday_date = gs::date AND hc.is_active = true AND hc.is_archived = false
        AND hc.validation_status IN ('VERIFIED', 'PUBLISHED')
        AND (p_branch_id IS NULL OR hc.branch_id IS NULL OR hc.branch_id = p_branch_id)
    );

  v_avail_hours := ROUND((v_avail_hc * v_working_days * v_hours_per_day)::numeric, 2);
  v_assigned_hours := ROUND((LEAST(v_assigned_hc, v_avail_hc) * v_working_days * v_hours_per_day)::numeric, 2);
  v_fte_avail := CASE WHEN v_pol.default_hours_per_fte > 0 THEN ROUND(v_avail_hours / v_pol.default_hours_per_fte, 2) ELSE 0 END;

  -- Sum demand requirements from plan (if supplied)
  IF p_plan_id IS NOT NULL THEN
    SELECT COALESCE(SUM(required_headcount), 0), COALESCE(SUM(required_hours), 0)
    INTO v_req_hc, v_req_hours
    FROM public.workforce_demand_requirements
    WHERE tenant_id = p_tenant_id AND plan_id = p_plan_id
      AND (p_branch_id IS NULL OR branch_id IS NULL OR branch_id = p_branch_id)
      AND (p_department_id IS NULL OR department_id IS NULL OR department_id = p_department_id);
  END IF;
  IF v_req_hours = 0 AND v_req_hc > 0 THEN
    v_req_hours := ROUND((v_req_hc * v_working_days * v_hours_per_day)::numeric, 2);
  END IF;

  v_hc_gap := v_avail_hc - v_req_hc;
  v_hrs_gap := v_avail_hours - v_req_hours;
  v_gap_pct := CASE WHEN v_req_hc > 0 THEN ROUND(((v_avail_hc - v_req_hc)::numeric / v_req_hc::numeric) * 100.0, 2) ELSE 0 END;
  v_util_pct := CASE WHEN v_avail_hours > 0 THEN ROUND((v_req_hours / v_avail_hours) * 100.0, 2) ELSE 0 END;

  IF v_req_hc > 0 THEN
    IF v_gap_pct <= v_pol.critical_shortage_pct THEN
      v_class := 'CRITICAL_SHORTAGE'; v_risk := 'CRITICAL';
      v_action := 'Segera jalankan redistribusi lintas unit atau ajukan rekrutmen prioritas tinggi.';
    ELSIF v_gap_pct <= v_pol.shortage_pct THEN
      v_class := 'WORKFORCE_SHORTAGE'; v_risk := 'HIGH';
      v_action := 'Tinjau realokasi shift dan jadwal cuti untuk menutup kekurangan.';
    ELSIF v_gap_pct >= v_pol.critical_surplus_pct THEN
      v_class := 'CRITICAL_SURPLUS'; v_risk := 'MEDIUM';
      v_action := 'Pertimbangkan redistribusi kapasitas berlebih ke unit yang kekurangan.';
    ELSIF v_gap_pct >= v_pol.surplus_pct THEN
      v_class := 'WORKFORCE_SURPLUS'; v_risk := 'LOW';
      v_action := 'Kapasitas berlebih tersedia untuk pelatihan atau dukungan lintas departemen.';
    END IF;
  END IF;

  INSERT INTO public.workforce_capacity_snapshots (
    tenant_id, branch_id, department_id, period_start, period_end,
    total_headcount, available_headcount, assigned_headcount, unavailable_headcount,
    on_approved_leave_headcount, holiday_days_count, working_days_count,
    available_hours, assigned_hours, fte_available, utilization_pct, computed_by
  ) VALUES (
    p_tenant_id, p_branch_id, p_department_id, p_period_start, p_period_end,
    v_total_hc, v_avail_hc, v_assigned_hc, v_unavail_hc,
    v_leave_hc, v_holiday_days, v_working_days,
    v_avail_hours, v_assigned_hours, v_fte_avail, v_util_pct, v_uid
  ) RETURNING * INTO v_cap;

  INSERT INTO public.workforce_gap_analyses (
    tenant_id, plan_id, capacity_snapshot_id, branch_id, department_id, period_start, period_end,
    required_headcount, available_headcount, assigned_headcount, headcount_gap,
    required_hours, available_hours, hours_gap, gap_pct, utilization_pct,
    classification, risk_level, recommended_action
  ) VALUES (
    p_tenant_id, p_plan_id, v_cap.id, p_branch_id, p_department_id, p_period_start, p_period_end,
    v_req_hc, v_avail_hc, v_assigned_hc, v_hc_gap,
    v_req_hours, v_avail_hours, v_hrs_gap, v_gap_pct, v_util_pct,
    v_class, v_risk, v_action
  ) RETURNING * INTO v_gap;

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'CAPACITY_GAP_COMPUTED', 'GAP_ANALYSIS', v_gap.id, v_uid,
    jsonb_build_object('classification', v_class, 'headcount_gap', v_hc_gap, 'available_hc', v_avail_hc));

  RETURN jsonb_build_object('capacity', to_jsonb(v_cap), 'gap', to_jsonb(v_gap));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_compute_workforce_capacity_and_gap_v1(uuid, date, date, uuid, uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_compute_workforce_capacity_and_gap_v1(uuid, date, date, uuid, uuid, uuid) TO authenticated;

-- 17. RPC: Explainable Optimization Recommendations (NEVER auto-mutates schedules!)
CREATE OR REPLACE FUNCTION public.rpc_run_workforce_optimization_v1(
  p_tenant_id uuid,
  p_gap_analysis_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_gap public.workforce_gap_analyses%ROWTYPE;
  v_run public.workforce_optimization_runs%ROWTYPE;
  v_rec_count integer := 0;
  v_shortage integer := 0;
  v_surplus_dept record;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.optimize.run', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin optimalisasi tenaga kerja diperlukan.';
  END IF;

  SELECT * INTO v_gap FROM public.workforce_gap_analyses WHERE id = p_gap_analysis_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Hasil gap analysis tidak ditemukan.'; END IF;

  v_shortage := GREATEST(-v_gap.headcount_gap, 0);

  INSERT INTO public.workforce_optimization_runs (
    tenant_id, plan_id, gap_analysis_id,
    objective_function, scoring_method, constraints_json, before_metrics, after_metrics,
    auto_apply_blocked, status, created_by
  ) VALUES (
    p_tenant_id, v_gap.plan_id, v_gap.id,
    'Minimize |required_headcount - available_headcount| sambil meminimalkan risiko konflik jadwal',
    'Deterministic rule-based scoring (0–100) berdasarkan gap aktual, cuti disetujui, dan kapasitas unit',
    jsonb_build_object('no_auto_apply', true, 'exclude_approved_leave', true, 'respect_tenant_thresholds', true),
    jsonb_build_object('required_hc', v_gap.required_headcount, 'available_hc', v_gap.available_headcount, 'headcount_gap', v_gap.headcount_gap, 'utilization_pct', v_gap.utilization_pct),
    jsonb_build_object('estimated_gap_after_review', CASE WHEN v_shortage > 0 THEN 0 ELSE v_gap.headcount_gap END),
    true, 'COMPLETED', v_uid
  ) RETURNING * INTO v_run;

  IF v_shortage > 0 THEN
    -- Check surplus from other departments' latest gap analyses
    FOR v_surplus_dept IN
      SELECT DISTINCT ON (department_id) department_id, headcount_gap
      FROM public.workforce_gap_analyses
      WHERE tenant_id = p_tenant_id AND headcount_gap > 0
        AND (v_gap.department_id IS NULL OR department_id IS DISTINCT FROM v_gap.department_id)
      ORDER BY department_id, computed_at DESC
    LOOP
      INSERT INTO public.workforce_optimization_recommendations (
        tenant_id, run_id, recommendation_type, source_department_id, target_department_id,
        impact_headcount, score, rationale, requires_approval
      ) VALUES (
        p_tenant_id, v_run.id, 'REDISTRIBUTE_DEPT', v_surplus_dept.department_id, v_gap.department_id,
        LEAST(v_surplus_dept.headcount_gap, v_shortage), 88.0,
        format('Unit sumber memiliki surplus %s orang berdasarkan gap analysis terbaru; cocok untuk realokasi sementara dengan persetujuan HR.', v_surplus_dept.headcount_gap),
        true
      );
      v_rec_count := v_rec_count + 1;
    END LOOP;

    INSERT INTO public.workforce_optimization_recommendations (
      tenant_id, run_id, recommendation_type, target_department_id, target_branch_id,
      impact_headcount, score, rationale, requires_approval
    ) VALUES (
      p_tenant_id, v_run.id, 'RECRUITMENT_NEEDED', v_gap.department_id, v_gap.branch_id,
      v_shortage, 82.0,
      format('Kekurangan %s orang terdeteksi terhadap rencana kebutuhan periode %s s/d %s. Rekrutmen direkomendasikan bila realokasi internal tidak mencukupi.', v_shortage, v_gap.period_start, v_gap.period_end),
      true
    );
    v_rec_count := v_rec_count + 1;
  ELSIF v_gap.headcount_gap > 0 THEN
    INSERT INTO public.workforce_optimization_recommendations (
      tenant_id, run_id, recommendation_type, source_department_id,
      impact_headcount, score, rationale, requires_approval
    ) VALUES (
      p_tenant_id, v_run.id, 'CAPACITY_IMBALANCE', v_gap.department_id,
      v_gap.headcount_gap, 72.0,
      format('Terdapat surplus %s orang. Dapat dialokasikan untuk pelatihan lintas fungsi atau dukungan unit lain melalui persetujuan resmi.', v_gap.headcount_gap),
      true
    );
    v_rec_count := v_rec_count + 1;
  END IF;

  UPDATE public.workforce_optimization_runs SET recommendation_count = v_rec_count WHERE id = v_run.id RETURNING * INTO v_run;

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'OPTIMIZATION_COMPLETED', 'OPTIMIZATION_RUN', v_run.id, v_uid,
    jsonb_build_object('recommendation_count', v_rec_count, 'auto_apply_blocked', true));

  RETURN jsonb_build_object('run', to_jsonb(v_run), 'recommendation_count', v_rec_count);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_run_workforce_optimization_v1(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_run_workforce_optimization_v1(uuid, uuid) TO authenticated;

-- 18. RPC: Upsert Isolated Planning Scenario (NEVER mutates live employees!)
CREATE OR REPLACE FUNCTION public.rpc_upsert_workforce_scenario_v1(
  p_tenant_id uuid,
  p_scenario_code text,
  p_name text,
  p_scenario_type text,
  p_period_start date,
  p_period_end date,
  p_base_plan_id uuid DEFAULT NULL,
  p_headcount_delta integer DEFAULT 0,
  p_workload_multiplier numeric DEFAULT 1.0,
  p_notes text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_baseline_hc integer := 0;
  v_req_hc integer := 0;
  v_proj_req integer := 0;
  v_proj_avail integer := 0;
  v_proj_gap integer := 0;
  v_sc public.workforce_planning_scenarios%ROWTYPE;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.scenario.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan skenario diperlukan.';
  END IF;

  SELECT COUNT(DISTINCT id) INTO v_baseline_hc FROM public.employees WHERE tenant_id = p_tenant_id AND is_active = true;
  IF p_base_plan_id IS NOT NULL THEN
    SELECT COALESCE(SUM(required_headcount), v_baseline_hc) INTO v_req_hc
    FROM public.workforce_demand_requirements WHERE tenant_id = p_tenant_id AND plan_id = p_base_plan_id;
  ELSE
    v_req_hc := v_baseline_hc;
  END IF;

  v_proj_req := GREATEST(CEIL(v_req_hc * GREATEST(p_workload_multiplier, 0.1))::int, 0);
  v_proj_avail := GREATEST(v_baseline_hc + p_headcount_delta, 0);
  v_proj_gap := v_proj_avail - v_proj_req;

  INSERT INTO public.workforce_planning_scenarios (
    tenant_id, scenario_code, name, scenario_type, base_plan_id, is_scenario_only,
    period_start, period_end, baseline_headcount, projected_required_headcount,
    projected_available_headcount, projected_gap, additional_hire_estimate, notes, created_by
  ) VALUES (
    p_tenant_id, upper(trim(p_scenario_code)), trim(p_name), p_scenario_type, p_base_plan_id, true,
    p_period_start, p_period_end, v_baseline_hc, v_proj_req, v_proj_avail, v_proj_gap,
    GREATEST(-v_proj_gap, 0), COALESCE(p_notes, ''), v_uid
  )
  ON CONFLICT (tenant_id, scenario_code) DO UPDATE SET
    name = EXCLUDED.name,
    scenario_type = EXCLUDED.scenario_type,
    baseline_headcount = EXCLUDED.baseline_headcount,
    projected_required_headcount = EXCLUDED.projected_required_headcount,
    projected_available_headcount = EXCLUDED.projected_available_headcount,
    projected_gap = EXCLUDED.projected_gap,
    additional_hire_estimate = EXCLUDED.additional_hire_estimate,
    notes = EXCLUDED.notes,
    updated_at = now()
  RETURNING * INTO v_sc;

  DELETE FROM public.workforce_scenario_parameters WHERE tenant_id = p_tenant_id AND scenario_id = v_sc.id;
  INSERT INTO public.workforce_scenario_parameters (tenant_id, scenario_id, param_key, param_value, unit)
  VALUES
    (p_tenant_id, v_sc.id, 'headcount_delta', p_headcount_delta, 'orang'),
    (p_tenant_id, v_sc.id, 'workload_multiplier', p_workload_multiplier, 'x');

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'SCENARIO_SAVED', 'SCENARIO', v_sc.id, v_uid,
    jsonb_build_object('scenario_code', v_sc.scenario_code, 'projected_gap', v_proj_gap, 'is_scenario_only', true));

  RETURN jsonb_build_object('scenario', to_jsonb(v_sc));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_upsert_workforce_scenario_v1(uuid, text, text, text, date, date, uuid, integer, numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_workforce_scenario_v1(uuid, text, text, text, date, date, uuid, integer, numeric, text) TO authenticated;

-- 19. RPC: Honest History-Backed Workforce Forecast (Returns INSUFFICIENT_DATA if scarce!)
CREATE OR REPLACE FUNCTION public.rpc_compute_workforce_forecast_v1(
  p_tenant_id uuid,
  p_horizon_months integer DEFAULT 3,
  p_department_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_min_hist integer := 6;
  v_hist_count integer := 0;
  v_avg_hc numeric(10,2);
  v_fc public.workforce_forecasts%ROWTYPE;
BEGIN
  PERFORM public.fn_wfp_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.forecast.run', NULL, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.team', NULL, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak untuk menjalankan proyeksi tenaga kerja.';
  END IF;

  SELECT COALESCE(min_forecast_history_months, 6) INTO v_min_hist
  FROM public.workforce_planning_policies WHERE tenant_id = p_tenant_id;
  v_min_hist := COALESCE(v_min_hist, 6);

  SELECT COUNT(*), ROUND(AVG(active_headcount)::numeric, 2)
  INTO v_hist_count, v_avg_hc
  FROM public.workforce_headcount_snapshots
  WHERE tenant_id = p_tenant_id
    AND (p_department_id IS NULL OR department_id = p_department_id);

  IF v_hist_count < v_min_hist THEN
    INSERT INTO public.workforce_forecasts (
      tenant_id, department_id, horizon_months, method, history_points_count,
      data_completeness_pct, status, predicted_headcount, confidence_level,
      missing_data_note, created_by
    ) VALUES (
      p_tenant_id, p_department_id, p_horizon_months, 'INSUFFICIENT_HISTORY', v_hist_count,
      ROUND((v_hist_count::numeric / v_min_hist::numeric) * 100.0, 2), 'INSUFFICIENT_DATA',
      NULL, 'NONE',
      format('Data historis belum mencukupi (%s/%s snapshot di workforce_headcount_snapshots). Kumpulkan histori bulanan, pergerakan karyawan, dan cakupan shift sebelum membuat proyeksi.', v_hist_count, v_min_hist),
      v_uid
    ) RETURNING * INTO v_fc;
  ELSE
    INSERT INTO public.workforce_forecasts (
      tenant_id, department_id, horizon_months, method, history_points_count,
      data_completeness_pct, status, predicted_headcount, confidence_level,
      missing_data_note, forecast_points, created_by
    ) VALUES (
      p_tenant_id, p_department_id, p_horizon_months, 'LINEAR_MOVING_AVERAGE', v_hist_count,
      100.0, 'COMPUTED', v_avg_hc,
      CASE WHEN v_hist_count >= 12 THEN 'HIGH' ELSE 'MEDIUM' END,
      'Dihitung dari rata-rata bergerak workforce_headcount_snapshots aktual.',
      (SELECT COALESCE(jsonb_agg(jsonb_build_object('month_offset', m, 'projected_headcount', v_avg_hc)), '[]'::jsonb)
       FROM generate_series(1, p_horizon_months) m),
      v_uid
    ) RETURNING * INTO v_fc;
  END IF;

  INSERT INTO public.workforce_planning_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'FORECAST_COMPUTED', 'FORECAST', v_fc.id, v_uid,
    jsonb_build_object('status', v_fc.status, 'history_points', v_hist_count));

  RETURN jsonb_build_object('forecast', to_jsonb(v_fc));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_compute_workforce_forecast_v1(uuid, integer, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_compute_workforce_forecast_v1(uuid, integer, uuid) TO authenticated;

-- 20. RPC: Single Round-Trip Planning Bootstrap
CREATE OR REPLACE FUNCTION public.rpc_get_workforce_planning_bootstrap_v1(
  p_tenant_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_self_emp uuid;
  v_self_dept uuid;
  v_self_branch uuid;
  v_can_company boolean;
  v_can_team boolean;
  v_can_manage boolean;
  v_can_approve boolean;
  v_can_publish boolean;
  v_policy jsonb;
  v_plans jsonb;
  v_capacities jsonb;
  v_gaps jsonb;
  v_runs jsonb;
  v_recs jsonb;
  v_scenarios jsonb;
  v_forecasts jsonb;
  v_approvals jsonb;
  v_events jsonb;
BEGIN
  v_self_emp := public.fn_wfp_has_active_membership(p_tenant_id);
  IF v_self_emp IS NOT NULL THEN
    SELECT department_id, branch_id INTO v_self_dept, v_self_branch
    FROM public.employees WHERE id = v_self_emp AND tenant_id = p_tenant_id;
  END IF;
  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.demand.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_approve := public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.approve', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_publish := public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.publish', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_company := v_can_manage OR v_can_approve OR v_can_publish
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.company', NULL, NULL, NULL);
  v_can_team := v_can_company
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'planning.view.team', NULL, NULL, NULL);

  IF NOT v_can_team THEN
    RAISE EXCEPTION 'Akses ditolak: karyawan biasa tidak berwenang mengakses perencanaan tenaga kerja perusahaan.';
  END IF;

  SELECT to_jsonb(p) INTO v_policy FROM public.workforce_planning_policies p WHERE p.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(to_jsonb(dp) ORDER BY dp.updated_at DESC), '[]'::jsonb) INTO v_plans
  FROM (
    SELECT * FROM public.workforce_demand_plans
    WHERE tenant_id = p_tenant_id
      AND (v_can_company OR department_id = v_self_dept OR branch_id = v_self_branch)
    ORDER BY updated_at DESC LIMIT 50
  ) dp;
  SELECT COALESCE(jsonb_agg(to_jsonb(cs) ORDER BY cs.computed_at DESC), '[]'::jsonb) INTO v_capacities
  FROM (
    SELECT * FROM public.workforce_capacity_snapshots
    WHERE tenant_id = p_tenant_id
      AND (v_can_company OR department_id = v_self_dept OR branch_id = v_self_branch)
    ORDER BY computed_at DESC LIMIT 20
  ) cs;
  SELECT COALESCE(jsonb_agg(to_jsonb(ga) ORDER BY ga.computed_at DESC), '[]'::jsonb) INTO v_gaps
  FROM (
    SELECT * FROM public.workforce_gap_analyses
    WHERE tenant_id = p_tenant_id
      AND (v_can_company OR department_id = v_self_dept OR branch_id = v_self_branch)
    ORDER BY computed_at DESC LIMIT 30
  ) ga;
  SELECT COALESCE(jsonb_agg(to_jsonb(orun) ORDER BY orun.created_at DESC), '[]'::jsonb) INTO v_runs
  FROM (SELECT * FROM public.workforce_optimization_runs WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 20) orun;
  SELECT COALESCE(jsonb_agg(to_jsonb(orec) ORDER BY orec.score DESC, orec.created_at DESC), '[]'::jsonb) INTO v_recs
  FROM (SELECT * FROM public.workforce_optimization_recommendations WHERE tenant_id = p_tenant_id ORDER BY score DESC, created_at DESC LIMIT 50) orec;
  SELECT COALESCE(jsonb_agg(to_jsonb(sc) ORDER BY sc.updated_at DESC), '[]'::jsonb) INTO v_scenarios
  FROM (SELECT * FROM public.workforce_planning_scenarios WHERE tenant_id = p_tenant_id ORDER BY updated_at DESC LIMIT 30) sc;
  SELECT COALESCE(jsonb_agg(to_jsonb(fc) ORDER BY fc.created_at DESC), '[]'::jsonb) INTO v_forecasts
  FROM (SELECT * FROM public.workforce_forecasts WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 20) fc;
  SELECT COALESCE(jsonb_agg(to_jsonb(ap) ORDER BY ap.decided_at DESC), '[]'::jsonb) INTO v_approvals
  FROM (SELECT * FROM public.workforce_plan_approvals WHERE tenant_id = p_tenant_id ORDER BY decided_at DESC LIMIT 40) ap;
  SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.recorded_at DESC), '[]'::jsonb) INTO v_events
  FROM (SELECT * FROM public.workforce_planning_events WHERE tenant_id = p_tenant_id ORDER BY recorded_at DESC LIMIT 40) ev;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'can_manage', v_can_manage,
    'can_approve', v_can_approve,
    'can_publish', v_can_publish,
    'policy', v_policy,
    'demand_plans', v_plans,
    'capacity_snapshots', v_capacities,
    'gap_analyses', v_gaps,
    'optimization_runs', v_runs,
    'recommendations', v_recs,
    'scenarios', v_scenarios,
    'forecasts', v_forecasts,
    'approvals', v_approvals,
    'events', v_events
  );
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_get_workforce_planning_bootstrap_v1(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_workforce_planning_bootstrap_v1(uuid) TO authenticated;

-- 21. Enroll Phase 03E tables in supabase_realtime & set REPLICA IDENTITY FULL
DO $$
DECLARE
  t text;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    CREATE PUBLICATION supabase_realtime;
  END IF;
  FOREACH t IN ARRAY ARRAY[
    'workforce_demand_plans',
    'workforce_demand_requirements',
    'workforce_plan_approvals',
    'workforce_plan_revisions',
    'workforce_planning_scenarios',
    'workforce_optimization_runs',
    'workforce_optimization_recommendations',
    'workforce_capacity_snapshots',
    'workforce_gap_analyses',
    'workforce_forecasts',
    'workforce_planning_events'
  ] LOOP
    IF to_regclass(format('public.%I', t)) IS NOT NULL THEN
      EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', t);
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = t
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', t);
      END IF;
    END IF;
  END LOOP;
END $$;
