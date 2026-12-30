-- =============================================================================
-- NexHR Migration: Phase 02F — Enterprise Overtime & Compensation Management
-- Date: 2026-12-30
-- Strictly additive & idempotent extension on top of:
--   UI-01F (employees, branches, departments, notifications),
--   UI-05  (payroll_periods, salary_profiles),
--   09D    (workflow_definitions, workflow_delegations),
--   Phase 01A/01B (memberships.user_id, is_active, lifecycle_state, status, scope_type, expires_at),
--   Phase 02A–02E & Smart Geofencing (attendance_records, shifts, work_locations, attendance_location_events).
--
-- Security & Legal Guarantees:
--   - RLS enabled on every table; zero policies granted to anon; direct writes blocked (WITH CHECK (false)).
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon.
--   - Optimistic version lock + FOR UPDATE prevents concurrent double approval & duplicate payroll export.
--   - Strict self-approval block enforced server-side.
--   - Unverified legal rules (legal_verification_status = 'NEEDS_CONFIGURATION') NEVER produce fabricated pay.
--   - All official timestamps come from server now() / verified attendance records.
-- =============================================================================

-- 1. Seed canonical Phase 02F permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('overtime.request.own', 'overtime', 'Ajukan, lihat, dan batalkan lembur pribadi', FALSE),
  ('overtime.read.own', 'overtime', 'Lihat riwayat dan kompensasi lembur pribadi', TRUE),
  ('overtime.view.team', 'overtime', 'Lihat pengajuan dan ringkasan lembur tim sesuai cakupan organisasi', TRUE),
  ('overtime.approve', 'overtime', 'Setujui atau tolak pengajuan lembur sesuai alur dan kewenangan', TRUE),
  ('overtime.verify', 'overtime', 'Verifikasi jam lembur aktual dan keterkaitan absensi/geofence', TRUE),
  ('overtime.rules.manage', 'overtime', 'Kelola versi aturan perhitungan lembur dan status verifikasi hukum', TRUE),
  ('overtime.budget.manage', 'overtime', 'Kelola kuota dan anggaran lembur perusahaan/cabang/departemen', TRUE),
  ('overtime.payroll.export', 'overtime', 'Ekspor, rekonsiliasi, dan adjustment lembur terverifikasi ke payroll', TRUE),
  ('overtime.compensation.read', 'overtime', 'Lihat estimasi dan nilai kompensasi lembur karyawan', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Versioned Overtime Calculation Rules (PP 35/2021 verified baseline + configurable company rules)
CREATE TABLE IF NOT EXISTS public.overtime_calculation_rules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  rule_code text NOT NULL,
  rule_version text NOT NULL,
  rule_name text NOT NULL,
  effective_date date NOT NULL,
  expiration_date date NULL,
  work_system text NOT NULL DEFAULT 'FIVE_DAY'
    CHECK (work_system IN ('FIVE_DAY', 'SIX_DAY', 'SHIFT_FLEXIBLE', 'CUSTOM')),
  workday_type text NOT NULL
    CHECK (workday_type IN ('WORKDAY', 'REST_DAY_5_DAYS', 'REST_DAY_6_DAYS', 'PUBLIC_HOLIDAY')),
  legal_basis text NOT NULL,
  legal_verification_status text NOT NULL DEFAULT 'NEEDS_CONFIGURATION'
    CHECK (legal_verification_status IN ('VERIFIED', 'NEEDS_CONFIGURATION')),
  hourly_wage_divisor numeric(10,4) NOT NULL DEFAULT 173 CHECK (hourly_wage_divisor > 0),
  wage_components jsonb NOT NULL DEFAULT '["BASIC_SALARY","FIXED_ALLOWANCE"]'::jsonb,
  multiplier_tiers jsonb NOT NULL DEFAULT '[]'::jsonb,
  rounding_policy text NOT NULL DEFAULT 'EXACT_MINUTE'
    CHECK (rounding_policy IN ('EXACT_MINUTE', 'FLOOR_15_MIN', 'NEAREST_15_MIN', 'CEIL_15_MIN', 'FLOOR_30_MIN')),
  statutory_daily_max_minutes integer NOT NULL DEFAULT 240 CHECK (statutory_daily_max_minutes > 0),
  statutory_weekly_max_minutes integer NOT NULL DEFAULT 1080 CHECK (statutory_weekly_max_minutes > 0),
  company_daily_max_minutes integer NULL CHECK (company_daily_max_minutes IS NULL OR company_daily_max_minutes > 0),
  company_monthly_max_minutes integer NULL CHECK (company_monthly_max_minutes IS NULL OR company_monthly_max_minutes > 0),
  requires_approval boolean NOT NULL DEFAULT true,
  is_active boolean NOT NULL DEFAULT true,
  verified_by_user_id uuid NULL REFERENCES auth.users(id),
  verified_at timestamptz NULL,
  created_by_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, rule_code, rule_version),
  CHECK (expiration_date IS NULL OR expiration_date >= effective_date)
);

-- 3. Configurable Multi-Level Overtime Approval Workflow Configuration
CREATE TABLE IF NOT EXISTS public.overtime_approval_configs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  config_name text NOT NULL,
  min_minutes_threshold integer NOT NULL DEFAULT 0 CHECK (min_minutes_threshold >= 0),
  approval_levels jsonb NOT NULL DEFAULT '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb,
  allow_delegation boolean NOT NULL DEFAULT true,
  is_active boolean NOT NULL DEFAULT true,
  priority integer NOT NULL DEFAULT 0,
  updated_by_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Overtime Limit & Budget Configuration (Statutory vs Internal vs Budget)
CREATE TABLE IF NOT EXISTS public.overtime_budgets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  scope_type text NOT NULL CHECK (scope_type IN ('COMPANY', 'BRANCH', 'DEPARTMENT')),
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  period_month text NOT NULL CHECK (period_month ~ '^\d{4}-\d{2}$'),
  budget_amount_idr numeric(18,2) NOT NULL DEFAULT 0 CHECK (budget_amount_idr >= 0),
  max_hours_quota numeric(10,2) NOT NULL DEFAULT 0 CHECK (max_hours_quota >= 0),
  alert_threshold_percent integer NOT NULL DEFAULT 80 CHECK (alert_threshold_percent BETWEEN 1 AND 100),
  block_on_budget_exceeded boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  updated_by_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Overtime Requests Master Table (upgrades existing UI-02 public.overtime_requests additively)
CREATE TABLE IF NOT EXISTS public.overtime_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  team_id uuid NULL,
  company_id uuid NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  work_date date NOT NULL,
  duration_minutes integer NULL,
  planned_start_at timestamptz NULL,
  planned_end_at timestamptz NULL,
  estimated_minutes integer NULL,
  approved_minutes integer NULL,
  overtime_type text NOT NULL DEFAULT 'PLANNED',
  workday_type text NOT NULL DEFAULT 'WORKDAY',
  work_system text NOT NULL DEFAULT 'FIVE_DAY',
  reason text NOT NULL,
  project_code text NULL,
  status text NOT NULL DEFAULT 'SUBMITTED',
  current_approval_level integer NOT NULL DEFAULT 1,
  required_approval_levels jsonb NOT NULL DEFAULT '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb,
  last_approver_user_id uuid NULL REFERENCES auth.users(id),
  rejection_reason text NOT NULL DEFAULT '',
  requires_geofence boolean NOT NULL DEFAULT false,
  revision_number integer NOT NULL DEFAULT 1,
  version integer NOT NULL DEFAULT 1,
  idempotency_key text NULL,
  created_by_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- Add missing Phase 02F columns when UI-02 created public.overtime_requests earlier
ALTER TABLE public.overtime_requests
  ADD COLUMN IF NOT EXISTS team_id uuid NULL,
  ADD COLUMN IF NOT EXISTS company_id uuid NULL,
  ADD COLUMN IF NOT EXISTS branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS duration_minutes integer NULL,
  ADD COLUMN IF NOT EXISTS planned_start_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS planned_end_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS estimated_minutes integer NULL,
  ADD COLUMN IF NOT EXISTS approved_minutes integer NULL,
  ADD COLUMN IF NOT EXISTS overtime_type text NOT NULL DEFAULT 'PLANNED',
  ADD COLUMN IF NOT EXISTS workday_type text NOT NULL DEFAULT 'WORKDAY',
  ADD COLUMN IF NOT EXISTS work_system text NOT NULL DEFAULT 'FIVE_DAY',
  ADD COLUMN IF NOT EXISTS project_code text NULL,
  ADD COLUMN IF NOT EXISTS current_approval_level integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS required_approval_levels jsonb NOT NULL DEFAULT '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb,
  ADD COLUMN IF NOT EXISTS last_approver_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS rejection_reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS requires_geofence boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS created_by_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

-- Relax legacy NOT NULL on UI-02-only columns & backfill Phase 02F fields for existing rows
ALTER TABLE public.overtime_requests ALTER COLUMN team_id DROP NOT NULL;
ALTER TABLE public.overtime_requests ALTER COLUMN duration_minutes DROP NOT NULL;

UPDATE public.overtime_requests r
SET estimated_minutes = r.duration_minutes
WHERE r.estimated_minutes IS NULL AND r.duration_minutes IS NOT NULL;

UPDATE public.overtime_requests r
SET branch_id = COALESCE(r.branch_id, e.branch_id),
    department_id = COALESCE(r.department_id, e.department_id)
FROM public.employees e
WHERE e.id = r.employee_id AND e.tenant_id = r.tenant_id
  AND (r.branch_id IS NULL OR r.department_id IS NULL);

-- Replace legacy UI-02 CHECK constraints idempotently (preserve PENDING & ACTION_REQUIRED for UI-02)
DO $$
DECLARE
  v_con record;
BEGIN
  FOR v_con IN
    SELECT c.conname
    FROM pg_constraint c
    JOIN pg_class t ON t.oid = c.conrelid
    JOIN pg_namespace n ON n.oid = t.relnamespace
    WHERE n.nspname = 'public'
      AND t.relname = 'overtime_requests'
      AND c.contype = 'c'
      AND (
        pg_get_constraintdef(c.oid) ILIKE '%status%'
        OR pg_get_constraintdef(c.oid) ILIKE '%duration_minutes%'
        OR c.conname IN (
          'ot_req_estimated_minutes_chk',
          'ot_req_approved_minutes_chk',
          'ot_req_overtime_type_chk',
          'ot_req_workday_type_chk',
          'ot_req_work_system_chk',
          'ot_req_approval_level_chk',
          'ot_req_revision_chk',
          'ot_req_version_chk',
          'ot_req_planned_window_chk'
        )
      )
  LOOP
    EXECUTE format('ALTER TABLE public.overtime_requests DROP CONSTRAINT IF EXISTS %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE public.overtime_requests
  ADD CONSTRAINT ot_req_status_chk CHECK (status IN (
    'PENDING', 'ACTION_REQUIRED',
    'DRAFT', 'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED',
    'CANCELLED', 'IN_PROGRESS', 'COMPLETED', 'PENDING_VERIFICATION', 'VERIFIED'
  )),
  ADD CONSTRAINT ot_req_duration_minutes_chk CHECK (duration_minutes IS NULL OR duration_minutes > 0),
  ADD CONSTRAINT ot_req_estimated_minutes_chk CHECK (estimated_minutes IS NULL OR estimated_minutes > 0),
  ADD CONSTRAINT ot_req_approved_minutes_chk CHECK (approved_minutes IS NULL OR approved_minutes >= 0),
  ADD CONSTRAINT ot_req_overtime_type_chk CHECK (overtime_type IN ('PLANNED', 'UNPLANNED', 'EMERGENCY', 'WEEKEND', 'PUBLIC_HOLIDAY')),
  ADD CONSTRAINT ot_req_workday_type_chk CHECK (workday_type IN ('WORKDAY', 'REST_DAY_5_DAYS', 'REST_DAY_6_DAYS', 'PUBLIC_HOLIDAY')),
  ADD CONSTRAINT ot_req_work_system_chk CHECK (work_system IN ('FIVE_DAY', 'SIX_DAY', 'SHIFT_FLEXIBLE', 'CUSTOM')),
  ADD CONSTRAINT ot_req_approval_level_chk CHECK (current_approval_level >= 1),
  ADD CONSTRAINT ot_req_revision_chk CHECK (revision_number >= 1),
  ADD CONSTRAINT ot_req_version_chk CHECK (version >= 1),
  ADD CONSTRAINT ot_req_planned_window_chk CHECK (planned_start_at IS NULL OR planned_end_at IS NULL OR planned_end_at > planned_start_at);

CREATE UNIQUE INDEX IF NOT EXISTS uq_ot_requests_tenant_idempotency
  ON public.overtime_requests (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

-- 6. Overtime Execution & Verification Records (Actual vs Requested vs Approved vs Payable)
CREATE TABLE IF NOT EXISTS public.overtime_execution_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  overtime_request_id uuid NOT NULL REFERENCES public.overtime_requests(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  actual_start_at timestamptz NULL,
  actual_end_at timestamptz NULL,
  break_minutes integer NOT NULL DEFAULT 0 CHECK (break_minutes >= 0),
  normal_overlap_deducted_minutes integer NOT NULL DEFAULT 0 CHECK (normal_overlap_deducted_minutes >= 0),
  actual_minutes integer NOT NULL DEFAULT 0 CHECK (actual_minutes >= 0),
  verified_minutes integer NOT NULL DEFAULT 0 CHECK (verified_minutes >= 0),
  payable_minutes integer NOT NULL DEFAULT 0 CHECK (payable_minutes >= 0),
  crosses_midnight boolean NOT NULL DEFAULT false,
  is_rest_day boolean NOT NULL DEFAULT false,
  is_public_holiday boolean NOT NULL DEFAULT false,
  start_location_event_id uuid NULL REFERENCES public.attendance_location_events(id) ON DELETE SET NULL,
  end_location_event_id uuid NULL REFERENCES public.attendance_location_events(id) ON DELETE SET NULL,
  geofence_verified boolean NOT NULL DEFAULT false,
  attendance_matched boolean NOT NULL DEFAULT false,
  verification_status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (verification_status IN ('PENDING_VERIFICATION', 'VERIFIED', 'REJECTED', 'CORRECTION_REQUIRED')),
  correction_reason text NULL,
  verified_by_user_id uuid NULL REFERENCES auth.users(id),
  verified_at timestamptz NULL,
  server_recorded_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, overtime_request_id),
  CHECK (actual_end_at IS NULL OR actual_start_at IS NULL OR actual_end_at >= actual_start_at)
);

-- 7. Immutable Overtime Approval History Ledger
CREATE TABLE IF NOT EXISTS public.overtime_approval_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  overtime_request_id uuid NOT NULL REFERENCES public.overtime_requests(id) ON DELETE CASCADE,
  level_no integer NOT NULL CHECK (level_no >= 1),
  approver_user_id uuid NOT NULL REFERENCES auth.users(id),
  approver_role text NOT NULL,
  delegated_from_user_id uuid NULL REFERENCES auth.users(id),
  decision text NOT NULL CHECK (decision IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'CANCELLED', 'RESUBMITTED', 'VERIFIED', 'HR_OVERRIDE')),
  previous_status text NOT NULL,
  new_status text NOT NULL,
  comment text NOT NULL DEFAULT '',
  decided_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Auditable & Reproducible Overtime Calculation Results
CREATE TABLE IF NOT EXISTS public.overtime_calculation_results (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  overtime_request_id uuid NOT NULL REFERENCES public.overtime_requests(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  rule_id uuid NULL REFERENCES public.overtime_calculation_rules(id) ON DELETE SET NULL,
  rule_version text NOT NULL,
  calculation_status text NOT NULL
    CHECK (calculation_status IN ('VERIFIED', 'NEEDS_CONFIGURATION')),
  workday_classification text NOT NULL,
  work_system text NOT NULL,
  base_wage_reference numeric(18,2) NULL,
  applicable_wage_components jsonb NOT NULL DEFAULT '[]'::jsonb,
  hourly_rate_idr numeric(18,6) NULL,
  overtime_hours numeric(10,4) NOT NULL DEFAULT 0 CHECK (overtime_hours >= 0),
  total_multiplier numeric(12,6) NOT NULL DEFAULT 0 CHECK (total_multiplier >= 0),
  stages jsonb NOT NULL DEFAULT '[]'::jsonb,
  rounding_policy text NOT NULL DEFAULT 'EXACT_MINUTE',
  final_compensation_idr numeric(18,2) NULL,
  legal_basis_note text NOT NULL,
  is_final boolean NOT NULL DEFAULT false,
  computed_by_user_id uuid NULL REFERENCES auth.users(id),
  computed_at timestamptz NOT NULL DEFAULT now()
);

-- 9. Payroll Integration References (links to existing UI-05 payroll_periods; no duplicate payroll engine)
CREATE TABLE IF NOT EXISTS public.overtime_payroll_references (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  overtime_request_id uuid NOT NULL REFERENCES public.overtime_requests(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  payroll_period_id uuid NULL REFERENCES public.payroll_periods(id) ON DELETE SET NULL,
  calculation_result_id uuid NULL REFERENCES public.overtime_calculation_results(id) ON DELETE SET NULL,
  adjustment_seq integer NOT NULL DEFAULT 0 CHECK (adjustment_seq >= 0),
  payroll_status text NOT NULL DEFAULT 'PENDING_PAYROLL'
    CHECK (payroll_status IN ('PENDING_PAYROLL', 'READY_FOR_PAYROLL', 'EXPORTED', 'RECONCILED', 'ADJUSTED')),
  verified_compensation_idr numeric(18,2) NOT NULL CHECK (verified_compensation_idr >= 0),
  adjustment_reason text NULL,
  idempotency_key text NOT NULL,
  exported_by_user_id uuid NULL REFERENCES auth.users(id),
  exported_at timestamptz NULL,
  reconciled_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, overtime_request_id, adjustment_seq),
  UNIQUE (tenant_id, idempotency_key)
);

-- 10. Immutable Overtime Audit Logs
CREATE TABLE IF NOT EXISTS public.overtime_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  overtime_request_id uuid NULL REFERENCES public.overtime_requests(id) ON DELETE SET NULL,
  action text NOT NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  actor_role text NOT NULL,
  summary text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 11. Performance Indexes (non-destructive, idempotent)
CREATE INDEX IF NOT EXISTS idx_ot_requests_tenant_date_status
  ON public.overtime_requests (tenant_id, work_date DESC, status);
CREATE INDEX IF NOT EXISTS idx_ot_requests_emp_date
  ON public.overtime_requests (tenant_id, employee_id, work_date DESC);
CREATE INDEX IF NOT EXISTS idx_ot_requests_dept_branch
  ON public.overtime_requests (tenant_id, department_id, branch_id);
CREATE INDEX IF NOT EXISTS idx_ot_exec_request
  ON public.overtime_execution_records (tenant_id, overtime_request_id);
CREATE INDEX IF NOT EXISTS idx_ot_approval_hist_req
  ON public.overtime_approval_history (tenant_id, overtime_request_id, decided_at DESC);
CREATE INDEX IF NOT EXISTS idx_ot_calc_req
  ON public.overtime_calculation_results (tenant_id, overtime_request_id, computed_at DESC);
CREATE INDEX IF NOT EXISTS idx_ot_payroll_status_period
  ON public.overtime_payroll_references (tenant_id, payroll_status, payroll_period_id);
CREATE INDEX IF NOT EXISTS idx_ot_audit_tenant_time
  ON public.overtime_audit_logs (tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_ot_rules_lookup
  ON public.overtime_calculation_rules (tenant_id, workday_type, work_system, is_active, effective_date DESC);

-- 12. Enable RLS & Zero Direct Client Writes on All Phase 02F Tables
DO $$
DECLARE
  v_tbl text;
BEGIN
  FOREACH v_tbl IN ARRAY ARRAY[
    'overtime_calculation_rules',
    'overtime_approval_configs',
    'overtime_budgets',
    'overtime_requests',
    'overtime_execution_records',
    'overtime_approval_history',
    'overtime_calculation_results',
    'overtime_payroll_references',
    'overtime_audit_logs'
  ]
  LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_deny_insert', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', v_tbl || '_deny_insert', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_deny_update', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', v_tbl || '_deny_update', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_deny_delete', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR DELETE TO authenticated USING (false)', v_tbl || '_deny_delete', v_tbl);
  END LOOP;
END $$;

-- Read policies strictly tenant-isolated (zero anon access)
DROP POLICY IF EXISTS ot_requests_select_scoped ON public.overtime_requests;
CREATE POLICY ot_requests_select_scoped ON public.overtime_requests
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_requests.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = overtime_requests.employee_id
          OR public.rpc_check_tenant_permission_v2(
            overtime_requests.tenant_id, 'overtime.view.team',
            overtime_requests.branch_id, overtime_requests.department_id, overtime_requests.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS ot_rules_select_tenant ON public.overtime_calculation_rules;
CREATE POLICY ot_rules_select_tenant ON public.overtime_calculation_rules
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_calculation_rules.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS ot_exec_select_scoped ON public.overtime_execution_records;
CREATE POLICY ot_exec_select_scoped ON public.overtime_execution_records
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_execution_records.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = overtime_execution_records.employee_id
          OR public.rpc_check_tenant_permission_v2(
            overtime_execution_records.tenant_id, 'overtime.view.team',
            NULL, NULL, overtime_execution_records.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS ot_calc_select_scoped ON public.overtime_calculation_results;
CREATE POLICY ot_calc_select_scoped ON public.overtime_calculation_results
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_calculation_results.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = overtime_calculation_results.employee_id
          OR public.rpc_check_tenant_permission_v2(
            overtime_calculation_results.tenant_id, 'overtime.compensation.read',
            NULL, NULL, overtime_calculation_results.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS ot_hist_select_scoped ON public.overtime_approval_history;
CREATE POLICY ot_hist_select_scoped ON public.overtime_approval_history
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.overtime_requests r
      WHERE r.id = overtime_approval_history.overtime_request_id
        AND r.tenant_id = overtime_approval_history.tenant_id
    )
  );

DROP POLICY IF EXISTS ot_budgets_select_mgr ON public.overtime_budgets;
CREATE POLICY ot_budgets_select_mgr ON public.overtime_budgets
  FOR SELECT TO authenticated
  USING (
    public.rpc_check_tenant_permission_v2(overtime_budgets.tenant_id, 'overtime.budget.manage', overtime_budgets.branch_id, overtime_budgets.department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(overtime_budgets.tenant_id, 'overtime.view.team', overtime_budgets.branch_id, overtime_budgets.department_id, NULL)
  );

DROP POLICY IF EXISTS ot_configs_select_tenant ON public.overtime_approval_configs;
CREATE POLICY ot_configs_select_tenant ON public.overtime_approval_configs
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_approval_configs.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    )
  );

DROP POLICY IF EXISTS ot_payroll_ref_select_scoped ON public.overtime_payroll_references;
CREATE POLICY ot_payroll_ref_select_scoped ON public.overtime_payroll_references
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = overtime_payroll_references.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (
          m.employee_id = overtime_payroll_references.employee_id
          OR public.rpc_check_tenant_permission_v2(overtime_payroll_references.tenant_id, 'overtime.payroll.export', NULL, NULL, overtime_payroll_references.employee_id)
        )
    )
  );

DROP POLICY IF EXISTS ot_audit_select_hr ON public.overtime_audit_logs;
CREATE POLICY ot_audit_select_hr ON public.overtime_audit_logs
  FOR SELECT TO authenticated
  USING (
    public.rpc_check_tenant_permission_v2(overtime_audit_logs.tenant_id, 'overtime.rules.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(overtime_audit_logs.tenant_id, 'overtime.payroll.export', NULL, NULL, NULL)
  );

-- 13. RPC: Submit Overtime Request (Idempotent, Org-Scoped, Configurable Workflow Levels)
CREATE OR REPLACE FUNCTION public.rpc_submit_overtime_request(
  p_tenant_id uuid,
  p_work_date date,
  p_planned_start_at timestamptz,
  p_planned_end_at timestamptz,
  p_overtime_type text,
  p_workday_type text DEFAULT 'WORKDAY',
  p_work_system text DEFAULT 'FIVE_DAY',
  p_reason text DEFAULT '',
  p_project_code text DEFAULT NULL,
  p_shift_id uuid DEFAULT NULL,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_emp record;
  v_existing record;
  v_est_min integer;
  v_levels jsonb := '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb;
  v_req record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;
  IF p_idempotency_key IS NULL OR trim(p_idempotency_key) = '' THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;
  IF p_planned_end_at <= p_planned_start_at THEN
    RAISE EXCEPTION 'Waktu selesai lembur harus setelah waktu mulai.';
  END IF;
  IF trim(COALESCE(p_reason, '')) = '' THEN
    RAISE EXCEPTION 'Alasan lembur wajib diisi.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan tenant atau profil karyawan tidak valid.';
  END IF;

  SELECT r.* INTO v_existing
  FROM public.overtime_requests r
  WHERE r.tenant_id = p_tenant_id AND r.idempotency_key = p_idempotency_key
  LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('request', to_jsonb(v_existing), 'idempotent_replay', true);
  END IF;

  SELECT e.* INTO v_emp
  FROM public.employees e
  WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Data karyawan tidak ditemukan.';
  END IF;

  v_est_min := GREATEST(1, FLOOR(EXTRACT(EPOCH FROM (p_planned_end_at - p_planned_start_at)) / 60)::integer);

  SELECT c.approval_levels INTO v_levels
  FROM public.overtime_approval_configs c
  WHERE c.tenant_id = p_tenant_id AND c.is_active = true
    AND (c.department_id IS NULL OR c.department_id = v_emp.department_id)
    AND (c.branch_id IS NULL OR c.branch_id = v_emp.branch_id)
    AND v_est_min >= c.min_minutes_threshold
  ORDER BY (c.department_id IS NOT NULL) DESC, (c.branch_id IS NOT NULL) DESC, c.priority DESC, c.min_minutes_threshold DESC
  LIMIT 1;
  IF v_levels IS NULL OR jsonb_array_length(v_levels) = 0 THEN
    v_levels := '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb;
  END IF;

  INSERT INTO public.overtime_requests (
    tenant_id, team_id, employee_id, branch_id, department_id, shift_id,
    work_date, duration_minutes, planned_start_at, planned_end_at, estimated_minutes,
    overtime_type, workday_type, work_system, reason, project_code,
    status, current_approval_level, required_approval_levels,
    idempotency_key, created_by_user_id
  ) VALUES (
    p_tenant_id, COALESCE(v_emp.department_id, v_emp.branch_id, p_tenant_id), v_emp.id, v_emp.branch_id, v_emp.department_id, p_shift_id,
    p_work_date, v_est_min, p_planned_start_at, p_planned_end_at, v_est_min,
    p_overtime_type, p_workday_type, p_work_system, trim(p_reason), NULLIF(trim(COALESCE(p_project_code, '')), ''),
    'PENDING_APPROVAL', 1, v_levels,
    p_idempotency_key, v_uid
  ) RETURNING * INTO v_req;

  INSERT INTO public.overtime_approval_history (
    tenant_id, overtime_request_id, level_no, approver_user_id, approver_role,
    decision, previous_status, new_status, comment
  ) VALUES (
    p_tenant_id, v_req.id, 1, v_uid, 'EMPLOYEE',
    'SUBMITTED', 'DRAFT', 'PENDING_APPROVAL', trim(p_reason)
  );

  INSERT INTO public.overtime_audit_logs (
    tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id, v_req.id, 'OVERTIME_SUBMITTED', v_uid, 'EMPLOYEE',
    'Pengajuan lembur diajukan untuk ' || p_work_date::text || ' (' || v_est_min || ' menit).'
  );

  INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
  VALUES (
    p_tenant_id, v_emp.id, 'ATTENDANCE',
    'Pengajuan Lembur Terkirim',
    'Pengajuan lembur pada ' || p_work_date::text || ' menunggu persetujuan level 1.',
    'ATTENDANCE_OVERVIEW', v_req.id::text
  );

  RETURN jsonb_build_object('request', to_jsonb(v_req), 'idempotent_replay', false);
END;
$$;

-- 14. RPC: Decide Overtime Request (FOR UPDATE lock + Optimistic Version + Strict Self-Approval Block)
CREATE OR REPLACE FUNCTION public.rpc_decide_overtime_request(
  p_tenant_id uuid,
  p_request_id uuid,
  p_decision text,
  p_expected_version integer,
  p_comment text DEFAULT '',
  p_approved_minutes integer DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_total_levels integer;
  v_new_status text;
  v_new_level integer;
  v_new_approved_min integer;
  v_emp record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;
  IF p_decision NOT IN ('APPROVED', 'REJECTED') THEN
    RAISE EXCEPTION 'Keputusan tidak valid.';
  END IF;

  SELECT * INTO v_req
  FROM public.overtime_requests
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur tidak ditemukan.';
  END IF;

  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah. Muat ulang dan coba kembali.';
  END IF;

  IF v_req.status NOT IN ('SUBMITTED', 'PENDING_APPROVAL') THEN
    RAISE EXCEPTION 'Status pengajuan (%) tidak dapat diputuskan.', v_req.status;
  END IF;

  IF v_req.created_by_user_id = v_uid THEN
    RAISE EXCEPTION 'Self-approval dilarang: karyawan tidak dapat menyetujui atau menolak pengajuannya sendiri.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF FOUND AND v_emp.auth_user_id = v_uid THEN
    RAISE EXCEPTION 'Self-approval dilarang: pemilik lembur tidak boleh memproses pengajuannya sendiri.';
  END IF;

  IF NOT public.rpc_check_tenant_permission_v2(
    p_tenant_id, 'overtime.approve', v_req.branch_id, v_req.department_id, v_req.employee_id
  ) THEN
    RAISE EXCEPTION 'Anda tidak memiliki kewenangan menyetujui lembur pada cakupan organisasi ini.';
  END IF;

  IF p_decision = 'REJECTED' AND trim(COALESCE(p_comment, '')) = '' THEN
    RAISE EXCEPTION 'Alasan penolakan wajib diisi.';
  END IF;

  v_total_levels := GREATEST(1, jsonb_array_length(v_req.required_approval_levels));
  IF p_decision = 'REJECTED' THEN
    v_new_status := 'REJECTED';
    v_new_level := v_req.current_approval_level;
    v_new_approved_min := 0;
  ELSIF v_req.current_approval_level < v_total_levels THEN
    v_new_status := 'PENDING_APPROVAL';
    v_new_level := v_req.current_approval_level + 1;
    v_new_approved_min := COALESCE(p_approved_minutes, v_req.approved_minutes, v_req.estimated_minutes);
  ELSE
    v_new_status := 'APPROVED';
    v_new_level := v_req.current_approval_level;
    v_new_approved_min := COALESCE(p_approved_minutes, v_req.approved_minutes, v_req.estimated_minutes);
  END IF;

  UPDATE public.overtime_requests
  SET status = v_new_status,
      current_approval_level = v_new_level,
      approved_minutes = v_new_approved_min,
      last_approver_user_id = v_uid,
      rejection_reason = CASE WHEN p_decision = 'REJECTED' THEN trim(p_comment) ELSE rejection_reason END,
      version = version + 1,
      updated_at = now()
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_req;

  INSERT INTO public.overtime_approval_history (
    tenant_id, overtime_request_id, level_no, approver_user_id, approver_role,
    decision, previous_status, new_status, comment
  ) VALUES (
    p_tenant_id, v_req.id, v_new_level, v_uid, 'AUTHORIZED_APPROVER',
    p_decision, 'PENDING_APPROVAL', v_new_status, trim(COALESCE(p_comment, ''))
  );

  INSERT INTO public.overtime_audit_logs (
    tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id, v_req.id, 'OVERTIME_' || p_decision, v_uid, 'AUTHORIZED_APPROVER',
    'Keputusan lembur: ' || v_new_status || ' (level ' || v_new_level || '/' || v_total_levels || ').'
  );

  INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
  VALUES (
    p_tenant_id, v_req.employee_id, 'ATTENDANCE',
    CASE WHEN v_new_status = 'APPROVED' THEN 'Lembur Disetujui' WHEN v_new_status = 'REJECTED' THEN 'Lembur Ditolak' ELSE 'Persetujuan Tahap Lanjutan' END,
    'Status pengajuan lembur ' || v_req.work_date::text || ' diperbarui menjadi ' || v_new_status || '.',
    'ATTENDANCE_OVERVIEW', v_req.id::text
  );

  RETURN jsonb_build_object('request', to_jsonb(v_req));
END;
$$;

-- 15. RPC: Export Verified Overtime to Payroll (Duplicate-Proof, References UI-05 payroll_periods)
CREATE OR REPLACE FUNCTION public.rpc_export_overtime_to_payroll(
  p_tenant_id uuid,
  p_request_id uuid,
  p_payroll_period_id uuid,
  p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_calc record;
  v_period record;
  v_existing record;
  v_ref record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'overtime.payroll.export', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Tidak memiliki izin ekspor lembur ke payroll.';
  END IF;

  SELECT * INTO v_existing
  FROM public.overtime_payroll_references
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('payroll_reference', to_jsonb(v_existing), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_req FROM public.overtime_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND OR v_req.status <> 'VERIFIED' THEN
    RAISE EXCEPTION 'Hanya lembur berstatus VERIFIED yang dapat masuk payroll.';
  END IF;

  SELECT * INTO v_period FROM public.payroll_periods WHERE id = p_payroll_period_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT FOUND OR v_period.is_locked THEN
    RAISE EXCEPTION 'Periode payroll tidak valid atau sudah terkunci.';
  END IF;

  SELECT * INTO v_calc
  FROM public.overtime_calculation_results
  WHERE tenant_id = p_tenant_id AND overtime_request_id = p_request_id
  ORDER BY computed_at DESC
  LIMIT 1;
  IF NOT FOUND OR v_calc.calculation_status <> 'VERIFIED' OR v_calc.final_compensation_idr IS NULL THEN
    RAISE EXCEPTION 'Hasil kalkulasi lembur masih NEEDS CONFIGURATION atau belum terverifikasi.';
  END IF;

  INSERT INTO public.overtime_payroll_references (
    tenant_id, overtime_request_id, employee_id, payroll_period_id, calculation_result_id,
    adjustment_seq, payroll_status, verified_compensation_idr, idempotency_key,
    exported_by_user_id, exported_at
  ) VALUES (
    p_tenant_id, p_request_id, v_req.employee_id, p_payroll_period_id, v_calc.id,
    0, 'EXPORTED', v_calc.final_compensation_idr, p_idempotency_key,
    v_uid, now()
  )
  ON CONFLICT (tenant_id, overtime_request_id, adjustment_seq) DO NOTHING
  RETURNING * INTO v_ref;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Item lembur ini sudah diekspor ke payroll sebelumnya (duplicate prevented).';
  END IF;

  INSERT INTO public.overtime_audit_logs (
    tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id, p_request_id, 'OVERTIME_EXPORTED_PAYROLL', v_uid, 'PAYROLL_ADMIN',
    'Diekspor ke periode payroll ' || v_period.name || ' sejumlah Rp ' || v_calc.final_compensation_idr::text || '.'
  );

  RETURN jsonb_build_object('payroll_reference', to_jsonb(v_ref), 'idempotent_replay', false);
END;
$$;

-- 16. RPC: Cancel Overtime Request (owner or authorized HR, optimistic version lock, audit & notification)
CREATE OR REPLACE FUNCTION public.rpc_cancel_overtime_request(
  p_tenant_id uuid,
  p_request_id uuid,
  p_expected_version integer,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_emp record;
  v_is_owner boolean := false;
  v_prev_status text;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;

  SELECT * INTO v_req
  FROM public.overtime_requests
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur tidak ditemukan.';
  END IF;

  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah.';
  END IF;

  IF v_req.status NOT IN ('DRAFT', 'SUBMITTED', 'PENDING_APPROVAL', 'APPROVED') THEN
    RAISE EXCEPTION 'Pengajuan berstatus % tidak dapat dibatalkan.', v_req.status;
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  v_is_owner := (v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid);

  IF NOT v_is_owner AND NOT public.rpc_check_tenant_permission_v2(
    p_tenant_id, 'overtime.approve', v_req.branch_id, v_req.department_id, v_req.employee_id
  ) THEN
    RAISE EXCEPTION 'Anda tidak memiliki izin membatalkan pengajuan lembur ini.';
  END IF;

  v_prev_status := v_req.status;
  UPDATE public.overtime_requests
  SET status = 'CANCELLED',
      rejection_reason = COALESCE(NULLIF(trim(p_reason), ''), 'Dibatalkan oleh pengguna.'),
      version = version + 1,
      updated_at = now()
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_req;

  INSERT INTO public.overtime_approval_history (
    tenant_id, overtime_request_id, level_no, approver_user_id, approver_role,
    decision, previous_status, new_status, comment
  ) VALUES (
    p_tenant_id, v_req.id, v_req.current_approval_level, v_uid,
    CASE WHEN v_is_owner THEN 'EMPLOYEE' ELSE 'AUTHORIZED_APPROVER' END,
    'CANCELLED', v_prev_status, 'CANCELLED', COALESCE(NULLIF(trim(p_reason), ''), 'Dibatalkan.')
  );

  INSERT INTO public.overtime_audit_logs (
    tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id, v_req.id, 'OVERTIME_CANCELLED', v_uid,
    CASE WHEN v_is_owner THEN 'EMPLOYEE' ELSE 'AUTHORIZED_APPROVER' END,
    'Pengajuan lembur dibatalkan.'
  );

  RETURN jsonb_build_object('request', to_jsonb(v_req));
END;
$$;

-- 17. RPC: Record Actual Overtime Execution (server timestamp official, links attendance & geofence)
CREATE OR REPLACE FUNCTION public.rpc_record_overtime_execution(
  p_tenant_id uuid,
  p_request_id uuid,
  p_phase text,
  p_attendance_record_id uuid DEFAULT NULL,
  p_location_event_id uuid DEFAULT NULL,
  p_break_minutes integer DEFAULT 0,
  p_normal_overlap_minutes integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_emp record;
  v_exec record;
  v_now timestamptz := now();
  v_geo_ok boolean := false;
  v_att_ok boolean := false;
  v_actual_min integer := 0;
  v_cross_midnight boolean := false;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;
  IF p_phase NOT IN ('START', 'END') THEN
    RAISE EXCEPTION 'Fase eksekusi harus START atau END.';
  END IF;

  SELECT * INTO v_req FROM public.overtime_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur tidak ditemukan.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT (FOUND AND v_emp.auth_user_id = v_uid) AND NOT public.rpc_check_tenant_permission_v2(
    p_tenant_id, 'overtime.verify', v_req.branch_id, v_req.department_id, v_req.employee_id
  ) THEN
    RAISE EXCEPTION 'Tidak berwenang mencatat eksekusi lembur ini.';
  END IF;

  IF p_attendance_record_id IS NOT NULL THEN
    PERFORM 1 FROM public.attendance_records WHERE id = p_attendance_record_id AND tenant_id = p_tenant_id AND employee_id = v_req.employee_id;
    v_att_ok := FOUND;
  END IF;

  IF p_location_event_id IS NOT NULL THEN
    PERFORM 1 FROM public.attendance_location_events
    WHERE id = p_location_event_id AND tenant_id = p_tenant_id AND employee_id = v_req.employee_id AND decision = 'INSIDE_GEOFENCE';
    v_geo_ok := FOUND;
  END IF;

  IF v_req.requires_geofence AND NOT v_geo_ok THEN
    RAISE EXCEPTION 'Kebijakan mewajibkan verifikasi geofence valid pada lokasi kerja.';
  END IF;

  IF p_phase = 'START' THEN
    IF v_req.status NOT IN ('APPROVED') THEN
      RAISE EXCEPTION 'Lembur hanya dapat dimulai jika sudah berstatus APPROVED.';
    END IF;
    INSERT INTO public.overtime_execution_records (
      tenant_id, overtime_request_id, employee_id, attendance_record_id, shift_id,
      actual_start_at, start_location_event_id, geofence_verified, attendance_matched,
      is_rest_day, is_public_holiday, verification_status, server_recorded_at
    ) VALUES (
      p_tenant_id, p_request_id, v_req.employee_id, p_attendance_record_id, v_req.shift_id,
      v_now, p_location_event_id, v_geo_ok, v_att_ok,
      v_req.workday_type IN ('REST_DAY_5_DAYS', 'REST_DAY_6_DAYS'),
      v_req.workday_type = 'PUBLIC_HOLIDAY',
      'PENDING_VERIFICATION', v_now
    )
    ON CONFLICT (tenant_id, overtime_request_id) DO UPDATE
      SET actual_start_at = COALESCE(public.overtime_execution_records.actual_start_at, EXCLUDED.actual_start_at),
          start_location_event_id = COALESCE(EXCLUDED.start_location_event_id, public.overtime_execution_records.start_location_event_id),
          geofence_verified = public.overtime_execution_records.geofence_verified OR EXCLUDED.geofence_verified,
          attendance_matched = public.overtime_execution_records.attendance_matched OR EXCLUDED.attendance_matched,
          updated_at = v_now
    RETURNING * INTO v_exec;

    UPDATE public.overtime_requests SET status = 'IN_PROGRESS', version = version + 1, updated_at = v_now WHERE id = p_request_id;
  ELSE
    SELECT * INTO v_exec FROM public.overtime_execution_records WHERE tenant_id = p_tenant_id AND overtime_request_id = p_request_id FOR UPDATE;
    IF NOT FOUND OR v_exec.actual_start_at IS NULL THEN
      RAISE EXCEPTION 'Waktu mulai lembur aktual belum tercatat.';
    END IF;
    v_cross_midnight := (v_exec.actual_start_at::date <> v_now::date);
    v_actual_min := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_now - v_exec.actual_start_at)) / 60)::integer - GREATEST(0, COALESCE(p_break_minutes, 0)) - GREATEST(0, COALESCE(p_normal_overlap_minutes, 0)));

    UPDATE public.overtime_execution_records
    SET actual_end_at = v_now,
        break_minutes = GREATEST(0, COALESCE(p_break_minutes, 0)),
        normal_overlap_deducted_minutes = GREATEST(0, COALESCE(p_normal_overlap_minutes, 0)),
        actual_minutes = v_actual_min,
        crosses_midnight = v_cross_midnight,
        end_location_event_id = COALESCE(p_location_event_id, end_location_event_id),
        geofence_verified = geofence_verified OR v_geo_ok,
        attendance_matched = attendance_matched OR v_att_ok,
        verification_status = 'PENDING_VERIFICATION',
        updated_at = v_now
    WHERE id = v_exec.id
    RETURNING * INTO v_exec;

    UPDATE public.overtime_requests SET status = 'PENDING_VERIFICATION', version = version + 1, updated_at = v_now WHERE id = p_request_id;
  END IF;

  INSERT INTO public.overtime_audit_logs (tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, p_request_id, 'OVERTIME_EXEC_' || p_phase, v_uid, 'EXECUTION_ACTOR', 'Eksekusi lembur fase ' || p_phase || ' tercatat server.');

  RETURN jsonb_build_object('execution', to_jsonb(v_exec), 'server_recorded_at', v_now);
END;
$$;

-- 18. RPC: Verify & Authoritatively Calculate Overtime (NEVER fabricates pay if rule is NEEDS_CONFIGURATION)
CREATE OR REPLACE FUNCTION public.rpc_verify_and_calculate_overtime(
  p_tenant_id uuid,
  p_request_id uuid,
  p_verified_minutes integer,
  p_base_wage_reference numeric DEFAULT NULL,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_exec record;
  v_rule record;
  v_calc record;
  v_hours numeric(10,4);
  v_divisor numeric(10,4);
  v_hourly numeric(18,6);
  v_mult numeric(12,6) := 0;
  v_final numeric(18,2) := NULL;
  v_calc_status text := 'NEEDS_CONFIGURATION';
  v_note text;
  v_t1 numeric;
  v_t2 numeric;
  v_t3 numeric;
  v_stages jsonb := '[]'::jsonb;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan.';
  END IF;

  SELECT * INTO v_req FROM public.overtime_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pengajuan lembur tidak ditemukan.';
  END IF;
  IF NOT public.rpc_check_tenant_permission_v2(
    p_tenant_id, 'overtime.verify', v_req.branch_id, v_req.department_id, v_req.employee_id
  ) THEN
    RAISE EXCEPTION 'Tidak memiliki izin verifikasi lembur pada cakupan organisasi ini.';
  END IF;
  SELECT * INTO v_exec FROM public.overtime_execution_records WHERE tenant_id = p_tenant_id AND overtime_request_id = p_request_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Catatan eksekusi lembur aktual belum tersedia.';
  END IF;

  -- Lookup effective versioned rule for exact work_date, work_system, workday_type
  SELECT * INTO v_rule
  FROM public.overtime_calculation_rules
  WHERE tenant_id = p_tenant_id
    AND is_active = true
    AND workday_type = v_req.workday_type
    AND work_system = v_req.work_system
    AND effective_date <= v_req.work_date
    AND (expiration_date IS NULL OR expiration_date >= v_req.work_date)
  ORDER BY effective_date DESC, created_at DESC
  LIMIT 1;

  v_hours := ROUND(
    (CASE COALESCE(v_rule.rounding_policy, 'EXACT_MINUTE')
      WHEN 'FLOOR_15_MIN' THEN (GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes)) / 15) * 15
      WHEN 'NEAREST_15_MIN' THEN ((GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes)) + 7) / 15) * 15
      WHEN 'CEIL_15_MIN' THEN CEIL(GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes))::numeric / 15.0)::integer * 15
      WHEN 'FLOOR_30_MIN' THEN (GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes)) / 30) * 30
      ELSE GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes))
    END)::numeric / 60.0,
    4
  );

  IF NOT FOUND OR v_rule.legal_verification_status <> 'VERIFIED' OR p_base_wage_reference IS NULL OR p_base_wage_reference <= 0 THEN
    v_calc_status := 'NEEDS_CONFIGURATION';
    v_final := NULL;
    v_note := 'NEEDS CONFIGURATION: Aturan hukum lembur terverifikasi atau dasar upah belum tersedia untuk tanggal/sistem kerja ini.';
  ELSE
    v_divisor := v_rule.hourly_wage_divisor;
    v_hourly := ROUND(p_base_wage_reference / v_divisor, 6);
    IF v_req.workday_type = 'WORKDAY' THEN
      v_t1 := LEAST(v_hours, 1);
      v_t2 := GREATEST(v_hours - 1, 0);
      v_mult := v_t1 * 1.5 + v_t2 * 2.0;
      v_stages := jsonb_build_array(
        jsonb_build_object('tier', 'Jam 1', 'hours', v_t1, 'multiplier', 1.5),
        jsonb_build_object('tier', 'Jam 2+', 'hours', v_t2, 'multiplier', 2.0)
      );
    ELSIF v_req.workday_type = 'REST_DAY_6_DAYS' THEN
      v_t1 := LEAST(v_hours, 7);
      v_t2 := LEAST(GREATEST(v_hours - 7, 0), 1);
      v_t3 := GREATEST(v_hours - 8, 0);
      v_mult := v_t1 * 2.0 + v_t2 * 3.0 + v_t3 * 4.0;
      v_stages := jsonb_build_array(
        jsonb_build_object('tier', 'Jam 1-7', 'hours', v_t1, 'multiplier', 2.0),
        jsonb_build_object('tier', 'Jam 8', 'hours', v_t2, 'multiplier', 3.0),
        jsonb_build_object('tier', 'Jam 9+', 'hours', v_t3, 'multiplier', 4.0)
      );
    ELSE
      v_t1 := LEAST(v_hours, 8);
      v_t2 := LEAST(GREATEST(v_hours - 8, 0), 1);
      v_t3 := GREATEST(v_hours - 9, 0);
      v_mult := v_t1 * 2.0 + v_t2 * 3.0 + v_t3 * 4.0;
      v_stages := jsonb_build_array(
        jsonb_build_object('tier', 'Jam 1-8', 'hours', v_t1, 'multiplier', 2.0),
        jsonb_build_object('tier', 'Jam 9', 'hours', v_t2, 'multiplier', 3.0),
        jsonb_build_object('tier', 'Jam 10+', 'hours', v_t3, 'multiplier', 4.0)
      );
    END IF;
    v_final := ROUND(v_hourly * v_mult, 0);
    v_calc_status := 'VERIFIED';
    v_note := v_rule.legal_basis || ' [' || v_rule.rule_version || ']';
  END IF;

  INSERT INTO public.overtime_calculation_results (
    tenant_id, overtime_request_id, employee_id, rule_id, rule_version,
    calculation_status, workday_classification, work_system,
    base_wage_reference, applicable_wage_components, hourly_rate_idr,
    overtime_hours, total_multiplier, stages, rounding_policy,
    final_compensation_idr, legal_basis_note, is_final, computed_by_user_id
  ) VALUES (
    p_tenant_id, p_request_id, v_req.employee_id,
    CASE WHEN v_rule.id IS NOT NULL THEN v_rule.id ELSE NULL END,
    COALESCE(v_rule.rule_version, 'UNCONFIGURED'),
    v_calc_status, v_req.workday_type, v_req.work_system,
    p_base_wage_reference, COALESCE(v_rule.wage_components, '[]'::jsonb), v_hourly,
    v_hours, v_mult, v_stages, COALESCE(v_rule.rounding_policy, 'EXACT_MINUTE'),
    v_final, v_note, v_calc_status = 'VERIFIED', v_uid
  ) RETURNING * INTO v_calc;

  UPDATE public.overtime_execution_records
  SET verified_minutes = GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes)),
      payable_minutes = CASE WHEN v_calc_status = 'VERIFIED' THEN GREATEST(0, LEAST(COALESCE(p_verified_minutes, v_exec.actual_minutes), v_exec.actual_minutes)) ELSE 0 END,
      verification_status = 'VERIFIED',
      correction_reason = NULLIF(trim(p_note), ''),
      verified_by_user_id = v_uid,
      verified_at = now(),
      updated_at = now()
  WHERE id = v_exec.id;

  UPDATE public.overtime_requests SET status = 'VERIFIED', version = version + 1, updated_at = now() WHERE id = p_request_id;

  INSERT INTO public.overtime_audit_logs (tenant_id, overtime_request_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, p_request_id, 'OVERTIME_VERIFIED_CALCULATED', v_uid, 'HR_VERIFIER', 'Status kalkulasi: ' || v_calc_status);

  RETURN jsonb_build_object('calculation', to_jsonb(v_calc), 'status', v_calc_status);
END;
$$;

-- 19. Lock down function execute grants strictly to authenticated users (zero anon/PUBLIC)
REVOKE ALL ON FUNCTION public.rpc_submit_overtime_request(uuid, date, timestamptz, timestamptz, text, text, text, text, text, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_overtime_request(uuid, date, timestamptz, timestamptz, text, text, text, text, text, uuid, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_decide_overtime_request(uuid, uuid, text, integer, text, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_decide_overtime_request(uuid, uuid, text, integer, text, integer) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_cancel_overtime_request(uuid, uuid, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_cancel_overtime_request(uuid, uuid, integer, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_record_overtime_execution(uuid, uuid, text, uuid, uuid, integer, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_record_overtime_execution(uuid, uuid, text, uuid, uuid, integer, integer) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_verify_and_calculate_overtime(uuid, uuid, integer, numeric, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_verify_and_calculate_overtime(uuid, uuid, integer, numeric, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_export_overtime_to_payroll(uuid, uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_export_overtime_to_payroll(uuid, uuid, uuid, text) TO authenticated;
