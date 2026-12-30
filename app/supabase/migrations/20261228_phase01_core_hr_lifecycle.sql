-- =============================================================================
-- NexHR Migration: PHASE 01 — CORE HR & EMPLOYEE LIFECYCLE MANAGEMENT
-- Date: 2026-12-28
-- Strictly additive & idempotent. Extends Phase 00 (companies, branches,
-- divisions, departments, job_levels, positions, reporting_lines) and
-- UI-01F / UI-04 (employees, employee_documents, employment_contracts,
-- employee_movements, onboarding/offboarding, audit_logs).
-- Security:
--   - Strict tenant_id isolation + field/role access via RLS & SECURITY DEFINER RPCs.
--   - Zero public URLs for employee documents (private buckets only).
--   - Zero `TO anon` policies. Every `CREATE POLICY` preceded by `DROP POLICY IF EXISTS`.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- -----------------------------------------------------------------------------
-- 1. Extend Employee Master Data & 11-State Lifecycle Constraint
-- -----------------------------------------------------------------------------
ALTER TABLE IF EXISTS public.employees
  ADD COLUMN IF NOT EXISTS preferred_name TEXT NULL,
  ADD COLUMN IF NOT EXISTS photo_storage_path TEXT NULL,
  ADD COLUMN IF NOT EXISTS personal_email_restricted TEXT NULL,
  ADD COLUMN IF NOT EXISTS phone_number_restricted TEXT NULL,
  ADD COLUMN IF NOT EXISTS date_of_birth DATE NULL,
  ADD COLUMN IF NOT EXISTS place_of_birth TEXT NULL,
  ADD COLUMN IF NOT EXISTS gender TEXT NULL CHECK (gender IS NULL OR gender IN ('MALE', 'FEMALE', 'UNSPECIFIED')),
  ADD COLUMN IF NOT EXISTS marital_status TEXT NULL,
  ADD COLUMN IF NOT EXISTS nationality TEXT NOT NULL DEFAULT 'Indonesia',
  ADD COLUMN IF NOT EXISTS address_restricted TEXT NULL,
  ADD COLUMN IF NOT EXISTS employment_category TEXT NOT NULL DEFAULT 'PERMANENT',
  ADD COLUMN IF NOT EXISTS employment_start_date DATE NULL,
  ADD COLUMN IF NOT EXISTS contract_start_date DATE NULL,
  ADD COLUMN IF NOT EXISTS contract_end_date DATE NULL,
  ADD COLUMN IF NOT EXISTS probation_period_days INT NULL CHECK (probation_period_days IS NULL OR probation_period_days >= 0),
  ADD COLUMN IF NOT EXISTS confirmation_date DATE NULL,
  ADD COLUMN IF NOT EXISTS resignation_date DATE NULL,
  ADD COLUMN IF NOT EXISTS termination_date DATE NULL,
  ADD COLUMN IF NOT EXISTS termination_reason_restricted TEXT NULL,
  ADD COLUMN IF NOT EXISTS restricted_notes TEXT NULL,
  ADD COLUMN IF NOT EXISTS team_name TEXT NULL,
  ADD COLUMN IF NOT EXISTS work_location_name TEXT NULL,
  ADD COLUMN IF NOT EXISTS employment_group TEXT NULL,
  ADD COLUMN IF NOT EXISTS auth_account_status TEXT NOT NULL DEFAULT 'UNLINKED'
    CHECK (auth_account_status IN ('UNLINKED', 'INVITED', 'ACTIVE', 'DEACTIVATED', 'REVOKED')),
  ADD COLUMN IF NOT EXISTS account_linked_at TIMESTAMPTZ NULL,
  ADD COLUMN IF NOT EXISTS account_deactivated_at TIMESTAMPTZ NULL;

DO $$
DECLARE
  v_con RECORD;
BEGIN
  FOR v_con IN
    SELECT conname
    FROM pg_constraint
    WHERE conrelid = 'public.employees'::regclass
      AND contype = 'c'
      AND pg_get_constraintdef(oid) ILIKE '%lifecycle_state%'
  LOOP
    EXECUTE format('ALTER TABLE public.employees DROP CONSTRAINT IF EXISTS %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE IF EXISTS public.employees
  ADD CONSTRAINT employees_lifecycle_state_phase01_check
  CHECK (lifecycle_state IN (
    'DRAFT',
    'PENDING_REVIEW',
    'APPROVED',
    'ACTIVE',
    'ON_LEAVE',
    'SUSPENDED',
    'RESIGNATION_SUBMITTED',
    'NOTICE_PERIOD',
    'RESIGNED',
    'TERMINATED',
    'ARCHIVED'
  ));

-- -----------------------------------------------------------------------------
-- 2. Effective-Dated Organizational Assignment History (No Overwrite)
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.employee_org_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  branch_id UUID NOT NULL REFERENCES public.branches(id) ON DELETE RESTRICT,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE RESTRICT,
  division_id UUID NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  team_name TEXT NULL,
  position_id UUID NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  job_level_id UUID NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  manager_employee_id UUID NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  work_location_name TEXT NULL,
  work_schedule_code TEXT NULL,
  employment_group TEXT NULL,
  change_type TEXT NOT NULL DEFAULT 'INITIAL'
    CHECK (change_type IN (
      'INITIAL', 'BRANCH_TRANSFER', 'DEPARTMENT_TRANSFER', 'DIVISION_TRANSFER',
      'POSITION_CHANGE', 'JOB_LEVEL_CHANGE', 'MANAGER_CHANGE', 'SCHEDULE_CHANGE', 'LOCATION_CHANGE'
    )),
  effective_from DATE NOT NULL,
  effective_to DATE NULL,
  is_current BOOLEAN NOT NULL DEFAULT TRUE,
  reason TEXT NOT NULL DEFAULT '',
  requested_by_user_id UUID NULL,
  approved_by_user_id UUID NULL,
  approved_at TIMESTAMPTZ NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (effective_to IS NULL OR effective_to >= effective_from),
  CHECK (manager_employee_id IS NULL OR manager_employee_id <> employee_id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_emp_org_assignment_current
  ON public.employee_org_assignments (tenant_id, employee_id)
  WHERE is_current = TRUE;

CREATE INDEX IF NOT EXISTS idx_emp_org_assignments_hist
  ON public.employee_org_assignments (tenant_id, employee_id, effective_from DESC);

ALTER TABLE public.employee_org_assignments ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "emp_org_assignments_select_scoped" ON public.employee_org_assignments;
CREATE POLICY "emp_org_assignments_select_scoped"
  ON public.employee_org_assignments
  FOR SELECT
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      employee_id IN (SELECT id FROM public.employees WHERE auth_user_id = auth.uid() AND tenant_id = employee_org_assignments.tenant_id)
      OR public.has_tenant_permission(tenant_id, 'hr.employee.history.view')
      OR public.has_tenant_permission(tenant_id, 'hr.employee.view')
    )
  );

DROP POLICY IF EXISTS "emp_org_assignments_manage_hr" ON public.employee_org_assignments;
CREATE POLICY "emp_org_assignments_manage_hr"
  ON public.employee_org_assignments
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'hr.employee.update')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'hr.employee.update')
      OR public.has_tenant_permission(tenant_id, 'hr.org.manage')
    )
  );

-- -----------------------------------------------------------------------------
-- 3. Immutable Employee Lifecycle Event Log & Controlled Transition RPC
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.employee_lifecycle_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  from_state TEXT NOT NULL,
  to_state TEXT NOT NULL,
  effective_date DATE NOT NULL,
  reason TEXT NOT NULL,
  actor_user_id UUID NOT NULL,
  source TEXT NOT NULL DEFAULT 'RPC_LIFECYCLE',
  metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_emp_lifecycle_events_emp
  ON public.employee_lifecycle_events (tenant_id, employee_id, created_at DESC);

ALTER TABLE public.employee_lifecycle_events ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "emp_lifecycle_events_select_scoped" ON public.employee_lifecycle_events;
CREATE POLICY "emp_lifecycle_events_select_scoped"
  ON public.employee_lifecycle_events
  FOR SELECT
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      employee_id IN (SELECT id FROM public.employees WHERE auth_user_id = auth.uid() AND tenant_id = employee_lifecycle_events.tenant_id)
      OR public.has_tenant_permission(tenant_id, 'hr.employee.history.view')
    )
  );

CREATE OR REPLACE FUNCTION public.rpc_transition_employee_lifecycle(
  p_tenant_id UUID,
  p_employee_id UUID,
  p_next_state TEXT,
  p_effective_date DATE,
  p_reason TEXT
)
RETURNS public.employees
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_emp public.employees%ROWTYPE;
  v_prev_state TEXT;
  v_allowed BOOLEAN := FALSE;
BEGIN
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant lifecycle transition denied';
  END IF;

  IF NOT (
    public.has_tenant_permission(p_tenant_id, 'hr.employee.update')
    OR public.has_tenant_permission(p_tenant_id, 'hr.process.approve')
    OR public.has_tenant_permission(p_tenant_id, 'hr.offboarding.approve')
  ) THEN
    RAISE EXCEPTION 'Insufficient permission for lifecycle transition';
  END IF;

  IF char_length(trim(COALESCE(p_reason, ''))) < 3 THEN
    RAISE EXCEPTION 'Lifecycle transition reason is required (min 3 chars)';
  END IF;

  SELECT * INTO v_emp
  FROM public.employees
  WHERE id = p_employee_id AND tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Employee not found in tenant';
  END IF;

  v_prev_state := v_emp.lifecycle_state;

  v_allowed := CASE v_prev_state
    WHEN 'DRAFT' THEN p_next_state IN ('PENDING_REVIEW', 'ARCHIVED')
    WHEN 'PENDING_REVIEW' THEN p_next_state IN ('APPROVED', 'DRAFT', 'ARCHIVED')
    WHEN 'APPROVED' THEN p_next_state IN ('ACTIVE', 'ARCHIVED')
    WHEN 'ACTIVE' THEN p_next_state IN ('ON_LEAVE', 'SUSPENDED', 'RESIGNATION_SUBMITTED', 'TERMINATED')
    WHEN 'ON_LEAVE' THEN p_next_state IN ('ACTIVE', 'RESIGNATION_SUBMITTED', 'TERMINATED')
    WHEN 'SUSPENDED' THEN p_next_state IN ('ACTIVE', 'TERMINATED')
    WHEN 'RESIGNATION_SUBMITTED' THEN p_next_state IN ('NOTICE_PERIOD', 'ACTIVE', 'RESIGNED')
    WHEN 'NOTICE_PERIOD' THEN p_next_state IN ('RESIGNED', 'ACTIVE')
    WHEN 'RESIGNED' THEN p_next_state IN ('ARCHIVED')
    WHEN 'TERMINATED' THEN p_next_state IN ('ARCHIVED')
    ELSE FALSE
  END;

  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Invalid lifecycle transition: % -> %', v_prev_state, p_next_state;
  END IF;

  UPDATE public.employees
  SET
    lifecycle_state = p_next_state,
    is_active = (p_next_state IN ('ACTIVE', 'ON_LEAVE', 'RESIGNATION_SUBMITTED', 'NOTICE_PERIOD')),
    resignation_date = CASE WHEN p_next_state = 'RESIGNED' THEN COALESCE(p_effective_date, CURRENT_DATE) ELSE resignation_date END,
    termination_date = CASE WHEN p_next_state = 'TERMINATED' THEN COALESCE(p_effective_date, CURRENT_DATE) ELSE termination_date END,
    archived_at = CASE WHEN p_next_state = 'ARCHIVED' THEN now() ELSE archived_at END,
    updated_at = now()
  WHERE id = v_emp.id
  RETURNING * INTO v_emp;

  INSERT INTO public.employee_lifecycle_events (
    tenant_id, employee_id, from_state, to_state, effective_date, reason, actor_user_id
  ) VALUES (
    p_tenant_id, p_employee_id, v_prev_state, p_next_state, COALESCE(p_effective_date, CURRENT_DATE), trim(p_reason), auth.uid()
  );

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    p_tenant_id,
    auth.uid(),
    'EMPLOYEE_LIFECYCLE_' || p_next_state,
    'employees',
    p_employee_id,
    jsonb_build_object('effective_date', p_effective_date, 'reason', p_reason)
  );

  RETURN v_emp;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_transition_employee_lifecycle(UUID, UUID, TEXT, DATE, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_transition_employee_lifecycle(UUID, UUID, TEXT, DATE, TEXT) TO authenticated;

-- -----------------------------------------------------------------------------
-- 4. Self-Service Controlled Profile Correction Requests
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.employee_profile_correction_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  requester_user_id UUID NOT NULL,
  field_name TEXT NOT NULL CHECK (field_name NOT IN (
    'employee_code', 'employment_status', 'lifecycle_state', 'payroll_config',
    'application_role', 'permissions', 'contract_status', 'employment_history'
  )),
  requested_value TEXT NOT NULL,
  reason TEXT NOT NULL CHECK (char_length(trim(reason)) >= 5),
  status TEXT NOT NULL DEFAULT 'PENDING_HR'
    CHECK (status IN ('PENDING_HR', 'APPROVED', 'REJECTED', 'CANCELLED')),
  reviewed_by_user_id UUID NULL,
  reviewed_at TIMESTAMPTZ NULL,
  review_note TEXT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.employee_profile_correction_requests ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "profile_correction_select_own_or_hr" ON public.employee_profile_correction_requests;
CREATE POLICY "profile_correction_select_own_or_hr"
  ON public.employee_profile_correction_requests
  FOR SELECT
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      requester_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'hr.employee.update')
    )
  );

DROP POLICY IF EXISTS "profile_correction_insert_own" ON public.employee_profile_correction_requests;
CREATE POLICY "profile_correction_insert_own"
  ON public.employee_profile_correction_requests
  FOR INSERT
  TO authenticated
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND requester_user_id = auth.uid()
    AND status = 'PENDING_HR'
    AND employee_id IN (SELECT id FROM public.employees WHERE auth_user_id = auth.uid() AND tenant_id = employee_profile_correction_requests.tenant_id)
  );

-- -----------------------------------------------------------------------------
-- 5. Employee Document Versioning & Private Access Audit
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.employee_document_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  document_id UUID NOT NULL REFERENCES public.employee_documents(id) ON DELETE CASCADE,
  version_number INT NOT NULL CHECK (version_number >= 1),
  storage_bucket TEXT NOT NULL,
  storage_path TEXT NOT NULL CHECK (storage_path NOT LIKE 'http%' AND storage_path NOT LIKE '%/public/%'),
  file_size_bytes BIGINT NOT NULL CHECK (file_size_bytes > 0),
  uploaded_by_user_id UUID NOT NULL,
  verification_status TEXT NOT NULL DEFAULT 'PENDING'
    CHECK (verification_status IN ('PENDING', 'VERIFIED', 'REJECTED', 'EXPIRED')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, document_id, version_number)
);

ALTER TABLE public.employee_document_versions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "doc_versions_select_authorized" ON public.employee_document_versions;
CREATE POLICY "doc_versions_select_authorized"
  ON public.employee_document_versions
  FOR SELECT
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      public.has_tenant_permission(tenant_id, 'hr.document.view')
      OR EXISTS (
        SELECT 1 FROM public.employee_documents ed
        JOIN public.employees e ON e.id = ed.owner_employee_id
        WHERE ed.id = employee_document_versions.document_id
          AND e.auth_user_id = auth.uid()
      )
    )
  );

-- -----------------------------------------------------------------------------
-- 6. Staged Employee Bulk Import Batches & Row Validation History
-- -----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.employee_import_batches (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  file_name TEXT NOT NULL,
  file_format TEXT NOT NULL CHECK (file_format IN ('CSV', 'XLSX')),
  total_rows INT NOT NULL DEFAULT 0,
  valid_rows INT NOT NULL DEFAULT 0,
  imported_rows INT NOT NULL DEFAULT 0,
  duplicate_rows INT NOT NULL DEFAULT 0,
  error_rows INT NOT NULL DEFAULT 0,
  status TEXT NOT NULL DEFAULT 'STAGED'
    CHECK (status IN ('STAGED', 'PARTIAL', 'COMPLETED', 'FAILED')),
  created_by_user_id UUID NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.employee_import_batches ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "emp_import_batches_hr_only" ON public.employee_import_batches;
CREATE POLICY "emp_import_batches_hr_only"
  ON public.employee_import_batches
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'hr.employee.create')
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'hr.employee.create')
  );

CREATE TABLE IF NOT EXISTS public.employee_import_rows (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  batch_id UUID NOT NULL REFERENCES public.employee_import_batches(id) ON DELETE CASCADE,
  row_number INT NOT NULL,
  employee_code TEXT NOT NULL,
  payload JSONB NOT NULL,
  validation_status TEXT NOT NULL CHECK (validation_status IN ('VALID', 'DUPLICATE', 'INVALID', 'IMPORTED')),
  error_messages TEXT[] NOT NULL DEFAULT ARRAY[]::text[],
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE public.employee_import_rows ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "emp_import_rows_hr_only" ON public.employee_import_rows;
CREATE POLICY "emp_import_rows_hr_only"
  ON public.employee_import_rows
  FOR ALL
  TO authenticated
  USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'hr.employee.create')
  )
  WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'hr.employee.create')
  );

-- -----------------------------------------------------------------------------
-- 7. Controlled Account Linkage RPC (Account Deactivation != Employee Archival)
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_manage_employee_account_link(
  p_tenant_id UUID,
  p_employee_id UUID,
  p_action TEXT, -- 'LINK' | 'DEACTIVATE' | 'REVOKE'
  p_auth_user_id UUID DEFAULT NULL,
  p_reason TEXT DEFAULT ''
)
RETURNS public.employees
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_emp public.employees%ROWTYPE;
BEGIN
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant account linkage denied';
  END IF;

  IF NOT (
    public.has_tenant_permission(p_tenant_id, 'hr.employee.update')
    OR public.has_tenant_permission(p_tenant_id, 'tenant.user.manage')
  ) THEN
    RAISE EXCEPTION 'Insufficient permission to manage employee account linkage';
  END IF;

  SELECT * INTO v_emp
  FROM public.employees
  WHERE id = p_employee_id AND tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Employee not found';
  END IF;

  IF p_action = 'LINK' THEN
    IF p_auth_user_id IS NULL THEN
      RAISE EXCEPTION 'auth_user_id required to link account';
    END IF;
    UPDATE public.employees
    SET auth_user_id = p_auth_user_id,
        auth_account_status = 'ACTIVE',
        account_linked_at = now(),
        updated_at = now()
    WHERE id = v_emp.id
    RETURNING * INTO v_emp;
  ELSIF p_action IN ('DEACTIVATE', 'REVOKE') THEN
    UPDATE public.employees
    SET auth_account_status = CASE WHEN p_action = 'REVOKE' THEN 'REVOKED' ELSE 'DEACTIVATED' END,
        account_deactivated_at = now(),
        updated_at = now()
    WHERE id = v_emp.id
    RETURNING * INTO v_emp;
  ELSE
    RAISE EXCEPTION 'Invalid account link action: %', p_action;
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    p_tenant_id,
    auth.uid(),
    'EMPLOYEE_ACCOUNT_' || p_action,
    'employees',
    p_employee_id,
    jsonb_build_object('reason', p_reason, 'auth_account_status', v_emp.auth_account_status)
  );

  RETURN v_emp;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_manage_employee_account_link(UUID, UUID, TEXT, UUID, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_manage_employee_account_link(UUID, UUID, TEXT, UUID, TEXT) TO authenticated;

-- -----------------------------------------------------------------------------
-- 8. Effective-Dated Organizational Transfer RPC & Private Document Audit RPC
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.rpc_transfer_employee_assignment(
  p_tenant_id UUID,
  p_employee_id UUID,
  p_branch_id UUID,
  p_department_id UUID,
  p_division_id UUID,
  p_position_id UUID,
  p_job_level_id UUID,
  p_manager_employee_id UUID,
  p_work_schedule_code TEXT,
  p_change_type TEXT,
  p_effective_from DATE,
  p_reason TEXT
)
RETURNS public.employee_org_assignments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.employee_org_assignments%ROWTYPE;
BEGIN
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant transfer denied';
  END IF;

  IF NOT (
    public.has_tenant_permission(p_tenant_id, 'hr.employee.update')
    OR public.has_tenant_permission(p_tenant_id, 'hr.org.manage')
    OR public.has_tenant_permission(p_tenant_id, 'hr.process.approve')
  ) THEN
    RAISE EXCEPTION 'Insufficient permission to transfer employee';
  END IF;

  IF char_length(trim(COALESCE(p_reason, ''))) < 3 THEN
    RAISE EXCEPTION 'Transfer reason is required';
  END IF;

  IF COALESCE(p_effective_from, CURRENT_DATE) <= CURRENT_DATE THEN
    UPDATE public.employee_org_assignments
    SET is_current = FALSE,
        effective_to = COALESCE(p_effective_from, CURRENT_DATE)
    WHERE tenant_id = p_tenant_id
      AND employee_id = p_employee_id
      AND is_current = TRUE;

    INSERT INTO public.employee_org_assignments (
      tenant_id, employee_id, branch_id, department_id, division_id, position_id,
      job_level_id, manager_employee_id, work_schedule_code, change_type,
      effective_from, is_current, reason, requested_by_user_id, approved_by_user_id, approved_at
    ) VALUES (
      p_tenant_id, p_employee_id, p_branch_id, p_department_id, p_division_id, p_position_id,
      p_job_level_id, p_manager_employee_id, p_work_schedule_code, p_change_type,
      COALESCE(p_effective_from, CURRENT_DATE), TRUE, trim(p_reason), auth.uid(), auth.uid(), now()
    )
    RETURNING * INTO v_row;

    UPDATE public.employees
    SET branch_id = p_branch_id,
        department_id = p_department_id,
        division_id = p_division_id,
        position_id = p_position_id,
        job_level_id = p_job_level_id,
        manager_employee_id = p_manager_employee_id,
        work_schedule_code = p_work_schedule_code,
        updated_at = now()
    WHERE id = p_employee_id AND tenant_id = p_tenant_id;
  ELSE
    -- Scheduled future transfer: keep current assignment active until effective_from
    INSERT INTO public.employee_org_assignments (
      tenant_id, employee_id, branch_id, department_id, division_id, position_id,
      job_level_id, manager_employee_id, work_schedule_code, change_type,
      effective_from, is_current, reason, requested_by_user_id, approved_by_user_id, approved_at
    ) VALUES (
      p_tenant_id, p_employee_id, p_branch_id, p_department_id, p_division_id, p_position_id,
      p_job_level_id, p_manager_employee_id, p_work_schedule_code, p_change_type,
      p_effective_from, FALSE, trim(p_reason), auth.uid(), auth.uid(), now()
    )
    RETURNING * INTO v_row;
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    p_tenant_id,
    auth.uid(),
    'EMPLOYEE_TRANSFER_' || p_change_type,
    'employees',
    p_employee_id,
    jsonb_build_object('effective_from', COALESCE(p_effective_from, CURRENT_DATE), 'branch_id', p_branch_id, 'department_id', p_department_id, 'reason', trim(p_reason))
  );

  RETURN v_row;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_transfer_employee_assignment(UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, TEXT, TEXT, DATE, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_transfer_employee_assignment(UUID, UUID, UUID, UUID, UUID, UUID, UUID, UUID, TEXT, TEXT, DATE, TEXT) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_request_employee_document_access(
  p_tenant_id UUID,
  p_document_id UUID,
  p_access_action TEXT
)
RETURNS TEXT
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_doc public.employee_documents%ROWTYPE;
  v_is_owner BOOLEAN := FALSE;
BEGIN
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant document access denied';
  END IF;

  SELECT * INTO v_doc
  FROM public.employee_documents
  WHERE id = p_document_id AND tenant_id = p_tenant_id;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Document not found';
  END IF;

  SELECT EXISTS (
    SELECT 1 FROM public.employees
    WHERE id = v_doc.owner_employee_id
      AND tenant_id = p_tenant_id
      AND auth_user_id = auth.uid()
  ) INTO v_is_owner;

  IF NOT (
    v_is_owner
    OR (v_doc.owner_employee_id IS NULL AND v_doc.is_private = FALSE)
    OR public.has_tenant_permission(p_tenant_id, 'hr.document.download')
  ) THEN
    RAISE EXCEPTION 'Unauthorized private document access';
  END IF;

  IF v_doc.storage_path LIKE 'http%' OR v_doc.storage_path LIKE '%/public/%' THEN
    RAISE EXCEPTION 'Public URL forbidden for employee documents';
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    p_tenant_id,
    auth.uid(),
    'EMPLOYEE_DOCUMENT_' || upper(COALESCE(p_access_action, 'DOWNLOAD')),
    'employee_documents',
    p_document_id,
    jsonb_build_object('storage_bucket', v_doc.storage_bucket, 'storage_path', v_doc.storage_path)
  );

  RETURN v_doc.storage_bucket || '/' || v_doc.storage_path;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_request_employee_document_access(UUID, UUID, TEXT) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_request_employee_document_access(UUID, UUID, TEXT) TO authenticated;
