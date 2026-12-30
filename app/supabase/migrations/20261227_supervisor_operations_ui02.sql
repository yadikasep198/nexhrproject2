-- NEXHR PHASE UI-02 — SUPERVISOR DASHBOARD, PBAC, TEAM OPERATIONS & APPROVAL ENGINE (SUPABASE POSTGRES)
-- Multi-tenant UUID isolation, granular PBAC scopes, operational tables, strict RLS (WITH CHECK),
-- security_invoker reporting view, and SECURITY DEFINER atomic approval RPC.
-- NOTE: Does NOT duplicate UI-01E leave tables or UI-01F inbox/profile tables.
-- Status: Draft SQL — NOT yet executed against live Supabase in this environment (BLOCKED: credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. RBAC / PBAC & SUPERVISOR SCOPE TABLES
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.roles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  is_system BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.permissions (
  code TEXT PRIMARY KEY,
  module TEXT NOT NULL DEFAULT 'general',
  description TEXT NOT NULL,
  is_sensitive BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS public.role_permissions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  role_id UUID NOT NULL REFERENCES public.roles(id) ON DELETE CASCADE,
  permission_code TEXT NOT NULL REFERENCES public.permissions(code) ON DELETE RESTRICT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, role_id, permission_code)
);

CREATE TABLE IF NOT EXISTS public.memberships (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  user_id UUID NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  employee_id UUID NOT NULL,
  role_id UUID NOT NULL REFERENCES public.roles(id) ON DELETE RESTRICT,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, user_id, role_id)
);

CREATE TABLE IF NOT EXISTS public.membership_scopes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  membership_id UUID NOT NULL REFERENCES public.memberships(id) ON DELETE CASCADE,
  scope_type TEXT NOT NULL CHECK (scope_type IN ('DIRECT_TEAM', 'DEPARTMENT', 'BRANCH', 'REPORTING_LINE', 'COMPANY')),
  scope_ref_id UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, membership_id, scope_type, scope_ref_id)
);

CREATE INDEX IF NOT EXISTS idx_memberships_tenant_user ON public.memberships(tenant_id, user_id);
CREATE INDEX IF NOT EXISTS idx_membership_scopes_lookup ON public.membership_scopes(tenant_id, membership_id, scope_type, scope_ref_id);

-- Seed canonical UI-02 Supervisor permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('team.view', 'team', 'Lihat daftar anggota tim dalam cakupan', FALSE),
  ('team.view_attendance', 'team', 'Lihat ringkasan kehadiran tim', FALSE),
  ('team.view_schedule', 'team', 'Lihat jadwal shift tim', FALSE),
  ('team.view_member_profile', 'team', 'Lihat profil operasional anggota tim', FALSE),
  ('team.view_member_documents', 'team', 'Lihat dokumen anggota tim (non-aktif default)', TRUE),
  ('attendance.view_team', 'attendance', 'Monitor absensi tim hanya-baca', FALSE),
  ('attendance.view_detail', 'attendance', 'Lihat detail verifikasi absensi tim', FALSE),
  ('attendance.review_anomaly', 'attendance', 'Tinjau anomali absensi tim', FALSE),
  ('attendance.review_correction', 'attendance', 'Tinjau pengajuan koreksi absensi tim', FALSE),
  ('leave.view_team', 'leave', 'Lihat pengajuan cuti tim', FALSE),
  ('leave.review', 'leave', 'Tinjau pengajuan cuti tim', FALSE),
  ('leave.approve', 'leave', 'Setujui pengajuan cuti tim', FALSE),
  ('leave.reject', 'leave', 'Tolak pengajuan cuti tim', FALSE),
  ('overtime.view_team', 'overtime', 'Lihat pengajuan lembur tim', FALSE),
  ('overtime.review', 'overtime', 'Tinjau pengajuan lembur tim', FALSE),
  ('overtime.approve', 'overtime', 'Setujui pengajuan lembur tim', FALSE),
  ('overtime.reject', 'overtime', 'Tolak pengajuan lembur tim', FALSE),
  ('shift.view_team', 'shift', 'Lihat jadwal dan roster shift tim', FALSE),
  ('shift.manage_roster', 'shift', 'Kelola penugasan roster shift tim', TRUE),
  ('shift.approve_exchange', 'shift', 'Setujui pertukaran shift anggota tim', FALSE),
  ('approval.view', 'approval', 'Lihat pusat persetujuan Supervisor', FALSE),
  ('approval.action', 'approval', 'Eksekusi keputusan persetujuan sesuai izin kategori', FALSE),
  ('approval.delegate', 'approval', 'Delegasi persetujuan (non-aktif default)', TRUE),
  ('announcement.view', 'announcement', 'Lihat pengumuman perusahaan/tim', FALSE),
  ('team.report.view', 'reports', 'Lihat laporan operasional non-finansial tim', FALSE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. OPERATIONAL ATTENDANCE, SHIFT, OVERTIME, CORRECTION & EXCHANGE TABLES
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.shifts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  start_time TIME NOT NULL,
  end_time TIME NOT NULL,
  is_overnight BOOLEAN NOT NULL DEFAULT FALSE,
  break_minutes INT NOT NULL DEFAULT 60 CHECK (break_minutes BETWEEN 0 AND 240),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.shift_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  employee_id UUID, -- NULL represents a vacant shift slot
  shift_id UUID NOT NULL REFERENCES public.shifts(id) ON DELETE RESTRICT,
  work_date DATE NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('SCHEDULED', 'VACANT', 'CANCELLED', 'COMPLETED')) DEFAULT 'SCHEDULED',
  created_by UUID NOT NULL REFERENCES auth.users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_shift_assignments_scope ON public.shift_assignments(tenant_id, team_id, work_date);
CREATE UNIQUE INDEX IF NOT EXISTS uq_shift_assignment_employee_date
  ON public.shift_assignments(tenant_id, employee_id, work_date)
  WHERE employee_id IS NOT NULL AND status <> 'CANCELLED';

CREATE TABLE IF NOT EXISTS public.attendance_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  branch_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  work_date DATE NOT NULL,
  shift_id UUID REFERENCES public.shifts(id),
  check_in_at TIMESTAMPTZ,
  check_out_at TIMESTAMPTZ,
  late_minutes INT NOT NULL DEFAULT 0 CHECK (late_minutes >= 0),
  state TEXT NOT NULL CHECK (state IN ('PRESENT', 'LATE', 'LEAVE_OR_PERMIT', 'NOT_CHECKED_IN', 'ABSENT', 'OFF')),
  workplace_name TEXT NOT NULL DEFAULT '',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id, work_date)
);
CREATE INDEX IF NOT EXISTS idx_attendance_records_team_date ON public.attendance_records(tenant_id, team_id, work_date);

CREATE TABLE IF NOT EXISTS public.attendance_verifications (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  attendance_record_id UUID NOT NULL REFERENCES public.attendance_records(id) ON DELETE CASCADE,
  integrity_status TEXT NOT NULL CHECK (integrity_status IN ('VERIFIED', 'PENDING_REVIEW', 'ANOMALY_FLAGGED', 'UNVERIFIED')),
  geofence_distance_m INT,
  geofence_label TEXT NOT NULL DEFAULT '',
  anomaly_note TEXT,
  evidence_storage_path TEXT, -- private bucket reference only
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.overtime_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  work_date DATE NOT NULL,
  duration_minutes INT NOT NULL CHECK (duration_minutes > 0 AND duration_minutes <= 720),
  reason TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACTION_REQUIRED', 'APPROVED', 'REJECTED', 'CANCELLED')) DEFAULT 'PENDING',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.attendance_corrections (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  employee_id UUID NOT NULL,
  attendance_record_id UUID REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  work_date DATE NOT NULL,
  correction_type TEXT NOT NULL CHECK (correction_type IN ('CHECK_IN', 'CHECK_OUT', 'BOTH')),
  expected_time TIMESTAMPTZ NOT NULL,
  reason TEXT NOT NULL,
  evidence_storage_path TEXT,
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACTION_REQUIRED', 'APPROVED', 'REJECTED', 'CANCELLED')) DEFAULT 'PENDING',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.shift_exchange_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  requester_employee_id UUID NOT NULL,
  target_employee_id UUID NOT NULL,
  original_assignment_id UUID NOT NULL REFERENCES public.shift_assignments(id),
  requested_shift_id UUID NOT NULL REFERENCES public.shifts(id),
  work_date DATE NOT NULL,
  reason TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACTION_REQUIRED', 'APPROVED', 'REJECTED', 'CANCELLED')) DEFAULT 'PENDING',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 3. APPROVAL WORKFLOW & IMMUTABLE AUDIT LOGS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.workflows (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  category TEXT NOT NULL CHECK (category IN ('LEAVE', 'OVERTIME', 'ATTENDANCE_CORRECTION', 'SHIFT_EXCHANGE')),
  name TEXT NOT NULL,
  version INT NOT NULL DEFAULT 1,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, category, version)
);

CREATE TABLE IF NOT EXISTS public.approval_instances (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  team_id UUID NOT NULL,
  workflow_id UUID REFERENCES public.workflows(id),
  category TEXT NOT NULL CHECK (category IN ('LEAVE', 'OVERTIME', 'ATTENDANCE_CORRECTION', 'SHIFT_EXCHANGE')),
  source_request_id UUID NOT NULL,
  requester_employee_id UUID NOT NULL,
  required_permission TEXT NOT NULL REFERENCES public.permissions(code),
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACTION_REQUIRED', 'APPROVED', 'REJECTED', 'CANCELLED', 'FORWARDED')) DEFAULT 'PENDING',
  current_step_order INT NOT NULL DEFAULT 1,
  idempotency_key TEXT NOT NULL,
  version INT NOT NULL DEFAULT 1,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_approval_instances_scope_status ON public.approval_instances(tenant_id, team_id, status);

CREATE TABLE IF NOT EXISTS public.approval_steps (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  approval_instance_id UUID NOT NULL REFERENCES public.approval_instances(id) ON DELETE CASCADE,
  step_order INT NOT NULL,
  approver_employee_id UUID,
  approver_role_code TEXT NOT NULL,
  decision TEXT CHECK (decision IN ('APPROVE', 'REJECT', 'REQUEST_INFO')),
  decision_note TEXT,
  decided_by_user_id UUID REFERENCES auth.users(id),
  decided_at TIMESTAMPTZ,
  UNIQUE (approval_instance_id, step_order)
);

CREATE TABLE IF NOT EXISTS public.audit_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  action TEXT NOT NULL,
  entity_type TEXT NOT NULL,
  entity_id UUID NOT NULL,
  metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_audit_logs_tenant_entity ON public.audit_logs(tenant_id, entity_type, entity_id);

-- =========================================================================
-- 4. HELPER FUNCTIONS (SECURITY DEFINER, LOCKED SEARCH_PATH)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.has_tenant_permission(p_tenant_id UUID, p_permission TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.memberships m
    JOIN public.role_permissions rp
      ON rp.role_id = m.role_id AND rp.tenant_id = m.tenant_id
    WHERE m.tenant_id = p_tenant_id
      AND m.user_id = auth.uid()
      AND m.is_active = TRUE
      AND rp.permission_code = p_permission
  );
$$;

CREATE OR REPLACE FUNCTION public.has_team_scope(p_tenant_id UUID, p_team_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.memberships m
    JOIN public.membership_scopes ms
      ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
    WHERE m.tenant_id = p_tenant_id
      AND m.user_id = auth.uid()
      AND m.is_active = TRUE
      AND ms.scope_type IN ('DIRECT_TEAM', 'REPORTING_LINE')
      AND ms.scope_ref_id = p_team_id
  );
$$;

-- =========================================================================
-- 5. ATOMIC APPROVAL RPC (ENFORCES TENANT, SCOPE, PBAC, NO SELF-APPROVAL, IDEMPOTENCY)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.rpc_decide_approval(
  p_approval_id UUID,
  p_action TEXT,
  p_note TEXT DEFAULT ''
)
RETURNS public.approval_instances
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_inst public.approval_instances%ROWTYPE;
  v_actor_emp_id UUID;
  v_new_status TEXT;
BEGIN
  IF p_action NOT IN ('APPROVE', 'REJECT', 'REQUEST_INFO') THEN
    RAISE EXCEPTION 'Invalid approval action: %', p_action;
  END IF;

  SELECT * INTO v_inst
  FROM public.approval_instances
  WHERE id = p_approval_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Approval instance not found';
  END IF;

  IF NOT public.has_tenant_permission(v_inst.tenant_id, 'approval.action')
     OR NOT public.has_tenant_permission(v_inst.tenant_id, v_inst.required_permission) THEN
    RAISE EXCEPTION 'Permission denied for approval action';
  END IF;

  IF NOT public.has_team_scope(v_inst.tenant_id, v_inst.team_id) THEN
    RAISE EXCEPTION 'Out of supervisor team scope';
  END IF;

  SELECT employee_id INTO v_actor_emp_id
  FROM public.memberships
  WHERE tenant_id = v_inst.tenant_id AND user_id = auth.uid() AND is_active = TRUE
  LIMIT 1;

  IF v_actor_emp_id = v_inst.requester_employee_id THEN
    RAISE EXCEPTION 'Self-approval is strictly prohibited';
  END IF;

  IF v_inst.status NOT IN ('PENDING', 'ACTION_REQUIRED') THEN
    RAISE EXCEPTION 'Duplicate decision prevented: current status is %', v_inst.status;
  END IF;

  v_new_status := CASE p_action
    WHEN 'APPROVE' THEN 'APPROVED'
    WHEN 'REJECT' THEN 'REJECTED'
    ELSE 'ACTION_REQUIRED'
  END;

  UPDATE public.approval_instances
  SET status = v_new_status,
      version = version + 1,
      updated_at = now()
  WHERE id = v_inst.id
  RETURNING * INTO v_inst;

  UPDATE public.approval_steps
  SET decision = p_action,
      decision_note = p_note,
      decided_by_user_id = auth.uid(),
      decided_at = now()
  WHERE approval_instance_id = v_inst.id
    AND step_order = v_inst.current_step_order;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    v_inst.tenant_id,
    auth.uid(),
    'APPROVAL_' || p_action,
    'approval_instances',
    v_inst.id,
    jsonb_build_object('note', p_note, 'new_status', v_new_status, 'version', v_inst.version)
  );

  RETURN v_inst;
END;
$$;

-- =========================================================================
-- 6. ROW LEVEL SECURITY (STRICT TENANT + SUPERVISOR SCOPE + WITH CHECK)
-- =========================================================================

ALTER TABLE public.roles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.permissions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.role_permissions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.membership_scopes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shifts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shift_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_verifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.overtime_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_corrections ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shift_exchange_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflows ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.approval_instances ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.approval_steps ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.audit_logs ENABLE ROW LEVEL SECURITY;

-- Permissions catalog is read-only for authenticated users
DROP POLICY IF EXISTS permissions_select_auth ON public.permissions;
CREATE POLICY permissions_select_auth ON public.permissions
  FOR SELECT TO authenticated USING (TRUE);

-- Memberships & scopes: user sees only own active memberships
DROP POLICY IF EXISTS memberships_select_own ON public.memberships;
CREATE POLICY memberships_select_own ON public.memberships
  FOR SELECT TO authenticated USING (user_id = auth.uid());

DROP POLICY IF EXISTS membership_scopes_select_own ON public.membership_scopes;
CREATE POLICY membership_scopes_select_own ON public.membership_scopes
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.id = membership_scopes.membership_id
        AND m.tenant_id = membership_scopes.tenant_id
        AND m.user_id = auth.uid()
    )
  );

-- Attendance monitoring: READ-ONLY for Supervisor inside team scope (no direct client UPDATE/DELETE!)
DROP POLICY IF EXISTS attendance_records_select_supervisor ON public.attendance_records;
CREATE POLICY attendance_records_select_supervisor ON public.attendance_records
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'attendance.view_team')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS attendance_verifications_select_supervisor ON public.attendance_verifications;
CREATE POLICY attendance_verifications_select_supervisor ON public.attendance_verifications
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.attendance_records ar
      WHERE ar.id = attendance_verifications.attendance_record_id
        AND ar.tenant_id = attendance_verifications.tenant_id
        AND public.has_tenant_permission(ar.tenant_id, 'attendance.view_detail')
        AND public.has_team_scope(ar.tenant_id, ar.team_id)
    )
  );

-- Shifts & roster management
DROP POLICY IF EXISTS shifts_select_tenant ON public.shifts;
CREATE POLICY shifts_select_tenant ON public.shifts
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'shift.view_team')
  );

DROP POLICY IF EXISTS shift_assignments_select_supervisor ON public.shift_assignments;
CREATE POLICY shift_assignments_select_supervisor ON public.shift_assignments
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'shift.view_team')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS shift_assignments_insert_roster ON public.shift_assignments;
CREATE POLICY shift_assignments_insert_roster ON public.shift_assignments
  FOR INSERT TO authenticated
  WITH CHECK (
    created_by = auth.uid()
    AND public.has_tenant_permission(tenant_id, 'shift.manage_roster')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS shift_assignments_update_roster ON public.shift_assignments;
CREATE POLICY shift_assignments_update_roster ON public.shift_assignments
  FOR UPDATE TO authenticated
  USING (
    public.has_tenant_permission(tenant_id, 'shift.manage_roster')
    AND public.has_team_scope(tenant_id, team_id)
  )
  WITH CHECK (
    public.has_tenant_permission(tenant_id, 'shift.manage_roster')
    AND public.has_team_scope(tenant_id, team_id)
  );

-- Overtime, corrections, shift exchanges: read-only via RLS (mutations via RPC)
DROP POLICY IF EXISTS overtime_select_supervisor ON public.overtime_requests;
CREATE POLICY overtime_select_supervisor ON public.overtime_requests
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'overtime.view_team')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS corrections_select_supervisor ON public.attendance_corrections;
CREATE POLICY corrections_select_supervisor ON public.attendance_corrections
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'attendance.review_correction')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS shift_exchange_select_supervisor ON public.shift_exchange_requests;
CREATE POLICY shift_exchange_select_supervisor ON public.shift_exchange_requests
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'shift.approve_exchange')
    AND public.has_team_scope(tenant_id, team_id)
  );

-- Approval instances & steps: read-only via RLS; all decisions MUST pass through rpc_decide_approval()
DROP POLICY IF EXISTS approval_instances_select_supervisor ON public.approval_instances;
CREATE POLICY approval_instances_select_supervisor ON public.approval_instances
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'approval.view')
    AND public.has_team_scope(tenant_id, team_id)
  );

DROP POLICY IF EXISTS approval_steps_select_supervisor ON public.approval_steps;
CREATE POLICY approval_steps_select_supervisor ON public.approval_steps
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.approval_instances ai
      WHERE ai.id = approval_steps.approval_instance_id
        AND ai.tenant_id = approval_steps.tenant_id
        AND public.has_tenant_permission(ai.tenant_id, 'approval.view')
        AND public.has_team_scope(ai.tenant_id, ai.team_id)
    )
  );

-- Audit logs: append-only via server RPC; actors can read own logs inside active tenant
DROP POLICY IF EXISTS audit_logs_select_own_actor ON public.audit_logs;
CREATE POLICY audit_logs_select_own_actor ON public.audit_logs
  FOR SELECT TO authenticated USING (actor_user_id = auth.uid());

-- =========================================================================
-- 7. OPERATIONAL NON-FINANCIAL TEAM SUMMARY VIEW (SECURITY INVOKER)
-- =========================================================================

CREATE OR REPLACE VIEW public.v_team_attendance_operational_summary
WITH (security_invoker = true) AS
SELECT
  tenant_id,
  team_id,
  work_date,
  COUNT(*) AS total_members,
  COUNT(*) FILTER (WHERE state = 'PRESENT') AS present_count,
  COUNT(*) FILTER (WHERE state = 'LATE') AS late_count,
  COUNT(*) FILTER (WHERE state = 'LEAVE_OR_PERMIT') AS leave_or_permit_count,
  COUNT(*) FILTER (WHERE state = 'NOT_CHECKED_IN') AS not_checked_in_count,
  COUNT(*) FILTER (WHERE state = 'ABSENT') AS absent_count
FROM public.attendance_records
WHERE state <> 'OFF'
GROUP BY tenant_id, team_id, work_date;
