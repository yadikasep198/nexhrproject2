-- ============================================================================
-- NEXHR PHASE 03L — EMPLOYEE DOCUMENTS & CONTRACT MANAGEMENT ENGINE
-- Migration #66
--
-- Design invariants:
-- 1. Non-destructively extends existing tables:
--    document_categories, employee_documents, employee_document_versions,
--    employment_contracts, employment_document_templates,
--    generated_employment_documents. Reuses retention_policies,
--    approval_instances, regulatory_references, and notifications.
-- 2. Private Supabase Storage bucket `employee-documents-private`
--    (public = false, 10 MB cap, MIME allowlist, 120s default signed URL TTL).
-- 3. Strict RLS on all new companion tables: zero direct client mutations,
--    zero anon access. All mutations via SECURITY DEFINER RPCs.
-- 4. Employees cannot verify their own documents or approve their own contracts.
-- 5. Verified document versions are immutable; replacements create new PENDING
--    versions. Legal holds block deletion (UU No. 27/2022 PDP).
-- 6. Digital signature readiness is strictly modular metadata; NEVER marks a
--    contract signed automatically upon approval.
-- 7. PKWT regulatory checks are advisory warnings citing versioned
--    regulatory_references (UU 13/2003, UU 6/2023, PP 35/2021) — zero
--    auto-renewal, auto-termination, or automatic payroll compensation.
-- ============================================================================

-- 1. Non-Destructive Extensions to Existing Tables
ALTER TABLE public.document_categories
  ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS requires_expiry boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS default_reminder_days integer NOT NULL DEFAULT 30,
  ADD COLUMN IF NOT EXISTS is_mandatory_default boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS sort_order integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS retention_policy_id uuid REFERENCES public.retention_policies(id) ON DELETE SET NULL;

ALTER TABLE public.employee_documents
  ADD COLUMN IF NOT EXISTS document_number text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS tags text[] NOT NULL DEFAULT ARRAY[]::text[],
  ADD COLUMN IF NOT EXISTS mime_type text NOT NULL DEFAULT 'application/pdf',
  ADD COLUMN IF NOT EXISTS original_filename text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS current_version_no integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS verification_status text NOT NULL DEFAULT 'PENDING',
  ADD COLUMN IF NOT EXISTS verified_by_user_id uuid,
  ADD COLUMN IF NOT EXISTS verified_at timestamptz,
  ADD COLUMN IF NOT EXISTS legal_hold boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS legal_hold_reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS archived_at timestamptz,
  ADD COLUMN IF NOT EXISTS retention_expires_at date,
  ADD COLUMN IF NOT EXISTS is_deleted_soft boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS uploaded_by_user_id uuid,
  ADD COLUMN IF NOT EXISTS metadata_json jsonb NOT NULL DEFAULT '{}'::jsonb;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'chk_emp_doc_verification_status'
  ) THEN
    ALTER TABLE public.employee_documents
      ADD CONSTRAINT chk_emp_doc_verification_status
      CHECK (verification_status IN ('PENDING', 'UNDER_REVIEW', 'VERIFIED', 'REJECTED', 'REQUIRES_REVISION', 'EXPIRED', 'ARCHIVED'));
  END IF;
END $$;

ALTER TABLE public.employee_document_versions
  ADD COLUMN IF NOT EXISTS mime_type text NOT NULL DEFAULT 'application/pdf',
  ADD COLUMN IF NOT EXISTS original_filename text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS sha256_checksum text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS change_reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS superseded_at timestamptz;

ALTER TABLE public.employee_document_versions
  DROP CONSTRAINT IF EXISTS employee_document_versions_verification_status_check;
ALTER TABLE public.employee_document_versions
  ADD CONSTRAINT employee_document_versions_verification_status_check
  CHECK (verification_status IN ('PENDING', 'UNDER_REVIEW', 'VERIFIED', 'REJECTED', 'REQUIRES_REVISION', 'EXPIRED', 'ARCHIVED'));

ALTER TABLE public.employment_contracts
  DROP CONSTRAINT IF EXISTS employment_contracts_category_check;
ALTER TABLE public.employment_contracts
  ADD CONSTRAINT employment_contracts_category_check
  CHECK (category IN ('PKWT', 'PKWTT', 'PROBATION', 'AMENDMENT', 'ADDENDUM', 'OTHER'));

ALTER TABLE public.employment_contracts
  DROP CONSTRAINT IF EXISTS employment_contracts_status_check;
ALTER TABLE public.employment_contracts
  ADD CONSTRAINT employment_contracts_status_check
  CHECK (status IN (
    'DRAFT', 'PENDING_REVIEW', 'PENDING_APPROVAL', 'APPROVED', 'PENDING_SIGNATURE',
    'ACTIVE', 'EXPIRING_SOON', 'EXPIRED', 'TERMINATED', 'SUPERSEDED', 'ARCHIVED'
  ));

ALTER TABLE public.employment_contracts
  ADD COLUMN IF NOT EXISTS position_id uuid,
  ADD COLUMN IF NOT EXISTS position_title text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS location_label text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS terms_summary text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS effective_date date,
  ADD COLUMN IF NOT EXISTS duration_months integer,
  ADD COLUMN IF NOT EXISTS probation_end_date date,
  ADD COLUMN IF NOT EXISTS pkwt_sequence_no integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS compensation_review_required boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS regulatory_reference_id uuid REFERENCES public.regulatory_references(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS related_document_id uuid REFERENCES public.employee_documents(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS signature_status text NOT NULL DEFAULT 'NOT_REQUESTED',
  ADD COLUMN IF NOT EXISTS legal_review_required boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS legal_reviewed_by uuid,
  ADD COLUMN IF NOT EXISTS legal_reviewed_at timestamptz,
  ADD COLUMN IF NOT EXISTS renewed_from_contract_id uuid REFERENCES public.employment_contracts(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS current_version_no integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS auto_renewal_blocked boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS auto_termination_blocked boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS auto_payroll_comp_blocked boolean NOT NULL DEFAULT true;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'chk_contract_signature_status'
  ) THEN
    ALTER TABLE public.employment_contracts
      ADD CONSTRAINT chk_contract_signature_status
      CHECK (signature_status IN (
        'NOT_REQUESTED', 'REQUESTED', 'AWAITING_SIGNER', 'PARTIALLY_SIGNED',
        'SIGNED_VERIFIED', 'DECLINED', 'EXPIRED'
      ));
  END IF;
END $$;

ALTER TABLE public.employment_document_templates
  ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS placeholder_keys text[] NOT NULL DEFAULT ARRAY[
    'employee_name', 'employee_number', 'company_name', 'position', 'department',
    'start_date', 'contract_duration', 'work_location', 'employment_terms'
  ]::text[];

ALTER TABLE public.generated_employment_documents
  ADD COLUMN IF NOT EXISTS rendered_preview_text text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS employee_document_id uuid REFERENCES public.employee_documents(id) ON DELETE SET NULL;

-- 2. Tenant Settings (10 MB cap, 120s signed URL TTL, non-automatic safeguards)
CREATE TABLE IF NOT EXISTS public.document_tenant_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE CASCADE,
  max_file_size_bytes bigint NOT NULL DEFAULT 10485760 CHECK (max_file_size_bytes BETWEEN 1024 AND 10485760),
  signed_url_ttl_seconds integer NOT NULL DEFAULT 120 CHECK (signed_url_ttl_seconds BETWEEN 30 AND 120),
  default_reminder_days integer[] NOT NULL DEFAULT ARRAY[90, 60, 30, 14, 7, 0]::integer[],
  legal_review_required_for_pkwt boolean NOT NULL DEFAULT false,
  signature_provider_code text NOT NULL DEFAULT 'NOT_CONFIGURED',
  auto_renewal_blocked boolean NOT NULL DEFAULT true CHECK (auto_renewal_blocked = true),
  auto_termination_blocked boolean NOT NULL DEFAULT true CHECK (auto_termination_blocked = true),
  auto_payroll_comp_blocked boolean NOT NULL DEFAULT true CHECK (auto_payroll_comp_blocked = true),
  pkwt_max_months_advisory integer NOT NULL DEFAULT 60 CHECK (pkwt_max_months_advisory BETWEEN 1 AND 120),
  updated_by uuid,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Verification History (Immutable)
CREATE TABLE IF NOT EXISTS public.employee_document_verifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  document_id uuid NOT NULL REFERENCES public.employee_documents(id) ON DELETE CASCADE,
  version_id uuid REFERENCES public.employee_document_versions(id) ON DELETE SET NULL,
  reviewer_user_id uuid NOT NULL REFERENCES auth.users(id),
  decision text NOT NULL CHECK (decision IN ('UNDER_REVIEW', 'VERIFIED', 'REJECTED', 'REQUIRES_REVISION', 'EXPIRED', 'ARCHIVED')),
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_doc_verifications_doc ON public.employee_document_verifications(tenant_id, document_id, created_at DESC);

-- 4. Per-Tenant Document Requirements
CREATE TABLE IF NOT EXISTS public.employee_document_requirements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category_id uuid NOT NULL REFERENCES public.document_categories(id) ON DELETE CASCADE,
  department_id uuid REFERENCES public.departments(id) ON DELETE SET NULL,
  employment_type text NOT NULL DEFAULT 'ALL',
  is_mandatory boolean NOT NULL DEFAULT true,
  due_within_days integer NOT NULL DEFAULT 14 CHECK (due_within_days BETWEEN 1 AND 365),
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Expiration Rules & Idempotent Reminder Logs
CREATE TABLE IF NOT EXISTS public.employee_document_expiration_rules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category_id uuid NOT NULL REFERENCES public.document_categories(id) ON DELETE CASCADE,
  reminder_days integer[] NOT NULL DEFAULT ARRAY[90, 60, 30, 14, 7, 0]::integer[],
  notify_employee boolean NOT NULL DEFAULT true,
  notify_hr boolean NOT NULL DEFAULT true,
  is_active boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, category_id)
);

CREATE TABLE IF NOT EXISTS public.employee_document_reminder_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  document_id uuid NOT NULL REFERENCES public.employee_documents(id) ON DELETE CASCADE,
  reminder_days_before integer NOT NULL,
  target_expiry_date date NOT NULL,
  sent_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, document_id, reminder_days_before, target_expiry_date)
);

-- 6. Employment Contract Companion Tables
CREATE TABLE IF NOT EXISTS public.employment_contract_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  contract_id uuid NOT NULL REFERENCES public.employment_contracts(id) ON DELETE CASCADE,
  version_no integer NOT NULL CHECK (version_no >= 1),
  snapshot_json jsonb NOT NULL,
  change_summary text NOT NULL DEFAULT '',
  created_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, contract_id, version_no)
);

CREATE TABLE IF NOT EXISTS public.employment_contract_amendments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  contract_id uuid NOT NULL REFERENCES public.employment_contracts(id) ON DELETE CASCADE,
  amendment_number text NOT NULL,
  reason text NOT NULL,
  changed_clause text NOT NULL,
  previous_value text NOT NULL DEFAULT '',
  new_value text NOT NULL DEFAULT '',
  effective_date date NOT NULL,
  supporting_document_id uuid REFERENCES public.employee_documents(id) ON DELETE SET NULL,
  approval_status text NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (approval_status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'REJECTED')),
  created_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, contract_id, amendment_number)
);
CREATE INDEX IF NOT EXISTS idx_contract_amendments_c ON public.employment_contract_amendments(tenant_id, contract_id, effective_date DESC);

CREATE TABLE IF NOT EXISTS public.employment_contract_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  contract_id uuid NOT NULL REFERENCES public.employment_contracts(id) ON DELETE CASCADE,
  step_order integer NOT NULL DEFAULT 1,
  step_role text NOT NULL CHECK (step_role IN ('HR_REVIEW', 'LEGAL_COMPLIANCE', 'MANAGEMENT_APPROVAL')),
  approver_user_id uuid NOT NULL REFERENCES auth.users(id),
  decision text NOT NULL CHECK (decision IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'REVISION_REQUESTED')),
  notes text NOT NULL DEFAULT '',
  decided_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_contract_approvals_c ON public.employment_contract_approvals(tenant_id, contract_id, decided_at DESC);

CREATE TABLE IF NOT EXISTS public.employment_contract_signatures (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  contract_id uuid NOT NULL REFERENCES public.employment_contracts(id) ON DELETE CASCADE,
  provider_code text NOT NULL DEFAULT 'NOT_CONFIGURED',
  external_envelope_id text NOT NULL DEFAULT '',
  signatory_name text NOT NULL,
  signatory_role text NOT NULL DEFAULT 'EMPLOYEE',
  status text NOT NULL DEFAULT 'REQUESTED' CHECK (status IN ('REQUESTED', 'AWAITING_SIGNER', 'PARTIALLY_SIGNED', 'SIGNED_VERIFIED', 'DECLINED', 'EXPIRED')),
  is_legally_verified boolean NOT NULL DEFAULT false,
  verification_metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  requested_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  requested_at timestamptz NOT NULL DEFAULT now(),
  signed_at timestamptz
);
CREATE INDEX IF NOT EXISTS idx_contract_signatures_c ON public.employment_contract_signatures(tenant_id, contract_id, requested_at DESC);

CREATE TABLE IF NOT EXISTS public.employment_contract_renewal_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  original_contract_id uuid NOT NULL REFERENCES public.employment_contracts(id) ON DELETE CASCADE,
  new_contract_id uuid REFERENCES public.employment_contracts(id) ON DELETE SET NULL,
  recommendation text NOT NULL CHECK (recommendation IN ('RENEW', 'CONVERT_PKWTT', 'DO_NOT_RENEW', 'PENDING_REVIEW')),
  employee_decision text NOT NULL DEFAULT 'PENDING' CHECK (employee_decision IN ('PENDING', 'ACCEPTED', 'DECLINED')),
  hr_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED', 'APPROVED', 'REJECTED', 'COMPLETED')),
  created_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Archival, Legal Hold & Dedicated Immutable Access Audit Logs
CREATE TABLE IF NOT EXISTS public.document_archival_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  document_id uuid NOT NULL REFERENCES public.employee_documents(id) ON DELETE RESTRICT,
  retention_policy_id uuid REFERENCES public.retention_policies(id) ON DELETE SET NULL,
  action_type text NOT NULL CHECK (action_type IN ('ARCHIVE', 'RESTORE', 'LEGAL_HOLD_SET', 'LEGAL_HOLD_RELEASED', 'DELETION_REQUESTED', 'DELETION_BLOCKED_HOLD', 'SOFT_DELETED')),
  reason text NOT NULL,
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.document_access_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL CHECK (entity_type IN ('DOCUMENT', 'CONTRACT', 'TEMPLATE')),
  entity_id uuid NOT NULL,
  action text NOT NULL,
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_doc_audit_entity ON public.document_access_audit_logs(tenant_id, entity_type, entity_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_emp_docs_tenant_status ON public.employee_documents(tenant_id, verification_status, expiry_date);
CREATE INDEX IF NOT EXISTS idx_emp_docs_owner ON public.employee_documents(tenant_id, owner_employee_id);

-- 8. Immutability & Legal-Hold Protection Triggers
CREATE OR REPLACE FUNCTION public.fn_doc_guard_verified_version()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.verification_status = 'VERIFIED' THEN
    RAISE EXCEPTION 'Versi dokumen yang sudah terverifikasi tidak dapat dihapus.';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.verification_status = 'VERIFIED' THEN
    IF NEW.storage_path IS DISTINCT FROM OLD.storage_path
       OR NEW.file_size_bytes IS DISTINCT FROM OLD.file_size_bytes
       OR NEW.version_number IS DISTINCT FROM OLD.version_number THEN
      RAISE EXCEPTION 'Payload versi dokumen terverifikasi bersifat permanen; buat versi baru untuk pembaruan.';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_doc_ver_verified_immutable ON public.employee_document_versions;
CREATE TRIGGER trg_doc_ver_verified_immutable
  BEFORE UPDATE OR DELETE ON public.employee_document_versions
  FOR EACH ROW EXECUTE FUNCTION public.fn_doc_guard_verified_version();

CREATE OR REPLACE FUNCTION public.fn_doc_guard_legal_hold()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.legal_hold THEN
    RAISE EXCEPTION 'Dokumen sedang dalam status Legal Hold dan tidak dapat dihapus.';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.legal_hold AND NEW.is_deleted_soft = true THEN
    RAISE EXCEPTION 'Dokumen sedang dalam status Legal Hold dan tidak dapat dihapus sementara.';
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_doc_legal_hold_guard ON public.employee_documents;
CREATE TRIGGER trg_doc_legal_hold_guard
  BEFORE UPDATE OR DELETE ON public.employee_documents
  FOR EACH ROW EXECUTE FUNCTION public.fn_doc_guard_legal_hold();

CREATE OR REPLACE FUNCTION public.fn_doc_prevent_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  RAISE EXCEPTION 'Catatan audit dan riwayat verifikasi dokumen bersifat permanen.';
END;
$$;

DROP TRIGGER IF EXISTS trg_doc_audit_immutable ON public.document_access_audit_logs;
CREATE TRIGGER trg_doc_audit_immutable
  BEFORE UPDATE OR DELETE ON public.document_access_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.fn_doc_prevent_audit_mutation();

DROP TRIGGER IF EXISTS trg_doc_verif_immutable ON public.employee_document_verifications;
CREATE TRIGGER trg_doc_verif_immutable
  BEFORE UPDATE OR DELETE ON public.employee_document_verifications
  FOR EACH ROW EXECUTE FUNCTION public.fn_doc_prevent_audit_mutation();

-- 9. Caller Context & Access Helpers (properly joins public.roles via role_id)
CREATE OR REPLACE FUNCTION public.fn_doc_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  user_id uuid,
  employee_id uuid,
  department_id uuid,
  branch_id uuid,
  role_code text,
  is_hr_admin boolean,
  is_manager boolean,
  can_verify_docs boolean,
  can_manage_contracts boolean,
  can_approve_contracts boolean,
  can_manage_retention boolean,
  can_view_analytics boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_mem record;
  v_is_hr boolean := false;
  v_is_mgr boolean := false;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan untuk mengakses Dokumen & Kontrak.';
  END IF;
  SELECT m.employee_id, e.department_id, e.branch_id, upper(COALESCE(r.code, '')) AS role_code
  INTO v_mem
  FROM public.memberships m
  LEFT JOIN public.roles r ON r.id = m.role_id
  LEFT JOIN public.employees e ON e.id = m.employee_id
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses tenant ditolak untuk modul Dokumen & Kontrak.';
  END IF;

  v_is_hr := v_mem.role_code IN ('HR_ADMIN', 'HR_MANAGER', 'TENANT_OWNER', 'TENANT_ADMIN');
  v_is_mgr := v_mem.role_code IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'SUPERVISOR');

  RETURN QUERY SELECT
    v_uid,
    v_mem.employee_id,
    v_mem.department_id,
    v_mem.branch_id,
    v_mem.role_code,
    v_is_hr,
    v_is_mgr,
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.document.verify', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.contract.manage', NULL, NULL, NULL)),
    (v_is_hr OR v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN')),
    (v_is_hr OR v_mem.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN')),
    (v_is_hr OR v_is_mgr OR v_mem.role_code = 'PAYROLL_FINANCE');
END;
$$;

CREATE OR REPLACE FUNCTION public.fn_doc_can_access_document(p_tenant_id uuid, p_document_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_doc public.employee_documents%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  SELECT * INTO v_doc FROM public.employee_documents WHERE id = p_document_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RETURN false; END IF;
  IF v_ctx.is_hr_admin OR v_ctx.can_verify_docs THEN RETURN true; END IF;
  IF v_doc.owner_employee_id IS NULL THEN RETURN true; END IF;
  IF v_ctx.employee_id IS NOT NULL AND v_doc.owner_employee_id = v_ctx.employee_id THEN RETURN true; END IF;
  RETURN false;
END;
$$;

CREATE OR REPLACE FUNCTION public.fn_doc_can_access_contract(p_tenant_id uuid, p_contract_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_c public.employment_contracts%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  SELECT * INTO v_c FROM public.employment_contracts WHERE id = p_contract_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RETURN false; END IF;
  IF v_ctx.is_hr_admin OR v_ctx.can_manage_contracts THEN RETURN true; END IF;
  IF v_ctx.employee_id IS NOT NULL AND v_c.employee_id = v_ctx.employee_id THEN RETURN true; END IF;
  RETURN false;
END;
$$;

-- 10. Strict RLS on All New Companion Tables (zero direct mutations, zero anon)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'document_tenant_settings', 'employee_document_verifications',
    'employee_document_requirements', 'employee_document_expiration_rules',
    'employee_document_reminder_logs', 'employment_contract_versions',
    'employment_contract_amendments', 'employment_contract_approvals',
    'employment_contract_signatures', 'employment_contract_renewal_history',
    'document_archival_records', 'document_access_audit_logs'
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

DROP POLICY IF EXISTS doc_settings_read ON public.document_tenant_settings;
CREATE POLICY doc_settings_read ON public.document_tenant_settings FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(document_tenant_settings.tenant_id)));

DROP POLICY IF EXISTS doc_verifications_read ON public.employee_document_verifications;
CREATE POLICY doc_verifications_read ON public.employee_document_verifications FOR SELECT TO authenticated
USING (public.fn_doc_can_access_document(employee_document_verifications.tenant_id, employee_document_verifications.document_id));

DROP POLICY IF EXISTS doc_requirements_read ON public.employee_document_requirements;
CREATE POLICY doc_requirements_read ON public.employee_document_requirements FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(employee_document_requirements.tenant_id)));

DROP POLICY IF EXISTS doc_expiry_rules_read ON public.employee_document_expiration_rules;
CREATE POLICY doc_expiry_rules_read ON public.employee_document_expiration_rules FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(employee_document_expiration_rules.tenant_id)));

DROP POLICY IF EXISTS doc_reminder_logs_read ON public.employee_document_reminder_logs;
CREATE POLICY doc_reminder_logs_read ON public.employee_document_reminder_logs FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(employee_document_reminder_logs.tenant_id) ctx WHERE ctx.is_hr_admin));

DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'employment_contract_versions', 'employment_contract_amendments',
    'employment_contract_approvals', 'employment_contract_signatures'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', tbl || '_read', tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR SELECT TO authenticated USING (public.fn_doc_can_access_contract(%I.tenant_id, %I.contract_id))', tbl || '_read', tbl, tbl, tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS contract_renewal_read ON public.employment_contract_renewal_history;
CREATE POLICY contract_renewal_read ON public.employment_contract_renewal_history FOR SELECT TO authenticated
USING (public.fn_doc_can_access_contract(employment_contract_renewal_history.tenant_id, employment_contract_renewal_history.original_contract_id));

DROP POLICY IF EXISTS doc_archival_read ON public.document_archival_records;
CREATE POLICY doc_archival_read ON public.document_archival_records FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(document_archival_records.tenant_id) ctx WHERE ctx.is_hr_admin));

DROP POLICY IF EXISTS doc_access_audit_read ON public.document_access_audit_logs;
CREATE POLICY doc_access_audit_read ON public.document_access_audit_logs FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_doc_caller_context(document_access_audit_logs.tenant_id) ctx WHERE ctx.is_hr_admin));

-- 11. RPCs
CREATE OR REPLACE FUNCTION public.rpc_doc_upsert_settings_v1(
  p_tenant_id uuid,
  p_max_file_size_bytes bigint DEFAULT 10485760,
  p_signed_url_ttl_seconds integer DEFAULT 120,
  p_default_reminder_days integer[] DEFAULT ARRAY[90, 60, 30, 14, 7, 0]::integer[],
  p_legal_review_required_for_pkwt boolean DEFAULT false,
  p_signature_provider_code text DEFAULT 'NOT_CONFIGURED',
  p_pkwt_max_months_advisory integer DEFAULT 60
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.is_hr_admin THEN
    RAISE EXCEPTION 'Hanya HR Admin atau Tenant Admin yang dapat mengubah kebijakan Dokumen & Kontrak.';
  END IF;
  INSERT INTO public.document_tenant_settings (
    tenant_id, max_file_size_bytes, signed_url_ttl_seconds, default_reminder_days,
    legal_review_required_for_pkwt, signature_provider_code, pkwt_max_months_advisory,
    auto_renewal_blocked, auto_termination_blocked, auto_payroll_comp_blocked, updated_by, updated_at
  ) VALUES (
    p_tenant_id,
    LEAST(GREATEST(COALESCE(p_max_file_size_bytes, 10485760), 1024), 10485760),
    LEAST(GREATEST(COALESCE(p_signed_url_ttl_seconds, 120), 30), 120),
    COALESCE(p_default_reminder_days, ARRAY[90, 60, 30, 14, 7, 0]::integer[]),
    COALESCE(p_legal_review_required_for_pkwt, false),
    COALESCE(NULLIF(trim(p_signature_provider_code), ''), 'NOT_CONFIGURED'),
    LEAST(GREATEST(COALESCE(p_pkwt_max_months_advisory, 60), 1), 120),
    true, true, true, v_ctx.user_id, now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    max_file_size_bytes = EXCLUDED.max_file_size_bytes,
    signed_url_ttl_seconds = EXCLUDED.signed_url_ttl_seconds,
    default_reminder_days = EXCLUDED.default_reminder_days,
    legal_review_required_for_pkwt = EXCLUDED.legal_review_required_for_pkwt,
    signature_provider_code = EXCLUDED.signature_provider_code,
    pkwt_max_months_advisory = EXCLUDED.pkwt_max_months_advisory,
    updated_by = v_ctx.user_id,
    updated_at = now();
  RETURN jsonb_build_object('ok', true);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_manage_category_v1(
  p_tenant_id uuid,
  p_code text,
  p_name text,
  p_is_sensitive boolean DEFAULT true,
  p_requires_expiry boolean DEFAULT false,
  p_default_reminder_days integer DEFAULT 30,
  p_is_mandatory_default boolean DEFAULT false,
  p_description text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record; v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.is_hr_admin THEN
    RAISE EXCEPTION 'Hanya HR Admin yang dapat mengelola kategori dokumen.';
  END IF;
  INSERT INTO public.document_categories (
    tenant_id, code, name, is_sensitive, requires_expiry, default_reminder_days, is_mandatory_default, description
  ) VALUES (
    p_tenant_id, upper(trim(p_code)), trim(p_name), COALESCE(p_is_sensitive, true),
    COALESCE(p_requires_expiry, false), LEAST(GREATEST(COALESCE(p_default_reminder_days, 30), 0), 365),
    COALESCE(p_is_mandatory_default, false), COALESCE(trim(p_description), '')
  )
  ON CONFLICT (tenant_id, code) DO UPDATE SET
    name = EXCLUDED.name, is_sensitive = EXCLUDED.is_sensitive,
    requires_expiry = EXCLUDED.requires_expiry, default_reminder_days = EXCLUDED.default_reminder_days,
    is_mandatory_default = EXCLUDED.is_mandatory_default, description = EXCLUDED.description
  RETURNING id INTO v_id;
  RETURN jsonb_build_object('category_id', v_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_register_document_v1(
  p_tenant_id uuid,
  p_document_id uuid DEFAULT NULL,
  p_owner_employee_id uuid DEFAULT NULL,
  p_category_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_description text DEFAULT '',
  p_document_number text DEFAULT '',
  p_tags text[] DEFAULT ARRAY[]::text[],
  p_issued_date date DEFAULT CURRENT_DATE,
  p_expiry_date date DEFAULT NULL,
  p_storage_path text DEFAULT '',
  p_original_filename text DEFAULT '',
  p_mime_type text DEFAULT 'application/pdf',
  p_file_size_bytes bigint DEFAULT 0,
  p_sha256_checksum text DEFAULT '',
  p_change_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_owner_id uuid;
  v_doc_id uuid;
  v_next_ver integer := 1;
  v_ver_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF p_file_size_bytes <= 0 OR p_file_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Ukuran file dokumen harus antara 1 byte hingga 10 MB.';
  END IF;
  IF trim(COALESCE(p_storage_path, '')) = '' OR p_storage_path LIKE 'http%' OR p_storage_path LIKE '%..%' THEN
    RAISE EXCEPTION 'Jalur penyimpanan dokumen privat tidak valid.';
  END IF;

  v_owner_id := COALESCE(p_owner_employee_id, v_ctx.employee_id);
  IF NOT v_ctx.is_hr_admin AND v_owner_id IS DISTINCT FROM v_ctx.employee_id THEN
    RAISE EXCEPTION 'Karyawan hanya dapat mengunggah dokumen miliknya sendiri.';
  END IF;

  IF p_document_id IS NULL THEN
    INSERT INTO public.employee_documents (
      tenant_id, owner_employee_id, category_id, title, description, document_number, tags,
      issued_date, expiry_date, status, verification_status, file_size_bytes,
      storage_bucket, storage_path, is_private, mime_type, original_filename,
      current_version_no, uploaded_by_user_id
    ) VALUES (
      p_tenant_id, v_owner_id, p_category_id, trim(p_title), COALESCE(trim(p_description), ''),
      COALESCE(trim(p_document_number), ''), COALESCE(p_tags, ARRAY[]::text[]),
      COALESCE(p_issued_date, CURRENT_DATE), p_expiry_date, 'ACTIVE', 'PENDING',
      p_file_size_bytes, 'employee-documents-private', trim(p_storage_path), true,
      lower(trim(p_mime_type)), trim(p_original_filename), 1, v_ctx.user_id
    ) RETURNING id INTO v_doc_id;
  ELSE
    SELECT COALESCE(current_version_no, 1) + 1 INTO v_next_ver
    FROM public.employee_documents
    WHERE id = p_document_id AND tenant_id = p_tenant_id FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Dokumen tidak ditemukan.';
    END IF;
    IF NOT public.fn_doc_can_access_document(p_tenant_id, p_document_id) THEN
      RAISE EXCEPTION 'Tidak memiliki akses untuk memperbarui dokumen ini.';
    END IF;
    v_doc_id := p_document_id;
    -- Replacing a VERIFIED document ALWAYS resets current status to PENDING while keeping old version immutable.
    UPDATE public.employee_documents SET
      current_version_no = v_next_ver,
      storage_path = trim(p_storage_path),
      storage_bucket = 'employee-documents-private',
      file_size_bytes = p_file_size_bytes,
      mime_type = lower(trim(p_mime_type)),
      original_filename = trim(p_original_filename),
      expiry_date = COALESCE(p_expiry_date, expiry_date),
      verification_status = 'PENDING',
      uploaded_by_user_id = v_ctx.user_id,
      updated_at = now()
    WHERE id = v_doc_id;
  END IF;

  INSERT INTO public.employee_document_versions (
    tenant_id, document_id, version_number, storage_bucket, storage_path,
    file_size_bytes, uploaded_by_user_id, verification_status,
    mime_type, original_filename, sha256_checksum, change_reason
  ) VALUES (
    p_tenant_id, v_doc_id, v_next_ver, 'employee-documents-private', trim(p_storage_path),
    p_file_size_bytes, v_ctx.user_id, 'PENDING',
    lower(trim(p_mime_type)), trim(p_original_filename), COALESCE(trim(p_sha256_checksum), ''), COALESCE(trim(p_change_reason), '')
  ) RETURNING id INTO v_ver_id;

  INSERT INTO public.document_access_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, metadata)
  VALUES (p_tenant_id, 'DOCUMENT', v_doc_id, 'VERSION_REGISTERED', v_ctx.user_id, jsonb_build_object('version', v_next_ver));

  RETURN jsonb_build_object('document_id', v_doc_id, 'version_id', v_ver_id, 'version_number', v_next_ver);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_verify_document_v1(
  p_tenant_id uuid,
  p_document_id uuid,
  p_decision text,
  p_notes text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_doc public.employee_documents%ROWTYPE;
  v_dec text := upper(trim(COALESCE(p_decision, '')));
  v_ver_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_verify_docs THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat memverifikasi dokumen.';
  END IF;
  IF v_dec NOT IN ('UNDER_REVIEW', 'VERIFIED', 'REJECTED', 'REQUIRES_REVISION', 'EXPIRED', 'ARCHIVED') THEN
    RAISE EXCEPTION 'Keputusan verifikasi tidak valid: %', v_dec;
  END IF;
  SELECT * INTO v_doc FROM public.employee_documents WHERE id = p_document_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Dokumen tidak ditemukan.'; END IF;
  -- Self-verification block!
  IF v_doc.owner_employee_id IS NOT NULL AND v_doc.owner_employee_id = v_ctx.employee_id THEN
    RAISE EXCEPTION 'Karyawan tidak diperbolehkan memverifikasi dokumen miliknya sendiri.';
  END IF;

  SELECT id INTO v_ver_id FROM public.employee_document_versions
  WHERE document_id = p_document_id AND tenant_id = p_tenant_id AND version_number = v_doc.current_version_no
  LIMIT 1;

  IF v_ver_id IS NOT NULL THEN
    UPDATE public.employee_document_versions SET verification_status = v_dec WHERE id = v_ver_id;
  END IF;

  UPDATE public.employee_documents SET
    verification_status = v_dec,
    verified_by_user_id = CASE WHEN v_dec IN ('VERIFIED', 'REJECTED') THEN v_ctx.user_id ELSE verified_by_user_id END,
    verified_at = CASE WHEN v_dec IN ('VERIFIED', 'REJECTED') THEN now() ELSE verified_at END,
    updated_at = now()
  WHERE id = p_document_id;

  INSERT INTO public.employee_document_verifications (tenant_id, document_id, version_id, reviewer_user_id, decision, notes)
  VALUES (p_tenant_id, p_document_id, v_ver_id, v_ctx.user_id, v_dec, COALESCE(trim(p_notes), ''));

  INSERT INTO public.document_access_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, metadata)
  VALUES (p_tenant_id, 'DOCUMENT', p_document_id, 'VERIFY_' || v_dec, v_ctx.user_id, jsonb_build_object('version', v_doc.current_version_no));

  -- Masked in-app notification (never leaks sensitive doc payload)
  IF v_doc.owner_employee_id IS NOT NULL THEN
    INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
    VALUES (
      p_tenant_id, v_doc.owner_employee_id, 'DOCUMENT',
      'Status Dokumen Diperbarui',
      'Status verifikasi dokumen Anda kini: ' || v_dec || '. Silakan buka aplikasi untuk detail.',
      'DOCUMENT', p_document_id::text
    );
  END IF;
  RETURN jsonb_build_object('ok', true, 'verification_status', v_dec);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_set_legal_hold_or_archive_v1(
  p_tenant_id uuid,
  p_document_id uuid,
  p_action text,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_doc public.employee_documents%ROWTYPE;
  v_act text := upper(trim(COALESCE(p_action, '')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_retention THEN
    RAISE EXCEPTION 'Hanya HR Admin atau Tenant Admin yang dapat mengelola retensi/legal hold.';
  END IF;
  SELECT * INTO v_doc FROM public.employee_documents WHERE id = p_document_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Dokumen tidak ditemukan.'; END IF;

  IF v_act = 'LEGAL_HOLD_SET' THEN
    UPDATE public.employee_documents SET legal_hold = true, legal_hold_reason = COALESCE(trim(p_reason), ''), updated_at = now() WHERE id = p_document_id;
  ELSIF v_act = 'LEGAL_HOLD_RELEASED' THEN
    UPDATE public.employee_documents SET legal_hold = false, legal_hold_reason = '', updated_at = now() WHERE id = p_document_id;
  ELSIF v_act = 'ARCHIVE' THEN
    UPDATE public.employee_documents SET status = 'ARCHIVED', archived_at = now(), updated_at = now() WHERE id = p_document_id;
  ELSIF v_act = 'RESTORE' THEN
    UPDATE public.employee_documents SET status = 'ACTIVE', archived_at = NULL, updated_at = now() WHERE id = p_document_id;
  ELSIF v_act = 'SOFT_DELETED' THEN
    IF v_doc.legal_hold THEN
      INSERT INTO public.document_archival_records (tenant_id, document_id, action_type, reason, actor_user_id)
      VALUES (p_tenant_id, p_document_id, 'DELETION_BLOCKED_HOLD', COALESCE(trim(p_reason), 'Legal Hold aktif'), v_ctx.user_id);
      RAISE EXCEPTION 'Penghapusan diblokir karena dokumen sedang dalam status Legal Hold.';
    END IF;
    UPDATE public.employee_documents SET is_deleted_soft = true, status = 'ARCHIVED', updated_at = now() WHERE id = p_document_id;
  ELSE
    RAISE EXCEPTION 'Aksi retensi tidak valid: %', v_act;
  END IF;

  INSERT INTO public.document_archival_records (tenant_id, document_id, action_type, reason, actor_user_id)
  VALUES (p_tenant_id, p_document_id, v_act, COALESCE(trim(p_reason), ''), v_ctx.user_id);

  INSERT INTO public.document_access_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id)
  VALUES (p_tenant_id, 'DOCUMENT', p_document_id, v_act, v_ctx.user_id);

  RETURN jsonb_build_object('ok', true, 'action', v_act);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_log_access_v1(
  p_tenant_id uuid,
  p_entity_type text,
  p_entity_id uuid,
  p_action text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record; v_path text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF upper(p_entity_type) = 'DOCUMENT' THEN
    IF NOT public.fn_doc_can_access_document(p_tenant_id, p_entity_id) THEN
      RAISE EXCEPTION 'Akses dokumen ditolak.';
    END IF;
    SELECT storage_path INTO v_path FROM public.employee_documents WHERE id = p_entity_id AND tenant_id = p_tenant_id;
  ELSIF upper(p_entity_type) = 'CONTRACT' THEN
    IF NOT public.fn_doc_can_access_contract(p_tenant_id, p_entity_id) THEN
      RAISE EXCEPTION 'Akses kontrak ditolak.';
    END IF;
    SELECT storage_path_private INTO v_path FROM public.employment_contracts WHERE id = p_entity_id AND tenant_id = p_tenant_id;
  ELSE
    RAISE EXCEPTION 'Tipe entitas tidak didukung.';
  END IF;

  INSERT INTO public.document_access_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id)
  VALUES (p_tenant_id, upper(p_entity_type), p_entity_id, upper(trim(p_action)), v_ctx.user_id);

  RETURN jsonb_build_object('ok', true, 'storage_path', COALESCE(v_path, ''));
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_process_expiration_reminders_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_doc record;
  v_interval integer;
  v_count integer := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.is_hr_admin THEN
    RAISE EXCEPTION 'Hanya HR Admin yang dapat memproses pengingat masa berlaku.';
  END IF;
  FOR v_doc IN
    SELECT d.id, d.owner_employee_id, d.expiry_date,
           COALESCE(er.reminder_days, ARRAY[90, 60, 30, 14, 7, 0]::integer[]) AS intervals
    FROM public.employee_documents d
    LEFT JOIN public.employee_document_expiration_rules er ON er.tenant_id = d.tenant_id AND er.category_id = d.category_id
    WHERE d.tenant_id = p_tenant_id AND d.expiry_date IS NOT NULL AND d.is_deleted_soft = false AND d.status <> 'ARCHIVED'
  LOOP
    FOREACH v_interval IN ARRAY v_doc.intervals LOOP
      IF (v_doc.expiry_date - CURRENT_DATE) = v_interval THEN
        INSERT INTO public.employee_document_reminder_logs (tenant_id, document_id, reminder_days_before, target_expiry_date)
        VALUES (p_tenant_id, v_doc.id, v_interval, v_doc.expiry_date)
        ON CONFLICT (tenant_id, document_id, reminder_days_before, target_expiry_date) DO NOTHING;
        IF FOUND THEN
          v_count := v_count + 1;
          IF v_doc.owner_employee_id IS NOT NULL THEN
            INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
            VALUES (
              p_tenant_id, v_doc.owner_employee_id, 'DOCUMENT_EXPIRY',
              'Pengingat Masa Berlaku Dokumen',
              'Salah satu dokumen Anda akan kedaluwarsa dalam ' || v_interval || ' hari.',
              'DOCUMENT', v_doc.id::text
            );
          END IF;
        END IF;
      END IF;
    END LOOP;
  END LOOP;
  RETURN jsonb_build_object('reminders_sent', v_count);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_contract_upsert_v1(
  p_tenant_id uuid,
  p_contract_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_contract_number text DEFAULT '',
  p_category text DEFAULT 'PKWT',
  p_start_date date DEFAULT CURRENT_DATE,
  p_end_date date DEFAULT NULL,
  p_position_title text DEFAULT '',
  p_location_label text DEFAULT '',
  p_terms_summary text DEFAULT '',
  p_duration_months integer DEFAULT NULL,
  p_probation_end_date date DEFAULT NULL,
  p_pkwt_sequence_no integer DEFAULT 1,
  p_regulatory_reference_id uuid DEFAULT NULL,
  p_legal_review_required boolean DEFAULT false,
  p_related_document_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_id uuid;
  v_ver integer := 1;
  v_cat text := upper(trim(COALESCE(p_category, 'PKWT')));
  v_emp record;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_contracts THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat membuat atau mengubah kontrak kerja.';
  END IF;
  IF v_cat = 'PKWT' AND p_end_date IS NULL THEN
    RAISE EXCEPTION 'Kontrak PKWT wajib memiliki tanggal berakhir.';
  END IF;
  IF v_cat = 'PKWTT' AND p_end_date IS NOT NULL THEN
    RAISE EXCEPTION 'Kontrak PKWTT tidak boleh memiliki tanggal berakhir tetap.';
  END IF;

  SELECT department_id, branch_id INTO v_emp FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Data karyawan tidak ditemukan pada tenant ini.';
  END IF;

  IF p_contract_id IS NULL THEN
    INSERT INTO public.employment_contracts (
      tenant_id, employee_id, department_id, branch_id, contract_number, category,
      start_date, end_date, effective_date, status, position_title, location_label,
      terms_summary, duration_months, probation_end_date, pkwt_sequence_no,
      compensation_review_required, regulatory_reference_id, legal_review_required,
      related_document_id, created_by_user_id, auto_renewal_blocked,
      auto_termination_blocked, auto_payroll_comp_blocked
    ) VALUES (
      p_tenant_id, p_employee_id, v_emp.department_id, v_emp.branch_id, trim(p_contract_number), v_cat,
      p_start_date, p_end_date, p_start_date, 'DRAFT', COALESCE(trim(p_position_title), ''),
      COALESCE(trim(p_location_label), ''), COALESCE(trim(p_terms_summary), ''),
      p_duration_months, p_probation_end_date, COALESCE(p_pkwt_sequence_no, 1),
      (v_cat = 'PKWT'), p_regulatory_reference_id, COALESCE(p_legal_review_required, false),
      p_related_document_id, v_ctx.user_id, true, true, true
    ) RETURNING id INTO v_id;
  ELSE
    SELECT current_version_no + 1 INTO v_ver FROM public.employment_contracts
    WHERE id = p_contract_id AND tenant_id = p_tenant_id AND status = 'DRAFT' FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Hanya kontrak berstatus DRAFT yang dapat diedit langsung; gunakan Amandemen untuk kontrak aktif.';
    END IF;
    v_id := p_contract_id;
    UPDATE public.employment_contracts SET
      category = v_cat, start_date = p_start_date, end_date = p_end_date,
      position_title = COALESCE(trim(p_position_title), position_title),
      location_label = COALESCE(trim(p_location_label), location_label),
      terms_summary = COALESCE(trim(p_terms_summary), terms_summary),
      duration_months = p_duration_months, probation_end_date = p_probation_end_date,
      pkwt_sequence_no = COALESCE(p_pkwt_sequence_no, pkwt_sequence_no),
      regulatory_reference_id = COALESCE(p_regulatory_reference_id, regulatory_reference_id),
      legal_review_required = COALESCE(p_legal_review_required, legal_review_required),
      current_version_no = v_ver, updated_at = now()
    WHERE id = v_id;
  END IF;

  INSERT INTO public.employment_contract_versions (tenant_id, contract_id, version_no, snapshot_json, change_summary, created_by_user_id)
  SELECT p_tenant_id, c.id, v_ver, to_jsonb(c.*), 'Draft versi ' || v_ver, v_ctx.user_id
  FROM public.employment_contracts c WHERE c.id = v_id;

  RETURN jsonb_build_object('contract_id', v_id, 'version_no', v_ver);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_contract_transition_and_approve_v1(
  p_tenant_id uuid,
  p_contract_id uuid,
  p_target_status text,
  p_decision text DEFAULT 'SUBMITTED',
  p_step_role text DEFAULT 'HR_REVIEW',
  p_notes text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_c public.employment_contracts%ROWTYPE;
  v_target text := upper(trim(COALESCE(p_target_status, '')));
  v_dec text := upper(trim(COALESCE(p_decision, 'SUBMITTED')));
  v_role text := upper(trim(COALESCE(p_step_role, 'HR_REVIEW')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  SELECT * INTO v_c FROM public.employment_contracts WHERE id = p_contract_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kontrak tidak ditemukan.'; END IF;
  -- Self-approval block!
  IF v_c.employee_id = v_ctx.employee_id AND v_dec = 'APPROVED' THEN
    RAISE EXCEPTION 'Karyawan tidak diperbolehkan menyetujui kontrak miliknya sendiri.';
  END IF;
  IF NOT v_ctx.can_manage_contracts THEN
    RAISE EXCEPTION 'Tidak memiliki otorisasi untuk memperbarui status kontrak.';
  END IF;
  IF v_target = 'ACTIVE' AND NOT v_ctx.can_approve_contracts THEN
    RAISE EXCEPTION 'Aktivasi kontrak memerlukan otorisasi manajemen/HR.';
  END IF;

  -- Note: Approving NEVER marks signature_status as SIGNED_VERIFIED automatically!
  UPDATE public.employment_contracts SET
    status = v_target,
    legal_reviewed_by = CASE WHEN v_role = 'LEGAL_COMPLIANCE' AND v_dec = 'APPROVED' THEN v_ctx.user_id ELSE legal_reviewed_by END,
    legal_reviewed_at = CASE WHEN v_role = 'LEGAL_COMPLIANCE' AND v_dec = 'APPROVED' THEN now() ELSE legal_reviewed_at END,
    updated_at = now()
  WHERE id = p_contract_id;

  INSERT INTO public.employment_contract_approvals (tenant_id, contract_id, step_role, approver_user_id, decision, notes)
  VALUES (p_tenant_id, p_contract_id, v_role, v_ctx.user_id, v_dec, COALESCE(trim(p_notes), ''));

  INSERT INTO public.document_access_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, metadata)
  VALUES (p_tenant_id, 'CONTRACT', p_contract_id, 'STATUS_' || v_target, v_ctx.user_id, jsonb_build_object('decision', v_dec));

  RETURN jsonb_build_object('ok', true, 'status', v_target);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_contract_create_amendment_v1(
  p_tenant_id uuid,
  p_contract_id uuid,
  p_amendment_number text,
  p_reason text,
  p_changed_clause text,
  p_previous_value text DEFAULT '',
  p_new_value text DEFAULT '',
  p_effective_date date DEFAULT CURRENT_DATE
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record; v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_contracts THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat membuat amandemen kontrak.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.employment_contracts WHERE id = p_contract_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Kontrak induk tidak ditemukan.';
  END IF;
  INSERT INTO public.employment_contract_amendments (
    tenant_id, contract_id, amendment_number, reason, changed_clause,
    previous_value, new_value, effective_date, created_by_user_id
  ) VALUES (
    p_tenant_id, p_contract_id, trim(p_amendment_number), trim(p_reason), trim(p_changed_clause),
    COALESCE(trim(p_previous_value), ''), COALESCE(trim(p_new_value), ''), p_effective_date, v_ctx.user_id
  ) RETURNING id INTO v_id;
  RETURN jsonb_build_object('amendment_id', v_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_contract_request_signature_v1(
  p_tenant_id uuid,
  p_contract_id uuid,
  p_signatory_name text,
  p_signatory_role text DEFAULT 'EMPLOYEE',
  p_provider_code text DEFAULT 'NOT_CONFIGURED'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record; v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_contracts THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat membuat permintaan tanda tangan.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.employment_contracts WHERE id = p_contract_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Kontrak tidak ditemukan.';
  END IF;
  -- NEVER simulates legally valid signatures: always starts as REQUESTED & is_legally_verified = false.
  INSERT INTO public.employment_contract_signatures (
    tenant_id, contract_id, provider_code, signatory_name, signatory_role,
    status, is_legally_verified, requested_by_user_id
  ) VALUES (
    p_tenant_id, p_contract_id, COALESCE(NULLIF(trim(p_provider_code), ''), 'NOT_CONFIGURED'),
    trim(p_signatory_name), upper(COALESCE(NULLIF(trim(p_signatory_role), ''), 'EMPLOYEE')),
    'REQUESTED', false, v_ctx.user_id
  ) RETURNING id INTO v_id;

  UPDATE public.employment_contracts SET
    status = 'PENDING_SIGNATURE', signature_status = 'REQUESTED', updated_at = now()
  WHERE id = p_contract_id;

  RETURN jsonb_build_object('signature_id', v_id, 'status', 'REQUESTED', 'is_legally_verified', false);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_contract_record_renewal_v1(
  p_tenant_id uuid,
  p_original_contract_id uuid,
  p_recommendation text,
  p_hr_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE v_ctx record; v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_contracts THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat mencatat usulan perpanjangan kontrak.';
  END IF;
  INSERT INTO public.employment_contract_renewal_history (
    tenant_id, original_contract_id, recommendation, hr_note, created_by_user_id
  ) VALUES (
    p_tenant_id, p_original_contract_id, upper(trim(p_recommendation)), COALESCE(trim(p_hr_note), ''), v_ctx.user_id
  ) RETURNING id INTO v_id;
  RETURN jsonb_build_object('renewal_id', v_id, 'auto_renewal_blocked', true);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_generate_from_template_v1(
  p_tenant_id uuid,
  p_template_id uuid,
  p_employee_id uuid,
  p_document_number text,
  p_effective_date date DEFAULT CURRENT_DATE,
  p_signatory_name text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_tpl public.employment_document_templates%ROWTYPE;
  v_emp record;
  v_comp text := '';
  v_rendered text;
  v_gen_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);
  IF NOT v_ctx.is_hr_admin THEN
    RAISE EXCEPTION 'Hanya HR Admin yang dapat membuat draf dokumen dari template.';
  END IF;
  SELECT * INTO v_tpl FROM public.employment_document_templates WHERE id = p_template_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Template tidak ditemukan.'; END IF;
  SELECT e.full_name, e.employee_number, COALESCE(p.name, '') AS pos_name, COALESCE(d.name, '') AS dept_name, e.join_date
  INTO v_emp
  FROM public.employees e
  LEFT JOIN public.positions p ON p.id = e.position_id
  LEFT JOIN public.departments d ON d.id = e.department_id
  WHERE e.id = p_employee_id AND e.tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Data karyawan tidak ditemukan.'; END IF;
  SELECT COALESCE(name, '') INTO v_comp FROM public.tenants WHERE id = p_tenant_id;

  v_rendered := v_tpl.template_body;
  v_rendered := replace(v_rendered, '{{employee_name}}', COALESCE(v_emp.full_name, ''));
  v_rendered := replace(v_rendered, '{{employee_number}}', COALESCE(v_emp.employee_number, ''));
  v_rendered := replace(v_rendered, '{{company_name}}', v_comp);
  v_rendered := replace(v_rendered, '{{position}}', v_emp.pos_name);
  v_rendered := replace(v_rendered, '{{department}}', v_emp.dept_name);
  v_rendered := replace(v_rendered, '{{start_date}}', COALESCE(v_emp.join_date::text, ''));

  INSERT INTO public.generated_employment_documents (
    tenant_id, template_id, template_version, employee_id, document_number,
    effective_date, signatory_name, private_storage_path, status,
    rendered_preview_text, created_by_user_id
  ) VALUES (
    p_tenant_id, v_tpl.id, v_tpl.version_number, p_employee_id, trim(p_document_number),
    p_effective_date, COALESCE(trim(p_signatory_name), 'Menunggu Penandatangan'),
    p_tenant_id::text || '/generated/' || replace(gen_random_uuid()::text, '-', '') || '.pdf',
    'DRAFT', v_rendered, v_ctx.user_id
  ) RETURNING id INTO v_gen_id;

  RETURN jsonb_build_object('generated_id', v_gen_id, 'status', 'DRAFT', 'preview', v_rendered);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_doc_bootstrap_v1(
  p_tenant_id uuid,
  p_search text DEFAULT '',
  p_status_filter text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_docs jsonb;
  v_contracts jsonb;
  v_cats jsonb;
  v_amendments jsonb;
  v_signatures jsonb;
  v_approvals jsonb;
  v_verifications jsonb;
  v_templates jsonb;
  v_retention jsonb;
  v_refs jsonb;
  v_employees jsonb;
  v_analytics jsonb;
  v_q text := lower(trim(COALESCE(p_search, '')));
  v_sf text := upper(trim(COALESCE(p_status_filter, '')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_doc_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*) INTO v_settings FROM public.document_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_settings := jsonb_build_object(
      'max_file_size_bytes', 10485760,
      'signed_url_ttl_seconds', 120,
      'default_reminder_days', jsonb_build_array(90, 60, 30, 14, 7, 0),
      'legal_review_required_for_pkwt', false,
      'signature_provider_code', 'NOT_CONFIGURED',
      'pkwt_max_months_advisory', 60,
      'auto_renewal_blocked', true,
      'auto_termination_blocked', true,
      'auto_payroll_comp_blocked', true
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id, 'code', c.code, 'name', c.name, 'is_sensitive', c.is_sensitive,
    'requires_expiry', c.requires_expiry, 'default_reminder_days', c.default_reminder_days,
    'is_mandatory_default', c.is_mandatory_default
  ) ORDER BY c.sort_order, c.name), '[]'::jsonb)
  INTO v_cats FROM public.document_categories c WHERE c.tenant_id = p_tenant_id AND c.is_active = true;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', d.id, 'owner_employee_id', d.owner_employee_id, 'category_id', d.category_id,
    'category_name', COALESCE(cat.name, ''), 'title', d.title, 'document_number', d.document_number,
    'description', d.description, 'mime_type', d.mime_type, 'original_filename', d.original_filename,
    'file_size_bytes', d.file_size_bytes, 'current_version_no', d.current_version_no,
    'status', d.status, 'verification_status', d.verification_status,
    'issued_date', d.issued_date, 'expiry_date', d.expiry_date,
    'legal_hold', d.legal_hold, 'legal_hold_reason', d.legal_hold_reason,
    'tags', to_jsonb(COALESCE(d.tags, ARRAY[]::text[]))
  ) ORDER BY d.updated_at DESC), '[]'::jsonb)
  INTO v_docs
  FROM public.employee_documents d
  LEFT JOIN public.document_categories cat ON cat.id = d.category_id
  WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false
    AND (v_ctx.is_hr_admin OR v_ctx.can_verify_docs OR d.owner_employee_id = v_ctx.employee_id OR d.owner_employee_id IS NULL)
    AND (v_q = '' OR lower(d.title || ' ' || d.document_number || ' ' || COALESCE(cat.name, '')) LIKE '%' || v_q || '%')
    AND (v_sf = '' OR d.verification_status = v_sf);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id, 'employee_id', c.employee_id, 'employee_name', COALESCE(e.full_name, ''),
    'contract_number', c.contract_number, 'category', c.category,
    'start_date', c.start_date, 'end_date', c.end_date, 'status', c.status,
    'position_title', c.position_title, 'location_label', c.location_label,
    'terms_summary', c.terms_summary, 'duration_months', c.duration_months,
    'probation_end_date', c.probation_end_date, 'pkwt_sequence_no', c.pkwt_sequence_no,
    'signature_status', c.signature_status, 'compensation_review_required', c.compensation_review_required,
    'legal_review_required', c.legal_review_required, 'auto_renewal_blocked', c.auto_renewal_blocked,
    'auto_termination_blocked', c.auto_termination_blocked, 'auto_payroll_comp_blocked', c.auto_payroll_comp_blocked
  ) ORDER BY c.updated_at DESC), '[]'::jsonb)
  INTO v_contracts
  FROM public.employment_contracts c
  LEFT JOIN public.employees e ON e.id = c.employee_id
  WHERE c.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_admin OR v_ctx.can_manage_contracts OR c.employee_id = v_ctx.employee_id)
    AND (v_q = '' OR lower(c.contract_number || ' ' || COALESCE(e.full_name, '') || ' ' || c.position_title) LIKE '%' || v_q || '%');

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', a.id, 'contract_id', a.contract_id, 'amendment_number', a.amendment_number,
    'reason', a.reason, 'changed_clause', a.changed_clause,
    'previous_value', a.previous_value, 'new_value', a.new_value,
    'effective_date', a.effective_date, 'approval_status', a.approval_status
  ) ORDER BY a.created_at DESC), '[]'::jsonb)
  INTO v_amendments
  FROM public.employment_contract_amendments a
  WHERE a.tenant_id = p_tenant_id AND public.fn_doc_can_access_contract(p_tenant_id, a.contract_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', s.id, 'contract_id', s.contract_id, 'provider_code', s.provider_code,
    'signatory_name', s.signatory_name, 'signatory_role', s.signatory_role,
    'status', s.status, 'is_legally_verified', s.is_legally_verified,
    'requested_at', s.requested_at, 'signed_at', s.signed_at
  ) ORDER BY s.requested_at DESC), '[]'::jsonb)
  INTO v_signatures
  FROM public.employment_contract_signatures s
  WHERE s.tenant_id = p_tenant_id AND public.fn_doc_can_access_contract(p_tenant_id, s.contract_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ap.id, 'contract_id', ap.contract_id, 'step_role', ap.step_role,
    'decision', ap.decision, 'notes', ap.notes, 'decided_at', ap.decided_at
  ) ORDER BY ap.decided_at DESC), '[]'::jsonb)
  INTO v_approvals
  FROM public.employment_contract_approvals ap
  WHERE ap.tenant_id = p_tenant_id AND public.fn_doc_can_access_contract(p_tenant_id, ap.contract_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', v.id, 'document_id', v.document_id, 'decision', v.decision,
    'notes', v.notes, 'created_at', v.created_at
  ) ORDER BY v.created_at DESC), '[]'::jsonb)
  INTO v_verifications
  FROM public.employee_document_verifications v
  WHERE v.tenant_id = p_tenant_id AND public.fn_doc_can_access_document(p_tenant_id, v.document_id);

  IF v_ctx.is_hr_admin THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', t.id, 'doc_type', t.doc_type, 'title', t.title, 'version_number', t.version_number,
      'status', t.status, 'is_legally_approved', t.is_legally_approved, 'legal_review_note', t.legal_review_note
    ) ORDER BY t.created_at DESC), '[]'::jsonb)
    INTO v_templates FROM public.employment_document_templates t WHERE t.tenant_id = p_tenant_id;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', rp.id, 'data_category', rp.data_category, 'retention_months', rp.retention_months,
      'strategy', rp.strategy, 'legal_basis', rp.legal_basis, 'has_legal_hold', rp.has_legal_hold
    )), '[]'::jsonb)
    INTO v_retention FROM public.retention_policies rp WHERE rp.tenant_id = p_tenant_id;

    SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
    INTO v_employees FROM public.employees e WHERE e.tenant_id = p_tenant_id;
  ELSE
    v_templates := '[]'::jsonb;
    v_retention := '[]'::jsonb;
    v_employees := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', rr.id, 'code', rr.code, 'title', rr.title, 'source_tier', rr.source_tier,
    'effective_date', rr.effective_date, 'version', rr.version
  ) ORDER BY rr.code), '[]'::jsonb)
  INTO v_refs FROM public.regulatory_references rr WHERE rr.tenant_id = p_tenant_id;

  SELECT jsonb_build_object(
    'total_documents', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'verified_documents', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND d.verification_status = 'VERIFIED' AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'pending_verification', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND d.verification_status IN ('PENDING', 'UNDER_REVIEW') AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'rejected_documents', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND d.verification_status IN ('REJECTED', 'REQUIRES_REVISION') AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'expiring_documents', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND d.expiry_date IS NOT NULL AND d.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + 30) AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'expired_documents', (SELECT count(*) FROM public.employee_documents d WHERE d.tenant_id = p_tenant_id AND d.is_deleted_soft = false AND d.expiry_date IS NOT NULL AND d.expiry_date < CURRENT_DATE AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR d.owner_employee_id = v_ctx.employee_id)),
    'active_contracts', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.status = 'ACTIVE' AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id)),
    'active_pkwt', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.status = 'ACTIVE' AND c.category = 'PKWT' AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id)),
    'active_pkwtt', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.status = 'ACTIVE' AND c.category = 'PKWTT' AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id)),
    'expiring_contracts', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.end_date IS NOT NULL AND c.end_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + 30) AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id)),
    'awaiting_approval_contracts', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.status IN ('PENDING_REVIEW', 'PENDING_APPROVAL') AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id)),
    'awaiting_signature_contracts', (SELECT count(*) FROM public.employment_contracts c WHERE c.tenant_id = p_tenant_id AND c.status = 'PENDING_SIGNATURE' AND (v_ctx.is_hr_admin OR v_ctx.is_manager OR c.employee_id = v_ctx.employee_id))
  ) INTO v_analytics;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'is_hr_admin', v_ctx.is_hr_admin,
      'is_manager', v_ctx.is_manager,
      'can_verify_docs', v_ctx.can_verify_docs,
      'can_manage_contracts', v_ctx.can_manage_contracts,
      'can_approve_contracts', v_ctx.can_approve_contracts,
      'can_manage_retention', v_ctx.can_manage_retention,
      'can_view_analytics', v_ctx.can_view_analytics
    ),
    'categories', v_cats,
    'documents', v_docs,
    'contracts', v_contracts,
    'amendments', v_amendments,
    'signatures', v_signatures,
    'approvals', v_approvals,
    'verifications', v_verifications,
    'templates', v_templates,
    'retention_policies', v_retention,
    'regulatory_references', v_refs,
    'employees', v_employees,
    'analytics', v_analytics
  );
END;
$$;

-- 12. Revoke PUBLIC / anon and Grant authenticated ONLY
DO $$
DECLARE
  fn_sig text;
BEGIN
  FOREACH fn_sig IN ARRAY ARRAY[
    'public.fn_doc_caller_context(uuid)',
    'public.fn_doc_can_access_document(uuid, uuid)',
    'public.fn_doc_can_access_contract(uuid, uuid)',
    'public.rpc_doc_upsert_settings_v1(uuid, bigint, integer, integer[], boolean, text, integer)',
    'public.rpc_doc_manage_category_v1(uuid, text, text, boolean, boolean, integer, boolean, text)',
    'public.rpc_doc_register_document_v1(uuid, uuid, uuid, uuid, text, text, text, text[], date, date, text, text, text, bigint, text, text)',
    'public.rpc_doc_verify_document_v1(uuid, uuid, text, text)',
    'public.rpc_doc_set_legal_hold_or_archive_v1(uuid, uuid, text, text)',
    'public.rpc_doc_log_access_v1(uuid, text, uuid, text)',
    'public.rpc_doc_process_expiration_reminders_v1(uuid)',
    'public.rpc_contract_upsert_v1(uuid, uuid, uuid, text, text, date, date, text, text, text, integer, date, integer, uuid, boolean, uuid)',
    'public.rpc_contract_transition_and_approve_v1(uuid, uuid, text, text, text, text)',
    'public.rpc_contract_create_amendment_v1(uuid, uuid, text, text, text, text, text, date)',
    'public.rpc_contract_request_signature_v1(uuid, uuid, text, text, text)',
    'public.rpc_contract_record_renewal_v1(uuid, uuid, text, text)',
    'public.rpc_doc_generate_from_template_v1(uuid, uuid, uuid, text, date, text)',
    'public.rpc_doc_bootstrap_v1(uuid, text, text)'
  ] LOOP
    EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC, anon', fn_sig);
    EXECUTE format('GRANT EXECUTE ON FUNCTION %s TO authenticated', fn_sig);
  END LOOP;
END $$;

-- 13. Private Storage Bucket `employee-documents-private` (public = false, 10 MB cap)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'employee-documents-private',
  'employee-documents-private',
  false,
  10485760,
  ARRAY[
    'application/pdf', 'image/png', 'image/jpeg', 'image/webp',
    'application/msword',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'text/plain'
  ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 10485760;

DROP POLICY IF EXISTS emp_docs_storage_select ON storage.objects;
CREATE POLICY emp_docs_storage_select ON storage.objects
FOR SELECT TO authenticated
USING (
  bucket_id = 'employee-documents-private'
  AND name NOT LIKE '%..%'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND (
        public.rpc_check_tenant_permission_v2(m.tenant_id, 'hr.document.view', NULL, NULL, NULL)
        OR split_part(name, '/', 2) = m.employee_id::text
      )
  )
);

DROP POLICY IF EXISTS emp_docs_storage_insert ON storage.objects;
CREATE POLICY emp_docs_storage_insert ON storage.objects
FOR INSERT TO authenticated
WITH CHECK (
  bucket_id = 'employee-documents-private'
  AND name NOT LIKE '%..%'
  AND name NOT LIKE '%\\%'
  AND name ~* '\.(pdf|png|jpg|jpeg|webp|doc|docx|xlsx|txt)$'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
  )
);

-- 14. Safe Realtime Publication (ONLY non-sensitive workflow status tables!)
DO $$
DECLARE
  tbl text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH tbl IN ARRAY ARRAY[
      'employee_documents',
      'employee_document_verifications',
      'employment_contracts',
      'employment_contract_approvals',
      'employment_contract_signatures',
      'employment_contract_amendments'
    ] LOOP
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = tbl
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
      END IF;
    END LOOP;
  END IF;
END $$;
