-- NEXHR PHASE UI-04 — HR ADMIN / HR MANAGER, LIFECYCLE, CONTRACTS, CASES & REGULATORY FOUNDATIONS
-- Reuses UI-01E leave tables, UI-01F core HR/document/history/notification tables,
-- UI-02 RBAC/approval/attendance/audit tables, and UI-03 department/position/requisition tables.
-- Status: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. SEED GRANULAR HR PBAC PERMISSIONS (idempotent into existing permissions table)
-- =========================================================================

INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('hr.employee.view', 'hr_employee', 'Lihat direktori karyawan sesuai cakupan tenant/cabang/departemen', FALSE),
  ('hr.employee.create', 'hr_employee', 'Tambahkan data master karyawan baru', TRUE),
  ('hr.employee.update', 'hr_employee', 'Perbarui data master karyawan dalam scope', TRUE),
  ('hr.employee.sensitive.view_masked', 'hr_employee', 'Lihat NIK/NPWP dalam format tersamar (UU PDP)', TRUE),
  ('hr.employee.history.view', 'hr_employee', 'Lihat riwayat perubahan kepegawaian', FALSE),
  ('hr.employee.export', 'hr_employee', 'Ekspor direktori karyawan melalui server', TRUE),
  ('hr.contract.view', 'hr_contract', 'Lihat daftar & detail kontrak kerja', FALSE),
  ('hr.contract.create_draft', 'hr_contract', 'Buat draft kontrak kerja PKWT/PKWTT/Probation', FALSE),
  ('hr.contract.update', 'hr_contract', 'Perbarui draft atau pengajuan kontrak kerja', FALSE),
  ('hr.contract.approve', 'hr_contract', 'Setujui/aktifkan/akhiri kontrak kerja', TRUE),
  ('hr.document.view', 'hr_document', 'Lihat metadata dokumen karyawan (tanpa public URL)', FALSE),
  ('hr.document.upload', 'hr_document', 'Unggah dokumen ke private Supabase Storage bucket', TRUE),
  ('hr.document.verify', 'hr_document', 'Verifikasi atau tolak dokumen karyawan dengan alasan', TRUE),
  ('hr.document.download', 'hr_document', 'Minta short-lived signed URL dokumen melalui server', TRUE),
  ('hr.onboarding.view', 'hr_lifecycle', 'Lihat progres onboarding karyawan baru', FALSE),
  ('hr.onboarding.manage', 'hr_lifecycle', 'Kelola checklist onboarding & penyelesaian tahap', FALSE),
  ('hr.offboarding.view', 'hr_lifecycle', 'Lihat proses offboarding karyawan', FALSE),
  ('hr.offboarding.manage', 'hr_lifecycle', 'Kelola checklist clearance offboarding', FALSE),
  ('hr.offboarding.approve', 'hr_lifecycle', 'Setujui offboarding (tanpa hard-delete karyawan)', TRUE),
  ('hr.org.view', 'hr_org', 'Lihat pohon struktur perusahaan/cabang/departemen', FALSE),
  ('hr.org.manage', 'hr_org', 'Ubah struktur organisasi dengan effective date', TRUE),
  ('hr.process.view', 'hr_process', 'Lihat antrean proses HR & riwayat approval', FALSE),
  ('hr.process.submit', 'hr_process', 'Ajukan proses HR (perubahan data/mutasi/surat)', FALSE),
  ('hr.process.approve', 'hr_process', 'Setujui/tolak proses HR sesuai workflow & anti self-approval', TRUE),
  ('hr.recruitment.view', 'hr_recruitment', 'Lihat requisition rekrutmen terhubung UI-03', FALSE),
  ('hr.recruitment.approve', 'hr_recruitment', 'Setujui/tolak headcount requisition pada tahap HR', TRUE),
  ('hr.case.view_assigned', 'hr_case', 'Lihat kasus HR yang secara eksplisit ditugaskan', TRUE),
  ('hr.case.view_all', 'hr_case', 'Lihat seluruh kasus HR dalam tenant (khusus HR Manager)', TRUE),
  ('hr.case.manage', 'hr_case', 'Kelola tindak lanjut dan resolusi kasus HR', TRUE),
  ('hr.analytics.view', 'hr_analytics', 'Lihat laporan analitik HR non-payroll', FALSE),
  ('hr.analytics.export', 'hr_analytics', 'Minta ekspor laporan HR CSV/XLSX/PDF di server', TRUE),
  ('hr.regulatory.view', 'hr_regulatory', 'Lihat referensi regulasi ketenagakerjaan Indonesia', FALSE),
  ('hr.regulatory.configure', 'hr_regulatory', 'Kelola catatan verifikasi regulasi internal tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. SCOPE HELPER (TENANT + BRANCH + DEPARTMENT)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.has_hr_scope(
  p_tenant_id UUID,
  p_branch_id UUID,
  p_department_id UUID
)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.memberships m
    LEFT JOIN public.membership_scopes ms
      ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
    WHERE m.tenant_id = p_tenant_id
      AND m.user_id = auth.uid()
      AND m.is_active = TRUE
      AND (
        ms.scope_type = 'COMPANY'
        OR (ms.scope_type = 'BRANCH' AND ms.scope_ref_id = p_branch_id)
        OR (ms.scope_type = 'DEPARTMENT' AND ms.scope_ref_id = p_department_id)
      )
  );
$$;

-- =========================================================================
-- 3. MISSING UI-04 GAP TABLES (NO DUPLICATION OF UI-01E/01F/02/03 TABLES)
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.employment_contracts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID,
  department_id UUID,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  contract_number TEXT NOT NULL,
  category TEXT NOT NULL CHECK (category IN ('PKWT', 'PKWTT', 'PROBATION', 'OTHER')),
  start_date DATE NOT NULL,
  end_date DATE,
  status TEXT NOT NULL CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED', 'ARCHIVED')) DEFAULT 'DRAFT',
  reminder_days_before INT NOT NULL DEFAULT 30 CHECK (reminder_days_before BETWEEN 0 AND 180),
  storage_path_private TEXT,
  approval_instance_id UUID REFERENCES public.approval_instances(id) ON DELETE SET NULL,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, contract_number),
  CHECK (end_date IS NULL OR end_date >= start_date),
  CHECK (storage_path_private IS NULL OR (storage_path_private NOT LIKE 'http%' AND storage_path_private NOT LIKE '%/public/%'))
);
CREATE INDEX IF NOT EXISTS idx_contracts_expiry ON public.employment_contracts(tenant_id, status, end_date);
CREATE INDEX IF NOT EXISTS idx_contracts_employee ON public.employment_contracts(tenant_id, employee_id);

CREATE TABLE IF NOT EXISTS public.employee_movements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  movement_type TEXT NOT NULL CHECK (movement_type IN ('PROMOTION', 'DEMOTION', 'DEPARTMENT_TRANSFER', 'POSITION_CHANGE', 'STATUS_CHANGE', 'BRANCH_TRANSFER')),
  from_department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  to_department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  from_branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  to_branch_id UUID REFERENCES public.branches(id) ON DELETE SET NULL,
  from_position_id UUID REFERENCES public.positions(id) ON DELETE SET NULL,
  to_position_id UUID REFERENCES public.positions(id) ON DELETE SET NULL,
  effective_date DATE NOT NULL,
  reason TEXT NOT NULL,
  approval_instance_id UUID REFERENCES public.approval_instances(id) ON DELETE SET NULL,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_movements_employee_eff ON public.employee_movements(tenant_id, employee_id, effective_date DESC);

CREATE TABLE IF NOT EXISTS public.onboarding_processes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID,
  department_id UUID,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  position_title TEXT NOT NULL,
  join_date DATE NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'WAITING', 'COMPLETED', 'CANCELLED')) DEFAULT 'NOT_STARTED',
  completed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_onboarding_status ON public.onboarding_processes(tenant_id, status);

CREATE TABLE IF NOT EXISTS public.onboarding_tasks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  process_id UUID NOT NULL REFERENCES public.onboarding_processes(id) ON DELETE CASCADE,
  stage_order INT NOT NULL CHECK (stage_order >= 1),
  title TEXT NOT NULL,
  pic_user_id UUID REFERENCES auth.users(id),
  due_date DATE NOT NULL,
  is_mandatory BOOLEAN NOT NULL DEFAULT TRUE,
  is_completed BOOLEAN NOT NULL DEFAULT FALSE,
  completed_at TIMESTAMPTZ,
  note TEXT
);
CREATE INDEX IF NOT EXISTS idx_onboarding_tasks_proc ON public.onboarding_tasks(tenant_id, process_id, stage_order);

CREATE TABLE IF NOT EXISTS public.offboarding_processes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID,
  department_id UUID,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  last_working_day DATE NOT NULL,
  exit_reason TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('REQUESTED', 'PENDING_APPROVAL', 'APPROVED', 'IN_PROGRESS', 'WAITING_FOR_CLEARANCE', 'COMPLETED', 'REJECTED', 'CANCELLED')) DEFAULT 'REQUESTED',
  exit_interview_summary_restricted TEXT,
  approval_instance_id UUID REFERENCES public.approval_instances(id) ON DELETE SET NULL,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  completed_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_offboarding_status ON public.offboarding_processes(tenant_id, status);

CREATE TABLE IF NOT EXISTS public.offboarding_tasks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  process_id UUID NOT NULL REFERENCES public.offboarding_processes(id) ON DELETE CASCADE,
  category TEXT NOT NULL CHECK (category IN ('Asset', 'Document', 'Handover', 'Access', 'Final Admin')),
  title TEXT NOT NULL,
  pic_user_id UUID REFERENCES auth.users(id),
  is_completed BOOLEAN NOT NULL DEFAULT FALSE,
  completed_at TIMESTAMPTZ
);
CREATE INDEX IF NOT EXISTS idx_offboarding_tasks_proc ON public.offboarding_tasks(tenant_id, process_id);

CREATE TABLE IF NOT EXISTS public.hr_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID,
  department_id UUID,
  requester_employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  requester_user_id UUID NOT NULL REFERENCES auth.users(id),
  target_employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  category TEXT NOT NULL CHECK (category IN (
    'DATA_CHANGE', 'POSITION_CHANGE', 'DEPARTMENT_TRANSFER', 'PROMOTION', 'DEMOTION',
    'STATUS_CHANGE', 'CONTRACT_RENEWAL', 'EMPLOYMENT_LETTER', 'DOCUMENT_VERIFICATION',
    'ONBOARDING', 'OFFBOARDING', 'GENERAL_ADMIN'
  )),
  description TEXT NOT NULL,
  due_date DATE NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'ACTION_REQUIRED', 'APPROVED', 'REJECTED', 'CANCELLED')) DEFAULT 'PENDING',
  rejection_reason TEXT,
  idempotency_key TEXT NOT NULL,
  approval_instance_id UUID REFERENCES public.approval_instances(id) ON DELETE SET NULL,
  decided_by_user_id UUID REFERENCES auth.users(id),
  decided_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_hr_requests_queue ON public.hr_requests(tenant_id, status, due_date);

-- Strictly confidential HR Cases (case-level isolation!)
CREATE TABLE IF NOT EXISTS public.hr_cases (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  branch_id UUID,
  department_id UUID,
  involved_employee_id UUID REFERENCES public.employees(id) ON DELETE RESTRICT,
  category TEXT NOT NULL CHECK (category IN ('GRIEVANCE', 'WORKPLACE_CONCERN', 'POLICY_VIOLATION', 'DISCIPLINARY', 'EMPLOYEE_RELATIONS', 'OTHER')),
  report_date DATE NOT NULL DEFAULT CURRENT_DATE,
  status TEXT NOT NULL CHECK (status IN ('OPEN', 'UNDER_REVIEW', 'FOLLOW_UP', 'RESOLVED', 'CLOSED')) DEFAULT 'OPEN',
  summary_restricted TEXT NOT NULL,
  follow_up_date DATE,
  resolution_note TEXT,
  evidence_storage_path_private TEXT,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (evidence_storage_path_private IS NULL OR (evidence_storage_path_private NOT LIKE 'http%' AND evidence_storage_path_private NOT LIKE '%/public/%'))
);
CREATE INDEX IF NOT EXISTS idx_hr_cases_status ON public.hr_cases(tenant_id, status);

CREATE TABLE IF NOT EXISTS public.hr_case_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  case_id UUID NOT NULL REFERENCES public.hr_cases(id) ON DELETE CASCADE,
  officer_user_id UUID NOT NULL REFERENCES auth.users(id),
  assigned_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  assigned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, case_id, officer_user_id)
);

-- Indonesian regulatory intelligence metadata (NOT legal advice)
CREATE TABLE IF NOT EXISTS public.regulatory_references (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID, -- NULL = global catalog baseline; non-NULL = tenant override/checklist
  code TEXT NOT NULL,
  title TEXT NOT NULL,
  category TEXT NOT NULL,
  source_tier TEXT NOT NULL CHECK (source_tier IN ('Peraturan Perundang-undangan', 'Peraturan Perusahaan', 'PKB', 'Kebijakan Internal')),
  effective_date DATE NOT NULL,
  version TEXT NOT NULL,
  last_verified_date DATE,
  is_verified_for_production BOOLEAN NOT NULL DEFAULT FALSE,
  checklist_note TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_reg_refs_tier ON public.regulatory_references(source_tier, is_verified_for_production);

-- =========================================================================
-- 4. ATOMIC RPC FOR HR PROCESS DECISION (ANTI SELF-APPROVAL & IDEMPOTENT)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.rpc_decide_hr_request(
  p_request_id UUID,
  p_action TEXT, -- 'APPROVE' | 'REJECT' | 'REQUEST_INFO'
  p_note TEXT DEFAULT ''
)
RETURNS public.hr_requests
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_req public.hr_requests%ROWTYPE;
  v_next_status TEXT;
BEGIN
  IF p_action NOT IN ('APPROVE', 'REJECT', 'REQUEST_INFO') THEN
    RAISE EXCEPTION 'Invalid HR process action: %', p_action;
  END IF;

  SELECT * INTO v_req
  FROM public.hr_requests
  WHERE id = p_request_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'HR request not found';
  END IF;

  IF NOT public.has_tenant_permission(v_req.tenant_id, 'hr.process.approve')
     OR NOT public.has_hr_scope(v_req.tenant_id, v_req.branch_id, v_req.department_id) THEN
    RAISE EXCEPTION 'Unauthorized HR request decision';
  END IF;

  IF v_req.requester_user_id = auth.uid() THEN
    RAISE EXCEPTION 'Self-approval is strictly forbidden';
  END IF;

  IF v_req.status NOT IN ('PENDING', 'ACTION_REQUIRED') THEN
    RAISE EXCEPTION 'Duplicate decision prevented: request already in status %', v_req.status;
  END IF;

  v_next_status := CASE p_action
    WHEN 'APPROVE' THEN 'APPROVED'
    WHEN 'REJECT' THEN 'REJECTED'
    ELSE 'ACTION_REQUIRED'
  END;

  UPDATE public.hr_requests
  SET status = v_next_status,
      rejection_reason = CASE WHEN p_action = 'REJECT' THEN NULLIF(trim(p_note), '') ELSE rejection_reason END,
      decided_by_user_id = auth.uid(),
      decided_at = now()
  WHERE id = v_req.id
  RETURNING * INTO v_req;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    v_req.tenant_id,
    auth.uid(),
    'HR_REQUEST_' || p_action,
    'hr_requests',
    v_req.id,
    jsonb_build_object('next_status', v_next_status, 'note', p_note)
  );

  RETURN v_req;
END;
$$;

-- =========================================================================
-- 5. STRICT ROW LEVEL SECURITY (TENANT + SCOPE + CASE-LEVEL ISOLATION)
-- =========================================================================

ALTER TABLE public.employment_contracts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_movements ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.onboarding_processes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.onboarding_tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.offboarding_processes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.offboarding_tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.hr_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.hr_cases ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.hr_case_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.regulatory_references ENABLE ROW LEVEL SECURITY;

-- Contracts
DROP POLICY IF EXISTS contracts_select_scoped ON public.employment_contracts;
CREATE POLICY contracts_select_scoped ON public.employment_contracts
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.contract.view')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

DROP POLICY IF EXISTS contracts_insert_draft ON public.employment_contracts;
CREATE POLICY contracts_insert_draft ON public.employment_contracts
  FOR INSERT TO authenticated
  WITH CHECK (
    status = 'DRAFT'
    AND created_by_user_id = auth.uid()
    AND public.has_tenant_permission(tenant_id, 'hr.contract.create_draft')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

DROP POLICY IF EXISTS contracts_update_scoped ON public.employment_contracts;
CREATE POLICY contracts_update_scoped ON public.employment_contracts
  FOR UPDATE TO authenticated
  USING (
    public.has_tenant_permission(tenant_id, 'hr.contract.update')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  )
  WITH CHECK (
    public.has_hr_scope(tenant_id, branch_id, department_id)
    AND (
      status NOT IN ('APPROVED', 'ACTIVE', 'TERMINATED')
      OR public.has_tenant_permission(tenant_id, 'hr.contract.approve')
    )
  );

-- Employee Movements
DROP POLICY IF EXISTS movements_select_scoped ON public.employee_movements;
CREATE POLICY movements_select_scoped ON public.employee_movements
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.employee.history.view')
  );

-- Onboarding
DROP POLICY IF EXISTS onboarding_select_scoped ON public.onboarding_processes;
CREATE POLICY onboarding_select_scoped ON public.onboarding_processes
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.onboarding.view')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

DROP POLICY IF EXISTS onboarding_tasks_select_scoped ON public.onboarding_tasks;
CREATE POLICY onboarding_tasks_select_scoped ON public.onboarding_tasks
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.onboarding_processes op
      WHERE op.id = onboarding_tasks.process_id
        AND op.tenant_id = onboarding_tasks.tenant_id
        AND public.has_tenant_permission(op.tenant_id, 'hr.onboarding.view')
        AND public.has_hr_scope(op.tenant_id, op.branch_id, op.department_id)
    )
  );

-- Offboarding
DROP POLICY IF EXISTS offboarding_select_scoped ON public.offboarding_processes;
CREATE POLICY offboarding_select_scoped ON public.offboarding_processes
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.offboarding.view')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

DROP POLICY IF EXISTS offboarding_tasks_select_scoped ON public.offboarding_tasks;
CREATE POLICY offboarding_tasks_select_scoped ON public.offboarding_tasks
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.offboarding_processes op
      WHERE op.id = offboarding_tasks.process_id
        AND op.tenant_id = offboarding_tasks.tenant_id
        AND public.has_tenant_permission(op.tenant_id, 'hr.offboarding.view')
        AND public.has_hr_scope(op.tenant_id, op.branch_id, op.department_id)
    )
  );

-- HR Requests (writes finalized via rpc_decide_hr_request)
DROP POLICY IF EXISTS hr_requests_select_scoped ON public.hr_requests;
CREATE POLICY hr_requests_select_scoped ON public.hr_requests
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.process.view')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

DROP POLICY IF EXISTS hr_requests_insert_own ON public.hr_requests;
CREATE POLICY hr_requests_insert_own ON public.hr_requests
  FOR INSERT TO authenticated
  WITH CHECK (
    requester_user_id = auth.uid()
    AND status = 'PENDING'
    AND public.has_tenant_permission(tenant_id, 'hr.process.submit')
    AND public.has_hr_scope(tenant_id, branch_id, department_id)
  );

-- Restricted HR Cases (CASE-LEVEL ACCESS CONTROL — not visible to all HR users!)
DROP POLICY IF EXISTS hr_cases_select_restricted ON public.hr_cases;
CREATE POLICY hr_cases_select_restricted ON public.hr_cases
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'hr.case.view_all')
    OR (
      public.has_tenant_permission(tenant_id, 'hr.case.view_assigned')
      AND EXISTS (
        SELECT 1 FROM public.hr_case_assignments a
        WHERE a.case_id = hr_cases.id
          AND a.tenant_id = hr_cases.tenant_id
          AND a.officer_user_id = auth.uid()
      )
    )
  );

DROP POLICY IF EXISTS hr_case_assignments_select_restricted ON public.hr_case_assignments;
CREATE POLICY hr_case_assignments_select_restricted ON public.hr_case_assignments
  FOR SELECT TO authenticated USING (
    officer_user_id = auth.uid()
    OR public.has_tenant_permission(tenant_id, 'hr.case.view_all')
  );

-- Regulatory References
DROP POLICY IF EXISTS regulatory_refs_select ON public.regulatory_references;
CREATE POLICY regulatory_refs_select ON public.regulatory_references
  FOR SELECT TO authenticated USING (
    tenant_id IS NULL OR public.has_tenant_permission(tenant_id, 'hr.regulatory.view')
  );

-- =========================================================================
-- 6. PRIVATE SUPABASE STORAGE BUCKET NOTE (hr-private)
-- =========================================================================
-- Bucket `hr-private` MUST be created with public = false.
-- File path format: hr-private/{tenant_id}/{employee_id}/{doc_type}_{rev}.pdf|jpg|png
-- Enforce short-lived signed URLs via Edge Function checking `hr.document.download`
-- and logging every access to public.audit_logs.
-- Never enable public read policies on storage.objects for `hr-private`.
--
-- Example Storage RLS policy (run once bucket exists):
--   CREATE POLICY "hr_private_select_authorized" ON storage.objects
--     FOR SELECT TO authenticated
--     USING (
--       bucket_id = 'hr-private'
--       AND public.has_tenant_permission((storage.foldername(name))[1]::uuid, 'hr.document.view')
--     );

-- =========================================================================
-- 7. ROLLBACK GUIDE (manual execution only; verify backups first)
-- =========================================================================
-- DROP FUNCTION IF EXISTS public.rpc_decide_hr_request(UUID, TEXT, TEXT);
-- DROP TABLE IF EXISTS public.regulatory_references;
-- DROP TABLE IF EXISTS public.hr_case_assignments;
-- DROP TABLE IF EXISTS public.hr_cases;
-- DROP TABLE IF EXISTS public.hr_requests;
-- DROP TABLE IF EXISTS public.offboarding_tasks;
-- DROP TABLE IF EXISTS public.offboarding_processes;
-- DROP TABLE IF EXISTS public.onboarding_tasks;
-- DROP TABLE IF EXISTS public.onboarding_processes;
-- DROP TABLE IF EXISTS public.employee_movements;
-- DROP TABLE IF EXISTS public.employment_contracts;
-- DROP FUNCTION IF EXISTS public.has_hr_scope(UUID, UUID, UUID);
-- DELETE FROM public.permissions WHERE code LIKE 'hr.%';
