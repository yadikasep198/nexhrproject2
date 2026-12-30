-- =============================================================================
-- NexHR Migration: Phase 02D — Shift Attendance & Time Tracking Engine
-- Date: 2026-12-29
-- Strictly additive & idempotent extension on top of:
--   public.shifts (UI-02), public.shift_assignments (UI-02),
--   public.attendance_records (UI-02 / Phase 02A), public.attendance_daily_summaries (Phase 02A),
--   public.employees (UI-01F / Phase 01), public.memberships (Phase 01A/01B).
--
-- Security & Schema Verification:
--   - Uses live-verified memberships columns: m.user_id, m.is_active, m.lifecycle_state, m.status, m.scope_type
--   - Uses live-verified 5-arg signature: public.rpc_check_tenant_permission_v2(p_tenant_id, p_perm, branch, dept, emp)
--   - RLS enabled on every new table; zero policies granted to anon; direct client writes blocked
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Server timestamps (now()) are authoritative UTC; work_date is resolved in shift/company timezone
--   - Overnight shifts keep one work_date & one session across midnight (zero negative durations)
--   - Schedule edits append immutable history and NEVER silently overwrite finalized attendance
-- =============================================================================

-- 1. Seed canonical Phase 02D shift & schedule permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('attendance.shift.manage', 'attendance', 'Kelola definisi shift fleksibel tenant', TRUE),
  ('attendance.schedule.manage', 'attendance', 'Kelola template jadwal & pengecualian jadwal', TRUE),
  ('attendance.schedule.assign', 'attendance', 'Tetapkan jadwal shift karyawan/tim/departemen/cabang', TRUE),
  ('attendance.schedule.view_team', 'attendance', 'Lihat jadwal shift tim sesuai cakupan', FALSE)
ON CONFLICT (code) DO NOTHING;

-- 2. Extend public.shifts with configurable tenant-owned shift attributes
ALTER TABLE IF EXISTS public.shifts
  ADD COLUMN IF NOT EXISTS shift_type text NOT NULL DEFAULT 'REGULAR'
    CHECK (shift_type IN ('REGULAR', 'MORNING', 'AFTERNOON', 'NIGHT', 'ROTATING', 'FLEXIBLE', 'SPLIT', 'CUSTOM')),
  ADD COLUMN IF NOT EXISTS work_duration_target_minutes integer NOT NULL DEFAULT 480
    CHECK (work_duration_target_minutes BETWEEN 0 AND 1440),
  ADD COLUMN IF NOT EXISTS check_in_tolerance_minutes integer NOT NULL DEFAULT 15
    CHECK (check_in_tolerance_minutes BETWEEN 0 AND 240),
  ADD COLUMN IF NOT EXISTS check_out_tolerance_minutes integer NOT NULL DEFAULT 0
    CHECK (check_out_tolerance_minutes BETWEEN 0 AND 240),
  ADD COLUMN IF NOT EXISTS grace_period_minutes integer NOT NULL DEFAULT 5
    CHECK (grace_period_minutes BETWEEN 0 AND 120),
  ADD COLUMN IF NOT EXISTS applicable_days integer[] NOT NULL DEFAULT ARRAY[1,2,3,4,5],
  ADD COLUMN IF NOT EXISTS deduct_break_from_work boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS split_break_start time NULL,
  ADD COLUMN IF NOT EXISTS split_break_end time NULL,
  ADD COLUMN IF NOT EXISTS timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  ADD COLUMN IF NOT EXISTS effective_date date NOT NULL DEFAULT current_date,
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS updated_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX IF NOT EXISTS idx_shifts_tenant_active
  ON public.shifts (tenant_id, is_active, code);

-- 3. Reusable Work Schedule Templates
CREATE TABLE IF NOT EXISTS public.work_schedules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  code text NOT NULL,
  name text NOT NULL,
  default_shift_id uuid NOT NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  working_days integer[] NOT NULL DEFAULT ARRAY[1,2,3,4,5],
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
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

CREATE INDEX IF NOT EXISTS idx_work_schedules_tenant_active
  ON public.work_schedules (tenant_id, branch_id, is_active);

-- 4. Effective-Dated Schedule Assignments (EMPLOYEE / TEAM / DEPARTMENT / BRANCH)
CREATE TABLE IF NOT EXISTS public.schedule_assignments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  scope_type text NOT NULL CHECK (scope_type IN ('EMPLOYEE', 'TEAM', 'DEPARTMENT', 'BRANCH')),
  scope_target_id uuid NOT NULL,
  work_schedule_id uuid NULL REFERENCES public.work_schedules(id) ON DELETE SET NULL,
  shift_id uuid NOT NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  effective_from date NOT NULL,
  effective_to date NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE INDEX IF NOT EXISTS idx_schedule_assignments_lookup
  ON public.schedule_assignments (tenant_id, scope_type, scope_target_id, is_active, effective_from DESC);

-- 5. Immutable Schedule Assignment History (preserves prior schedules on change)
CREATE TABLE IF NOT EXISTS public.schedule_assignment_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assignment_id uuid NULL REFERENCES public.schedule_assignments(id) ON DELETE SET NULL,
  action text NOT NULL CHECK (action IN ('ASSIGNED', 'REPLACED', 'DEACTIVATED', 'EXCEPTION_CREATED')),
  scope_type text NOT NULL,
  scope_target_id uuid NOT NULL,
  previous_shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  new_shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  effective_from date NOT NULL,
  effective_to date NULL,
  reason text NOT NULL DEFAULT '',
  actor_user_id uuid NULL REFERENCES auth.users(id),
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_schedule_history_tenant_time
  ON public.schedule_assignment_history (tenant_id, recorded_at DESC);

-- 6. Schedule Exceptions (Holiday, Rest Day, Swap, Temporary Shift, Special Hours)
CREATE TABLE IF NOT EXISTS public.schedule_exceptions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  exception_date date NOT NULL,
  exception_type text NOT NULL
    CHECK (exception_type IN ('HOLIDAY', 'REST_DAY', 'SHIFT_SWAP', 'TEMPORARY_SHIFT', 'SPECIAL_HOURS')),
  override_shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  note text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_schedule_exceptions_lookup
  ON public.schedule_exceptions (tenant_id, exception_date, employee_id, branch_id, is_active);

-- 7. Append-Only Attendance Break Events (supports multiple break periods)
CREATE TABLE IF NOT EXISTS public.attendance_break_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  attendance_record_id uuid NOT NULL REFERENCES public.attendance_records(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  event_type text NOT NULL CHECK (event_type IN ('START', 'END')),
  idempotency_key text NOT NULL,
  server_recorded_at timestamptz NOT NULL DEFAULT now(),
  actor_user_id uuid NULL REFERENCES auth.users(id),
  note text NOT NULL DEFAULT '',
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_attendance_break_events_record
  ON public.attendance_break_events (tenant_id, attendance_record_id, server_recorded_at ASC);

-- 8. Extend attendance_records & attendance_daily_summaries with time-tracking rollups
ALTER TABLE IF EXISTS public.attendance_records
  ADD COLUMN IF NOT EXISTS gross_duration_minutes integer NOT NULL DEFAULT 0 CHECK (gross_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS break_duration_minutes integer NOT NULL DEFAULT 0 CHECK (break_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS net_working_duration_minutes integer NOT NULL DEFAULT 0 CHECK (net_working_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS scheduled_work_minutes integer NOT NULL DEFAULT 0 CHECK (scheduled_work_minutes >= 0),
  ADD COLUMN IF NOT EXISTS variance_minutes integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS break_status text NOT NULL DEFAULT 'NO_BREAK'
    CHECK (break_status IN ('NO_BREAK', 'ON_BREAK', 'COMPLETED', 'UNRECORDED')),
  ADD COLUMN IF NOT EXISTS work_timezone_id text NOT NULL DEFAULT 'Asia/Jakarta',
  ADD COLUMN IF NOT EXISTS scheduled_start_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS scheduled_end_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS reconciled_at timestamptz NULL;

ALTER TABLE IF EXISTS public.attendance_daily_summaries
  ADD COLUMN IF NOT EXISTS gross_duration_minutes integer NOT NULL DEFAULT 0 CHECK (gross_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS break_duration_minutes integer NOT NULL DEFAULT 0 CHECK (break_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS net_working_duration_minutes integer NOT NULL DEFAULT 0 CHECK (net_working_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS scheduled_work_minutes integer NOT NULL DEFAULT 0 CHECK (scheduled_work_minutes >= 0),
  ADD COLUMN IF NOT EXISTS variance_minutes integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS is_overnight boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS work_timezone_id text NOT NULL DEFAULT 'Asia/Jakarta';

-- 9. Enable RLS & Enforce Zero-Trust Tenant Isolation (ZERO TO anon)
ALTER TABLE public.work_schedules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_assignment_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.schedule_exceptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_break_events ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS work_schedules_tenant_read ON public.work_schedules;
CREATE POLICY work_schedules_tenant_read ON public.work_schedules
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = work_schedules.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS work_schedules_no_direct_write ON public.work_schedules;
CREATE POLICY work_schedules_no_direct_write ON public.work_schedules
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS schedule_assignments_scoped_read ON public.schedule_assignments;
CREATE POLICY schedule_assignments_scoped_read ON public.schedule_assignments
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = schedule_assignments.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          (schedule_assignments.scope_type = 'EMPLOYEE' AND m.employee_id = schedule_assignments.scope_target_id)
          OR schedule_assignments.scope_type IN ('BRANCH', 'DEPARTMENT', 'TEAM')
          OR public.rpc_check_tenant_permission_v2(schedule_assignments.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_assignments.tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS schedule_assignments_no_direct_write ON public.schedule_assignments;
CREATE POLICY schedule_assignments_no_direct_write ON public.schedule_assignments
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS schedule_history_admin_read ON public.schedule_assignment_history;
CREATE POLICY schedule_history_admin_read ON public.schedule_assignment_history
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = schedule_assignment_history.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          (schedule_assignment_history.scope_type = 'EMPLOYEE' AND m.employee_id = schedule_assignment_history.scope_target_id)
          OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS schedule_history_no_direct_write ON public.schedule_assignment_history;
CREATE POLICY schedule_history_no_direct_write ON public.schedule_assignment_history
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS schedule_exceptions_tenant_read ON public.schedule_exceptions;
CREATE POLICY schedule_exceptions_tenant_read ON public.schedule_exceptions
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = schedule_exceptions.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          schedule_exceptions.employee_id IS NULL
          OR schedule_exceptions.employee_id = m.employee_id
          OR public.rpc_check_tenant_permission_v2(schedule_exceptions.tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(schedule_exceptions.tenant_id, 'attendance.schedule.manage', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS schedule_exceptions_no_direct_write ON public.schedule_exceptions;
CREATE POLICY schedule_exceptions_no_direct_write ON public.schedule_exceptions
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS attendance_break_events_scoped_read ON public.attendance_break_events;
CREATE POLICY attendance_break_events_scoped_read ON public.attendance_break_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_break_events.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = attendance_break_events.employee_id
          OR public.rpc_check_tenant_permission_v2(attendance_break_events.tenant_id, 'attendance.read.team', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS attendance_break_events_no_direct_write ON public.attendance_break_events;
CREATE POLICY attendance_break_events_no_direct_write ON public.attendance_break_events
  FOR INSERT TO authenticated WITH CHECK (false);

-- 10. Server-Authoritative Phase 02D RPCs (9 total)

-- 10a. Upsert configurable tenant shift definition
CREATE OR REPLACE FUNCTION public.rpc_upsert_shift_definition(
  p_tenant_id uuid,
  p_shift_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_shift_type text DEFAULT 'REGULAR',
  p_start_time time DEFAULT '08:00',
  p_end_time time DEFAULT '17:00',
  p_break_minutes integer DEFAULT 60,
  p_deduct_break_from_work boolean DEFAULT true,
  p_work_duration_target_minutes integer DEFAULT 480,
  p_check_in_tolerance_minutes integer DEFAULT 15,
  p_check_out_tolerance_minutes integer DEFAULT 0,
  p_grace_period_minutes integer DEFAULT 5,
  p_applicable_days integer[] DEFAULT ARRAY[1,2,3,4,5],
  p_is_overnight boolean DEFAULT false,
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_date date DEFAULT current_date,
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row record;
  v_overnight boolean;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.shift.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan shift diperlukan.';
  END IF;
  IF NULLIF(trim(COALESCE(p_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Kode dan nama shift wajib diisi.';
  END IF;
  IF p_shift_type NOT IN ('REGULAR', 'MORNING', 'AFTERNOON', 'NIGHT', 'ROTATING', 'FLEXIBLE', 'SPLIT', 'CUSTOM') THEN
    RAISE EXCEPTION 'Tipe shift tidak valid.';
  END IF;
  IF p_timezone_id NOT IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura') THEN
    RAISE EXCEPTION 'Timezone harus Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura.';
  END IF;

  v_overnight := COALESCE(p_is_overnight, false) OR (p_end_time <= p_start_time AND p_shift_type <> 'FLEXIBLE');

  IF p_shift_id IS NOT NULL THEN
    UPDATE public.shifts SET
      code = upper(trim(p_code)),
      name = trim(p_name),
      shift_type = p_shift_type,
      start_time = p_start_time,
      end_time = p_end_time,
      break_minutes = LEAST(GREATEST(COALESCE(p_break_minutes, 0), 0), 240),
      deduct_break_from_work = COALESCE(p_deduct_break_from_work, true),
      work_duration_target_minutes = LEAST(GREATEST(COALESCE(p_work_duration_target_minutes, 480), 0), 1440),
      check_in_tolerance_minutes = LEAST(GREATEST(COALESCE(p_check_in_tolerance_minutes, 15), 0), 240),
      check_out_tolerance_minutes = LEAST(GREATEST(COALESCE(p_check_out_tolerance_minutes, 0), 0), 240),
      grace_period_minutes = LEAST(GREATEST(COALESCE(p_grace_period_minutes, 5), 0), 120),
      applicable_days = COALESCE(p_applicable_days, ARRAY[1,2,3,4,5]),
      is_overnight = v_overnight,
      timezone_id = p_timezone_id,
      effective_date = COALESCE(p_effective_date, effective_date),
      is_active = COALESCE(p_is_active, is_active),
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_shift_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
  END IF;

  IF v_row.id IS NULL THEN
    INSERT INTO public.shifts (
      tenant_id, code, name, shift_type, start_time, end_time,
      break_minutes, deduct_break_from_work, work_duration_target_minutes,
      check_in_tolerance_minutes, check_out_tolerance_minutes, grace_period_minutes,
      applicable_days, is_overnight, timezone_id, effective_date, is_active,
      updated_by, updated_at
    ) VALUES (
      p_tenant_id, upper(trim(p_code)), trim(p_name), p_shift_type, p_start_time, p_end_time,
      LEAST(GREATEST(COALESCE(p_break_minutes, 0), 0), 240),
      COALESCE(p_deduct_break_from_work, true),
      LEAST(GREATEST(COALESCE(p_work_duration_target_minutes, 480), 0), 1440),
      LEAST(GREATEST(COALESCE(p_check_in_tolerance_minutes, 15), 0), 240),
      LEAST(GREATEST(COALESCE(p_check_out_tolerance_minutes, 0), 0), 240),
      LEAST(GREATEST(COALESCE(p_grace_period_minutes, 5), 0), 120),
      COALESCE(p_applicable_days, ARRAY[1,2,3,4,5]),
      v_overnight, p_timezone_id, COALESCE(p_effective_date, current_date),
      COALESCE(p_is_active, true), v_uid, now()
    )
    ON CONFLICT (tenant_id, code) DO UPDATE SET
      name = EXCLUDED.name,
      shift_type = EXCLUDED.shift_type,
      start_time = EXCLUDED.start_time,
      end_time = EXCLUDED.end_time,
      break_minutes = EXCLUDED.break_minutes,
      deduct_break_from_work = EXCLUDED.deduct_break_from_work,
      work_duration_target_minutes = EXCLUDED.work_duration_target_minutes,
      check_in_tolerance_minutes = EXCLUDED.check_in_tolerance_minutes,
      check_out_tolerance_minutes = EXCLUDED.check_out_tolerance_minutes,
      grace_period_minutes = EXCLUDED.grace_period_minutes,
      applicable_days = EXCLUDED.applicable_days,
      is_overnight = EXCLUDED.is_overnight,
      timezone_id = EXCLUDED.timezone_id,
      effective_date = EXCLUDED.effective_date,
      is_active = EXCLUDED.is_active,
      updated_by = v_uid,
      updated_at = now()
    RETURNING * INTO v_row;
  END IF;

  RETURN jsonb_build_object('shift', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_shift_definition(uuid, uuid, text, text, text, time, time, integer, boolean, integer, integer, integer, integer, integer[], boolean, text, date, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_shift_definition(uuid, uuid, text, text, text, time, time, integer, boolean, integer, integer, integer, integer, integer[], boolean, text, date, boolean) TO authenticated;

-- 10b. List shift definitions for active tenant member
CREATE OR REPLACE FUNCTION public.rpc_list_shift_definitions(
  p_tenant_id uuid,
  p_include_inactive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_can_manage boolean := false;
  v_rows jsonb;
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (m.expires_at IS NULL OR m.expires_at > now())
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.shift.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  SELECT COALESCE(jsonb_agg(to_jsonb(s) ORDER BY s.is_active DESC, s.code ASC), '[]'::jsonb)
  INTO v_rows
  FROM public.shifts s
  WHERE s.tenant_id = p_tenant_id
    AND (s.is_active = true OR (p_include_inactive AND v_can_manage));

  RETURN jsonb_build_object('shifts', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_shift_definitions(uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_shift_definitions(uuid, boolean) TO authenticated;

-- 10c. Upsert work schedule template
CREATE OR REPLACE FUNCTION public.rpc_upsert_work_schedule(
  p_tenant_id uuid,
  p_schedule_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_default_shift_id uuid DEFAULT NULL,
  p_working_days integer[] DEFAULT ARRAY[1,2,3,4,5],
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_from date DEFAULT current_date,
  p_effective_to date DEFAULT NULL,
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row record;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan jadwal kerja diperlukan.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.shifts s WHERE s.id = p_default_shift_id AND s.tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Shift referensi tidak ditemukan dalam tenant aktif.';
  END IF;
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
    RAISE EXCEPTION 'Tanggal akhir jadwal tidak boleh mendahului tanggal efektif.';
  END IF;

  INSERT INTO public.work_schedules (
    id, tenant_id, branch_id, code, name, default_shift_id,
    working_days, timezone_id, effective_from, effective_to, is_active,
    created_by, updated_by, created_at, updated_at
  ) VALUES (
    COALESCE(p_schedule_id, gen_random_uuid()), p_tenant_id, p_branch_id,
    upper(trim(p_code)), trim(p_name), p_default_shift_id,
    COALESCE(p_working_days, ARRAY[1,2,3,4,5]), p_timezone_id,
    COALESCE(p_effective_from, current_date), p_effective_to, COALESCE(p_is_active, true),
    v_uid, v_uid, now(), now()
  )
  ON CONFLICT (tenant_id, code) DO UPDATE SET
    branch_id = EXCLUDED.branch_id,
    name = EXCLUDED.name,
    default_shift_id = EXCLUDED.default_shift_id,
    working_days = EXCLUDED.working_days,
    timezone_id = EXCLUDED.timezone_id,
    effective_from = EXCLUDED.effective_from,
    effective_to = EXCLUDED.effective_to,
    is_active = EXCLUDED.is_active,
    updated_by = v_uid,
    updated_at = now()
  RETURNING * INTO v_row;

  RETURN jsonb_build_object('schedule', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_work_schedule(uuid, uuid, uuid, text, text, uuid, integer[], text, date, date, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_work_schedule(uuid, uuid, uuid, text, text, uuid, integer[], text, date, date, boolean) TO authenticated;

-- 10d. Effective-dated schedule assignment with immutable history (NEVER overwrites past attendance)
CREATE OR REPLACE FUNCTION public.rpc_assign_work_schedule(
  p_tenant_id uuid,
  p_scope_type text,
  p_scope_target_id uuid,
  p_shift_id uuid,
  p_effective_from date,
  p_effective_to date DEFAULT NULL,
  p_work_schedule_id uuid DEFAULT NULL,
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_prev record;
  v_new record;
  v_action text := 'ASSIGNED';
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin penetapan jadwal diperlukan.';
  END IF;
  IF p_scope_type NOT IN ('EMPLOYEE', 'TEAM', 'DEPARTMENT', 'BRANCH') THEN
    RAISE EXCEPTION 'scope_type harus EMPLOYEE, TEAM, DEPARTMENT, atau BRANCH.';
  END IF;
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
    RAISE EXCEPTION 'Tanggal akhir tidak boleh mendahului tanggal efektif.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.shifts s WHERE s.id = p_shift_id AND s.tenant_id = p_tenant_id AND s.is_active = true) THEN
    RAISE EXCEPTION 'Shift aktif tidak ditemukan pada tenant ini.';
  END IF;

  -- Close overlapping active assignment cleanly without deleting history
  SELECT * INTO v_prev
  FROM public.schedule_assignments
  WHERE tenant_id = p_tenant_id
    AND scope_type = p_scope_type
    AND scope_target_id = p_scope_target_id
    AND is_active = true
    AND (effective_to IS NULL OR effective_to >= p_effective_from)
  ORDER BY effective_from DESC
  LIMIT 1;

  IF FOUND THEN
    v_action := 'REPLACED';
    UPDATE public.schedule_assignments SET
      effective_to = CASE WHEN effective_from < p_effective_from THEN (p_effective_from - 1) ELSE effective_to END,
      is_active = CASE WHEN effective_from >= p_effective_from THEN false ELSE true END,
      updated_at = now()
    WHERE id = v_prev.id;
  END IF;

  INSERT INTO public.schedule_assignments (
    tenant_id, scope_type, scope_target_id, work_schedule_id, shift_id,
    effective_from, effective_to, timezone_id, is_active, created_by, created_at, updated_at
  ) VALUES (
    p_tenant_id, p_scope_type, p_scope_target_id, p_work_schedule_id, p_shift_id,
    p_effective_from, p_effective_to, p_timezone_id, true, v_uid, now(), now()
  ) RETURNING * INTO v_new;

  INSERT INTO public.schedule_assignment_history (
    tenant_id, assignment_id, action, scope_type, scope_target_id,
    previous_shift_id, new_shift_id, effective_from, effective_to, reason, actor_user_id
  ) VALUES (
    p_tenant_id, v_new.id, v_action, p_scope_type, p_scope_target_id,
    v_prev.shift_id, p_shift_id, p_effective_from, p_effective_to, COALESCE(p_reason, ''), v_uid
  );

  RETURN jsonb_build_object('assignment', to_jsonb(v_new), 'action', v_action);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_assign_work_schedule(uuid, text, uuid, uuid, date, date, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_assign_work_schedule(uuid, text, uuid, uuid, date, date, uuid, text, text) TO authenticated;

-- 10e. Resolve effective shift for employee on date (Exception -> Employee -> Team -> Dept -> Branch)
CREATE OR REPLACE FUNCTION public.rpc_resolve_assigned_shift(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_work_date date DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_target_emp uuid;
  v_emp record;
  v_date date := COALESCE(p_work_date, current_date);
  v_exc record;
  v_assign record;
  v_shift record;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_target_emp := COALESCE(p_employee_id, v_membership.employee_id);
  IF v_target_emp IS NULL THEN
    RETURN jsonb_build_object('assigned', false, 'reason', 'NOT_EMPLOYEE_LINKED');
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_target_emp AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.';
  END IF;

  IF v_target_emp IS DISTINCT FROM v_membership.employee_id
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.view_team', v_emp.branch_id, v_emp.department_id, v_target_emp)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', v_emp.branch_id, v_emp.department_id, v_target_emp)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat jadwal karyawan ini.';
  END IF;

  -- Priority 1: Schedule exception
  SELECT * INTO v_exc
  FROM public.schedule_exceptions
  WHERE tenant_id = p_tenant_id
    AND exception_date = v_date
    AND is_active = true
    AND (employee_id = v_target_emp OR (employee_id IS NULL AND branch_id = v_emp.branch_id) OR (employee_id IS NULL AND branch_id IS NULL))
  ORDER BY (employee_id IS NOT NULL) DESC, (branch_id IS NOT NULL) DESC
  LIMIT 1;

  IF FOUND THEN
    IF v_exc.exception_type IN ('HOLIDAY', 'REST_DAY') THEN
      RETURN jsonb_build_object('assigned', false, 'exception_type', v_exc.exception_type, 'note', v_exc.note, 'work_date', v_date);
    ELSIF v_exc.override_shift_id IS NOT NULL THEN
      SELECT * INTO v_shift FROM public.shifts WHERE id = v_exc.override_shift_id AND tenant_id = p_tenant_id;
      RETURN jsonb_build_object('assigned', true, 'source', 'EXCEPTION', 'work_date', v_date, 'shift', to_jsonb(v_shift));
    END IF;
  END IF;

  -- Priority 2: Effective-dated schedule assignment (EMPLOYEE > DEPARTMENT > BRANCH)
  SELECT * INTO v_assign
  FROM public.schedule_assignments
  WHERE tenant_id = p_tenant_id
    AND is_active = true
    AND effective_from <= v_date
    AND (effective_to IS NULL OR effective_to >= v_date)
    AND (
      (scope_type = 'EMPLOYEE' AND scope_target_id = v_target_emp)
      OR (scope_type = 'DEPARTMENT' AND scope_target_id = v_emp.department_id)
      OR (scope_type = 'BRANCH' AND scope_target_id = v_emp.branch_id)
    )
  ORDER BY
    CASE scope_type WHEN 'EMPLOYEE' THEN 1 WHEN 'TEAM' THEN 2 WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 4 END ASC,
    effective_from DESC
  LIMIT 1;

  IF FOUND THEN
    SELECT * INTO v_shift FROM public.shifts WHERE id = v_assign.shift_id AND tenant_id = p_tenant_id;
    RETURN jsonb_build_object('assigned', true, 'source', v_assign.scope_type, 'work_date', v_date, 'shift', to_jsonb(v_shift));
  END IF;

  RETURN jsonb_build_object('assigned', false, 'reason', 'NO_SCHEDULE_ASSIGNED', 'work_date', v_date);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_resolve_assigned_shift(uuid, uuid, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_resolve_assigned_shift(uuid, uuid, date) TO authenticated;

-- 10f. Upsert schedule exception
CREATE OR REPLACE FUNCTION public.rpc_upsert_schedule_exception(
  p_tenant_id uuid,
  p_exception_date date,
  p_exception_type text,
  p_employee_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_override_shift_id uuid DEFAULT NULL,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row record;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan pengecualian jadwal diperlukan.';
  END IF;
  IF p_exception_type NOT IN ('HOLIDAY', 'REST_DAY', 'SHIFT_SWAP', 'TEMPORARY_SHIFT', 'SPECIAL_HOURS') THEN
    RAISE EXCEPTION 'Tipe pengecualian jadwal tidak valid.';
  END IF;

  INSERT INTO public.schedule_exceptions (
    tenant_id, employee_id, branch_id, exception_date, exception_type,
    override_shift_id, note, is_active, created_by
  ) VALUES (
    p_tenant_id, p_employee_id, p_branch_id, p_exception_date, p_exception_type,
    p_override_shift_id, COALESCE(p_note, ''), true, v_uid
  ) RETURNING * INTO v_row;

  INSERT INTO public.schedule_assignment_history (
    tenant_id, assignment_id, action, scope_type, scope_target_id,
    new_shift_id, effective_from, reason, actor_user_id
  ) VALUES (
    p_tenant_id, NULL, 'EXCEPTION_CREATED',
    CASE WHEN p_employee_id IS NOT NULL THEN 'EMPLOYEE' ELSE 'BRANCH' END,
    COALESCE(p_employee_id, p_branch_id, p_tenant_id),
    p_override_shift_id, p_exception_date, COALESCE(p_note, p_exception_type), v_uid
  );

  RETURN jsonb_build_object('exception', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_schedule_exception(uuid, date, text, uuid, uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_schedule_exception(uuid, date, text, uuid, uuid, uuid, text) TO authenticated;

-- 10g. Record break START/END (server UTC timestamp, idempotent)
CREATE OR REPLACE FUNCTION public.rpc_record_attendance_break(
  p_tenant_id uuid,
  p_attendance_record_id uuid,
  p_event_type text,
  p_idempotency_key text,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_membership record;
  v_rec record;
  v_existing record;
  v_new record;
BEGIN
  IF p_event_type NOT IN ('START', 'END') THEN
    RAISE EXCEPTION 'event_type istirahat harus START atau END.';
  END IF;
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;

  SELECT * INTO v_existing FROM public.attendance_break_events
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('idempotent_replay', true, 'break_event', to_jsonb(v_existing));
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid.';
  END IF;

  SELECT * INTO v_rec FROM public.attendance_records
  WHERE id = p_attendance_record_id AND tenant_id = p_tenant_id AND employee_id = v_membership.employee_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Sesi absensi tidak ditemukan untuk karyawan ini.';
  END IF;
  IF v_rec.session_status <> 'OPEN' THEN
    RAISE EXCEPTION 'Tidak dapat mencatat istirahat pada sesi absensi yang sudah ditutup.';
  END IF;

  INSERT INTO public.attendance_break_events (
    tenant_id, attendance_record_id, employee_id, event_type,
    idempotency_key, server_recorded_at, actor_user_id, note
  ) VALUES (
    p_tenant_id, v_rec.id, v_membership.employee_id, p_event_type,
    p_idempotency_key, v_now, v_uid, COALESCE(p_note, '')
  ) RETURNING * INTO v_new;

  UPDATE public.attendance_records SET
    break_status = CASE WHEN p_event_type = 'START' THEN 'ON_BREAK' ELSE 'COMPLETED' END,
    updated_at = v_now
  WHERE id = v_rec.id;

  RETURN jsonb_build_object('idempotent_replay', false, 'break_event', to_jsonb(v_new));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_record_attendance_break(uuid, uuid, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_record_attendance_break(uuid, uuid, text, text, text) TO authenticated;

-- 10h. Reconcile attendance time breakdown (overnight-safe, server UTC, never fabricates checkout)
CREATE OR REPLACE FUNCTION public.rpc_reconcile_attendance_time(
  p_tenant_id uuid,
  p_attendance_record_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_membership record;
  v_rec record;
  v_shift record;
  v_gross integer := 0;
  v_break_min integer := 0;
  v_net integer := 0;
  v_sched_min integer := 0;
  v_variance integer := 0;
  v_deduct_break boolean := true;
  v_break_status text := 'NO_BREAK';
  v_open_start timestamptz := NULL;
  v_brk record;
  v_is_incomplete boolean := false;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  SELECT * INTO v_rec FROM public.attendance_records
  WHERE id = p_attendance_record_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Transaksi absensi tidak ditemukan.';
  END IF;

  IF v_rec.employee_id IS DISTINCT FROM v_membership.employee_id
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.read.team', NULL, NULL, v_rec.employee_id)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang merekonsiliasi absensi ini.';
  END IF;

  IF v_rec.shift_id IS NOT NULL THEN
    SELECT * INTO v_shift FROM public.shifts WHERE id = v_rec.shift_id LIMIT 1;
    IF FOUND THEN
      v_deduct_break := COALESCE(v_shift.deduct_break_from_work, true);
      v_sched_min := CASE
        WHEN v_shift.shift_type = 'FLEXIBLE' THEN COALESCE(v_shift.work_duration_target_minutes, 480)
        WHEN v_shift.is_overnight THEN GREATEST(0, (1440 - FLOOR(EXTRACT(EPOCH FROM v_shift.start_time)/60)::int + FLOOR(EXTRACT(EPOCH FROM v_shift.end_time)/60)::int) - CASE WHEN v_deduct_break THEN COALESCE(v_shift.break_minutes, 0) ELSE 0 END)
        ELSE GREATEST(0, (FLOOR(EXTRACT(EPOCH FROM v_shift.end_time)/60)::int - FLOOR(EXTRACT(EPOCH FROM v_shift.start_time)/60)::int) - CASE WHEN v_deduct_break THEN COALESCE(v_shift.break_minutes, 0) ELSE 0 END)
      END;
    END IF;
  END IF;

  -- Sum paired break periods strictly in server timestamp order
  FOR v_brk IN
    SELECT event_type, server_recorded_at
    FROM public.attendance_break_events
    WHERE tenant_id = p_tenant_id AND attendance_record_id = v_rec.id
    ORDER BY server_recorded_at ASC
  LOOP
    IF v_brk.event_type = 'START' THEN
      v_open_start := v_brk.server_recorded_at;
      v_break_status := 'ON_BREAK';
    ELSIF v_brk.event_type = 'END' AND v_open_start IS NOT NULL THEN
      v_break_min := v_break_min + GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_brk.server_recorded_at - v_open_start))/60)::int);
      v_open_start := NULL;
      v_break_status := 'COMPLETED';
    END IF;
  END LOOP;

  IF v_rec.check_in_at IS NOT NULL AND v_rec.check_out_at IS NOT NULL THEN
    v_gross := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_rec.check_out_at - v_rec.check_in_at))/60)::int);
    v_net := GREATEST(0, v_gross - CASE WHEN v_deduct_break THEN v_break_min ELSE 0 END);
    v_variance := v_net - v_sched_min;
  ELSE
    v_is_incomplete := (v_rec.check_in_at IS NOT NULL AND v_rec.check_out_at IS NULL);
  END IF;

  UPDATE public.attendance_records SET
    gross_duration_minutes = v_gross,
    break_duration_minutes = v_break_min,
    net_working_duration_minutes = v_net,
    working_duration_minutes = v_net,
    scheduled_work_minutes = v_sched_min,
    variance_minutes = v_variance,
    break_status = v_break_status,
    work_timezone_id = COALESCE(v_shift.timezone_id, work_timezone_id, 'Asia/Jakarta'),
    reconciled_at = v_now
  WHERE id = v_rec.id;

  UPDATE public.attendance_daily_summaries SET
    gross_duration_minutes = v_gross,
    break_duration_minutes = v_break_min,
    net_working_duration_minutes = v_net,
    total_work_minutes = v_net,
    scheduled_work_minutes = v_sched_min,
    variance_minutes = v_variance,
    is_overnight = COALESCE(v_shift.is_overnight, false),
    work_timezone_id = COALESCE(v_shift.timezone_id, work_timezone_id, 'Asia/Jakarta'),
    computed_at = v_now
  WHERE tenant_id = p_tenant_id AND employee_id = v_rec.employee_id AND work_date = v_rec.work_date;

  RETURN jsonb_build_object(
    'attendance_record_id', v_rec.id,
    'work_date', v_rec.work_date,
    'gross_duration_minutes', v_gross,
    'break_duration_minutes', v_break_min,
    'net_working_duration_minutes', v_net,
    'scheduled_work_minutes', v_sched_min,
    'variance_minutes', v_variance,
    'break_status', v_break_status,
    'is_overnight', COALESCE(v_shift.is_overnight, false),
    'is_incomplete', v_is_incomplete
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_reconcile_attendance_time(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_reconcile_attendance_time(uuid, uuid) TO authenticated;

-- 10i. Immutable schedule history list
CREATE OR REPLACE FUNCTION public.rpc_list_schedule_history(
  p_tenant_id uuid,
  p_scope_target_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_can_view_all boolean := false;
  v_rows jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_can_view_all := public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.assign', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.schedule.view_team', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  IF NOT v_can_view_all AND (p_scope_target_id IS NULL OR p_scope_target_id IS DISTINCT FROM v_membership.employee_id) THEN
    RAISE EXCEPTION 'Akses ditolak: Anda hanya dapat melihat riwayat jadwal pribadi.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(h) ORDER BY h.recorded_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT *
    FROM public.schedule_assignment_history
    WHERE tenant_id = p_tenant_id
      AND (p_scope_target_id IS NULL OR scope_target_id = p_scope_target_id)
    ORDER BY recorded_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 50), 1), 100)
  ) h;

  RETURN jsonb_build_object('history', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_schedule_history(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_schedule_history(uuid, uuid, integer) TO authenticated;
