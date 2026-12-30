-- =============================================================================
-- NexHR Migration: Phase 02E — Late Arrival, Early Departure & Absence Management
-- Date: 2026-12-29
-- Strictly additive & idempotent extension on top of:
--   UI-01E (leave_requests, holiday_calendars),
--   UI-01F (employees, branches, departments, notifications),
--   Phase 01A/01B (memberships.user_id, is_active, lifecycle_state, status, scope_type, expires_at),
--   Phase 02A–02D (attendance_records, attendance_daily_summaries, attendance_audit_logs,
--     shifts, work_schedules, schedule_assignments, schedule_exceptions).
--
-- Security & Integrity Guarantees:
--   - Private Supabase Storage bucket `attendance-exception-docs` (public = false, 5 MB, JPG/PNG/WEBP/PDF)
--   - RLS enabled on every table; zero policies granted to anon; direct writes blocked (WITH CHECK (false))
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Live-verified memberships columns (m.user_id, m.is_active, m.lifecycle_state, m.status, m.scope_type)
--   - Live-verified 5-arg signature: public.rpc_check_tenant_permission_v2(p_tenant_id, p_perm, branch, dept, emp)
--   - All calculations respect Asia/Jakarta default (or branch timezone), overnight shifts,
--     flexible schedules, holidays, approved leave_requests, and incomplete sessions
--   - Idempotent detection/sync prevents duplicate violation records across retries
-- =============================================================================

-- 1. Seed canonical Phase 02E permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('attendance.exception.read_own', 'attendance', 'Lihat keterlambatan, pulang awal & ketidakhadiran pribadi', FALSE),
  ('attendance.exception.submit', 'attendance', 'Ajukan klarifikasi keterlambatan, izin pulang awal & ketidakhadiran', FALSE),
  ('attendance.exception.view_team', 'attendance', 'Lihat exception kehadiran tim sesuai cakupan organisasi', TRUE),
  ('attendance.exception.approve', 'attendance', 'Setujui atau tolak klarifikasi keterlambatan, pulang awal & ketidakhadiran', TRUE),
  ('attendance.exception.hr_notes', 'attendance', 'Kelola catatan HR & penyelesaian exception kehadiran', TRUE),
  ('attendance.absence.reconcile', 'attendance', 'Jalankan deteksi & rekonsiliasi keterlambatan/absen tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Private Supabase Storage Bucket for Supporting Documents (zero public exposure)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'attendance-exception-docs',
  'attendance-exception-docs',
  false,
  5242880,
  ARRAY['image/jpeg', 'image/png', 'image/webp', 'application/pdf']
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 5242880,
  allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'image/webp', 'application/pdf'];

-- 3. Unified Attendance Exception Master Table (Late Arrival / Early Departure / Absence)
CREATE TABLE IF NOT EXISTS public.attendance_exception_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  exception_domain text NOT NULL CHECK (exception_domain IN ('LATE_ARRIVAL', 'EARLY_DEPARTURE', 'ABSENCE')),
  work_date date NOT NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  status text NOT NULL DEFAULT 'DETECTED'
    CHECK (status IN ('DETECTED', 'PENDING', 'PENDING_CLARIFICATION', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RESOLVED')),
  violation_minutes integer NOT NULL DEFAULT 0 CHECK (violation_minutes >= 0),
  is_violation boolean NOT NULL DEFAULT true,
  hr_note text NOT NULL DEFAULT '',
  idempotency_key text NOT NULL,
  resolved_by_user_id uuid NULL REFERENCES auth.users(id),
  resolved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key),
  UNIQUE (tenant_id, employee_id, exception_domain, work_date)
);

CREATE INDEX IF NOT EXISTS idx_att_exc_tenant_date
  ON public.attendance_exception_records (tenant_id, work_date DESC, exception_domain, status);
CREATE INDEX IF NOT EXISTS idx_att_exc_scope
  ON public.attendance_exception_records (tenant_id, branch_id, department_id, employee_id);

-- 4. Late Arrival Records (detail & tolerance calculation)
CREATE TABLE IF NOT EXISTS public.late_arrival_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  exception_record_id uuid NOT NULL UNIQUE REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  work_date date NOT NULL,
  scheduled_start_at timestamptz NULL,
  actual_check_in_at timestamptz NULL,
  tolerance_minutes integer NOT NULL DEFAULT 15 CHECK (tolerance_minutes >= 0),
  grace_period_minutes integer NOT NULL DEFAULT 5 CHECK (grace_period_minutes >= 0),
  late_minutes integer NOT NULL DEFAULT 0 CHECK (late_minutes >= 0),
  late_category text NOT NULL DEFAULT 'MINOR'
    CHECK (late_category IN ('NONE', 'MINOR', 'MODERATE', 'SEVERE', 'EXCUSED')),
  is_overnight boolean NOT NULL DEFAULT false,
  is_flexible boolean NOT NULL DEFAULT false,
  reason_category text NOT NULL DEFAULT '',
  reason_detail text NOT NULL DEFAULT '',
  hr_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DETECTED'
    CHECK (status IN ('DETECTED', 'PENDING_CLARIFICATION', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RESOLVED')),
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_late_arrival_tenant_emp_date
  ON public.late_arrival_records (tenant_id, employee_id, work_date DESC);

-- 5. Early Departure Records (pre-approved permits & post-event explanations)
CREATE TABLE IF NOT EXISTS public.early_departure_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  exception_record_id uuid NOT NULL UNIQUE REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  shift_id uuid NULL REFERENCES public.shifts(id) ON DELETE SET NULL,
  work_date date NOT NULL,
  scheduled_end_at timestamptz NULL,
  actual_check_out_at timestamptz NULL,
  tolerance_minutes integer NOT NULL DEFAULT 0 CHECK (tolerance_minutes >= 0),
  early_minutes integer NOT NULL DEFAULT 0 CHECK (early_minutes >= 0),
  is_pre_approved_permit boolean NOT NULL DEFAULT false,
  allow_post_event_reason boolean NOT NULL DEFAULT true,
  is_overnight boolean NOT NULL DEFAULT false,
  is_flexible boolean NOT NULL DEFAULT false,
  reason_detail text NOT NULL DEFAULT '',
  rejection_reason text NOT NULL DEFAULT '',
  hr_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DETECTED'
    CHECK (status IN ('DETECTED', 'PENDING', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RESOLVED')),
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_early_dep_tenant_emp_date
  ON public.early_departure_records (tenant_id, employee_id, work_date DESC);

-- 6. Employee Absence Records (integrates with existing leave_requests without duplicating leave module)
CREATE TABLE IF NOT EXISTS public.employee_absence_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  exception_record_id uuid NOT NULL UNIQUE REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  linked_leave_request_id uuid NULL REFERENCES public.leave_requests(id) ON DELETE SET NULL,
  absence_category text NOT NULL DEFAULT 'UNEXCUSED_ABSENCE'
    CHECK (absence_category IN ('SICK', 'PERSONAL_LEAVE', 'EMERGENCY_LEAVE', 'APPROVED_LEAVE', 'UNEXCUSED_ABSENCE', 'OTHER')),
  start_date date NOT NULL,
  end_date date NOT NULL,
  work_date date NOT NULL,
  is_holiday_or_non_working boolean NOT NULL DEFAULT false,
  is_incomplete_attendance boolean NOT NULL DEFAULT false,
  reason_detail text NOT NULL DEFAULT '',
  rejection_reason text NOT NULL DEFAULT '',
  hr_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DETECTED'
    CHECK (status IN ('DETECTED', 'PENDING_CLARIFICATION', 'SUBMITTED', 'APPROVED', 'REJECTED', 'RESOLVED')),
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (end_date >= start_date),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_emp_absence_tenant_emp_date
  ON public.employee_absence_records (tenant_id, employee_id, work_date DESC);

-- 7. Employee Clarification & Permit Requests
CREATE TABLE IF NOT EXISTS public.attendance_clarification_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  exception_record_id uuid NOT NULL REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  request_kind text NOT NULL
    CHECK (request_kind IN ('LATE_CLARIFICATION', 'EARLY_LEAVE_PERMIT', 'EARLY_POST_EVENT', 'ABSENCE_CLARIFICATION')),
  reason_category text NOT NULL DEFAULT 'OTHER',
  reason_detail text NOT NULL,
  status text NOT NULL DEFAULT 'SUBMITTED'
    CHECK (status IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
  reviewer_user_id uuid NULL REFERENCES auth.users(id),
  reviewer_note text NOT NULL DEFAULT '',
  reviewed_at timestamptz NULL,
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_clarification_req_exc
  ON public.attendance_clarification_requests (tenant_id, exception_record_id, created_at DESC);

-- 8. Immutable Approval & Resolution Decision History
CREATE TABLE IF NOT EXISTS public.attendance_exception_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  exception_record_id uuid NOT NULL REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  clarification_request_id uuid NULL REFERENCES public.attendance_clarification_requests(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  actor_role text NOT NULL,
  decision text NOT NULL
    CHECK (decision IN ('CLARIFICATION_REQUESTED', 'APPROVED', 'REJECTED', 'RESOLVED', 'HR_NOTE_ADDED')),
  previous_status text NOT NULL,
  new_status text NOT NULL,
  decision_reason text NOT NULL DEFAULT '',
  decided_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_exc_approvals_lookup
  ON public.attendance_exception_approvals (tenant_id, exception_record_id, decided_at DESC);

-- 9. Supporting Documents Metadata (points strictly to private `attendance-exception-docs` bucket)
CREATE TABLE IF NOT EXISTS public.attendance_supporting_documents (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  exception_record_id uuid NOT NULL REFERENCES public.attendance_exception_records(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  bucket_id text NOT NULL DEFAULT 'attendance-exception-docs' CHECK (bucket_id = 'attendance-exception-docs'),
  storage_object_path text NOT NULL UNIQUE,
  file_name text NOT NULL,
  mime_type text NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/png', 'image/webp', 'application/pdf')),
  file_size_bytes bigint NOT NULL CHECK (file_size_bytes > 0 AND file_size_bytes <= 5242880),
  sha256_hex text NOT NULL CHECK (sha256_hex ~ '^[0-9a-f]{64}$'),
  upload_status text NOT NULL DEFAULT 'AUTHORIZED' CHECK (upload_status IN ('AUTHORIZED', 'UPLOADED', 'VERIFIED', 'REJECTED')),
  uploaded_by_user_id uuid NULL REFERENCES auth.users(id),
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_att_docs_exception
  ON public.attendance_supporting_documents (tenant_id, exception_record_id, created_at DESC);

-- 10. Enable RLS & Enforce Zero-Trust Multi-Tenant Isolation (ZERO TO anon)
ALTER TABLE public.attendance_exception_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.late_arrival_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.early_departure_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_absence_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_clarification_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_exception_approvals ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_supporting_documents ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS att_exc_records_read ON public.attendance_exception_records;
CREATE POLICY att_exc_records_read ON public.attendance_exception_records
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_exception_records.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = attendance_exception_records.employee_id
          OR public.rpc_check_tenant_permission_v2(
            attendance_exception_records.tenant_id,
            'attendance.exception.view_team',
            attendance_exception_records.branch_id,
            attendance_exception_records.department_id,
            attendance_exception_records.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS att_exc_records_no_direct_write ON public.attendance_exception_records;
CREATE POLICY att_exc_records_no_direct_write ON public.attendance_exception_records
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS late_arrival_read ON public.late_arrival_records;
CREATE POLICY late_arrival_read ON public.late_arrival_records
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = late_arrival_records.exception_record_id
    )
  );

DROP POLICY IF EXISTS late_arrival_no_direct_write ON public.late_arrival_records;
CREATE POLICY late_arrival_no_direct_write ON public.late_arrival_records
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS early_dep_read ON public.early_departure_records;
CREATE POLICY early_dep_read ON public.early_departure_records
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = early_departure_records.exception_record_id
    )
  );

DROP POLICY IF EXISTS early_dep_no_direct_write ON public.early_departure_records;
CREATE POLICY early_dep_no_direct_write ON public.early_departure_records
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS emp_absence_read ON public.employee_absence_records;
CREATE POLICY emp_absence_read ON public.employee_absence_records
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = employee_absence_records.exception_record_id
    )
  );

DROP POLICY IF EXISTS emp_absence_no_direct_write ON public.employee_absence_records;
CREATE POLICY emp_absence_no_direct_write ON public.employee_absence_records
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS att_clarif_read ON public.attendance_clarification_requests;
CREATE POLICY att_clarif_read ON public.attendance_clarification_requests
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = attendance_clarification_requests.exception_record_id
    )
  );

DROP POLICY IF EXISTS att_clarif_no_direct_write ON public.attendance_clarification_requests;
CREATE POLICY att_clarif_no_direct_write ON public.attendance_clarification_requests
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS att_exc_approvals_read ON public.attendance_exception_approvals;
CREATE POLICY att_exc_approvals_read ON public.attendance_exception_approvals
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = attendance_exception_approvals.exception_record_id
    )
  );

DROP POLICY IF EXISTS att_exc_approvals_no_direct_write ON public.attendance_exception_approvals;
CREATE POLICY att_exc_approvals_no_direct_write ON public.attendance_exception_approvals
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS att_docs_read ON public.attendance_supporting_documents;
CREATE POLICY att_docs_read ON public.attendance_supporting_documents
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.attendance_exception_records e
      WHERE e.id = attendance_supporting_documents.exception_record_id
    )
  );

DROP POLICY IF EXISTS att_docs_no_direct_write ON public.attendance_supporting_documents;
CREATE POLICY att_docs_no_direct_write ON public.attendance_supporting_documents
  FOR INSERT TO authenticated WITH CHECK (false);

-- Private storage.objects policies declared STRICTLY after attendance_supporting_documents exists
DROP POLICY IF EXISTS exc_docs_storage_select ON storage.objects;
CREATE POLICY exc_docs_storage_select ON storage.objects
  FOR SELECT TO authenticated
  USING (
    bucket_id = 'attendance-exception-docs'
    AND EXISTS (
      SELECT 1 FROM public.attendance_supporting_documents d
      WHERE d.storage_object_path = storage.objects.name
        AND EXISTS (
          SELECT 1 FROM public.attendance_exception_records e
          WHERE e.id = d.exception_record_id
        )
    )
  );

DROP POLICY IF EXISTS exc_docs_storage_insert ON storage.objects;
CREATE POLICY exc_docs_storage_insert ON storage.objects
  FOR INSERT TO authenticated
  WITH CHECK (
    bucket_id = 'attendance-exception-docs'
    AND EXISTS (
      SELECT 1 FROM public.attendance_supporting_documents d
      WHERE d.storage_object_path = storage.objects.name
        AND d.uploaded_by_user_id = auth.uid()
        AND d.upload_status = 'AUTHORIZED'
    )
  );

-- 11. Server-Authoritative Phase 02E RPCs (8 total)

-- 11a. Detect & Reconcile Attendance Exceptions (Late Arrival, Early Departure, Absence) idempotently
CREATE OR REPLACE FUNCTION public.rpc_detect_and_sync_attendance_exceptions(
  p_tenant_id uuid,
  p_work_date date DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_emp record;
  v_att record;
  v_shift record;
  v_tz text := 'Asia/Jakarta';
  v_target_date date;
  v_sched_start timestamptz;
  v_sched_end timestamptz;
  v_tol_in integer;
  v_grace integer;
  v_tol_out integer;
  v_late_min integer;
  v_early_min integer;
  v_late_cat text;
  v_exc_id uuid;
  v_has_approved_leave boolean := false;
  v_leave_id uuid;
  v_is_holiday boolean := false;
  v_is_non_working boolean := false;
  v_detected_count integer := 0;
  v_base_key text;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Unauthorized: sesi tidak valid';
  END IF;

  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.absence.reconcile', NULL, NULL, p_employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.exception.view_team', NULL, NULL, p_employee_id)
    OR EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (p_employee_id IS NULL OR m.employee_id = p_employee_id)
    )
  ) THEN
    RAISE EXCEPTION 'Forbidden: izin rekonsiliasi exception ditolak';
  END IF;

  v_target_date := COALESCE(p_work_date, (now() AT TIME ZONE 'Asia/Jakarta')::date);

  FOR v_emp IN
    SELECT e.id, e.auth_user_id, e.tenant_id, e.branch_id, e.department_id, e.is_active
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id
      AND e.is_active = true
      AND (p_employee_id IS NULL OR e.id = p_employee_id)
  LOOP
    -- Check approved leave first (supports both employees.id and legacy UI-01E auth.uid() employee_id)
    SELECT lr.id INTO v_leave_id
    FROM public.leave_requests lr
    WHERE lr.tenant_id = p_tenant_id
      AND (lr.employee_id = v_emp.id OR (v_emp.auth_user_id IS NOT NULL AND lr.employee_id = v_emp.auth_user_id))
      AND lr.status = 'APPROVED'
      AND v_target_date BETWEEN lr.start_date AND lr.end_date
    LIMIT 1;
    v_has_approved_leave := v_leave_id IS NOT NULL;

    -- Check holiday_calendars + schedule_exceptions (HOLIDAY / REST_DAY)
    SELECT EXISTS (
      SELECT 1 FROM public.holiday_calendars hc
      WHERE hc.holiday_date = v_target_date
        AND (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
    ) OR EXISTS (
      SELECT 1 FROM public.schedule_exceptions se
      WHERE se.tenant_id = p_tenant_id
        AND se.is_active = true
        AND se.exception_date = v_target_date
        AND se.exception_type IN ('HOLIDAY', 'REST_DAY')
        AND (se.employee_id = v_emp.id OR (se.employee_id IS NULL AND (se.branch_id IS NULL OR se.branch_id = v_emp.branch_id)))
    ) INTO v_is_holiday;

    -- Resolve shift override from schedule_exceptions first (TEMPORARY_SHIFT / SHIFT_SWAP / SPECIAL_HOURS)
    v_shift := NULL;
    SELECT s.* INTO v_shift
    FROM public.schedule_exceptions se
    JOIN public.shifts s ON s.id = se.override_shift_id
    WHERE se.tenant_id = p_tenant_id
      AND se.is_active = true
      AND se.exception_date = v_target_date
      AND se.exception_type IN ('TEMPORARY_SHIFT', 'SHIFT_SWAP', 'SPECIAL_HOURS')
      AND se.override_shift_id IS NOT NULL
      AND (se.employee_id = v_emp.id OR (se.employee_id IS NULL AND (se.branch_id IS NULL OR se.branch_id = v_emp.branch_id)))
    ORDER BY CASE WHEN se.employee_id = v_emp.id THEN 1 ELSE 2 END, se.created_at DESC
    LIMIT 1;

    -- Fallback to standard schedule_assignments (employee -> department -> branch)
    IF v_shift.id IS NULL THEN
      SELECT s.* INTO v_shift
      FROM public.schedule_assignments sa
      JOIN public.shifts s ON s.id = sa.shift_id
      WHERE sa.tenant_id = p_tenant_id
        AND sa.is_active = true
        AND sa.effective_from <= v_target_date
        AND (sa.effective_to IS NULL OR sa.effective_to >= v_target_date)
        AND (
          (sa.scope_type = 'EMPLOYEE' AND sa.scope_target_id = v_emp.id)
          OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = v_emp.department_id)
          OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = v_emp.branch_id)
        )
      ORDER BY CASE sa.scope_type WHEN 'EMPLOYEE' THEN 1 WHEN 'TEAM' THEN 2 WHEN 'DEPARTMENT' THEN 3 ELSE 4 END, sa.effective_from DESC
      LIMIT 1;
    END IF;

    IF v_shift.id IS NOT NULL THEN
      v_tz := COALESCE(v_shift.timezone_id, 'Asia/Jakarta');
      v_is_non_working := NOT (EXTRACT(ISODOW FROM v_target_date)::int = ANY(v_shift.applicable_days));
    ELSE
      v_is_non_working := false;
    END IF;

    -- Look up attendance_record on v_target_date
    SELECT ar.* INTO v_att
    FROM public.attendance_records ar
    WHERE ar.tenant_id = p_tenant_id
      AND ar.employee_id = v_emp.id
      AND ar.work_date = v_target_date
      AND ar.session_status <> 'CANCELLED'
    LIMIT 1;

    IF v_has_approved_leave THEN
      -- Approved leave: create RESOLVED absence summary (is_violation = false) without violating policy
      v_base_key := COALESCE(p_idempotency_key, '') || ':ABSENCE:' || v_emp.id::text || ':' || v_target_date::text;
      INSERT INTO public.attendance_exception_records (
        tenant_id, employee_id, branch_id, department_id, attendance_record_id,
        exception_domain, work_date, timezone_id, status, violation_minutes, is_violation,
        idempotency_key, resolved_at
      ) VALUES (
        p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_att.id,
        'ABSENCE', v_target_date, v_tz, 'RESOLVED', 0, false, v_base_key, now()
      )
      ON CONFLICT (tenant_id, employee_id, exception_domain, work_date) DO NOTHING
      RETURNING id INTO v_exc_id;

      IF v_exc_id IS NOT NULL THEN
        INSERT INTO public.employee_absence_records (
          exception_record_id, tenant_id, employee_id, linked_leave_request_id,
          absence_category, start_date, end_date, work_date, status, idempotency_key
        ) VALUES (
          v_exc_id, p_tenant_id, v_emp.id, v_leave_id,
          'APPROVED_LEAVE', v_target_date, v_target_date, v_target_date, 'RESOLVED', v_base_key
        )
        ON CONFLICT (exception_record_id) DO NOTHING;
      END IF;
      CONTINUE;
    END IF;

    -- Holidays & non-working days are NEVER automatically marked absent
    IF v_is_holiday OR v_is_non_working THEN
      CONTINUE;
    END IF;

    IF v_att.id IS NULL THEN
      -- No attendance and no leave/holiday -> UNEXCUSED_ABSENCE detected
      v_base_key := COALESCE(p_idempotency_key, 'auto') || ':ABSENCE:' || v_emp.id::text || ':' || v_target_date::text;
      INSERT INTO public.attendance_exception_records (
        tenant_id, employee_id, branch_id, department_id, exception_domain,
        work_date, timezone_id, status, violation_minutes, is_violation, idempotency_key
      ) VALUES (
        p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, 'ABSENCE',
        v_target_date, v_tz, 'DETECTED', 0, true, v_base_key
      )
      ON CONFLICT (tenant_id, employee_id, exception_domain, work_date) DO NOTHING
      RETURNING id INTO v_exc_id;

      IF v_exc_id IS NOT NULL THEN
        INSERT INTO public.employee_absence_records (
          exception_record_id, tenant_id, employee_id, absence_category,
          start_date, end_date, work_date, status, idempotency_key
        ) VALUES (
          v_exc_id, p_tenant_id, v_emp.id, 'UNEXCUSED_ABSENCE',
          v_target_date, v_target_date, v_target_date, 'DETECTED', v_base_key
        ) ON CONFLICT (exception_record_id) DO NOTHING;

        INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
        VALUES (
          p_tenant_id, v_emp.id, 'ATTENDANCE',
          'Ketidakhadiran Terdeteksi',
          'Tidak ditemukan catatan check-in pada ' || v_target_date::text || '. Silakan ajukan klarifikasi bila diperlukan.',
          'ATTENDANCE_OVERVIEW', v_exc_id::text
        );
        v_detected_count := v_detected_count + 1;
      END IF;
      CONTINUE;
    END IF;

    -- Evaluate Late Arrival & Early Departure against actual shift (skip if FLEXIBLE)
    IF v_shift.id IS NOT NULL AND v_shift.shift_type <> 'FLEXIBLE' AND v_att.check_in_at IS NOT NULL THEN
      v_sched_start := ((v_target_date::text || ' ' || v_shift.start_time::text)::timestamp AT TIME ZONE v_tz);
      v_sched_end := (((CASE WHEN v_shift.end_time <= v_shift.start_time THEN (v_target_date + 1) ELSE v_target_date END)::text || ' ' || v_shift.end_time::text)::timestamp AT TIME ZONE v_tz);
      v_tol_in := COALESCE(v_shift.check_in_tolerance_minutes, 15);
      v_grace := COALESCE(v_shift.grace_period_minutes, 5);
      v_tol_out := COALESCE(v_shift.check_out_tolerance_minutes, 0);

      v_late_min := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_att.check_in_at - v_sched_start)) / 60)::int);
      IF v_late_min > (v_tol_in + v_grace) THEN
        v_late_cat := CASE WHEN v_late_min <= 15 THEN 'MINOR' WHEN v_late_min <= 60 THEN 'MODERATE' ELSE 'SEVERE' END;
        v_base_key := COALESCE(p_idempotency_key, 'auto') || ':LATE:' || v_emp.id::text || ':' || v_target_date::text;
        INSERT INTO public.attendance_exception_records (
          tenant_id, employee_id, branch_id, department_id, attendance_record_id,
          exception_domain, work_date, timezone_id, status, violation_minutes, is_violation, idempotency_key
        ) VALUES (
          p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_att.id,
          'LATE_ARRIVAL', v_target_date, v_tz, 'DETECTED', v_late_min, true, v_base_key
        )
        ON CONFLICT (tenant_id, employee_id, exception_domain, work_date) DO NOTHING
        RETURNING id INTO v_exc_id;

        IF v_exc_id IS NOT NULL THEN
          INSERT INTO public.late_arrival_records (
            exception_record_id, tenant_id, employee_id, attendance_record_id, shift_id,
            work_date, scheduled_start_at, actual_check_in_at, tolerance_minutes, grace_period_minutes,
            late_minutes, late_category, is_overnight, is_flexible, status, idempotency_key
          ) VALUES (
            v_exc_id, p_tenant_id, v_emp.id, v_att.id, v_shift.id,
            v_target_date, v_sched_start, v_att.check_in_at, v_tol_in, v_grace,
            v_late_min, v_late_cat, (v_shift.end_time <= v_shift.start_time), false, 'DETECTED', v_base_key
          ) ON CONFLICT (exception_record_id) DO NOTHING;

          INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
          VALUES (
            p_tenant_id, v_emp.id, 'ATTENDANCE',
            'Keterlambatan Terdeteksi',
            'Terlambat ' || v_late_min || ' menit pada ' || v_target_date::text || '.',
            'ATTENDANCE_OVERVIEW', v_exc_id::text
          );
          v_detected_count := v_detected_count + 1;
        END IF;
      END IF;

      -- Incomplete session (check_out_at IS NULL) NEVER produces early departure or absence conclusion
      IF v_att.check_out_at IS NOT NULL THEN
        v_early_min := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_sched_end - v_att.check_out_at)) / 60)::int);
        IF v_early_min > v_tol_out THEN
          v_base_key := COALESCE(p_idempotency_key, 'auto') || ':EARLY:' || v_emp.id::text || ':' || v_target_date::text;
          INSERT INTO public.attendance_exception_records (
            tenant_id, employee_id, branch_id, department_id, attendance_record_id,
            exception_domain, work_date, timezone_id, status, violation_minutes, is_violation, idempotency_key
          ) VALUES (
            p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_att.id,
            'EARLY_DEPARTURE', v_target_date, v_tz, 'DETECTED', v_early_min, true, v_base_key
          )
          ON CONFLICT (tenant_id, employee_id, exception_domain, work_date) DO NOTHING
          RETURNING id INTO v_exc_id;

          IF v_exc_id IS NOT NULL THEN
            INSERT INTO public.early_departure_records (
              exception_record_id, tenant_id, employee_id, attendance_record_id, shift_id,
              work_date, scheduled_end_at, actual_check_out_at, tolerance_minutes,
              early_minutes, is_overnight, is_flexible, status, idempotency_key
            ) VALUES (
              v_exc_id, p_tenant_id, v_emp.id, v_att.id, v_shift.id,
              v_target_date, v_sched_end, v_att.check_out_at, v_tol_out,
              v_early_min, (v_shift.end_time <= v_shift.start_time), false, 'DETECTED', v_base_key
            ) ON CONFLICT (exception_record_id) DO NOTHING;

            INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
            VALUES (
              p_tenant_id, v_emp.id, 'ATTENDANCE',
              'Pulang Lebih Awal Terdeteksi',
              'Pulang lebih awal ' || v_early_min || ' menit pada ' || v_target_date::text || '.',
              'ATTENDANCE_OVERVIEW', v_exc_id::text
            );
            v_detected_count := v_detected_count + 1;
          END IF;
        END IF;
      END IF;
    END IF;
  END LOOP;

  RETURN jsonb_build_object('work_date', v_target_date, 'detected_count', v_detected_count);
END;
$$;

-- 11b. List Attendance Exceptions with real RBAC & org filters + pagination
CREATE OR REPLACE FUNCTION public.rpc_list_attendance_exceptions(
  p_tenant_id uuid,
  p_domain text DEFAULT NULL,
  p_status text DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_from_date date DEFAULT NULL,
  p_to_date date DEFAULT NULL,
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
  v_m record;
  v_rows jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;

  SELECT m.* INTO v_m
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Forbidden: keanggotaan tenant tidak aktif'; END IF;

  SELECT COALESCE(jsonb_agg(row_to_json(q)), '[]'::jsonb) INTO v_rows
  FROM (
    SELECT
      e.id, e.tenant_id, e.employee_id, emp.full_name AS employee_name, emp.employee_code,
      e.branch_id, COALESCE(b.name, '') AS branch_name,
      e.department_id, COALESCE(d.name, '') AS department_name,
      e.attendance_record_id, e.exception_domain,
      e.work_date, COALESCE(ear.end_date, e.work_date) AS end_date,
      e.timezone_id, e.status, e.violation_minutes, e.is_violation, e.hr_note,
      COALESCE(s.name, '') AS shift_label,
      COALESCE(lar.is_overnight, edr.is_overnight, false) AS is_overnight,
      COALESCE(lar.is_flexible, edr.is_flexible, false) AS is_flexible,
      lar.late_category,
      COALESCE(edr.is_pre_approved_permit, false) AS is_pre_approved_permit,
      COALESCE(edr.allow_post_event_reason, true) AS allow_post_event_reason,
      ear.absence_category,
      ear.linked_leave_request_id,
      COALESCE(lar.reason_category, '') AS reason_category,
      COALESCE(NULLIF(lar.reason_detail, ''), NULLIF(edr.reason_detail, ''), COALESCE(ear.reason_detail, '')) AS reason_detail,
      COALESCE(NULLIF(edr.rejection_reason, ''), COALESCE(ear.rejection_reason, '')) AS rejection_reason,
      CASE
        WHEN lar.scheduled_start_at IS NOT NULL THEN to_char(lar.scheduled_start_at AT TIME ZONE e.timezone_id, 'HH24:MI')
        WHEN edr.scheduled_end_at IS NOT NULL THEN to_char(edr.scheduled_end_at AT TIME ZONE e.timezone_id, 'HH24:MI')
        ELSE '--:--'
      END AS scheduled_time_label,
      CASE
        WHEN lar.actual_check_in_at IS NOT NULL THEN to_char(lar.actual_check_in_at AT TIME ZONE e.timezone_id, 'HH24:MI')
        WHEN edr.actual_check_out_at IS NOT NULL THEN to_char(edr.actual_check_out_at AT TIME ZONE e.timezone_id, 'HH24:MI')
        ELSE '--:--'
      END AS actual_time_label,
      e.created_at, e.updated_at
    FROM public.attendance_exception_records e
    JOIN public.employees emp ON emp.id = e.employee_id
    LEFT JOIN public.branches b ON b.id = e.branch_id
    LEFT JOIN public.departments d ON d.id = e.department_id
    LEFT JOIN public.late_arrival_records lar ON lar.exception_record_id = e.id
    LEFT JOIN public.early_departure_records edr ON edr.exception_record_id = e.id
    LEFT JOIN public.employee_absence_records ear ON ear.exception_record_id = e.id
    LEFT JOIN public.shifts s ON s.id = COALESCE(lar.shift_id, edr.shift_id)
    WHERE e.tenant_id = p_tenant_id
      AND (p_domain IS NULL OR e.exception_domain = p_domain)
      AND (p_status IS NULL OR e.status = p_status)
      AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
      AND (p_department_id IS NULL OR e.department_id = p_department_id)
      AND (p_employee_id IS NULL OR e.employee_id = p_employee_id)
      AND (p_from_date IS NULL OR e.work_date >= p_from_date)
      AND (p_to_date IS NULL OR e.work_date <= p_to_date)
      AND (
        e.employee_id = v_m.employee_id
        OR public.rpc_check_tenant_permission_v2(
          p_tenant_id, 'attendance.exception.view_team', e.branch_id, e.department_id, e.employee_id
        )
      )
    ORDER BY e.work_date DESC, e.created_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 30), 1), 100)
    OFFSET GREATEST(COALESCE(p_offset, 0), 0)
  ) q;

  RETURN jsonb_build_object('items', v_rows);
END;
$$;

-- 11c. Submit Clarification / Early Leave Permit / Absence Explanation (idempotent)
CREATE OR REPLACE FUNCTION public.rpc_submit_exception_clarification(
  p_tenant_id uuid,
  p_exception_id uuid DEFAULT NULL,
  p_request_kind text DEFAULT 'LATE_CLARIFICATION',
  p_absence_category text DEFAULT 'PERSONAL_LEAVE',
  p_reason_category text DEFAULT 'OTHER',
  p_reason_detail text DEFAULT '',
  p_idempotency_key text DEFAULT NULL,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL,
  p_work_date date DEFAULT NULL,
  p_shift_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_m record;
  v_emp record;
  v_exc_id uuid := p_exception_id;
  v_prev_status text := 'DETECTED';
  v_clarif_id uuid;
  v_target_date date := COALESCE(p_work_date, p_start_date, (now() AT TIME ZONE 'Asia/Jakarta')::date);
  v_domain text;
  v_key text := NULLIF(trim(COALESCE(p_idempotency_key, '')), '');
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;
  IF v_key IS NULL THEN RAISE EXCEPTION 'idempotency_key wajib diisi'; END IF;
  IF length(trim(COALESCE(p_reason_detail, ''))) < 5 THEN
    RAISE EXCEPTION 'Alasan/klarifikasi minimal 5 karakter';
  END IF;

  SELECT m.* INTO v_m
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_m.employee_id IS NULL THEN
    RAISE EXCEPTION 'Forbidden: akun tidak terhubung ke karyawan aktif';
  END IF;

  -- Idempotent replay check
  SELECT id, exception_record_id INTO v_clarif_id, v_exc_id
  FROM public.attendance_clarification_requests
  WHERE tenant_id = p_tenant_id AND idempotency_key = v_key
  LIMIT 1;
  IF v_clarif_id IS NOT NULL THEN
    RETURN jsonb_build_object('idempotent_replay', true, 'clarification_id', v_clarif_id, 'exception_id', v_exc_id, 'status', 'SUBMITTED');
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_m.employee_id AND tenant_id = p_tenant_id;

  IF v_exc_id IS NULL THEN
    v_domain := CASE p_request_kind
      WHEN 'LATE_CLARIFICATION' THEN 'LATE_ARRIVAL'
      WHEN 'EARLY_LEAVE_PERMIT' THEN 'EARLY_DEPARTURE'
      WHEN 'EARLY_POST_EVENT' THEN 'EARLY_DEPARTURE'
      ELSE 'ABSENCE'
    END;
    INSERT INTO public.attendance_exception_records (
      tenant_id, employee_id, branch_id, department_id, exception_domain,
      work_date, status, violation_minutes, is_violation, idempotency_key
    ) VALUES (
      p_tenant_id, v_m.employee_id, v_emp.branch_id, v_emp.department_id, v_domain,
      v_target_date, 'SUBMITTED', 0, (p_request_kind <> 'EARLY_LEAVE_PERMIT'), v_key
    )
    ON CONFLICT (tenant_id, employee_id, exception_domain, work_date)
    DO UPDATE SET status = 'SUBMITTED', updated_at = now()
    RETURNING id INTO v_exc_id;

    IF v_domain = 'EARLY_DEPARTURE' THEN
      INSERT INTO public.early_departure_records (
        exception_record_id, tenant_id, employee_id, shift_id, work_date,
        is_pre_approved_permit, reason_detail, status, idempotency_key
      ) VALUES (
        v_exc_id, p_tenant_id, v_m.employee_id, p_shift_id, v_target_date,
        (p_request_kind = 'EARLY_LEAVE_PERMIT'), trim(p_reason_detail), 'SUBMITTED', v_key
      ) ON CONFLICT (exception_record_id) DO UPDATE SET
        reason_detail = trim(p_reason_detail), status = 'SUBMITTED', updated_at = now();
    ELSIF v_domain = 'ABSENCE' THEN
      INSERT INTO public.employee_absence_records (
        exception_record_id, tenant_id, employee_id, absence_category,
        start_date, end_date, work_date, reason_detail, status, idempotency_key
      ) VALUES (
        v_exc_id, p_tenant_id, v_m.employee_id, COALESCE(p_absence_category, 'PERSONAL_LEAVE'),
        COALESCE(p_start_date, v_target_date), COALESCE(p_end_date, COALESCE(p_start_date, v_target_date)),
        v_target_date, trim(p_reason_detail), 'SUBMITTED', v_key
      ) ON CONFLICT (exception_record_id) DO UPDATE SET
        absence_category = COALESCE(p_absence_category, employee_absence_records.absence_category),
        reason_detail = trim(p_reason_detail), status = 'SUBMITTED', updated_at = now();
    END IF;
  ELSE
    SELECT status, exception_domain INTO v_prev_status, v_domain
    FROM public.attendance_exception_records
    WHERE id = v_exc_id AND tenant_id = p_tenant_id AND employee_id = v_m.employee_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Forbidden: exception tidak ditemukan atau bukan milik Anda';
    END IF;

    UPDATE public.attendance_exception_records
    SET status = 'SUBMITTED', updated_at = now()
    WHERE id = v_exc_id;

    UPDATE public.late_arrival_records SET reason_category = p_reason_category, reason_detail = trim(p_reason_detail), status = 'SUBMITTED', updated_at = now() WHERE exception_record_id = v_exc_id;
    UPDATE public.early_departure_records SET reason_detail = trim(p_reason_detail), status = 'SUBMITTED', updated_at = now() WHERE exception_record_id = v_exc_id;
    UPDATE public.employee_absence_records SET absence_category = COALESCE(p_absence_category, absence_category), reason_detail = trim(p_reason_detail), status = 'SUBMITTED', updated_at = now() WHERE exception_record_id = v_exc_id;
  END IF;

  INSERT INTO public.attendance_clarification_requests (
    tenant_id, exception_record_id, employee_id, request_kind,
    reason_category, reason_detail, status, idempotency_key
  ) VALUES (
    p_tenant_id, v_exc_id, v_m.employee_id, p_request_kind,
    COALESCE(p_reason_category, 'OTHER'), trim(p_reason_detail), 'SUBMITTED', v_key
  ) RETURNING id INTO v_clarif_id;

  INSERT INTO public.attendance_audit_logs (
    tenant_id, employee_id, actor_user_id, action_type, outcome, reason, before_state, after_state
  ) VALUES (
    p_tenant_id, v_m.employee_id, v_uid, 'CLARIFICATION_SUBMITTED', 'SUCCESS',
    trim(p_reason_detail), jsonb_build_object('status', v_prev_status), jsonb_build_object('status', 'SUBMITTED', 'request_kind', p_request_kind)
  );

  RETURN jsonb_build_object(
    'idempotent_replay', false,
    'clarification_id', v_clarif_id,
    'exception_id', v_exc_id,
    'status', 'SUBMITTED'
  );
END;
$$;

-- 11d. Review, Approve, Reject, or Add HR Note on Exception (strict RBAC + no self-approval)
CREATE OR REPLACE FUNCTION public.rpc_review_attendance_exception(
  p_tenant_id uuid,
  p_exception_id uuid,
  p_decision text,
  p_reason text DEFAULT '',
  p_hr_note text DEFAULT NULL,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_exc record;
  v_m record;
  v_new_status text;
  v_is_violation boolean;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;

  SELECT * INTO v_exc FROM public.attendance_exception_records
  WHERE id = p_exception_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Exception tidak ditemukan pada tenant ini'; END IF;

  SELECT m.* INTO v_m FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
  LIMIT 1;

  IF v_m.employee_id IS NOT NULL AND v_m.employee_id = v_exc.employee_id THEN
    RAISE EXCEPTION 'Forbidden: tidak diizinkan menyetujui exception milik sendiri';
  END IF;

  IF p_decision IN ('APPROVED', 'REJECTED', 'CLARIFICATION_REQUESTED', 'RESOLVED') THEN
    IF NOT public.rpc_check_tenant_permission_v2(
      p_tenant_id, 'attendance.exception.approve', v_exc.branch_id, v_exc.department_id, v_exc.employee_id
    ) THEN
      RAISE EXCEPTION 'Forbidden: tidak memiliki otorisasi persetujuan';
    END IF;
  ELSIF p_decision = 'HR_NOTE_ADDED' THEN
    IF NOT public.rpc_check_tenant_permission_v2(
      p_tenant_id, 'attendance.exception.hr_notes', v_exc.branch_id, v_exc.department_id, v_exc.employee_id
    ) THEN
      RAISE EXCEPTION 'Forbidden: izin catatan HR diperlukan';
    END IF;
  ELSE
    RAISE EXCEPTION 'Keputusan review tidak valid: %', p_decision;
  END IF;

  IF p_decision = 'REJECTED' AND length(trim(COALESCE(p_reason, ''))) < 3 THEN
    RAISE EXCEPTION 'Alasan penolakan wajib diisi';
  END IF;

  v_new_status := CASE p_decision
    WHEN 'APPROVED' THEN 'APPROVED'
    WHEN 'REJECTED' THEN 'REJECTED'
    WHEN 'RESOLVED' THEN 'RESOLVED'
    WHEN 'CLARIFICATION_REQUESTED' THEN 'PENDING_CLARIFICATION'
    ELSE v_exc.status
  END;
  v_is_violation := CASE WHEN p_decision IN ('APPROVED', 'RESOLVED') THEN false ELSE v_exc.is_violation END;

  UPDATE public.attendance_exception_records
  SET status = v_new_status,
      is_violation = v_is_violation,
      hr_note = COALESCE(NULLIF(trim(COALESCE(p_hr_note, '')), ''), hr_note),
      resolved_by_user_id = CASE WHEN p_decision IN ('APPROVED', 'REJECTED', 'RESOLVED') THEN v_uid ELSE resolved_by_user_id END,
      resolved_at = CASE WHEN p_decision IN ('APPROVED', 'REJECTED', 'RESOLVED') THEN now() ELSE resolved_at END,
      updated_at = now()
  WHERE id = v_exc.id;

  UPDATE public.late_arrival_records SET status = CASE WHEN v_new_status = 'PENDING' THEN 'PENDING_CLARIFICATION' ELSE v_new_status END, hr_note = COALESCE(p_hr_note, hr_note), updated_at = now() WHERE exception_record_id = v_exc.id;
  UPDATE public.early_departure_records SET status = CASE WHEN v_new_status = 'PENDING_CLARIFICATION' THEN 'PENDING' ELSE v_new_status END, rejection_reason = CASE WHEN p_decision = 'REJECTED' THEN trim(p_reason) ELSE rejection_reason END, hr_note = COALESCE(p_hr_note, hr_note), updated_at = now() WHERE exception_record_id = v_exc.id;
  UPDATE public.employee_absence_records SET status = CASE WHEN v_new_status = 'PENDING' THEN 'PENDING_CLARIFICATION' ELSE v_new_status END, rejection_reason = CASE WHEN p_decision = 'REJECTED' THEN trim(p_reason) ELSE rejection_reason END, hr_note = COALESCE(p_hr_note, hr_note), updated_at = now() WHERE exception_record_id = v_exc.id;

  IF p_decision IN ('APPROVED', 'REJECTED') THEN
    UPDATE public.attendance_clarification_requests
    SET status = p_decision, reviewer_user_id = v_uid, reviewer_note = trim(COALESCE(p_reason, '')), reviewed_at = now(), updated_at = now()
    WHERE exception_record_id = v_exc.id AND status = 'SUBMITTED';
  END IF;

  INSERT INTO public.attendance_exception_approvals (
    tenant_id, exception_record_id, employee_id, actor_user_id, actor_role,
    decision, previous_status, new_status, decision_reason
  ) VALUES (
    p_tenant_id, v_exc.id, v_exc.employee_id, v_uid, 'AUTHORIZED_REVIEWER',
    p_decision, v_exc.status, v_new_status, trim(COALESCE(p_reason, COALESCE(p_hr_note, '')))
  );

  INSERT INTO public.attendance_audit_logs (
    tenant_id, employee_id, actor_user_id, action_type, outcome, reason, before_state, after_state
  ) VALUES (
    p_tenant_id, v_exc.employee_id, v_uid, 'EXCEPTION_' || p_decision, 'SUCCESS',
    trim(COALESCE(p_reason, '')), jsonb_build_object('status', v_exc.status), jsonb_build_object('status', v_new_status)
  );

  INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
  VALUES (
    p_tenant_id, v_exc.employee_id, 'ATTENDANCE',
    'Status Exception Kehadiran Diperbarui',
    'Status untuk tanggal ' || v_exc.work_date::text || ' berubah menjadi ' || v_new_status || '.',
    'ATTENDANCE_OVERVIEW', v_exc.id::text
  );

  RETURN jsonb_build_object('exception_id', v_exc.id, 'previous_status', v_exc.status, 'new_status', v_new_status);
END;
$$;

-- 11e. Authorize private supporting document upload
CREATE OR REPLACE FUNCTION public.rpc_authorize_exception_document_upload(
  p_tenant_id uuid,
  p_exception_id uuid,
  p_file_name text,
  p_mime_type text,
  p_file_size_bytes bigint,
  p_sha256_hex text,
  p_idempotency_key text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_exc record;
  v_existing record;
  v_path text;
  v_doc_id uuid;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;
  IF p_mime_type NOT IN ('image/jpeg', 'image/png', 'image/webp', 'application/pdf') THEN
    RAISE EXCEPTION 'Tipe file tidak didukung';
  END IF;
  IF p_file_size_bytes <= 0 OR p_file_size_bytes > 5242880 THEN
    RAISE EXCEPTION 'Ukuran lampiran harus 1 byte hingga 5 MB';
  END IF;

  SELECT * INTO v_exc FROM public.attendance_exception_records
  WHERE id = p_exception_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Exception tidak ditemukan'; END IF;

  IF NOT (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.employee_id = v_exc.employee_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    )
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.exception.approve', v_exc.branch_id, v_exc.department_id, v_exc.employee_id)
  ) THEN
    RAISE EXCEPTION 'Forbidden: tidak berhak mengunggah lampiran';
  END IF;

  SELECT * INTO v_existing FROM public.attendance_supporting_documents
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('idempotent_replay', true, 'document_id', v_existing.id, 'bucket_id', v_existing.bucket_id, 'storage_object_path', v_existing.storage_object_path);
  END IF;

  v_path := p_tenant_id::text || '/' || v_exc.employee_id::text || '/' || v_exc.id::text || '/' || gen_random_uuid()::text || '_' || regexp_replace(p_file_name, '[^a-zA-Z0-9._-]', '_', 'g');

  INSERT INTO public.attendance_supporting_documents (
    tenant_id, exception_record_id, employee_id, bucket_id, storage_object_path,
    file_name, mime_type, file_size_bytes, sha256_hex, upload_status, uploaded_by_user_id, idempotency_key
  ) VALUES (
    p_tenant_id, v_exc.id, v_exc.employee_id, 'attendance-exception-docs', v_path,
    p_file_name, p_mime_type, p_file_size_bytes, lower(p_sha256_hex), 'AUTHORIZED', v_uid, p_idempotency_key
  ) RETURNING id INTO v_doc_id;

  RETURN jsonb_build_object('idempotent_replay', false, 'document_id', v_doc_id, 'bucket_id', 'attendance-exception-docs', 'storage_object_path', v_path);
END;
$$;

-- 11f. Confirm uploaded supporting document
CREATE OR REPLACE FUNCTION public.rpc_confirm_exception_document_upload(
  p_tenant_id uuid,
  p_document_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_doc record;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;
  SELECT * INTO v_doc FROM public.attendance_supporting_documents
  WHERE id = p_document_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Dokumen tidak ditemukan'; END IF;
  IF v_doc.uploaded_by_user_id <> v_uid THEN RAISE EXCEPTION 'Forbidden'; END IF;

  UPDATE public.attendance_supporting_documents
  SET upload_status = 'UPLOADED', updated_at = now()
  WHERE id = v_doc.id;

  RETURN jsonb_build_object('document_id', v_doc.id, 'upload_status', 'UPLOADED');
END;
$$;

-- 11g. Period & Scope Recapitulation Summary
CREATE OR REPLACE FUNCTION public.rpc_get_exception_summary(
  p_tenant_id uuid,
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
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
  v_m record;
  v_res jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;
  SELECT m.* INTO v_m FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Forbidden'; END IF;

  SELECT jsonb_build_object(
    'total_exceptions', COUNT(*),
    'late_count', COUNT(*) FILTER (WHERE e.exception_domain = 'LATE_ARRIVAL' AND e.is_violation),
    'early_departure_count', COUNT(*) FILTER (WHERE e.exception_domain = 'EARLY_DEPARTURE' AND e.is_violation),
    'absence_count', COUNT(*) FILTER (WHERE e.exception_domain = 'ABSENCE' AND e.is_violation),
    'pending_review_count', COUNT(*) FILTER (WHERE e.status IN ('DETECTED', 'PENDING', 'PENDING_CLARIFICATION', 'SUBMITTED')),
    'approved_count', COUNT(*) FILTER (WHERE e.status IN ('APPROVED', 'RESOLVED')),
    'rejected_count', COUNT(*) FILTER (WHERE e.status = 'REJECTED'),
    'total_late_minutes', COALESCE(SUM(e.violation_minutes) FILTER (WHERE e.exception_domain = 'LATE_ARRIVAL' AND e.is_violation), 0),
    'total_early_minutes', COALESCE(SUM(e.violation_minutes) FILTER (WHERE e.exception_domain = 'EARLY_DEPARTURE' AND e.is_violation), 0)
  ) INTO v_res
  FROM public.attendance_exception_records e
  WHERE e.tenant_id = p_tenant_id
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id)
    AND (p_department_id IS NULL OR e.department_id = p_department_id)
    AND (p_employee_id IS NULL OR e.employee_id = p_employee_id)
    AND (p_from_date IS NULL OR e.work_date >= p_from_date)
    AND (p_to_date IS NULL OR e.work_date <= p_to_date)
    AND (
      e.employee_id = v_m.employee_id
      OR public.rpc_check_tenant_permission_v2(
        p_tenant_id, 'attendance.exception.view_team', e.branch_id, e.department_id, e.employee_id
      )
    );

  RETURN v_res;
END;
$$;

-- 11h. Get full exception detail + approval history + documents
CREATE OR REPLACE FUNCTION public.rpc_get_exception_detail(
  p_tenant_id uuid,
  p_exception_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_m record;
  v_exc record;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Unauthorized'; END IF;
  SELECT m.* INTO v_m FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Forbidden'; END IF;

  SELECT * INTO v_exc FROM public.attendance_exception_records
  WHERE id = p_exception_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Exception tidak ditemukan'; END IF;

  IF NOT (
    v_exc.employee_id = v_m.employee_id
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.exception.view_team', v_exc.branch_id, v_exc.department_id, v_exc.employee_id)
  ) THEN
    RAISE EXCEPTION 'Forbidden: tidak memiliki akses';
  END IF;

  RETURN jsonb_build_object(
    'exception', row_to_json(v_exc),
    'late_arrival', (SELECT row_to_json(l) FROM public.late_arrival_records l WHERE l.exception_record_id = v_exc.id),
    'early_departure', (SELECT row_to_json(ed) FROM public.early_departure_records ed WHERE ed.exception_record_id = v_exc.id),
    'employee_absence', (SELECT row_to_json(ea) FROM public.employee_absence_records ea WHERE ea.exception_record_id = v_exc.id),
    'clarifications', COALESCE((SELECT jsonb_agg(row_to_json(c) ORDER BY c.created_at DESC) FROM public.attendance_clarification_requests c WHERE c.exception_record_id = v_exc.id), '[]'::jsonb),
    'approvals', COALESCE((SELECT jsonb_agg(row_to_json(a) ORDER BY a.decided_at DESC) FROM public.attendance_exception_approvals a WHERE a.exception_record_id = v_exc.id), '[]'::jsonb),
    'documents', COALESCE((SELECT jsonb_agg(row_to_json(d) ORDER BY d.created_at DESC) FROM public.attendance_supporting_documents d WHERE d.exception_record_id = v_exc.id), '[]'::jsonb),
    'audit_logs', COALESCE((
      SELECT jsonb_agg(row_to_json(al) ORDER BY al.server_recorded_at DESC)
      FROM (
        SELECT l.id, l.action_type, l.outcome, l.reason, l.before_state, l.after_state, l.actor_user_id, l.server_recorded_at
        FROM public.attendance_audit_logs l
        WHERE l.tenant_id = p_tenant_id
          AND l.employee_id = v_exc.employee_id
          AND l.action_type IN ('CLARIFICATION_SUBMITTED', 'EXCEPTION_APPROVED', 'EXCEPTION_REJECTED', 'EXCEPTION_RESOLVED', 'EXCEPTION_CLARIFICATION_REQUESTED', 'EXCEPTION_HR_NOTE_ADDED')
        ORDER BY l.server_recorded_at DESC
        LIMIT 20
      ) al
    ), '[]'::jsonb)
  );
END;
$$;

-- 12. Revoke PUBLIC & anon execute privileges on all Phase 02E RPCs
REVOKE ALL ON FUNCTION public.rpc_detect_and_sync_attendance_exceptions(uuid, date, uuid, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_list_attendance_exceptions(uuid, text, text, uuid, uuid, uuid, date, date, integer, integer) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_submit_exception_clarification(uuid, uuid, text, text, text, text, text, date, date, date, uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_review_attendance_exception(uuid, uuid, text, text, text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_authorize_exception_document_upload(uuid, uuid, text, text, bigint, text, text) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_confirm_exception_document_upload(uuid, uuid) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_get_exception_summary(uuid, uuid, uuid, uuid, date, date) FROM PUBLIC, anon;
REVOKE ALL ON FUNCTION public.rpc_get_exception_detail(uuid, uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_detect_and_sync_attendance_exceptions(uuid, date, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_list_attendance_exceptions(uuid, text, text, uuid, uuid, uuid, date, date, integer, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_submit_exception_clarification(uuid, uuid, text, text, text, text, text, date, date, date, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_review_attendance_exception(uuid, uuid, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_authorize_exception_document_upload(uuid, uuid, text, text, bigint, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_confirm_exception_document_upload(uuid, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_get_exception_summary(uuid, uuid, uuid, uuid, date, date) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_get_exception_detail(uuid, uuid) TO authenticated;
