-- =============================================================================
-- NexHR Migration: Phase 02A — Attendance Core Engine
-- Date: 2026-12-29
-- Strictly additive & idempotent extension on top of:
--   public.attendance_records (UI-02), public.attendance_policies (UI-06),
--   public.shift_assignments (UI-02), public.shifts (UI-02),
--   public.employees (UI-01F / Phase 01), public.memberships (Phase 01A/01B).
-- Security guarantees:
--   - RLS enabled on every new table; zero policies granted to anon
--   - DROP POLICY IF EXISTS before every CREATE POLICY
--   - Direct client INSERT/UPDATE/DELETE blocked on immutable event/summary/audit tables
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Server timestamps (now()) are authoritative; client timestamps are ignored
--   - Real column checks on employees (is_active, lifecycle_state, branch_id, department_id)
--   - Real shift late_minutes & early_departure_minutes computation server-side
--   - Real scope filtering (TEAM/DEPARTMENT/BRANCH/TENANT) on team attendance queries
--   - Idempotency keys + pg_advisory_xact_lock prevent concurrent duplicate check-in/out
--   - Non-employee Tenant Owners are exempt unless policy explicitly mandates otherwise
-- =============================================================================

-- 1. Seed canonical attendance action permissions idempotently
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('attendance.check_in', 'attendance', 'Lakukan check-in kehadiran pribadi', FALSE),
  ('attendance.check_out', 'attendance', 'Lakukan check-out kehadiran pribadi', FALSE),
  ('attendance.policy.manage', 'attendance', 'Kelola kebijakan kehadiran tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Extend existing public.attendance_policies with configurable company rules
ALTER TABLE IF EXISTS public.attendance_policies
  ADD COLUMN IF NOT EXISTS policy_name text NOT NULL DEFAULT 'Kebijakan Kehadiran Standar',
  ADD COLUMN IF NOT EXISTS early_departure_tolerance_minutes integer NOT NULL DEFAULT 0
    CHECK (early_departure_tolerance_minutes >= 0),
  ADD COLUMN IF NOT EXISTS require_schedule_for_check_in boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS allow_flexible_hours boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS minimum_work_minutes integer NOT NULL DEFAULT 480
    CHECK (minimum_work_minutes BETWEEN 0 AND 1440),
  ADD COLUMN IF NOT EXISTS auto_absent_after_minutes integer NOT NULL DEFAULT 240
    CHECK (auto_absent_after_minutes BETWEEN 0 AND 1440),
  ADD COLUMN IF NOT EXISTS require_attendance_for_non_employees boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS timezone_id text NOT NULL DEFAULT 'Asia/Jakarta',
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX IF NOT EXISTS idx_attendance_policies_tenant_active
  ON public.attendance_policies (tenant_id, is_active, effective_date DESC);

-- 3. Extend existing public.attendance_records cleanly (separate transaction & daily status)
ALTER TABLE IF EXISTS public.attendance_records
  ADD COLUMN IF NOT EXISTS policy_id uuid NULL REFERENCES public.attendance_policies(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS daily_status text NOT NULL DEFAULT 'PRESENT'
    CHECK (daily_status IN (
      'PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE',
      'ON_LEAVE', 'HOLIDAY', 'REST_DAY', 'PENDING_REVIEW'
    )),
  ADD COLUMN IF NOT EXISTS session_status text NOT NULL DEFAULT 'OPEN'
    CHECK (session_status IN ('OPEN', 'CLOSED', 'CANCELLED')),
  ADD COLUMN IF NOT EXISTS working_duration_minutes integer NOT NULL DEFAULT 0
    CHECK (working_duration_minutes >= 0),
  ADD COLUMN IF NOT EXISTS early_departure_minutes integer NOT NULL DEFAULT 0
    CHECK (early_departure_minutes >= 0),
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS source_surface text NOT NULL DEFAULT 'ANDROID'
    CHECK (source_surface IN ('ANDROID', 'WEB_TENANT', 'SYSTEM')),
  ADD COLUMN IF NOT EXISTS is_active_session boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS created_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'chk_attendance_checkout_after_checkin'
  ) THEN
    ALTER TABLE public.attendance_records
      ADD CONSTRAINT chk_attendance_checkout_after_checkin
      CHECK (check_out_at IS NULL OR (check_in_at IS NOT NULL AND check_out_at >= check_in_at));
  END IF;
END$$;

-- Enforce at most ONE active open session per employee per tenant
CREATE UNIQUE INDEX IF NOT EXISTS uq_attendance_active_session_per_employee
  ON public.attendance_records (tenant_id, employee_id)
  WHERE is_active_session = true AND session_status = 'OPEN';

CREATE INDEX IF NOT EXISTS idx_attendance_records_emp_date_desc
  ON public.attendance_records (tenant_id, employee_id, work_date DESC);

-- 4. Immutable Attendance Events Ledger (append-only check-in / check-out / system events)
CREATE TABLE IF NOT EXISTS public.attendance_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  attendance_record_id uuid NOT NULL REFERENCES public.attendance_records(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  event_type text NOT NULL
    CHECK (event_type IN ('CHECK_IN', 'CHECK_OUT', 'POLICY_EVALUATED', 'CORRECTION_APPLIED', 'SESSION_CANCELLED', 'SYSTEM_FLAG')),
  idempotency_key text NOT NULL,
  server_recorded_at timestamptz NOT NULL DEFAULT now(),
  actor_user_id uuid NULL REFERENCES auth.users(id),
  source_surface text NOT NULL DEFAULT 'ANDROID'
    CHECK (source_surface IN ('ANDROID', 'WEB_TENANT', 'SYSTEM')),
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_attendance_events_record
  ON public.attendance_events (tenant_id, attendance_record_id, server_recorded_at DESC);

-- 5. Daily Attendance Summaries (materialized rollup separated from raw transactions)
CREATE TABLE IF NOT EXISTS public.attendance_daily_summaries (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  work_date date NOT NULL,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  daily_status text NOT NULL
    CHECK (daily_status IN (
      'PRESENT', 'LATE', 'EARLY_DEPARTURE', 'ABSENT', 'INCOMPLETE',
      'ON_LEAVE', 'HOLIDAY', 'REST_DAY', 'PENDING_REVIEW'
    )),
  first_check_in_at timestamptz NULL,
  last_check_out_at timestamptz NULL,
  total_work_minutes integer NOT NULL DEFAULT 0 CHECK (total_work_minutes >= 0),
  late_minutes integer NOT NULL DEFAULT 0 CHECK (late_minutes >= 0),
  early_departure_minutes integer NOT NULL DEFAULT 0 CHECK (early_departure_minutes >= 0),
  has_open_session boolean NOT NULL DEFAULT false,
  computed_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id, work_date)
);

CREATE INDEX IF NOT EXISTS idx_attendance_daily_summaries_tenant_date
  ON public.attendance_daily_summaries (tenant_id, work_date DESC);

-- 6. Immutable Attendance Audit Logs
CREATE TABLE IF NOT EXISTS public.attendance_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  action_type text NOT NULL,
  outcome text NOT NULL CHECK (outcome IN ('SUCCESS', 'DENIED', 'CONFLICT', 'ERROR')),
  reason text NOT NULL DEFAULT '',
  before_state jsonb NULL,
  after_state jsonb NULL,
  server_recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_attendance_audit_logs_tenant_time
  ON public.attendance_audit_logs (tenant_id, server_recorded_at DESC);

-- 7. Enable RLS and apply zero-trust tenant-isolated policies (ZERO TO anon)
-- Direct client writes to immutable tables are intentionally denied; writes go through SECURITY DEFINER RPCs.
ALTER TABLE public.attendance_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_daily_summaries ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_audit_logs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS att_events_tenant_read ON public.attendance_events;
CREATE POLICY att_events_tenant_read ON public.attendance_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_events.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = attendance_events.employee_id
          OR public.rpc_check_tenant_permission_v2(attendance_events.tenant_id, 'attendance.read.team', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS att_events_no_direct_write ON public.attendance_events;
CREATE POLICY att_events_no_direct_write ON public.attendance_events
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS att_summaries_tenant_read ON public.attendance_daily_summaries;
CREATE POLICY att_summaries_tenant_read ON public.attendance_daily_summaries
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_daily_summaries.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = attendance_daily_summaries.employee_id
          OR public.rpc_check_tenant_permission_v2(attendance_daily_summaries.tenant_id, 'attendance.read.team', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS att_summaries_no_direct_write ON public.attendance_daily_summaries;
CREATE POLICY att_summaries_no_direct_write ON public.attendance_daily_summaries
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS att_audit_logs_admin_read ON public.attendance_audit_logs;
CREATE POLICY att_audit_logs_admin_read ON public.attendance_audit_logs
  FOR SELECT TO authenticated
  USING (
    public.rpc_check_tenant_permission_v2(attendance_audit_logs.tenant_id, 'attendance.policy.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(attendance_audit_logs.tenant_id, 'tenant.manage', NULL, NULL, NULL)
  );

DROP POLICY IF EXISTS att_audit_logs_no_direct_write ON public.attendance_audit_logs;
CREATE POLICY att_audit_logs_no_direct_write ON public.attendance_audit_logs
  FOR INSERT TO authenticated
  WITH CHECK (false);

-- 8. Hardened Server-Authoritative RPCs (server clock now(), zero client spoofing)
CREATE OR REPLACE FUNCTION public.rpc_validate_attendance_eligibility(
  p_tenant_id uuid,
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
  v_policy record;
  v_employee record;
  v_shift record;
  v_tz text := 'Asia/Jakarta';
  v_work_date date;
BEGIN
  IF v_uid IS NULL THEN
    RETURN jsonb_build_object('eligible', false, 'reason_code', 'SESSION_EXPIRED', 'message', 'Sesi autentikasi tidak valid.');
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('eligible', false, 'reason_code', 'UNAUTHORIZED', 'message', 'Tidak ada keanggotaan tenant aktif.');
  END IF;

  SELECT p.* INTO v_policy
  FROM public.attendance_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
  ORDER BY p.effective_date DESC, p.version DESC
  LIMIT 1;

  v_tz := COALESCE(v_policy.timezone_id, 'Asia/Jakarta');
  v_work_date := COALESCE(p_work_date, (now() AT TIME ZONE v_tz)::date);

  IF v_membership.employee_id IS NULL THEN
    IF COALESCE(v_policy.require_attendance_for_non_employees, false) = false THEN
      RETURN jsonb_build_object(
        'eligible', false,
        'reason_code', 'NOT_EMPLOYEE_LINKED',
        'message', 'Akun tidak terhubung ke data karyawan; tidak diwajibkan absensi pribadi.',
        'work_date', v_work_date
      );
    END IF;
    RETURN jsonb_build_object('eligible', false, 'reason_code', 'NOT_EMPLOYEE_LINKED', 'message', 'Identitas karyawan diperlukan untuk absensi.');
  END IF;

  SELECT e.* INTO v_employee
  FROM public.employees e
  WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id
  LIMIT 1;

  -- Check real columns on public.employees (is_active boolean + Phase 01 lifecycle_state)
  IF NOT FOUND
     OR COALESCE(v_employee.is_active, false) = false
     OR COALESCE(upper(v_employee.lifecycle_state), 'ACTIVE') NOT IN ('ACTIVE', 'APPROVED', 'PROBATION', 'CONTRACT') THEN
    RETURN jsonb_build_object('eligible', false, 'reason_code', 'EMPLOYEE_INACTIVE', 'message', 'Karyawan nonaktif tidak diizinkan melakukan absensi.');
  END IF;

  SELECT sa.*, s.start_time, s.end_time, s.name AS shift_name INTO v_shift
  FROM public.shift_assignments sa
  JOIN public.shifts s ON s.id = sa.shift_id
  WHERE sa.tenant_id = p_tenant_id
    AND sa.employee_id = v_membership.employee_id
    AND sa.work_date = v_work_date
    AND sa.status = 'SCHEDULED'
  LIMIT 1;

  IF NOT FOUND AND COALESCE(v_policy.require_schedule_for_check_in, false) = true THEN
    RETURN jsonb_build_object(
      'eligible', false,
      'reason_code', 'NO_SCHEDULE_ASSIGNED',
      'message', 'Tidak ada jadwal shift aktif hari ini sesuai kebijakan perusahaan.',
      'work_date', v_work_date
    );
  END IF;

  RETURN jsonb_build_object(
    'eligible', true,
    'reason_code', 'ELIGIBLE',
    'employee_id', v_membership.employee_id,
    'branch_id', v_employee.branch_id,
    'department_id', v_employee.department_id,
    'work_date', v_work_date,
    'timezone_id', v_tz,
    'shift_id', v_shift.shift_id,
    'shift_name', COALESCE(v_shift.shift_name, 'Jadwal Fleksibel'),
    'shift_start_time', v_shift.start_time,
    'shift_end_time', v_shift.end_time,
    'policy_id', v_policy.id,
    'late_tolerance_minutes', COALESCE(v_policy.late_tolerance_minutes, 15),
    'early_departure_tolerance_minutes', COALESCE(v_policy.early_departure_tolerance_minutes, 0),
    'allow_flexible_hours', COALESCE(v_policy.allow_flexible_hours, false)
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_validate_attendance_eligibility(uuid, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_validate_attendance_eligibility(uuid, date) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_get_today_attendance(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_elig jsonb;
  v_emp_id uuid;
  v_work_date date;
  v_rec record;
BEGIN
  v_elig := public.rpc_validate_attendance_eligibility(p_tenant_id, NULL);
  v_work_date := (v_elig->>'work_date')::date;
  IF COALESCE((v_elig->>'employee_id'), '') = '' THEN
    RETURN jsonb_build_object('eligibility', v_elig, 'record', NULL);
  END IF;
  v_emp_id := (v_elig->>'employee_id')::uuid;

  SELECT * INTO v_rec
  FROM public.attendance_records
  WHERE tenant_id = p_tenant_id AND employee_id = v_emp_id AND work_date = v_work_date
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('eligibility', v_elig, 'record', NULL);
  END IF;

  RETURN jsonb_build_object('eligibility', v_elig, 'record', to_jsonb(v_rec));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_today_attendance(uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_today_attendance(uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_check_in(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID',
  p_workplace_name text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_elig jsonb;
  v_emp_id uuid;
  v_branch_id uuid;
  v_team_id uuid;
  v_work_date date;
  v_tz text;
  v_existing_evt record;
  v_open_rec record;
  v_new_rec record;
  v_late_min integer := 0;
  v_daily_status text := 'PRESENT';
  v_local_time time;
  v_shift_start time;
  v_delta_min integer;
  v_tolerance integer;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi';
  END IF;

  -- Idempotency guard: replay exact existing check-in cleanly
  SELECT * INTO v_existing_evt
  FROM public.attendance_events
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  LIMIT 1;

  IF FOUND THEN
    SELECT * INTO v_new_rec FROM public.attendance_records WHERE id = v_existing_evt.attendance_record_id;
    RETURN jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_new_rec));
  END IF;

  v_elig := public.rpc_validate_attendance_eligibility(p_tenant_id, NULL);
  IF NOT COALESCE((v_elig->>'eligible')::boolean, false) THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_uid, 'CHECK_IN', 'DENIED', COALESCE(v_elig->>'message', 'Tidak memenuhi syarat absensi'));
    RAISE EXCEPTION '%', COALESCE(v_elig->>'message', 'Tidak memenuhi syarat absensi');
  END IF;

  v_emp_id := (v_elig->>'employee_id')::uuid;
  v_branch_id := COALESCE(NULLIF(v_elig->>'branch_id', '')::uuid, p_tenant_id);
  v_team_id := COALESCE(NULLIF(v_elig->>'department_id', '')::uuid, p_tenant_id);
  v_work_date := (v_elig->>'work_date')::date;
  v_tz := COALESCE(v_elig->>'timezone_id', 'Asia/Jakarta');
  v_tolerance := COALESCE((v_elig->>'late_tolerance_minutes')::integer, 15);

  -- Compute server-authoritative lateness when shift exists & flexible hours disabled
  IF COALESCE(NULLIF(v_elig->>'shift_start_time', ''), '') <> ''
     AND NOT COALESCE((v_elig->>'allow_flexible_hours')::boolean, false) THEN
    v_local_time := (v_now AT TIME ZONE v_tz)::time;
    v_shift_start := (v_elig->>'shift_start_time')::time;
    v_delta_min := FLOOR(EXTRACT(EPOCH FROM (v_local_time - v_shift_start)) / 60)::integer;
    IF v_delta_min > v_tolerance THEN
      v_late_min := v_delta_min;
      v_daily_status := 'LATE';
    END IF;
  END IF;

  -- Serialize concurrent check-in requests for the same employee
  PERFORM pg_advisory_xact_lock(hashtext(p_tenant_id::text || ':' || v_emp_id::text));

  SELECT * INTO v_open_rec
  FROM public.attendance_records
  WHERE tenant_id = p_tenant_id
    AND employee_id = v_emp_id
    AND (is_active_session = true OR work_date = v_work_date)
    AND session_status <> 'CANCELLED'
  LIMIT 1;

  IF FOUND THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_open_rec.id, v_emp_id, v_uid, 'CHECK_IN', 'CONFLICT', 'Sudah terdapat sesi absensi aktif/hari ini');
    RAISE EXCEPTION 'Check-in ganda ditolak: sudah ada transaksi kehadiran untuk hari ini atau sesi aktif.';
  END IF;

  INSERT INTO public.attendance_records (
    tenant_id, team_id, branch_id, employee_id, work_date,
    shift_id, policy_id, check_in_at, late_minutes, state,
    daily_status, session_status, is_active_session,
    idempotency_key, source_surface, workplace_name,
    created_by, updated_by, updated_at
  ) VALUES (
    p_tenant_id, v_team_id, v_branch_id, v_emp_id, v_work_date,
    NULLIF(v_elig->>'shift_id', '')::uuid,
    NULLIF(v_elig->>'policy_id', '')::uuid,
    v_now, v_late_min, CASE WHEN v_daily_status = 'LATE' THEN 'LATE' ELSE 'PRESENT' END,
    v_daily_status, 'OPEN', true,
    p_idempotency_key,
    CASE WHEN p_source_surface IN ('ANDROID', 'WEB_TENANT') THEN p_source_surface ELSE 'ANDROID' END,
    COALESCE(p_workplace_name, ''),
    v_uid, v_uid, v_now
  ) RETURNING * INTO v_new_rec;

  INSERT INTO public.attendance_events (
    tenant_id, attendance_record_id, employee_id, event_type, idempotency_key, server_recorded_at, actor_user_id, source_surface
  ) VALUES (
    p_tenant_id, v_new_rec.id, v_emp_id, 'CHECK_IN', p_idempotency_key, v_now, v_uid, v_new_rec.source_surface
  );

  INSERT INTO public.attendance_daily_summaries (
    tenant_id, employee_id, work_date, attendance_record_id, daily_status,
    first_check_in_at, late_minutes, has_open_session, computed_at
  ) VALUES (
    p_tenant_id, v_emp_id, v_work_date, v_new_rec.id, v_daily_status,
    v_now, v_late_min, true, v_now
  )
  ON CONFLICT (tenant_id, employee_id, work_date) DO UPDATE SET
    attendance_record_id = EXCLUDED.attendance_record_id,
    daily_status = EXCLUDED.daily_status,
    first_check_in_at = EXCLUDED.first_check_in_at,
    late_minutes = EXCLUDED.late_minutes,
    has_open_session = true,
    computed_at = v_now;

  INSERT INTO public.attendance_audit_logs (
    tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason, after_state
  ) VALUES (
    p_tenant_id, v_new_rec.id, v_emp_id, v_uid, 'CHECK_IN', 'SUCCESS',
    CASE WHEN v_late_min > 0 THEN format('Check-in terlambat %sm (server time)', v_late_min) ELSE 'Check-in tepat waktu (server time)' END,
    to_jsonb(v_new_rec)
  );

  RETURN jsonb_build_object('idempotent_replay', false, 'record', to_jsonb(v_new_rec));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_in(uuid, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_in(uuid, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_check_out(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID'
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
  v_existing_evt record;
  v_open_rec record;
  v_policy record;
  v_shift record;
  v_before jsonb;
  v_updated_rec record;
  v_work_minutes integer := 0;
  v_early_min integer := 0;
  v_final_daily_status text;
  v_local_time time;
  v_diff_min integer;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi';
  END IF;

  SELECT * INTO v_existing_evt
  FROM public.attendance_events
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  LIMIT 1;

  IF FOUND THEN
    SELECT * INTO v_updated_rec FROM public.attendance_records WHERE id = v_existing_evt.attendance_record_id;
    RETURN jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_updated_rec));
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-out.';
  END IF;

  PERFORM pg_advisory_xact_lock(hashtext(p_tenant_id::text || ':' || v_membership.employee_id::text));

  SELECT * INTO v_open_rec
  FROM public.attendance_records
  WHERE tenant_id = p_tenant_id
    AND employee_id = v_membership.employee_id
    AND is_active_session = true
    AND session_status = 'OPEN'
  FOR UPDATE;

  IF NOT FOUND THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, employee_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_membership.employee_id, v_uid, 'CHECK_OUT', 'CONFLICT', 'Tidak ada sesi check-in aktif untuk check-out');
    RAISE EXCEPTION 'Check-out ditolak: tidak ada sesi check-in aktif.';
  END IF;

  SELECT p.* INTO v_policy
  FROM public.attendance_policies p
  WHERE p.id = v_open_rec.policy_id OR (p.tenant_id = p_tenant_id AND p.is_active = true)
  ORDER BY (p.id = v_open_rec.policy_id) DESC, p.effective_date DESC
  LIMIT 1;

  IF v_open_rec.shift_id IS NOT NULL AND NOT COALESCE(v_policy.allow_flexible_hours, false) THEN
    SELECT s.* INTO v_shift FROM public.shifts s WHERE s.id = v_open_rec.shift_id LIMIT 1;
    IF FOUND THEN
      v_local_time := (v_now AT TIME ZONE COALESCE(v_policy.timezone_id, 'Asia/Jakarta'))::time;
      v_diff_min := FLOOR(EXTRACT(EPOCH FROM (v_shift.end_time - v_local_time)) / 60)::integer;
      IF v_diff_min > COALESCE(v_policy.early_departure_tolerance_minutes, 0) THEN
        v_early_min := v_diff_min;
      END IF;
    END IF;
  END IF;

  v_final_daily_status :=
    CASE
      WHEN v_open_rec.daily_status = 'LATE' THEN 'LATE'
      WHEN v_early_min > 0 THEN 'EARLY_DEPARTURE'
      ELSE 'PRESENT'
    END;

  v_before := to_jsonb(v_open_rec);
  v_work_minutes := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_now - v_open_rec.check_in_at)) / 60)::integer);

  UPDATE public.attendance_records SET
    check_out_at = v_now,
    working_duration_minutes = v_work_minutes,
    early_departure_minutes = v_early_min,
    daily_status = v_final_daily_status,
    session_status = 'CLOSED',
    is_active_session = false,
    updated_by = v_uid,
    updated_at = v_now
  WHERE id = v_open_rec.id
  RETURNING * INTO v_updated_rec;

  INSERT INTO public.attendance_events (
    tenant_id, attendance_record_id, employee_id, event_type, idempotency_key, server_recorded_at, actor_user_id, source_surface
  ) VALUES (
    p_tenant_id, v_updated_rec.id, v_membership.employee_id, 'CHECK_OUT', p_idempotency_key, v_now, v_uid,
    CASE WHEN p_source_surface IN ('ANDROID', 'WEB_TENANT') THEN p_source_surface ELSE 'ANDROID' END
  );

  UPDATE public.attendance_daily_summaries SET
    daily_status = v_final_daily_status,
    last_check_out_at = v_now,
    total_work_minutes = v_work_minutes,
    early_departure_minutes = v_early_min,
    has_open_session = false,
    computed_at = v_now
  WHERE tenant_id = p_tenant_id AND employee_id = v_membership.employee_id AND work_date = v_updated_rec.work_date;

  INSERT INTO public.attendance_audit_logs (
    tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason, before_state, after_state
  ) VALUES (
    p_tenant_id, v_updated_rec.id, v_membership.employee_id, v_uid, 'CHECK_OUT', 'SUCCESS',
    format('Check-out durasi %sm (server time)', v_work_minutes), v_before, to_jsonb(v_updated_rec)
  );

  RETURN jsonb_build_object('idempotent_replay', false, 'record', to_jsonb(v_updated_rec));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_out(uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_out(uuid, text, text) TO authenticated;

-- Personal attendance history (strictly self employee_id)
CREATE OR REPLACE FUNCTION public.rpc_get_attendance_history(
  p_tenant_id uuid,
  p_limit integer DEFAULT 30,
  p_offset integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_rows jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;
  IF v_membership.employee_id IS NULL THEN
    RETURN jsonb_build_object('records', '[]'::jsonb);
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.work_date DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT * FROM public.attendance_records
    WHERE tenant_id = p_tenant_id AND employee_id = v_membership.employee_id
    ORDER BY work_date DESC
    LIMIT LEAST(GREATEST(p_limit, 1), 100)
    OFFSET GREATEST(p_offset, 0)
  ) r;

  RETURN jsonb_build_object('records', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_attendance_history(uuid, integer, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_attendance_history(uuid, integer, integer) TO authenticated;

-- Attendance detail (self OR attendance.read.team within same tenant)
CREATE OR REPLACE FUNCTION public.rpc_get_attendance_detail(
  p_tenant_id uuid,
  p_record_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_rec record;
  v_is_self boolean := false;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  SELECT * INTO v_rec
  FROM public.attendance_records
  WHERE id = p_record_id AND tenant_id = p_tenant_id
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Data kehadiran tidak ditemukan atau lintas-tenant.';
  END IF;

  v_is_self := (v_membership.employee_id IS NOT NULL AND v_rec.employee_id = v_membership.employee_id);
  IF NOT v_is_self AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.read.team', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak berwenang membaca detail absensi ini.';
  END IF;

  RETURN jsonb_build_object('record', to_jsonb(v_rec));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_attendance_detail(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_attendance_detail(uuid, uuid) TO authenticated;

-- Monthly attendance summary (self OR attendance.read.team within same tenant)
CREATE OR REPLACE FUNCTION public.rpc_get_attendance_summary(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_year integer DEFAULT NULL,
  p_month integer DEFAULT NULL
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
  v_year integer := COALESCE(p_year, EXTRACT(YEAR FROM current_date)::integer);
  v_month integer := COALESCE(p_month, EXTRACT(MONTH FROM current_date)::integer);
  v_start date := make_date(v_year, v_month, 1);
  v_end date := (v_start + interval '1 month' - interval '1 day')::date;
  v_summary jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_target_emp := COALESCE(p_employee_id, v_membership.employee_id);
  IF v_target_emp IS NULL THEN
    RETURN jsonb_build_object('present_days', 0, 'late_days', 0, 'early_departure_days', 0, 'total_work_minutes', 0);
  END IF;

  IF v_target_emp <> COALESCE(v_membership.employee_id, '00000000-0000-0000-0000-000000000000'::uuid)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.read.team', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat ringkasan karyawan lain.';
  END IF;

  SELECT jsonb_build_object(
    'year', v_year,
    'month', v_month,
    'present_days', COUNT(*) FILTER (WHERE daily_status = 'PRESENT'),
    'late_days', COUNT(*) FILTER (WHERE daily_status = 'LATE'),
    'early_departure_days', COUNT(*) FILTER (WHERE daily_status = 'EARLY_DEPARTURE'),
    'absent_days', COUNT(*) FILTER (WHERE daily_status = 'ABSENT'),
    'incomplete_days', COUNT(*) FILTER (WHERE daily_status = 'INCOMPLETE'),
    'on_leave_days', COUNT(*) FILTER (WHERE daily_status = 'ON_LEAVE'),
    'total_work_minutes', COALESCE(SUM(total_work_minutes), 0)
  )
  INTO v_summary
  FROM public.attendance_daily_summaries
  WHERE tenant_id = p_tenant_id
    AND employee_id = v_target_emp
    AND work_date BETWEEN v_start AND v_end;

  RETURN v_summary;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_attendance_summary(uuid, uuid, integer, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_attendance_summary(uuid, uuid, integer, integer) TO authenticated;

-- Employee attendance history (self OR attendance.read.team within same tenant)
CREATE OR REPLACE FUNCTION public.rpc_get_employee_attendance(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_from_date date DEFAULT NULL,
  p_to_date date DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_rows jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  IF p_employee_id <> COALESCE(v_membership.employee_id, '00000000-0000-0000-0000-000000000000'::uuid)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.read.team', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat kehadiran karyawan ini.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.work_date DESC), '[]'::jsonb)
  INTO v_rows
  FROM public.attendance_records r
  WHERE r.tenant_id = p_tenant_id
    AND r.employee_id = p_employee_id
    AND (p_from_date IS NULL OR r.work_date >= p_from_date)
    AND (p_to_date IS NULL OR r.work_date <= p_to_date);

  RETURN jsonb_build_object('records', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_employee_attendance(uuid, uuid, date, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_employee_attendance(uuid, uuid, date, date) TO authenticated;

-- Team attendance with real scope enforcement (TEAM / DEPARTMENT / BRANCH / TENANT)
CREATE OR REPLACE FUNCTION public.rpc_get_team_attendance(
  p_tenant_id uuid,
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
  v_actor_emp record;
  v_target_date date := COALESCE(p_work_date, current_date);
  v_rows jsonb;
BEGIN
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.read.team', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin melihat kehadiran tim.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF v_membership.employee_id IS NOT NULL THEN
    SELECT e.* INTO v_actor_emp FROM public.employees e WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id LIMIT 1;
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.check_in_at DESC NULLS LAST), '[]'::jsonb)
  INTO v_rows
  FROM public.attendance_records r
  JOIN public.employees e ON e.id = r.employee_id AND e.tenant_id = p_tenant_id
  WHERE r.tenant_id = p_tenant_id
    AND r.work_date = v_target_date
    AND (
      v_membership.scope_type = 'TENANT'
      OR (v_membership.scope_type = 'BRANCH' AND e.branch_id = v_actor_emp.branch_id)
      OR (v_membership.scope_type = 'DEPARTMENT' AND e.department_id = v_actor_emp.department_id)
      OR (v_membership.scope_type IN ('TEAM', 'ASSIGNED_EMPLOYEES') AND (
            e.manager_employee_id = v_membership.employee_id OR e.id = v_membership.employee_id
         ))
    );

  RETURN jsonb_build_object('work_date', v_target_date, 'records', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_team_attendance(uuid, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_team_attendance(uuid, date) TO authenticated;
