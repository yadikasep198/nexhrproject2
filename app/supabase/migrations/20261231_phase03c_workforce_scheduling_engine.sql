-- =============================================================================
-- NexHR Migration: Phase 03C — Workforce Scheduling Engine (Realtime, Supabase-First)
-- Date: 2026-12-31
-- Strictly additive & idempotent extension on top of:
--   Phase 01/01A/01B (tenants, employees, branches, departments, positions, memberships)
--   Phase 02D (shifts, work_schedules, schedule_assignments, schedule_assignment_history, schedule_exceptions)
--   Phase 02F (overtime_requests, overtime_execution_records, overtime_calculation_results)
--   Phase 03A/03B (leave_requests, leave_calendar_entries, leave_types)
--
-- Security & Architecture Guarantees:
--   - RLS enabled on every new table; ZERO policies granted to anon; direct client writes blocked.
--   - Every SECURITY DEFINER pins search_path = pg_catalog, public, auth, extensions, pg_temp.
--   - ZERO PUBLIC / anon EXECUTE on every RPC.
--   - Multi-record operations execute atomically with FOR UPDATE locking & idempotency keys.
--   - Self-approval strictly blocked server-side.
--   - DRAFT / PENDING_APPROVAL schedules NEVER leak as official published schedules to employees.
--   - REPLICA IDENTITY FULL + supabase_realtime enrollment for tenant-scoped live updates.
-- =============================================================================

-- 1. Seed canonical Phase 03C scheduling permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('scheduling.view.own', 'scheduling', 'Lihat jadwal kerja resmi dan riwayat pribadi', FALSE),
  ('scheduling.view.team', 'scheduling', 'Lihat jadwal kerja, konflik, dan rotasi tim sesuai cakupan', FALSE),
  ('scheduling.shift.manage', 'scheduling', 'Kelola konfigurasi shift, arsip, dan pola kerja tenant', TRUE),
  ('scheduling.schedule.manage', 'scheduling', 'Buat, ubah, ajukan, dan kelola jadwal kerja', TRUE),
  ('scheduling.schedule.publish', 'scheduling', 'Setujui dan publikasikan jadwal kerja resmi', TRUE),
  ('scheduling.assignment.manage', 'scheduling', 'Tetapkan, ubah, dan hapus assignment shift karyawan', TRUE),
  ('scheduling.rotation.manage', 'scheduling', 'Kelola aturan rotasi, preview, dan eksekusi rotasi shift', TRUE),
  ('scheduling.conflict.view', 'scheduling', 'Lihat dan tinjau konflik jadwal kerja', FALSE),
  ('scheduling.exchange.request', 'scheduling', 'Ajukan dan batalkan pertukaran shift pribadi', FALSE),
  ('scheduling.exchange.approve', 'scheduling', 'Setujui atau tolak pertukaran shift tim', TRUE),
  ('scheduling.overtime.plan', 'scheduling', 'Rencanakan dan pantau lembur terjadwal', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Additive extensions to existing Phase 02D tables (ZERO duplicate tables)
ALTER TABLE IF EXISTS public.shifts
  ADD COLUMN IF NOT EXISTS expiration_date date NULL,
  ADD COLUMN IF NOT EXISTS branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS paid_break boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS shift_pattern text NOT NULL DEFAULT 'FIXED'
    CHECK (shift_pattern IN ('FIXED', 'ROTATING', 'FLEXIBLE', 'SPLIT', 'OVERNIGHT')),
  ADD COLUMN IF NOT EXISTS is_archived boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS archived_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS archived_by uuid NULL REFERENCES auth.users(id);

CREATE INDEX IF NOT EXISTS idx_shifts_tenant_branch_dept_active
  ON public.shifts (tenant_id, branch_id, department_id, is_active, is_archived);

ALTER TABLE IF EXISTS public.work_schedules
  ADD COLUMN IF NOT EXISTS schedule_period text NOT NULL DEFAULT 'WEEKLY'
    CHECK (schedule_period IN ('DAILY', 'WEEKLY', 'MONTHLY')),
  ADD COLUMN IF NOT EXISTS scope_type text NOT NULL DEFAULT 'BRANCH'
    CHECK (scope_type IN ('INDIVIDUAL', 'TEAM', 'DEPARTMENT', 'BRANCH')),
  ADD COLUMN IF NOT EXISTS scope_target_id uuid NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED', 'CANCELLED', 'ARCHIVED')),
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1 CHECK (revision_number >= 1),
  ADD COLUMN IF NOT EXISTS is_rotating boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS is_flexible boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS approved_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS approved_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS published_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS published_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '';

CREATE INDEX IF NOT EXISTS idx_work_schedules_tenant_status
  ON public.work_schedules (tenant_id, status, effective_from DESC);

ALTER TABLE IF EXISTS public.schedule_assignments
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'PUBLISHED'
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED', 'CANCELLED', 'ARCHIVED')),
  ADD COLUMN IF NOT EXISTS source_type text NOT NULL DEFAULT 'MANUAL'
    CHECK (source_type IN ('MANUAL', 'BULK', 'ROTATION', 'EXCHANGE')),
  ADD COLUMN IF NOT EXISTS source_ref_id uuid NULL,
  ADD COLUMN IF NOT EXISTS work_date date NULL,
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS approved_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS approved_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1 CHECK (version >= 1);

CREATE UNIQUE INDEX IF NOT EXISTS idx_schedule_assignments_idempotency
  ON public.schedule_assignments (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_schedule_assignments_tenant_status_dates
  ON public.schedule_assignments (tenant_id, status, effective_from, effective_to)
  WHERE is_active = true;

-- 3. New Phase 03C Tables

-- 3a. Configurable Shift Rotation Rules
CREATE TABLE IF NOT EXISTS public.shift_rotation_rules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  rotation_type text NOT NULL CHECK (rotation_type IN ('WEEKLY', 'MONTHLY', 'CUSTOM')),
  cycle_length_days integer NOT NULL CHECK (cycle_length_days BETWEEN 1 AND 366),
  pattern_steps jsonb NOT NULL DEFAULT '[]'::jsonb,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  min_rest_hours integer NOT NULL DEFAULT 11 CHECK (min_rest_hours BETWEEN 0 AND 48),
  max_weekly_hours integer NOT NULL DEFAULT 40 CHECK (max_weekly_hours BETWEEN 1 AND 84),
  legal_basis text NOT NULL DEFAULT 'Konfigurasi internal tenant (rujukan PP 35/2021 — perlu verifikasi HR)',
  legal_verification_status text NOT NULL DEFAULT 'NEEDS_CONFIGURATION'
    CHECK (legal_verification_status IN ('VERIFIED', 'NEEDS_CONFIGURATION')),
  effective_from date NOT NULL DEFAULT current_date,
  effective_to date NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code),
  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE INDEX IF NOT EXISTS idx_shift_rotation_rules_tenant
  ON public.shift_rotation_rules (tenant_id, is_active, effective_from DESC);

-- 3b. Shift Rotation Runs (Preview -> Approval -> Applied atomically)
CREATE TABLE IF NOT EXISTS public.shift_rotation_runs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  rotation_rule_id uuid NOT NULL REFERENCES public.shift_rotation_rules(id) ON DELETE RESTRICT,
  work_schedule_id uuid NULL REFERENCES public.work_schedules(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  target_employee_ids uuid[] NOT NULL DEFAULT ARRAY[]::uuid[],
  status text NOT NULL DEFAULT 'PREVIEW'
    CHECK (status IN ('PREVIEW', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED', 'APPLIED', 'CANCELLED')),
  candidate_entries jsonb NOT NULL DEFAULT '[]'::jsonb,
  detected_conflicts jsonb NOT NULL DEFAULT '[]'::jsonb,
  conflict_count integer NOT NULL DEFAULT 0 CHECK (conflict_count >= 0),
  idempotency_key text NULL,
  decision_note text NOT NULL DEFAULT '',
  requested_by uuid NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  applied_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_shift_rotation_runs_idempotency
  ON public.shift_rotation_runs (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_shift_rotation_runs_tenant_status
  ON public.shift_rotation_runs (tenant_id, status, created_at DESC);

-- 3c. Peer Shift Exchange Requests (Atomic 2-employee swap)
CREATE TABLE IF NOT EXISTS public.shift_exchange_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  requester_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  target_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  requester_date date NOT NULL,
  target_date date NOT NULL,
  requester_shift_id uuid NOT NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  target_shift_id uuid NOT NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  requester_assignment_id uuid NULL REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  target_assignment_id uuid NULL REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  reason text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED')),
  validation_warnings jsonb NOT NULL DEFAULT '[]'::jsonb,
  decision_note text NOT NULL DEFAULT '',
  decided_by uuid NULL REFERENCES auth.users(id),
  decided_at timestamptz NULL,
  version integer NOT NULL DEFAULT 1 CHECK (version >= 1),
  idempotency_key text NULL,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (requester_employee_id <> target_employee_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS idx_shift_exchange_idempotency
  ON public.shift_exchange_requests (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_shift_exchange_tenant_status
  ON public.shift_exchange_requests (tenant_id, status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_shift_exchange_employees
  ON public.shift_exchange_requests (tenant_id, requester_employee_id, target_employee_id);

-- 3d. Traceable Schedule Conflict Ledger
CREATE TABLE IF NOT EXISTS public.schedule_conflicts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  conflict_type text NOT NULL CHECK (conflict_type IN (
    'OVERLAPPING_SHIFT', 'DUPLICATE_ASSIGNMENT', 'INSUFFICIENT_REST',
    'EMPLOYEE_UNAVAILABLE', 'APPROVED_LEAVE_CONFLICT', 'INACTIVE_EMPLOYEE',
    'INVALID_SCHEDULE', 'EXCESSIVE_WORK_HOURS', 'OVERTIME_CONFLICT',
    'BRANCH_MISMATCH', 'DEPARTMENT_MISMATCH'
  )),
  severity text NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'ERROR', 'BLOCKING')),
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  work_schedule_id uuid NULL REFERENCES public.work_schedules(id) ON DELETE SET NULL,
  assignment_id uuid NULL REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  conflict_date date NOT NULL,
  description text NOT NULL,
  resolution_suggestion text NOT NULL DEFAULT '',
  source_context jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
  resolved_by uuid NULL REFERENCES auth.users(id),
  resolved_at timestamptz NULL,
  detected_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_schedule_conflicts_tenant_open
  ON public.schedule_conflicts (tenant_id, status, severity, conflict_date DESC);

-- 3e. Schedule Approval Steps
CREATE TABLE IF NOT EXISTS public.schedule_approval_steps (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL CHECK (entity_type IN ('SCHEDULE', 'ROTATION_RUN', 'EXCHANGE', 'ASSIGNMENT')),
  entity_id uuid NOT NULL,
  step_order integer NOT NULL DEFAULT 1 CHECK (step_order >= 1),
  approver_role text NOT NULL DEFAULT 'MANAGER',
  approver_user_id uuid NULL REFERENCES auth.users(id),
  decision text NOT NULL DEFAULT 'PENDING'
    CHECK (decision IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCELLED', 'SKIPPED')),
  comment text NOT NULL DEFAULT '',
  decided_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_schedule_approval_steps_entity
  ON public.schedule_approval_steps (tenant_id, entity_type, entity_id, step_order ASC);

-- 3f. Immutable Schedule Events (Audit & Realtime Feed)
CREATE TABLE IF NOT EXISTS public.schedule_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  event_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  affected_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_schedule_events_tenant_time
  ON public.schedule_events (tenant_id, recorded_at DESC);

-- Block UPDATE/DELETE on immutable schedule_events
CREATE OR REPLACE FUNCTION public.fn_block_schedule_events_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'schedule_events bersifat immutable dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_schedule_events_mutation ON public.schedule_events;
CREATE TRIGGER trg_block_schedule_events_mutation
  BEFORE UPDATE OR DELETE ON public.schedule_events
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_schedule_events_mutation();

-- 4. Enable RLS & Enforce Zero-Trust Tenant Isolation (ZERO TO anon)
ALTER TABLE public.shift_rotation_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shift_rotation_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shift_exchange_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_conflicts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_approval_steps ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_events ENABLE ROW LEVEL SECURITY;

-- Rotation rules
DROP POLICY IF EXISTS srr_tenant_read ON public.shift_rotation_rules;
CREATE POLICY srr_tenant_read ON public.shift_rotation_rules
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = shift_rotation_rules.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );
DROP POLICY IF EXISTS srr_no_direct_write ON public.shift_rotation_rules;
CREATE POLICY srr_no_direct_write ON public.shift_rotation_rules
  FOR INSERT TO authenticated WITH CHECK (false);

-- Rotation runs
DROP POLICY IF EXISTS srun_scoped_read ON public.shift_rotation_runs;
CREATE POLICY srun_scoped_read ON public.shift_rotation_runs
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = shift_rotation_runs.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          public.rpc_check_tenant_permission_v2(shift_rotation_runs.tenant_id, 'scheduling.rotation.manage', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_rotation_runs.tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_rotation_runs.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_rotation_runs.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS srun_no_direct_write ON public.shift_rotation_runs;
CREATE POLICY srun_no_direct_write ON public.shift_rotation_runs
  FOR INSERT TO authenticated WITH CHECK (false);

-- Exchange requests (own requester/target OR authorized team/approver)
DROP POLICY IF EXISTS sex_scoped_read ON public.shift_exchange_requests;
CREATE POLICY sex_scoped_read ON public.shift_exchange_requests
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = shift_exchange_requests.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id IN (shift_exchange_requests.requester_employee_id, shift_exchange_requests.target_employee_id)
          OR public.rpc_check_tenant_permission_v2(shift_exchange_requests.tenant_id, 'scheduling.exchange.approve', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_exchange_requests.tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_exchange_requests.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(shift_exchange_requests.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS sex_no_direct_write ON public.shift_exchange_requests;
CREATE POLICY sex_no_direct_write ON public.shift_exchange_requests
  FOR INSERT TO authenticated WITH CHECK (false);

-- Schedule conflicts
DROP POLICY IF EXISTS sconf_scoped_read ON public.schedule_conflicts;
CREATE POLICY sconf_scoped_read ON public.schedule_conflicts
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = schedule_conflicts.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          (schedule_conflicts.employee_id IS NOT NULL AND m.employee_id = schedule_conflicts.employee_id)
          OR public.rpc_check_tenant_permission_v2(schedule_conflicts.tenant_id, 'scheduling.conflict.view', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_conflicts.tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_conflicts.tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_conflicts.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS sconf_no_direct_write ON public.schedule_conflicts;
CREATE POLICY sconf_no_direct_write ON public.schedule_conflicts
  FOR INSERT TO authenticated WITH CHECK (false);

-- Schedule approval steps
DROP POLICY IF EXISTS sstep_scoped_read ON public.schedule_approval_steps;
CREATE POLICY sstep_scoped_read ON public.schedule_approval_steps
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = schedule_approval_steps.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );
DROP POLICY IF EXISTS sstep_no_direct_write ON public.schedule_approval_steps;
CREATE POLICY sstep_no_direct_write ON public.schedule_approval_steps
  FOR INSERT TO authenticated WITH CHECK (false);

-- Schedule events
DROP POLICY IF EXISTS sev_scoped_read ON public.schedule_events;
CREATE POLICY sev_scoped_read ON public.schedule_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = schedule_events.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          (schedule_events.affected_employee_id IS NOT NULL AND m.employee_id = schedule_events.affected_employee_id)
          OR public.rpc_check_tenant_permission_v2(schedule_events.tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_events.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_events.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS sev_no_direct_write ON public.schedule_events;
CREATE POLICY sev_no_direct_write ON public.schedule_events
  FOR INSERT TO authenticated WITH CHECK (false);

-- Prevent DRAFT / PENDING_APPROVAL work_schedules from leaking to plain employees via direct SELECT
DROP POLICY IF EXISTS work_schedules_tenant_read ON public.work_schedules;
CREATE POLICY work_schedules_tenant_read ON public.work_schedules
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = work_schedules.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          work_schedules.status = 'PUBLISHED'
          OR public.rpc_check_tenant_permission_v2(work_schedules.tenant_id, 'scheduling.schedule.manage', work_schedules.branch_id, work_schedules.department_id, NULL)
          OR public.rpc_check_tenant_permission_v2(work_schedules.tenant_id, 'scheduling.view.team', work_schedules.branch_id, work_schedules.department_id, NULL)
          OR public.rpc_check_tenant_permission_v2(work_schedules.tenant_id, 'attendance.schedule.manage', work_schedules.branch_id, work_schedules.department_id, NULL)
          OR public.rpc_check_tenant_permission_v2(work_schedules.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );

-- 5. Helper: Check active tenant membership
CREATE OR REPLACE FUNCTION public.fn_sched_has_active_membership(p_tenant_id uuid)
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
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;
  RETURN v_emp_id;
END;
$$;

REVOKE ALL ON FUNCTION public.fn_sched_has_active_membership(uuid) FROM PUBLIC, anon;

-- 6. RPC: Upsert / Archive Flexible Shift Definition (v2)
CREATE OR REPLACE FUNCTION public.rpc_upsert_shift_definition_v2(
  p_tenant_id uuid,
  p_shift_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_shift_type text DEFAULT 'REGULAR',
  p_shift_pattern text DEFAULT 'FIXED',
  p_start_time time DEFAULT '08:00',
  p_end_time time DEFAULT '17:00',
  p_break_minutes integer DEFAULT 60,
  p_paid_break boolean DEFAULT false,
  p_deduct_break_from_work boolean DEFAULT true,
  p_work_duration_target_minutes integer DEFAULT 480,
  p_applicable_days integer[] DEFAULT ARRAY[1,2,3,4,5],
  p_is_overnight boolean DEFAULT false,
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_date date DEFAULT current_date,
  p_expiration_date date DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_is_active boolean DEFAULT true,
  p_archive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.shifts%ROWTYPE;
  v_overnight boolean;
  v_gross integer;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.shift.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.shift.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan shift diperlukan.';
  END IF;

  IF p_archive THEN
    IF p_shift_id IS NULL THEN
      RAISE EXCEPTION 'shift_id wajib diisi untuk mengarsipkan shift.';
    END IF;
    UPDATE public.shifts SET
      is_active = false,
      is_archived = true,
      archived_at = now(),
      archived_by = v_uid,
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_shift_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Shift tidak ditemukan pada tenant ini.';
    END IF;
    INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
    VALUES (p_tenant_id, 'SHIFT_ARCHIVED', 'SHIFT', v_row.id, v_uid, jsonb_build_object('code', v_row.code, 'name', v_row.name));
    RETURN jsonb_build_object('shift', to_jsonb(v_row));
  END IF;

  IF NULLIF(trim(COALESCE(p_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Kode dan nama shift wajib diisi.';
  END IF;
  IF p_shift_pattern NOT IN ('FIXED', 'ROTATING', 'FLEXIBLE', 'SPLIT', 'OVERNIGHT') THEN
    RAISE EXCEPTION 'Pola shift tidak valid.';
  END IF;
  IF p_expiration_date IS NOT NULL AND p_effective_date IS NOT NULL AND p_expiration_date < p_effective_date THEN
    RAISE EXCEPTION 'Tanggal berakhir shift tidak boleh sebelum tanggal efektif.';
  END IF;
  IF p_break_minutes < 0 OR p_break_minutes > 240 THEN
    RAISE EXCEPTION 'Durasi istirahat harus 0–240 menit.';
  END IF;
  IF p_timezone_id NOT IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura') THEN
    RAISE EXCEPTION 'Timezone harus Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura.';
  END IF;
  IF p_branch_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.branches WHERE id = p_branch_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Cabang tidak valid pada tenant ini.';
  END IF;
  IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Departemen tidak valid pada tenant ini.';
  END IF;

  v_overnight := COALESCE(p_is_overnight, false)
    OR p_shift_pattern = 'OVERNIGHT'
    OR (p_end_time <= p_start_time AND p_shift_pattern <> 'FLEXIBLE');

  IF v_overnight THEN
    v_gross := (1440 - (EXTRACT(HOUR FROM p_start_time)::int * 60 + EXTRACT(MINUTE FROM p_start_time)::int))
             + (EXTRACT(HOUR FROM p_end_time)::int * 60 + EXTRACT(MINUTE FROM p_end_time)::int);
  ELSE
    v_gross := (EXTRACT(HOUR FROM p_end_time)::int * 60 + EXTRACT(MINUTE FROM p_end_time)::int)
             - (EXTRACT(HOUR FROM p_start_time)::int * 60 + EXTRACT(MINUTE FROM p_start_time)::int);
  END IF;
  IF p_shift_pattern <> 'FLEXIBLE' AND (v_gross <= 0 OR v_gross > 1440) THEN
    RAISE EXCEPTION 'Durasi shift tidak valid (harus 1–1440 menit).';
  END IF;
  IF p_shift_pattern <> 'FLEXIBLE' AND p_break_minutes >= v_gross THEN
    RAISE EXCEPTION 'Durasi istirahat tidak boleh melebihi atau sama dengan durasi shift.';
  END IF;

  IF p_shift_id IS NOT NULL THEN
    UPDATE public.shifts SET
      code = upper(trim(p_code)),
      name = trim(p_name),
      shift_type = COALESCE(p_shift_type, shift_type),
      shift_pattern = p_shift_pattern,
      start_time = p_start_time,
      end_time = p_end_time,
      break_minutes = p_break_minutes,
      paid_break = COALESCE(p_paid_break, false),
      deduct_break_from_work = CASE WHEN COALESCE(p_paid_break, false) THEN false ELSE COALESCE(p_deduct_break_from_work, true) END,
      work_duration_target_minutes = LEAST(GREATEST(COALESCE(p_work_duration_target_minutes, v_gross - p_break_minutes), 0), 1440),
      applicable_days = COALESCE(p_applicable_days, ARRAY[1,2,3,4,5]),
      is_overnight = v_overnight,
      timezone_id = p_timezone_id,
      effective_date = COALESCE(p_effective_date, effective_date),
      expiration_date = p_expiration_date,
      branch_id = p_branch_id,
      department_id = p_department_id,
      is_active = COALESCE(p_is_active, is_active),
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_shift_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
  END IF;

  IF v_row.id IS NULL THEN
    INSERT INTO public.shifts (
      tenant_id, code, name, shift_type, shift_pattern, start_time, end_time,
      break_minutes, paid_break, deduct_break_from_work, work_duration_target_minutes,
      applicable_days, is_overnight, timezone_id, effective_date, expiration_date,
      branch_id, department_id, is_active, is_archived, updated_by, updated_at
    ) VALUES (
      p_tenant_id, upper(trim(p_code)), trim(p_name), COALESCE(p_shift_type, 'REGULAR'), p_shift_pattern,
      p_start_time, p_end_time, p_break_minutes, COALESCE(p_paid_break, false),
      CASE WHEN COALESCE(p_paid_break, false) THEN false ELSE COALESCE(p_deduct_break_from_work, true) END,
      LEAST(GREATEST(COALESCE(p_work_duration_target_minutes, GREATEST(v_gross - p_break_minutes, 0)), 0), 1440),
      COALESCE(p_applicable_days, ARRAY[1,2,3,4,5]), v_overnight, p_timezone_id,
      COALESCE(p_effective_date, current_date), p_expiration_date, p_branch_id, p_department_id,
      COALESCE(p_is_active, true), false, v_uid, now()
    )
    ON CONFLICT (tenant_id, code) DO UPDATE SET
      name = EXCLUDED.name,
      shift_type = EXCLUDED.shift_type,
      shift_pattern = EXCLUDED.shift_pattern,
      start_time = EXCLUDED.start_time,
      end_time = EXCLUDED.end_time,
      break_minutes = EXCLUDED.break_minutes,
      paid_break = EXCLUDED.paid_break,
      deduct_break_from_work = EXCLUDED.deduct_break_from_work,
      work_duration_target_minutes = EXCLUDED.work_duration_target_minutes,
      applicable_days = EXCLUDED.applicable_days,
      is_overnight = EXCLUDED.is_overnight,
      timezone_id = EXCLUDED.timezone_id,
      effective_date = EXCLUDED.effective_date,
      expiration_date = EXCLUDED.expiration_date,
      branch_id = EXCLUDED.branch_id,
      department_id = EXCLUDED.department_id,
      is_active = EXCLUDED.is_active,
      updated_by = v_uid,
      updated_at = now()
    RETURNING * INTO v_row;
  END IF;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (
    p_tenant_id,
    CASE WHEN p_shift_id IS NULL THEN 'SHIFT_CREATED' ELSE 'SHIFT_UPDATED' END,
    'SHIFT', v_row.id, v_uid,
    jsonb_build_object('code', v_row.code, 'name', v_row.name, 'pattern', v_row.shift_pattern, 'is_active', v_row.is_active)
  );

  RETURN jsonb_build_object('shift', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_shift_definition_v2(uuid, uuid, text, text, text, text, time, time, integer, boolean, boolean, integer, integer[], boolean, text, date, date, uuid, uuid, boolean, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_shift_definition_v2(uuid, uuid, text, text, text, text, time, time, integer, boolean, boolean, integer, integer[], boolean, text, date, date, uuid, uuid, boolean, boolean) TO authenticated;

-- 7. RPC: Manage Work Schedule Lifecycle (Create / Update / Submit / Approve / Publish / Unpublish / Cancel / Archive)
CREATE OR REPLACE FUNCTION public.rpc_manage_work_schedule_v2(
  p_tenant_id uuid,
  p_action text,
  p_schedule_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_description text DEFAULT '',
  p_default_shift_id uuid DEFAULT NULL,
  p_schedule_period text DEFAULT 'WEEKLY',
  p_scope_type text DEFAULT 'BRANCH',
  p_scope_target_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_working_days integer[] DEFAULT ARRAY[1,2,3,4,5],
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_from date DEFAULT current_date,
  p_effective_to date DEFAULT NULL,
  p_is_rotating boolean DEFAULT false,
  p_is_flexible boolean DEFAULT false,
  p_comment text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.work_schedules%ROWTYPE;
  v_next_status text;
  v_can_manage boolean;
  v_can_publish boolean;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.schedule.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_publish := public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.schedule.publish', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  IF upper(p_action) = 'UPSERT' THEN
    IF NOT v_can_manage THEN
      RAISE EXCEPTION 'Akses ditolak: izin pengelolaan jadwal diperlukan.';
    END IF;
    IF NULLIF(trim(COALESCE(p_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
      RAISE EXCEPTION 'Kode dan nama jadwal wajib diisi.';
    END IF;
    IF p_default_shift_id IS NULL OR NOT EXISTS (SELECT 1 FROM public.shifts WHERE id = p_default_shift_id AND tenant_id = p_tenant_id AND is_archived = false) THEN
      RAISE EXCEPTION 'Shift default tidak ditemukan atau sudah diarsipkan pada tenant ini.';
    END IF;
    IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
      RAISE EXCEPTION 'Tanggal akhir jadwal tidak boleh sebelum tanggal mulai.';
    END IF;

    IF p_schedule_id IS NOT NULL THEN
      UPDATE public.work_schedules SET
        code = upper(trim(p_code)),
        name = trim(p_name),
        description = COALESCE(p_description, ''),
        default_shift_id = p_default_shift_id,
        schedule_period = p_schedule_period,
        scope_type = p_scope_type,
        scope_target_id = p_scope_target_id,
        branch_id = p_branch_id,
        department_id = p_department_id,
        working_days = COALESCE(p_working_days, ARRAY[1,2,3,4,5]),
        timezone_id = p_timezone_id,
        effective_from = p_effective_from,
        effective_to = p_effective_to,
        is_rotating = COALESCE(p_is_rotating, false),
        is_flexible = COALESCE(p_is_flexible, false),
        revision_number = revision_number + 1,
        updated_by = v_uid,
        updated_at = now()
      WHERE id = p_schedule_id AND tenant_id = p_tenant_id
      RETURNING * INTO v_row;
    ELSE
      INSERT INTO public.work_schedules (
        tenant_id, code, name, description, default_shift_id, schedule_period, scope_type, scope_target_id,
        branch_id, department_id, working_days, timezone_id, effective_from, effective_to,
        status, revision_number, is_rotating, is_flexible, is_active, created_by, updated_by
      ) VALUES (
        p_tenant_id, upper(trim(p_code)), trim(p_name), COALESCE(p_description, ''), p_default_shift_id,
        p_schedule_period, p_scope_type, p_scope_target_id, p_branch_id, p_department_id,
        COALESCE(p_working_days, ARRAY[1,2,3,4,5]), p_timezone_id, p_effective_from, p_effective_to,
        'DRAFT', 1, COALESCE(p_is_rotating, false), COALESCE(p_is_flexible, false), true, v_uid, v_uid
      )
      RETURNING * INTO v_row;
    END IF;

    INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
    VALUES (p_tenant_id, 'SCHEDULE_SAVED', 'SCHEDULE', v_row.id, v_uid,
      jsonb_build_object('code', v_row.code, 'status', v_row.status, 'revision', v_row.revision_number));
    RETURN jsonb_build_object('schedule', to_jsonb(v_row));
  END IF;

  -- State transition actions
  IF p_schedule_id IS NULL THEN
    RAISE EXCEPTION 'schedule_id wajib diisi.';
  END IF;
  SELECT * INTO v_row FROM public.work_schedules WHERE id = p_schedule_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Jadwal tidak ditemukan pada tenant ini.';
  END IF;

  CASE upper(p_action)
    WHEN 'SUBMIT' THEN
      IF NOT v_can_manage THEN RAISE EXCEPTION 'Akses ditolak untuk mengajukan jadwal.'; END IF;
      IF v_row.status NOT IN ('DRAFT', 'CANCELLED') THEN RAISE EXCEPTION 'Jadwal pada status % tidak dapat diajukan.', v_row.status; END IF;
      v_next_status := 'PENDING_APPROVAL';
      INSERT INTO public.schedule_approval_steps (tenant_id, entity_type, entity_id, step_order, approver_role, decision, comment)
      VALUES (p_tenant_id, 'SCHEDULE', v_row.id, 1, 'MANAGER_OR_HR', 'PENDING', COALESCE(p_comment, ''));
    WHEN 'APPROVE' THEN
      IF NOT v_can_publish THEN RAISE EXCEPTION 'Akses ditolak: izin persetujuan jadwal diperlukan.'; END IF;
      IF v_row.created_by = v_uid THEN RAISE EXCEPTION 'Self-approval tidak diizinkan untuk jadwal sendiri.'; END IF;
      IF v_row.status <> 'PENDING_APPROVAL' THEN RAISE EXCEPTION 'Hanya jadwal PENDING_APPROVAL yang dapat disetujui.'; END IF;
      v_next_status := 'APPROVED';
      UPDATE public.schedule_approval_steps SET decision = 'APPROVED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
      WHERE tenant_id = p_tenant_id AND entity_type = 'SCHEDULE' AND entity_id = v_row.id AND decision = 'PENDING';
    WHEN 'PUBLISH' THEN
      IF NOT v_can_publish THEN RAISE EXCEPTION 'Akses ditolak: izin publikasi jadwal diperlukan.'; END IF;
      IF v_row.status NOT IN ('APPROVED', 'DRAFT') THEN RAISE EXCEPTION 'Jadwal pada status % tidak dapat dipublikasikan.', v_row.status; END IF;
      v_next_status := 'PUBLISHED';
      UPDATE public.schedule_assignments SET status = 'PUBLISHED', approved_by = v_uid, approved_at = now()
      WHERE tenant_id = p_tenant_id AND work_schedule_id = v_row.id AND status IN ('DRAFT', 'APPROVED') AND is_active = true;
    WHEN 'UNPUBLISH' THEN
      IF NOT v_can_publish THEN RAISE EXCEPTION 'Akses ditolak untuk menarik publikasi jadwal.'; END IF;
      IF v_row.status <> 'PUBLISHED' THEN RAISE EXCEPTION 'Hanya jadwal PUBLISHED yang dapat ditarik ke DRAFT.'; END IF;
      v_next_status := 'DRAFT';
      UPDATE public.schedule_assignments SET status = 'DRAFT'
      WHERE tenant_id = p_tenant_id AND work_schedule_id = v_row.id AND status = 'PUBLISHED' AND is_active = true;
    WHEN 'CANCEL' THEN
      IF NOT (v_can_manage OR v_can_publish) THEN RAISE EXCEPTION 'Akses ditolak untuk membatalkan jadwal.'; END IF;
      v_next_status := 'CANCELLED';
      UPDATE public.schedule_assignments SET status = 'CANCELLED', is_active = false
      WHERE tenant_id = p_tenant_id AND work_schedule_id = v_row.id AND is_active = true;
    WHEN 'ARCHIVE' THEN
      IF NOT (v_can_manage OR v_can_publish) THEN RAISE EXCEPTION 'Akses ditolak untuk mengarsipkan jadwal.'; END IF;
      v_next_status := 'ARCHIVED';
    ELSE
      RAISE EXCEPTION 'Aksi jadwal tidak dikenal: %', p_action;
  END CASE;

  UPDATE public.work_schedules SET
    status = v_next_status,
    is_active = (v_next_status NOT IN ('CANCELLED', 'ARCHIVED')),
    approved_by = CASE WHEN v_next_status = 'APPROVED' THEN v_uid ELSE approved_by END,
    approved_at = CASE WHEN v_next_status = 'APPROVED' THEN now() ELSE approved_at END,
    published_by = CASE WHEN v_next_status = 'PUBLISHED' THEN v_uid ELSE published_by END,
    published_at = CASE WHEN v_next_status = 'PUBLISHED' THEN now() ELSE published_at END,
    revision_number = revision_number + 1,
    updated_by = v_uid,
    updated_at = now()
  WHERE id = v_row.id
  RETURNING * INTO v_row;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'SCHEDULE_' || v_next_status, 'SCHEDULE', v_row.id, v_uid,
    jsonb_build_object('code', v_row.code, 'status', v_next_status, 'comment', COALESCE(p_comment, '')));

  RETURN jsonb_build_object('schedule', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_manage_work_schedule_v2(uuid, text, uuid, text, text, text, uuid, text, text, uuid, uuid, uuid, integer[], text, date, date, boolean, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_manage_work_schedule_v2(uuid, text, uuid, text, text, text, uuid, text, text, uuid, uuid, uuid, integer[], text, date, date, boolean, boolean, text) TO authenticated;

-- 8. RPC: Server-Authoritative Conflict Detection Engine
CREATE OR REPLACE FUNCTION public.rpc_detect_schedule_conflicts_v2(
  p_tenant_id uuid,
  p_start_date date,
  p_end_date date,
  p_employee_id uuid DEFAULT NULL,
  p_min_rest_hours integer DEFAULT 11,
  p_max_weekly_hours integer DEFAULT 40,
  p_persist boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_conflicts jsonb := '[]'::jsonb;
  v_rec record;
  v_count integer := 0;
BEGIN
  v_emp_id := public.fn_sched_has_active_membership(p_tenant_id);
  IF NOT (
    (p_employee_id IS NOT NULL AND p_employee_id = v_emp_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.conflict.view', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin peninjauan konflik jadwal diperlukan.';
  END IF;

  IF p_end_date < p_start_date OR (p_end_date - p_start_date) > 93 THEN
    RAISE EXCEPTION 'Rentang deteksi konflik harus 1–93 hari.';
  END IF;

  -- Clear prior OPEN conflicts in range if persisting fresh authoritative scan
  IF p_persist THEN
    UPDATE public.schedule_conflicts
    SET status = 'RESOLVED', resolved_at = now()
    WHERE tenant_id = p_tenant_id
      AND status = 'OPEN'
      AND conflict_date BETWEEN p_start_date AND p_end_date
      AND (p_employee_id IS NULL OR employee_id = p_employee_id);
  END IF;

  -- A. Inactive employee with active assignment
  FOR v_rec IN
    SELECT sa.id AS assignment_id, sa.scope_target_id AS emp_id, sa.effective_from AS cdate, e.full_name
    FROM public.schedule_assignments sa
    JOIN public.employees e ON e.id = sa.scope_target_id AND e.tenant_id = sa.tenant_id
    WHERE sa.tenant_id = p_tenant_id AND sa.scope_type = 'EMPLOYEE' AND sa.is_active = true
      AND sa.status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
      AND sa.effective_from <= p_end_date AND (sa.effective_to IS NULL OR sa.effective_to >= p_start_date)
      AND (e.is_active = false OR COALESCE(e.lifecycle_state, 'ACTIVE') NOT IN ('ACTIVE', 'ON_LEAVE'))
      AND (p_employee_id IS NULL OR e.id = p_employee_id)
  LOOP
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'conflict_type', 'INACTIVE_EMPLOYEE', 'severity', 'BLOCKING', 'employee_id', v_rec.emp_id,
      'assignment_id', v_rec.assignment_id, 'conflict_date', GREATEST(v_rec.cdate, p_start_date),
      'description', format('Karyawan %s tidak aktif tetapi masih memiliki assignment shift.', v_rec.full_name),
      'resolution_suggestion', 'Nonaktifkan assignment shift atau perbarui status keaktifan karyawan.'
    ));
    IF p_persist THEN
      INSERT INTO public.schedule_conflicts (tenant_id, conflict_type, severity, employee_id, assignment_id, conflict_date, description, resolution_suggestion)
      VALUES (p_tenant_id, 'INACTIVE_EMPLOYEE', 'BLOCKING', v_rec.emp_id, v_rec.assignment_id, GREATEST(v_rec.cdate, p_start_date),
        format('Karyawan %s tidak aktif tetapi masih memiliki assignment shift.', v_rec.full_name),
        'Nonaktifkan assignment shift atau perbarui status keaktifan karyawan.');
    END IF;
    v_count := v_count + 1;
  END LOOP;

  -- B. Approved Leave Conflict (Phase 03A integration — zero circular dependency)
  FOR v_rec IN
    SELECT sa.id AS assignment_id, sa.scope_target_id AS emp_id, e.full_name,
           GREATEST(sa.effective_from, lr.start_date) AS cdate, lr.id AS leave_id
    FROM public.schedule_assignments sa
    JOIN public.employees e ON e.id = sa.scope_target_id AND e.tenant_id = sa.tenant_id
    JOIN public.leave_requests lr ON lr.tenant_id = sa.tenant_id AND lr.employee_id = sa.scope_target_id
      AND lr.status = 'APPROVED'
      AND lr.start_date <= COALESCE(sa.effective_to, p_end_date)
      AND lr.end_date >= sa.effective_from
      AND lr.start_date <= p_end_date AND lr.end_date >= p_start_date
    WHERE sa.tenant_id = p_tenant_id AND sa.scope_type = 'EMPLOYEE' AND sa.is_active = true
      AND sa.status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
      AND (p_employee_id IS NULL OR e.id = p_employee_id)
  LOOP
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'conflict_type', 'APPROVED_LEAVE_CONFLICT', 'severity', 'ERROR', 'employee_id', v_rec.emp_id,
      'assignment_id', v_rec.assignment_id, 'conflict_date', v_rec.cdate,
      'description', format('Assignment shift %s bentrok dengan cuti yang telah disetujui.', v_rec.full_name),
      'resolution_suggestion', 'Ganti karyawan dengan pengganti atau sesuaikan tanggal assignment setelah cuti.'
    ));
    IF p_persist THEN
      INSERT INTO public.schedule_conflicts (tenant_id, conflict_type, severity, employee_id, assignment_id, conflict_date, description, resolution_suggestion, source_context)
      VALUES (p_tenant_id, 'APPROVED_LEAVE_CONFLICT', 'ERROR', v_rec.emp_id, v_rec.assignment_id, v_rec.cdate,
        format('Assignment shift %s bentrok dengan cuti yang telah disetujui.', v_rec.full_name),
        'Ganti karyawan dengan pengganti atau sesuaikan tanggal assignment setelah cuti.',
        jsonb_build_object('leave_request_id', v_rec.leave_id));
    END IF;
    v_count := v_count + 1;
  END LOOP;

  -- C. Duplicate / Overlapping Employee Shift Assignments
  FOR v_rec IN
    SELECT a.id AS a_id, b.id AS b_id, a.scope_target_id AS emp_id, e.full_name,
           GREATEST(a.effective_from, b.effective_from) AS cdate,
           s1.code AS s1_code, s2.code AS s2_code
    FROM public.schedule_assignments a
    JOIN public.schedule_assignments b
      ON a.tenant_id = b.tenant_id
     AND a.scope_type = 'EMPLOYEE' AND b.scope_type = 'EMPLOYEE'
     AND a.scope_target_id = b.scope_target_id
     AND a.id < b.id
     AND a.is_active = true AND b.is_active = true
     AND a.status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
     AND b.status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
     AND daterange(a.effective_from, COALESCE(a.effective_to, '9999-12-31'::date), '[]')
         && daterange(b.effective_from, COALESCE(b.effective_to, '9999-12-31'::date), '[]')
    JOIN public.employees e ON e.id = a.scope_target_id AND e.tenant_id = a.tenant_id
    JOIN public.shifts s1 ON s1.id = a.shift_id
    JOIN public.shifts s2 ON s2.id = b.shift_id
    WHERE a.tenant_id = p_tenant_id
      AND GREATEST(a.effective_from, b.effective_from) BETWEEN p_start_date AND p_end_date
      AND (p_employee_id IS NULL OR e.id = p_employee_id)
  LOOP
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'conflict_type', CASE WHEN v_rec.s1_code = v_rec.s2_code THEN 'DUPLICATE_ASSIGNMENT' ELSE 'OVERLAPPING_SHIFT' END,
      'severity', 'BLOCKING', 'employee_id', v_rec.emp_id, 'assignment_id', v_rec.a_id, 'conflict_date', v_rec.cdate,
      'description', format('Assignment shift %s (%s & %s) tumpang tindih untuk %s.', v_rec.s1_code, v_rec.s1_code, v_rec.s2_code, v_rec.full_name),
      'resolution_suggestion', 'Nonaktifkan atau persempit tanggal salah satu assignment yang bertabrakan.'
    ));
    IF p_persist THEN
      INSERT INTO public.schedule_conflicts (tenant_id, conflict_type, severity, employee_id, assignment_id, conflict_date, description, resolution_suggestion, source_context)
      VALUES (p_tenant_id,
        CASE WHEN v_rec.s1_code = v_rec.s2_code THEN 'DUPLICATE_ASSIGNMENT' ELSE 'OVERLAPPING_SHIFT' END,
        'BLOCKING', v_rec.emp_id, v_rec.a_id, v_rec.cdate,
        format('Assignment shift %s & %s tumpang tindih untuk %s.', v_rec.s1_code, v_rec.s2_code, v_rec.full_name),
        'Nonaktifkan atau persempit tanggal salah satu assignment yang bertabrakan.',
        jsonb_build_object('conflicting_assignment_id', v_rec.b_id));
    END IF;
    v_count := v_count + 1;
  END LOOP;

  -- D. Branch / Department eligibility mismatch between employee & shift
  FOR v_rec IN
    SELECT sa.id AS assignment_id, sa.scope_target_id AS emp_id, e.full_name,
           sa.effective_from AS cdate, s.branch_id AS sb, e.branch_id AS eb,
           s.department_id AS sd, e.department_id AS ed, s.code AS scode
    FROM public.schedule_assignments sa
    JOIN public.employees e ON e.id = sa.scope_target_id AND e.tenant_id = sa.tenant_id
    JOIN public.shifts s ON s.id = sa.shift_id AND s.tenant_id = sa.tenant_id
    WHERE sa.tenant_id = p_tenant_id AND sa.scope_type = 'EMPLOYEE' AND sa.is_active = true
      AND sa.status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
      AND sa.effective_from <= p_end_date AND (sa.effective_to IS NULL OR sa.effective_to >= p_start_date)
      AND ((s.branch_id IS NOT NULL AND e.branch_id IS DISTINCT FROM s.branch_id)
           OR (s.department_id IS NOT NULL AND e.department_id IS DISTINCT FROM s.department_id))
      AND (p_employee_id IS NULL OR e.id = p_employee_id)
  LOOP
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'conflict_type', CASE WHEN v_rec.sb IS NOT NULL AND v_rec.eb IS DISTINCT FROM v_rec.sb THEN 'BRANCH_MISMATCH' ELSE 'DEPARTMENT_MISMATCH' END,
      'severity', 'WARNING', 'employee_id', v_rec.emp_id, 'assignment_id', v_rec.assignment_id,
      'conflict_date', GREATEST(v_rec.cdate, p_start_date),
      'description', format('Shift %s tidak sesuai dengan cabang/departemen karyawan %s.', v_rec.scode, v_rec.full_name),
      'resolution_suggestion', 'Pilih shift sesuai cabang/departemen karyawan atau perbarui cakupan shift.'
    ));
    IF p_persist THEN
      INSERT INTO public.schedule_conflicts (tenant_id, conflict_type, severity, employee_id, assignment_id, conflict_date, description, resolution_suggestion)
      VALUES (p_tenant_id,
        CASE WHEN v_rec.sb IS NOT NULL AND v_rec.eb IS DISTINCT FROM v_rec.sb THEN 'BRANCH_MISMATCH' ELSE 'DEPARTMENT_MISMATCH' END,
        'WARNING', v_rec.emp_id, v_rec.assignment_id, GREATEST(v_rec.cdate, p_start_date),
        format('Shift %s tidak sesuai dengan cabang/departemen karyawan %s.', v_rec.scode, v_rec.full_name),
        'Pilih shift sesuai cabang/departemen karyawan atau perbarui cakupan shift.');
    END IF;
    v_count := v_count + 1;
  END LOOP;

  -- E. Overtime conflict (Phase 02F integration — planned overtime on leave day or excessive daily hours)
  FOR v_rec IN
    SELECT ot.id AS ot_id, ot.employee_id AS emp_id, e.full_name, ot.work_date AS cdate,
           COALESCE(ot.approved_minutes, ot.estimated_minutes, ot.duration_minutes, 0) AS ot_min
    FROM public.overtime_requests ot
    JOIN public.employees e ON e.id = ot.employee_id AND e.tenant_id = ot.tenant_id
    WHERE ot.tenant_id = p_tenant_id
      AND ot.work_date BETWEEN p_start_date AND p_end_date
      AND ot.status IN ('PENDING', 'SUBMITTED', 'APPROVED')
      AND (p_employee_id IS NULL OR ot.employee_id = p_employee_id)
      AND (
        EXISTS (
          SELECT 1 FROM public.leave_requests lr
          WHERE lr.tenant_id = ot.tenant_id AND lr.employee_id = ot.employee_id
            AND lr.status = 'APPROVED' AND ot.work_date BETWEEN lr.start_date AND lr.end_date
        )
        OR COALESCE(ot.approved_minutes, ot.estimated_minutes, ot.duration_minutes, 0) > 240
      )
  LOOP
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'conflict_type', 'OVERTIME_CONFLICT', 'severity', 'WARNING', 'employee_id', v_rec.emp_id,
      'conflict_date', v_rec.cdate,
      'description', format('Lembur terjadwal (%s menit) untuk %s bentrok dengan cuti atau melebihi batas harian 240 menit.', v_rec.ot_min, v_rec.full_name),
      'resolution_suggestion', 'Tinjau ulang pengajuan lembur terhadap cuti atau batas lembur harian.'
    ));
    IF p_persist THEN
      INSERT INTO public.schedule_conflicts (tenant_id, conflict_type, severity, employee_id, conflict_date, description, resolution_suggestion, source_context)
      VALUES (p_tenant_id, 'OVERTIME_CONFLICT', 'WARNING', v_rec.emp_id, v_rec.cdate,
        format('Lembur terjadwal (%s menit) untuk %s bentrok dengan cuti atau melebihi batas harian 240 menit.', v_rec.ot_min, v_rec.full_name),
        'Tinjau ulang pengajuan lembur terhadap cuti atau batas lembur harian.',
        jsonb_build_object('overtime_request_id', v_rec.ot_id));
    END IF;
    v_count := v_count + 1;
  END LOOP;

  RETURN jsonb_build_object('conflict_count', v_count, 'conflicts', v_conflicts, 'detected_at', now());
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_detect_schedule_conflicts_v2(uuid, date, date, uuid, integer, integer, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_detect_schedule_conflicts_v2(uuid, date, date, uuid, integer, integer, boolean) TO authenticated;

-- 9. RPC: Assign Shift (Single / Bulk / Reassign / Remove) with atomic server validation
CREATE OR REPLACE FUNCTION public.rpc_assign_shift_v2(
  p_tenant_id uuid,
  p_scope_type text DEFAULT 'EMPLOYEE',
  p_target_ids uuid[] DEFAULT ARRAY[]::uuid[],
  p_shift_id uuid DEFAULT NULL,
  p_work_schedule_id uuid DEFAULT NULL,
  p_effective_from date DEFAULT current_date,
  p_effective_to date DEFAULT NULL,
  p_status text DEFAULT 'PUBLISHED',
  p_replace_overlapping boolean DEFAULT true,
  p_deactivate_assignment_id uuid DEFAULT NULL,
  p_reason text DEFAULT '',
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_shift public.shifts%ROWTYPE;
  v_target uuid;
  v_emp public.employees%ROWTYPE;
  v_prev public.schedule_assignments%ROWTYPE;
  v_inserted uuid[] := ARRAY[]::uuid[];
  v_new_id uuid;
  v_warnings jsonb := '[]'::jsonb;
  v_leave_hit boolean;
  v_key text;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.assignment.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin assignment shift diperlukan.';
  END IF;

  IF p_deactivate_assignment_id IS NOT NULL THEN
    SELECT * INTO v_prev FROM public.schedule_assignments WHERE id = p_deactivate_assignment_id AND tenant_id = p_tenant_id FOR UPDATE;
    IF NOT FOUND THEN RAISE EXCEPTION 'Assignment tidak ditemukan pada tenant ini.'; END IF;
    UPDATE public.schedule_assignments SET is_active = false, status = 'CANCELLED', updated_at = now()
    WHERE id = v_prev.id;
    INSERT INTO public.schedule_assignment_history (tenant_id, assignment_id, action, scope_type, scope_target_id, previous_shift_id, effective_from, effective_to, reason, actor_user_id)
    VALUES (p_tenant_id, v_prev.id, 'DEACTIVATED', v_prev.scope_type, v_prev.scope_target_id, v_prev.shift_id, v_prev.effective_from, v_prev.effective_to, COALESCE(p_reason, ''), v_uid);
    INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, affected_employee_id, actor_user_id, payload)
    VALUES (p_tenant_id, 'ASSIGNMENT_REMOVED', 'ASSIGNMENT', v_prev.id,
      CASE WHEN v_prev.scope_type = 'EMPLOYEE' THEN v_prev.scope_target_id ELSE NULL END, v_uid,
      jsonb_build_object('reason', COALESCE(p_reason, '')));
    RETURN jsonb_build_object('deactivated_id', v_prev.id);
  END IF;

  IF p_shift_id IS NULL THEN RAISE EXCEPTION 'shift_id wajib diisi.'; END IF;
  IF p_status NOT IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED') THEN RAISE EXCEPTION 'Status assignment tidak valid.'; END IF;
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN RAISE EXCEPTION 'Tanggal akhir tidak boleh sebelum tanggal mulai.'; END IF;
  IF cardinality(p_target_ids) = 0 THEN RAISE EXCEPTION 'Minimal satu target assignment wajib dipilih.'; END IF;

  SELECT * INTO v_shift FROM public.shifts WHERE id = p_shift_id AND tenant_id = p_tenant_id AND is_active = true AND is_archived = false;
  IF NOT FOUND THEN RAISE EXCEPTION 'Shift tidak ditemukan, nonaktif, atau telah diarsipkan.'; END IF;

  FOREACH v_target IN ARRAY p_target_ids LOOP
    v_key := CASE WHEN NULLIF(trim(COALESCE(p_idempotency_key, '')), '') IS NOT NULL
      THEN trim(p_idempotency_key) || ':' || v_target::text ELSE NULL END;

    IF v_key IS NOT NULL AND EXISTS (SELECT 1 FROM public.schedule_assignments WHERE tenant_id = p_tenant_id AND idempotency_key = v_key) THEN
      SELECT id INTO v_new_id FROM public.schedule_assignments WHERE tenant_id = p_tenant_id AND idempotency_key = v_key LIMIT 1;
      v_inserted := array_append(v_inserted, v_new_id);
      CONTINUE;
    END IF;

    IF p_scope_type = 'EMPLOYEE' THEN
      SELECT * INTO v_emp FROM public.employees WHERE id = v_target AND tenant_id = p_tenant_id FOR UPDATE;
      IF NOT FOUND OR v_emp.is_active = false THEN
        RAISE EXCEPTION 'Karyawan % tidak ditemukan atau tidak aktif pada tenant ini.', v_target;
      END IF;
      SELECT EXISTS (
        SELECT 1 FROM public.leave_requests lr
        WHERE lr.tenant_id = p_tenant_id AND lr.employee_id = v_emp.id AND lr.status = 'APPROVED'
          AND lr.start_date <= COALESCE(p_effective_to, p_effective_from)
          AND lr.end_date >= p_effective_from
      ) INTO v_leave_hit;
      IF v_leave_hit THEN
        v_warnings := v_warnings || jsonb_build_array(jsonb_build_object(
          'employee_id', v_emp.id, 'type', 'APPROVED_LEAVE_CONFLICT',
          'message', format('Karyawan %s memiliki cuti disetujui pada periode ini.', v_emp.full_name)
        ));
      END IF;
    END IF;

    IF p_replace_overlapping THEN
      UPDATE public.schedule_assignments
      SET is_active = false, status = 'ARCHIVED', updated_at = now()
      WHERE tenant_id = p_tenant_id AND scope_type = p_scope_type AND scope_target_id = v_target
        AND is_active = true
        AND daterange(effective_from, COALESCE(effective_to, '9999-12-31'::date), '[]')
            && daterange(p_effective_from, COALESCE(p_effective_to, '9999-12-31'::date), '[]');
    ELSE
      IF EXISTS (
        SELECT 1 FROM public.schedule_assignments
        WHERE tenant_id = p_tenant_id AND scope_type = p_scope_type AND scope_target_id = v_target
          AND is_active = true AND status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'PUBLISHED')
          AND daterange(effective_from, COALESCE(effective_to, '9999-12-31'::date), '[]')
              && daterange(p_effective_from, COALESCE(p_effective_to, '9999-12-31'::date), '[]')
      ) THEN
        RAISE EXCEPTION 'Terdapat konflik assignment yang tumpang tindih untuk target %.', v_target;
      END IF;
    END IF;

    INSERT INTO public.schedule_assignments (
      tenant_id, scope_type, scope_target_id, work_schedule_id, shift_id,
      effective_from, effective_to, timezone_id, is_active, status,
      source_type, idempotency_key, created_by
    ) VALUES (
      p_tenant_id, p_scope_type, v_target, p_work_schedule_id, p_shift_id,
      p_effective_from, p_effective_to, v_shift.timezone_id, true, p_status,
      CASE WHEN cardinality(p_target_ids) > 1 THEN 'BULK' ELSE 'MANUAL' END,
      v_key, v_uid
    ) RETURNING id INTO v_new_id;

    INSERT INTO public.schedule_assignment_history (
      tenant_id, assignment_id, action, scope_type, scope_target_id, new_shift_id,
      effective_from, effective_to, reason, actor_user_id
    ) VALUES (
      p_tenant_id, v_new_id, CASE WHEN p_replace_overlapping THEN 'REPLACED' ELSE 'ASSIGNED' END,
      p_scope_type, v_target, p_shift_id, p_effective_from, p_effective_to, COALESCE(p_reason, ''), v_uid
    );

    INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, affected_employee_id, actor_user_id, payload)
    VALUES (p_tenant_id, 'ASSIGNMENT_CREATED', 'ASSIGNMENT', v_new_id,
      CASE WHEN p_scope_type = 'EMPLOYEE' THEN v_target ELSE NULL END, v_uid,
      jsonb_build_object('shift_id', p_shift_id, 'status', p_status, 'effective_from', p_effective_from));

    v_inserted := array_append(v_inserted, v_new_id);
  END LOOP;

  RETURN jsonb_build_object('assignment_ids', v_inserted, 'warnings', v_warnings);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_assign_shift_v2(uuid, text, uuid[], uuid, uuid, date, date, text, boolean, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_assign_shift_v2(uuid, text, uuid[], uuid, uuid, date, date, text, boolean, uuid, text, text) TO authenticated;

-- 10. RPC: Upsert Shift Rotation Rule
CREATE OR REPLACE FUNCTION public.rpc_upsert_shift_rotation_rule_v2(
  p_tenant_id uuid,
  p_rule_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_rotation_type text DEFAULT 'WEEKLY',
  p_cycle_length_days integer DEFAULT 7,
  p_pattern_steps jsonb DEFAULT '[]'::jsonb,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_min_rest_hours integer DEFAULT 11,
  p_max_weekly_hours integer DEFAULT 40,
  p_effective_from date DEFAULT current_date,
  p_effective_to date DEFAULT NULL,
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.shift_rotation_rules%ROWTYPE;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.rotation.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan rotasi shift diperlukan.';
  END IF;
  IF NULLIF(trim(COALESCE(p_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Kode dan nama aturan rotasi wajib diisi.';
  END IF;
  IF jsonb_typeof(p_pattern_steps) <> 'array' OR jsonb_array_length(p_pattern_steps) = 0 THEN
    RAISE EXCEPTION 'Pola langkah rotasi wajib memiliki minimal 1 shift.';
  END IF;

  IF p_rule_id IS NOT NULL THEN
    UPDATE public.shift_rotation_rules SET
      code = upper(trim(p_code)), name = trim(p_name), rotation_type = p_rotation_type,
      cycle_length_days = p_cycle_length_days, pattern_steps = p_pattern_steps,
      branch_id = p_branch_id, department_id = p_department_id,
      min_rest_hours = p_min_rest_hours, max_weekly_hours = p_max_weekly_hours,
      effective_from = p_effective_from, effective_to = p_effective_to,
      is_active = COALESCE(p_is_active, true), updated_by = v_uid, updated_at = now()
    WHERE id = p_rule_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
  END IF;

  IF v_row.id IS NULL THEN
    INSERT INTO public.shift_rotation_rules (
      tenant_id, code, name, rotation_type, cycle_length_days, pattern_steps,
      branch_id, department_id, min_rest_hours, max_weekly_hours,
      effective_from, effective_to, is_active, created_by, updated_by
    ) VALUES (
      p_tenant_id, upper(trim(p_code)), trim(p_name), p_rotation_type, p_cycle_length_days, p_pattern_steps,
      p_branch_id, p_department_id, p_min_rest_hours, p_max_weekly_hours,
      p_effective_from, p_effective_to, COALESCE(p_is_active, true), v_uid, v_uid
    )
    ON CONFLICT (tenant_id, code) DO UPDATE SET
      name = EXCLUDED.name, rotation_type = EXCLUDED.rotation_type,
      cycle_length_days = EXCLUDED.cycle_length_days, pattern_steps = EXCLUDED.pattern_steps,
      min_rest_hours = EXCLUDED.min_rest_hours, max_weekly_hours = EXCLUDED.max_weekly_hours,
      effective_to = EXCLUDED.effective_to, is_active = EXCLUDED.is_active,
      updated_by = v_uid, updated_at = now()
    RETURNING * INTO v_row;
  END IF;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'ROTATION_RULE_SAVED', 'ROTATION_RULE', v_row.id, v_uid, jsonb_build_object('code', v_row.code));
  RETURN jsonb_build_object('rule', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_shift_rotation_rule_v2(uuid, uuid, text, text, text, integer, jsonb, uuid, uuid, integer, integer, date, date, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_shift_rotation_rule_v2(uuid, uuid, text, text, text, integer, jsonb, uuid, uuid, integer, integer, date, date, boolean) TO authenticated;

-- 11. RPC: Generate Shift Rotation Preview (Never Auto-Publishes)
CREATE OR REPLACE FUNCTION public.rpc_generate_shift_rotation_preview_v2(
  p_tenant_id uuid,
  p_rotation_rule_id uuid,
  p_employee_ids uuid[],
  p_period_start date,
  p_period_end date,
  p_work_schedule_id uuid DEFAULT NULL,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_rule public.shift_rotation_rules%ROWTYPE;
  v_run public.shift_rotation_runs%ROWTYPE;
  v_steps_len integer;
  v_emp_id uuid;
  v_emp public.employees%ROWTYPE;
  v_d date;
  v_day_idx integer;
  v_step jsonb;
  v_shift_id uuid;
  v_candidates jsonb := '[]'::jsonb;
  v_conflicts jsonb := '[]'::jsonb;
  v_conflict_count integer := 0;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.rotation.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan rotasi shift diperlukan.';
  END IF;

  IF p_period_end < p_period_start OR (p_period_end - p_period_start) > 62 THEN
    RAISE EXCEPTION 'Rentang rotasi harus 1–62 hari.';
  END IF;
  IF cardinality(p_employee_ids) = 0 THEN
    RAISE EXCEPTION 'Minimal satu karyawan wajib dipilih untuk rotasi.';
  END IF;

  SELECT * INTO v_rule FROM public.shift_rotation_rules WHERE id = p_rotation_rule_id AND tenant_id = p_tenant_id AND is_active = true;
  IF NOT FOUND THEN RAISE EXCEPTION 'Aturan rotasi tidak ditemukan atau nonaktif.'; END IF;

  v_steps_len := jsonb_array_length(v_rule.pattern_steps);
  IF v_steps_len = 0 THEN RAISE EXCEPTION 'Aturan rotasi tidak memiliki langkah shift.'; END IF;

  FOREACH v_emp_id IN ARRAY p_employee_ids LOOP
    SELECT * INTO v_emp FROM public.employees WHERE id = v_emp_id AND tenant_id = p_tenant_id;
    IF NOT FOUND OR v_emp.is_active = false THEN
      v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
        'conflict_type', 'INACTIVE_EMPLOYEE', 'severity', 'BLOCKING', 'employee_id', v_emp_id,
        'conflict_date', p_period_start, 'description', 'Karyawan tidak aktif atau tidak ditemukan.'
      ));
      v_conflict_count := v_conflict_count + 1;
      CONTINUE;
    END IF;

    v_day_idx := 0;
    FOR v_d IN SELECT gs::date FROM generate_series(p_period_start::timestamp, p_period_end::timestamp, interval '1 day') gs LOOP
      v_step := v_rule.pattern_steps -> (v_day_idx % v_steps_len);
      v_shift_id := NULLIF(v_step->>'shift_id', '')::uuid;
      IF v_shift_id IS NOT NULL THEN
        IF EXISTS (
          SELECT 1 FROM public.leave_requests lr
          WHERE lr.tenant_id = p_tenant_id AND lr.employee_id = v_emp_id
            AND lr.status = 'APPROVED' AND v_d BETWEEN lr.start_date AND lr.end_date
        ) THEN
          v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
            'conflict_type', 'APPROVED_LEAVE_CONFLICT', 'severity', 'ERROR', 'employee_id', v_emp_id,
            'conflict_date', v_d, 'description', format('Rotasi %s bentrok dengan cuti disetujui %s.', v_d, v_emp.full_name)
          ));
          v_conflict_count := v_conflict_count + 1;
        ELSE
          v_candidates := v_candidates || jsonb_build_array(jsonb_build_object(
            'employee_id', v_emp_id, 'employee_name', v_emp.full_name,
            'work_date', v_d, 'shift_id', v_shift_id, 'shift_label', COALESCE(v_step->>'label', '')
          ));
        END IF;
      END IF;
      v_day_idx := v_day_idx + 1;
    END LOOP;
  END LOOP;

  INSERT INTO public.shift_rotation_runs (
    tenant_id, rotation_rule_id, work_schedule_id, period_start, period_end,
    target_employee_ids, status, candidate_entries, detected_conflicts, conflict_count,
    idempotency_key, requested_by
  ) VALUES (
    p_tenant_id, p_rotation_rule_id, p_work_schedule_id, p_period_start, p_period_end,
    p_employee_ids, 'PREVIEW', v_candidates, v_conflicts, v_conflict_count,
    NULLIF(trim(COALESCE(p_idempotency_key, '')), ''), v_uid
  ) RETURNING * INTO v_run;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'ROTATION_PREVIEW_CREATED', 'ROTATION_RUN', v_run.id, v_uid,
    jsonb_build_object('rule_id', p_rotation_rule_id, 'conflict_count', v_conflict_count));

  RETURN jsonb_build_object('rotation_run', to_jsonb(v_run));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_generate_shift_rotation_preview_v2(uuid, uuid, uuid[], date, date, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_generate_shift_rotation_preview_v2(uuid, uuid, uuid[], date, date, uuid, text) TO authenticated;

-- 12. RPC: Decide & Atomically Apply Shift Rotation Run
CREATE OR REPLACE FUNCTION public.rpc_decide_and_apply_shift_rotation_v2(
  p_tenant_id uuid,
  p_run_id uuid,
  p_action text, -- 'SUBMIT', 'APPROVE_AND_APPLY', 'REJECT', 'CANCEL'
  p_comment text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_run public.shift_rotation_runs%ROWTYPE;
  v_cand jsonb;
  v_applied_count integer := 0;
BEGIN
  PERFORM public.fn_sched_has_active_membership(p_tenant_id);
  SELECT * INTO v_run FROM public.shift_rotation_runs WHERE id = p_run_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Run rotasi tidak ditemukan pada tenant ini.'; END IF;

  CASE upper(p_action)
    WHEN 'SUBMIT' THEN
      IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.rotation.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
        RAISE EXCEPTION 'Akses ditolak untuk mengajukan rotasi.';
      END IF;
      IF v_run.status <> 'PREVIEW' THEN RAISE EXCEPTION 'Hanya run PREVIEW yang dapat diajukan.'; END IF;
      UPDATE public.shift_rotation_runs SET status = 'PENDING_APPROVAL', decision_note = COALESCE(p_comment, ''), updated_at = now()
      WHERE id = v_run.id RETURNING * INTO v_run;
      INSERT INTO public.schedule_approval_steps (tenant_id, entity_type, entity_id, step_order, approver_role, decision, comment)
      VALUES (p_tenant_id, 'ROTATION_RUN', v_run.id, 1, 'MANAGER_OR_HR', 'PENDING', COALESCE(p_comment, ''));
    WHEN 'APPROVE_AND_APPLY' THEN
      IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.schedule.publish', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
        RAISE EXCEPTION 'Akses ditolak: izin persetujuan & penerapan rotasi diperlukan.';
      END IF;
      IF v_run.requested_by = v_uid THEN
        RAISE EXCEPTION 'Self-approval tidak diizinkan untuk run rotasi sendiri.';
      END IF;
      IF v_run.status NOT IN ('PENDING_APPROVAL', 'PREVIEW') THEN
        RAISE EXCEPTION 'Run rotasi pada status % tidak dapat diterapkan.', v_run.status;
      END IF;
      FOR v_cand IN SELECT * FROM jsonb_array_elements(v_run.candidate_entries) LOOP
        UPDATE public.schedule_assignments SET is_active = false, status = 'ARCHIVED', updated_at = now()
        WHERE tenant_id = p_tenant_id AND scope_type = 'EMPLOYEE'
          AND scope_target_id = (v_cand->>'employee_id')::uuid
          AND is_active = true
          AND effective_from = (v_cand->>'work_date')::date
          AND effective_to = (v_cand->>'work_date')::date;

        INSERT INTO public.schedule_assignments (
          tenant_id, scope_type, scope_target_id, work_schedule_id, shift_id,
          effective_from, effective_to, work_date, is_active, status,
          source_type, source_ref_id, approved_by, approved_at, created_by
        ) VALUES (
          p_tenant_id, 'EMPLOYEE', (v_cand->>'employee_id')::uuid, v_run.work_schedule_id, (v_cand->>'shift_id')::uuid,
          (v_cand->>'work_date')::date, (v_cand->>'work_date')::date, (v_cand->>'work_date')::date,
          true, 'PUBLISHED', 'ROTATION', v_run.id, v_uid, now(), v_uid
        );
        v_applied_count := v_applied_count + 1;
      END LOOP;
      UPDATE public.shift_rotation_runs
      SET status = 'APPLIED', approved_by = v_uid, approved_at = now(), applied_at = now(), decision_note = COALESCE(p_comment, ''), updated_at = now()
      WHERE id = v_run.id RETURNING * INTO v_run;
      UPDATE public.schedule_approval_steps SET decision = 'APPROVED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
      WHERE tenant_id = p_tenant_id AND entity_type = 'ROTATION_RUN' AND entity_id = v_run.id AND decision = 'PENDING';
    WHEN 'REJECT' THEN
      IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.schedule.publish', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)) THEN
        RAISE EXCEPTION 'Akses ditolak untuk menolak rotasi.';
      END IF;
      UPDATE public.shift_rotation_runs SET status = 'REJECTED', approved_by = v_uid, approved_at = now(), decision_note = COALESCE(p_comment, ''), updated_at = now()
      WHERE id = v_run.id RETURNING * INTO v_run;
      UPDATE public.schedule_approval_steps SET decision = 'REJECTED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
      WHERE tenant_id = p_tenant_id AND entity_type = 'ROTATION_RUN' AND entity_id = v_run.id AND decision = 'PENDING';
    WHEN 'CANCEL' THEN
      UPDATE public.shift_rotation_runs SET status = 'CANCELLED', decision_note = COALESCE(p_comment, ''), updated_at = now()
      WHERE id = v_run.id RETURNING * INTO v_run;
    ELSE
      RAISE EXCEPTION 'Aksi rotasi tidak dikenal: %', p_action;
  END CASE;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'ROTATION_' || v_run.status, 'ROTATION_RUN', v_run.id, v_uid,
    jsonb_build_object('applied_count', v_applied_count, 'comment', COALESCE(p_comment, '')));
  RETURN jsonb_build_object('rotation_run', to_jsonb(v_run), 'applied_count', v_applied_count);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_decide_and_apply_shift_rotation_v2(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_decide_and_apply_shift_rotation_v2(uuid, uuid, text, text) TO authenticated;

-- 13. RPC: Submit Peer Shift Exchange Request
CREATE OR REPLACE FUNCTION public.rpc_submit_shift_exchange_v2(
  p_tenant_id uuid,
  p_target_employee_id uuid,
  p_requester_date date,
  p_target_date date,
  p_requester_shift_id uuid,
  p_target_shift_id uuid,
  p_reason text DEFAULT '',
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req_emp_id uuid;
  v_req_emp public.employees%ROWTYPE;
  v_tgt_emp public.employees%ROWTYPE;
  v_ex public.shift_exchange_requests%ROWTYPE;
  v_warnings jsonb := '[]'::jsonb;
BEGIN
  v_req_emp_id := public.fn_sched_has_active_membership(p_tenant_id);
  IF v_req_emp_id IS NULL THEN
    RAISE EXCEPTION 'Akun belum terhubung dengan data karyawan aktif.';
  END IF;
  IF p_target_employee_id = v_req_emp_id THEN
    RAISE EXCEPTION 'Tidak dapat menukar shift dengan diri sendiri.';
  END IF;
  IF NULLIF(trim(COALESCE(p_idempotency_key, '')), '') IS NOT NULL THEN
    SELECT * INTO v_ex FROM public.shift_exchange_requests
    WHERE tenant_id = p_tenant_id AND idempotency_key = trim(p_idempotency_key) LIMIT 1;
    IF FOUND THEN RETURN jsonb_build_object('exchange', to_jsonb(v_ex), 'idempotent_replay', true); END IF;
  END IF;

  SELECT * INTO v_req_emp FROM public.employees WHERE id = v_req_emp_id AND tenant_id = p_tenant_id AND is_active = true;
  SELECT * INTO v_tgt_emp FROM public.employees WHERE id = p_target_employee_id AND tenant_id = p_tenant_id AND is_active = true;
  IF v_req_emp.id IS NULL OR v_tgt_emp.id IS NULL THEN
    RAISE EXCEPTION 'Kedua karyawan harus aktif dan berada pada tenant yang sama.';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.shifts WHERE id = p_requester_shift_id AND tenant_id = p_tenant_id AND is_active = true AND is_archived = false)
     OR NOT EXISTS (SELECT 1 FROM public.shifts WHERE id = p_target_shift_id AND tenant_id = p_tenant_id AND is_active = true AND is_archived = false) THEN
    RAISE EXCEPTION 'Kedua shift yang ditukar harus valid dan aktif pada tenant ini.';
  END IF;

  -- Check approved leave conflict for either employee
  IF EXISTS (
    SELECT 1 FROM public.leave_requests lr
    WHERE lr.tenant_id = p_tenant_id AND lr.status = 'APPROVED'
      AND ((lr.employee_id = v_req_emp.id AND p_target_date BETWEEN lr.start_date AND lr.end_date)
           OR (lr.employee_id = v_tgt_emp.id AND p_requester_date BETWEEN lr.start_date AND lr.end_date))
  ) THEN
    RAISE EXCEPTION 'Pertukaran shift ditolak: salah satu karyawan memiliki cuti disetujui pada tanggal terkait.';
  END IF;

  INSERT INTO public.shift_exchange_requests (
    tenant_id, requester_employee_id, target_employee_id, requester_date, target_date,
    requester_shift_id, target_shift_id, reason, status, validation_warnings,
    idempotency_key, created_by
  ) VALUES (
    p_tenant_id, v_req_emp.id, v_tgt_emp.id, p_requester_date, p_target_date,
    p_requester_shift_id, p_target_shift_id, COALESCE(p_reason, ''), 'PENDING', v_warnings,
    NULLIF(trim(COALESCE(p_idempotency_key, '')), ''), v_uid
  ) RETURNING * INTO v_ex;

  INSERT INTO public.schedule_approval_steps (tenant_id, entity_type, entity_id, step_order, approver_role, decision)
  VALUES (p_tenant_id, 'EXCHANGE', v_ex.id, 1, 'MANAGER_OR_HR', 'PENDING');

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, affected_employee_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'EXCHANGE_SUBMITTED', 'EXCHANGE', v_ex.id, v_tgt_emp.id, v_uid,
    jsonb_build_object('requester_date', p_requester_date, 'target_date', p_target_date));

  RETURN jsonb_build_object('exchange', to_jsonb(v_ex));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_submit_shift_exchange_v2(uuid, uuid, date, date, uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_shift_exchange_v2(uuid, uuid, date, date, uuid, uuid, text, text) TO authenticated;

-- 14. RPC: Decide Peer Shift Exchange (ATOMIC 2-Employee Swap)
CREATE OR REPLACE FUNCTION public.rpc_decide_shift_exchange_v2(
  p_tenant_id uuid,
  p_exchange_id uuid,
  p_action text, -- 'APPROVE', 'REJECT', 'CANCEL'
  p_comment text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_emp_id uuid;
  v_ex public.shift_exchange_requests%ROWTYPE;
  v_req_a_id uuid;
  v_tgt_a_id uuid;
BEGIN
  v_emp_id := public.fn_sched_has_active_membership(p_tenant_id);
  SELECT * INTO v_ex FROM public.shift_exchange_requests WHERE id = p_exchange_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Permintaan tukar shift tidak ditemukan pada tenant ini.'; END IF;
  IF v_ex.status <> 'PENDING' THEN RAISE EXCEPTION 'Permintaan sudah diproses dengan status %.', v_ex.status; END IF;

  IF upper(p_action) = 'CANCEL' THEN
    IF v_ex.requester_employee_id IS DISTINCT FROM v_emp_id AND v_ex.created_by IS DISTINCT FROM v_uid THEN
      RAISE EXCEPTION 'Hanya pengaju yang dapat membatalkan permintaan tukar shift ini.';
    END IF;
    UPDATE public.shift_exchange_requests SET status = 'CANCELLED', decision_note = COALESCE(p_comment, ''), version = version + 1, updated_at = now()
    WHERE id = v_ex.id RETURNING * INTO v_ex;
    UPDATE public.schedule_approval_steps SET decision = 'CANCELLED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
    WHERE tenant_id = p_tenant_id AND entity_type = 'EXCHANGE' AND entity_id = v_ex.id AND decision = 'PENDING';
  ELSE
    IF NOT (
      public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.exchange.approve', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
    ) THEN
      RAISE EXCEPTION 'Akses ditolak: izin persetujuan tukar shift diperlukan.';
    END IF;
    IF v_ex.created_by = v_uid THEN
      RAISE EXCEPTION 'Self-approval tidak diizinkan untuk pertukaran shift sendiri.';
    END IF;

    IF upper(p_action) = 'APPROVE' THEN
      -- Re-validate approved leave conflict inside transaction
      IF EXISTS (
        SELECT 1 FROM public.leave_requests lr
        WHERE lr.tenant_id = p_tenant_id AND lr.status = 'APPROVED'
          AND ((lr.employee_id = v_ex.requester_employee_id AND v_ex.target_date BETWEEN lr.start_date AND lr.end_date)
               OR (lr.employee_id = v_ex.target_employee_id AND v_ex.requester_date BETWEEN lr.start_date AND lr.end_date))
      ) THEN
        RAISE EXCEPTION 'Tidak dapat menyetujui: salah satu karyawan memiliki cuti disetujui.';
      END IF;

      -- Atomic swap: lock both employees in deterministic UUID order to prevent deadlocks
      PERFORM 1 FROM public.employees
      WHERE tenant_id = p_tenant_id AND id IN (v_ex.requester_employee_id, v_ex.target_employee_id)
      ORDER BY id FOR UPDATE;

      -- Deactivate any single-day existing override on swap dates for both employees
      UPDATE public.schedule_assignments SET is_active = false, status = 'ARCHIVED', updated_at = now()
      WHERE tenant_id = p_tenant_id AND scope_type = 'EMPLOYEE' AND is_active = true
        AND ((scope_target_id = v_ex.requester_employee_id AND effective_from = v_ex.target_date AND effective_to = v_ex.target_date)
          OR (scope_target_id = v_ex.target_employee_id AND effective_from = v_ex.requester_date AND effective_to = v_ex.requester_date));

      -- Insert BOTH swapped assignments atomically (never updates only one employee)
      INSERT INTO public.schedule_assignments (
        tenant_id, scope_type, scope_target_id, shift_id, effective_from, effective_to, work_date,
        is_active, status, source_type, source_ref_id, approved_by, approved_at, created_by
      ) VALUES (
        p_tenant_id, 'EMPLOYEE', v_ex.requester_employee_id, v_ex.target_shift_id,
        v_ex.target_date, v_ex.target_date, v_ex.target_date,
        true, 'PUBLISHED', 'EXCHANGE', v_ex.id, v_uid, now(), v_uid
      ) RETURNING id INTO v_req_a_id;

      INSERT INTO public.schedule_assignments (
        tenant_id, scope_type, scope_target_id, shift_id, effective_from, effective_to, work_date,
        is_active, status, source_type, source_ref_id, approved_by, approved_at, created_by
      ) VALUES (
        p_tenant_id, 'EMPLOYEE', v_ex.target_employee_id, v_ex.requester_shift_id,
        v_ex.requester_date, v_ex.requester_date, v_ex.requester_date,
        true, 'PUBLISHED', 'EXCHANGE', v_ex.id, v_uid, now(), v_uid
      ) RETURNING id INTO v_tgt_a_id;

      INSERT INTO public.schedule_assignment_history (tenant_id, assignment_id, action, scope_type, scope_target_id, previous_shift_id, new_shift_id, effective_from, effective_to, reason, actor_user_id)
      VALUES
        (p_tenant_id, v_req_a_id, 'REPLACED', 'EMPLOYEE', v_ex.requester_employee_id, v_ex.requester_shift_id, v_ex.target_shift_id, v_ex.target_date, v_ex.target_date, 'Atomic shift exchange approved', v_uid),
        (p_tenant_id, v_tgt_a_id, 'REPLACED', 'EMPLOYEE', v_ex.target_employee_id, v_ex.target_shift_id, v_ex.requester_shift_id, v_ex.requester_date, v_ex.requester_date, 'Atomic shift exchange approved', v_uid);

      UPDATE public.shift_exchange_requests
      SET status = 'APPROVED', requester_assignment_id = v_req_a_id, target_assignment_id = v_tgt_a_id,
          decided_by = v_uid, decided_at = now(), decision_note = COALESCE(p_comment, ''), version = version + 1, updated_at = now()
      WHERE id = v_ex.id RETURNING * INTO v_ex;

      UPDATE public.schedule_approval_steps SET decision = 'APPROVED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
      WHERE tenant_id = p_tenant_id AND entity_type = 'EXCHANGE' AND entity_id = v_ex.id AND decision = 'PENDING';
    ELSIF upper(p_action) = 'REJECT' THEN
      UPDATE public.shift_exchange_requests
      SET status = 'REJECTED', decided_by = v_uid, decided_at = now(), decision_note = COALESCE(p_comment, ''), version = version + 1, updated_at = now()
      WHERE id = v_ex.id RETURNING * INTO v_ex;
      UPDATE public.schedule_approval_steps SET decision = 'REJECTED', approver_user_id = v_uid, comment = COALESCE(p_comment, ''), decided_at = now()
      WHERE tenant_id = p_tenant_id AND entity_type = 'EXCHANGE' AND entity_id = v_ex.id AND decision = 'PENDING';
    ELSE
      RAISE EXCEPTION 'Aksi pertukaran shift tidak dikenal: %', p_action;
    END IF;
  END IF;

  INSERT INTO public.schedule_events (tenant_id, event_type, entity_type, entity_id, affected_employee_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'EXCHANGE_' || v_ex.status, 'EXCHANGE', v_ex.id, v_ex.requester_employee_id, v_uid,
    jsonb_build_object('target_employee_id', v_ex.target_employee_id, 'comment', COALESCE(p_comment, '')));

  RETURN jsonb_build_object('exchange', to_jsonb(v_ex));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_decide_shift_exchange_v2(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_decide_shift_exchange_v2(uuid, uuid, text, text) TO authenticated;

-- 15. RPC: Resolve Official PUBLISHED Schedule Range (never leaks DRAFT to employees)
CREATE OR REPLACE FUNCTION public.rpc_resolve_published_schedule_v2(
  p_tenant_id uuid,
  p_start_date date,
  p_end_date date,
  p_employee_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_self_emp_id uuid;
  v_target_emp_id uuid;
  v_emp public.employees%ROWTYPE;
  v_d date;
  v_items jsonb := '[]'::jsonb;
  v_assign record;
  v_shift record;
  v_leave record;
  v_ot record;
BEGIN
  v_self_emp_id := public.fn_sched_has_active_membership(p_tenant_id);
  v_target_emp_id := COALESCE(p_employee_id, v_self_emp_id);
  IF v_target_emp_id IS NULL THEN
    RETURN jsonb_build_object('days', '[]'::jsonb);
  END IF;
  IF v_target_emp_id IS DISTINCT FROM v_self_emp_id
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.view.team', NULL, NULL, v_target_emp_id)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.view_team', NULL, NULL, v_target_emp_id)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat jadwal karyawan ini.';
  END IF;
  IF p_end_date < p_start_date OR (p_end_date - p_start_date) > 62 THEN
    RAISE EXCEPTION 'Rentang jadwal harus 1–62 hari.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_target_emp_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  FOR v_d IN SELECT gs::date FROM generate_series(p_start_date::timestamp, p_end_date::timestamp, interval '1 day') gs LOOP
    SELECT * INTO v_assign
    FROM public.schedule_assignments sa
    WHERE sa.tenant_id = p_tenant_id
      AND sa.is_active = true
      AND sa.status = 'PUBLISHED' -- STRICT: DRAFT/PENDING never leak as official
      AND sa.effective_from <= v_d
      AND (sa.effective_to IS NULL OR sa.effective_to >= v_d)
      AND (
        (sa.scope_type = 'EMPLOYEE' AND sa.scope_target_id = v_target_emp_id)
        OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = v_emp.department_id)
        OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = v_emp.branch_id)
      )
    ORDER BY
      CASE sa.scope_type WHEN 'EMPLOYEE' THEN 1 WHEN 'TEAM' THEN 2 WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 4 END ASC,
      (sa.source_type = 'EXCHANGE') DESC,
      sa.effective_from DESC
    LIMIT 1;

    v_shift := NULL;
    IF v_assign.id IS NOT NULL THEN
      SELECT * INTO v_shift FROM public.shifts WHERE id = v_assign.shift_id AND tenant_id = p_tenant_id;
    END IF;

    SELECT id, status INTO v_leave FROM public.leave_requests
    WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp_id
      AND status = 'APPROVED' AND v_d BETWEEN start_date AND end_date
    LIMIT 1;

    SELECT id, status, COALESCE(approved_minutes, estimated_minutes, duration_minutes, 0) AS mins
    INTO v_ot FROM public.overtime_requests
    WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp_id
      AND work_date = v_d AND status IN ('PENDING', 'SUBMITTED', 'APPROVED')
    LIMIT 1;

    v_items := v_items || jsonb_build_array(jsonb_build_object(
      'work_date', v_d,
      'assignment_id', v_assign.id,
      'source_type', v_assign.source_type,
      'shift_id', v_shift.id,
      'shift_code', v_shift.code,
      'shift_name', v_shift.name,
      'start_time', v_shift.start_time,
      'end_time', v_shift.end_time,
      'is_overnight', COALESCE(v_shift.is_overnight, false),
      'has_approved_leave', (v_leave.id IS NOT NULL),
      'leave_request_id', v_leave.id,
      'planned_overtime_id', v_ot.id,
      'planned_overtime_minutes', COALESCE(v_ot.mins, 0),
      'planned_overtime_status', v_ot.status
    ));
  END LOOP;

  RETURN jsonb_build_object('employee_id', v_target_emp_id, 'days', v_items, 'synced_at', now());
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_resolve_published_schedule_v2(uuid, date, date, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_resolve_published_schedule_v2(uuid, date, date, uuid) TO authenticated;

-- 16. RPC: Single Round-Trip Scheduling Bootstrap (Strictly Role-Scoped)
CREATE OR REPLACE FUNCTION public.rpc_get_scheduling_bootstrap_v2(
  p_tenant_id uuid,
  p_start_date date DEFAULT current_date,
  p_end_date date DEFAULT (current_date + 30)
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_self_emp_id uuid;
  v_can_team boolean;
  v_can_manage boolean;
  v_shifts jsonb;
  v_schedules jsonb;
  v_assignments jsonb;
  v_rules jsonb;
  v_runs jsonb;
  v_exchanges jsonb;
  v_conflicts jsonb;
  v_events jsonb;
  v_overtime jsonb;
  v_employees jsonb;
BEGIN
  v_self_emp_id := public.fn_sched_has_active_membership(p_tenant_id);
  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.schedule.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.shift.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_team := v_can_manage
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.view.team', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL);

  SELECT COALESCE(jsonb_agg(to_jsonb(s) ORDER BY s.code), '[]'::jsonb) INTO v_shifts
  FROM public.shifts s
  WHERE s.tenant_id = p_tenant_id AND (v_can_manage OR (s.is_active = true AND s.is_archived = false));

  SELECT COALESCE(jsonb_agg(to_jsonb(ws) ORDER BY ws.effective_from DESC), '[]'::jsonb) INTO v_schedules
  FROM public.work_schedules ws
  WHERE ws.tenant_id = p_tenant_id AND (v_can_team OR ws.status = 'PUBLISHED');

  SELECT COALESCE(jsonb_agg(to_jsonb(sa) ORDER BY sa.effective_from DESC), '[]'::jsonb) INTO v_assignments
  FROM (
    SELECT * FROM public.schedule_assignments
    WHERE tenant_id = p_tenant_id AND is_active = true
      AND effective_from <= p_end_date AND (effective_to IS NULL OR effective_to >= p_start_date)
      AND (v_can_team OR (status = 'PUBLISHED' AND (scope_type <> 'EMPLOYEE' OR scope_target_id = v_self_emp_id)))
    ORDER BY effective_from DESC LIMIT 300
  ) sa;

  SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.code), '[]'::jsonb) INTO v_rules
  FROM public.shift_rotation_rules r
  WHERE r.tenant_id = p_tenant_id AND (v_can_team OR r.is_active = true);

  SELECT COALESCE(jsonb_agg(to_jsonb(rr) ORDER BY rr.created_at DESC), '[]'::jsonb) INTO v_runs
  FROM (
    SELECT * FROM public.shift_rotation_runs
    WHERE tenant_id = p_tenant_id AND v_can_team
    ORDER BY created_at DESC LIMIT 50
  ) rr;

  SELECT COALESCE(jsonb_agg(to_jsonb(ex) ORDER BY ex.created_at DESC), '[]'::jsonb) INTO v_exchanges
  FROM (
    SELECT * FROM public.shift_exchange_requests
    WHERE tenant_id = p_tenant_id
      AND (v_can_team OR requester_employee_id = v_self_emp_id OR target_employee_id = v_self_emp_id)
    ORDER BY created_at DESC LIMIT 100
  ) ex;

  SELECT COALESCE(jsonb_agg(to_jsonb(c) ORDER BY c.detected_at DESC), '[]'::jsonb) INTO v_conflicts
  FROM (
    SELECT * FROM public.schedule_conflicts
    WHERE tenant_id = p_tenant_id AND status = 'OPEN'
      AND (v_can_team OR employee_id = v_self_emp_id)
    ORDER BY detected_at DESC LIMIT 100
  ) c;

  SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.recorded_at DESC), '[]'::jsonb) INTO v_events
  FROM (
    SELECT * FROM public.schedule_events
    WHERE tenant_id = p_tenant_id
      AND (v_can_team OR affected_employee_id = v_self_emp_id)
    ORDER BY recorded_at DESC LIMIT 50
  ) ev;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ot.id, 'employee_id', ot.employee_id, 'work_date', ot.work_date,
    'planned_start_at', ot.planned_start_at, 'planned_end_at', ot.planned_end_at,
    'estimated_minutes', COALESCE(ot.estimated_minutes, ot.duration_minutes, 0),
    'approved_minutes', ot.approved_minutes, 'status', ot.status,
    'overtime_type', ot.overtime_type
  ) ORDER BY ot.work_date DESC), '[]'::jsonb) INTO v_overtime
  FROM (
    SELECT * FROM public.overtime_requests
    WHERE tenant_id = p_tenant_id
      AND work_date BETWEEN p_start_date AND p_end_date
      AND (v_can_team OR employee_id = v_self_emp_id)
    ORDER BY work_date DESC LIMIT 100
  ) ot;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', e.id, 'employee_code', e.employee_code, 'full_name', e.full_name,
    'branch_id', e.branch_id, 'department_id', e.department_id,
    'is_active', e.is_active
  ) ORDER BY e.full_name), '[]'::jsonb) INTO v_employees
  FROM (
    SELECT id, employee_code, full_name, branch_id, department_id, is_active
    FROM public.employees
    WHERE tenant_id = p_tenant_id AND is_active = true
    ORDER BY full_name LIMIT 200
  ) e;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'can_team', v_can_team,
    'can_manage', v_can_manage,
    'shifts', v_shifts,
    'schedules', v_schedules,
    'assignments', v_assignments,
    'rotation_rules', v_rules,
    'rotation_runs', v_runs,
    'exchange_requests', v_exchanges,
    'conflicts', v_conflicts,
    'events', v_events,
    'planned_overtime', v_overtime,
    'employees', v_employees
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_scheduling_bootstrap_v2(uuid, date, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_scheduling_bootstrap_v2(uuid, date, date) TO authenticated;

-- 17. Enroll all Phase 03C tables in supabase_realtime & set REPLICA IDENTITY FULL
DO $$
DECLARE
  t text;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    CREATE PUBLICATION supabase_realtime;
  END IF;
  FOREACH t IN ARRAY ARRAY[
    'shifts', 'work_schedules', 'schedule_assignments', 'schedule_assignment_history',
    'schedule_exceptions', 'shift_rotation_rules', 'shift_rotation_runs',
    'shift_exchange_requests', 'schedule_conflicts', 'schedule_approval_steps',
    'schedule_events', 'overtime_requests'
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
