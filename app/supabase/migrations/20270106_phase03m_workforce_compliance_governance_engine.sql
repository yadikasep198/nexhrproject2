-- ============================================================================
-- NEXHR PHASE 03M — WORKFORCE COMPLIANCE & HR GOVERNANCE ENGINE
-- Migration #67
--
-- Design invariants:
-- 1. Non-destructively reuses existing governance & regulatory tables:
--    regulatory_sources, regulatory_versions, regulatory_change_events,
--    regulatory_impact_assessments, regulatory_obligations,
--    enterprise_policy_versions, audit_logs, notifications, employees,
--    departments, branches, memberships, roles, permissions, role_permissions.
-- 2. Private Supabase Storage bucket `compliance-evidence-private`
--    (public = false, 10 MB limit, MIME allowlist, 120s signed URL TTL).
-- 3. Strict RLS on all new tables: zero direct client mutations, zero anon.
-- 4. Compliance Officer permissions mapped to HR_MANAGER, TENANT_OWNER,
--    TENANT_ADMIN and configurable PBAC permissions (`compliance.*`).
-- 5. Deterministic Compliance Score calculated in SQL from real authorized
--    records: round((compliant / applicable) * 100, 1) excluding NOT_APPLICABLE.
-- 6. Cross-actor verification blocks self-verification of obligations and
--    self-closure of CAPA. Published policy versions & acknowledgments are immutable.
-- 7. No automatic legal-feed claim: regulatory change tracking is strictly
--    administratively managed (`is_auto_detected = false`).
-- ============================================================================

-- 1. Seed Configurable Phase 03M PBAC Permissions
INSERT INTO public.permissions (code, module, description, is_sensitive)
VALUES
  ('compliance.dashboard.view', 'compliance', 'Lihat dasbor kepatuhan ketenagakerjaan', false),
  ('compliance.obligation.view', 'compliance', 'Lihat daftar kewajiban kepatuhan HR', false),
  ('compliance.obligation.manage', 'compliance', 'Kelola kewajiban dan tenggat kepatuhan', false),
  ('compliance.obligation.verify', 'compliance', 'Verifikasi penyelesaian kewajiban kepatuhan', false),
  ('compliance.evidence.view', 'compliance', 'Akses bukti kepatuhan privat melalui signed URL', true),
  ('compliance.evidence.upload', 'compliance', 'Unggah bukti pendukung kepatuhan', true),
  ('compliance.policy.view', 'compliance', 'Lihat kebijakan HR perusahaan yang terbit', false),
  ('compliance.policy.manage', 'compliance', 'Buat draf dan revisi kebijakan HR perusahaan', false),
  ('compliance.policy.publish', 'compliance', 'Setujui dan terbitkan versi kebijakan HR', false),
  ('compliance.policy.acknowledge', 'compliance', 'Catat persetujuan / acknowledgement kebijakan HR', false),
  ('compliance.regulatory.manage', 'compliance', 'Kelola perubahan regulasi & dampak administratif', false),
  ('compliance.audit.view', 'compliance', 'Lihat jadwal, checklist, dan temuan audit kepatuhan', true),
  ('compliance.audit.manage', 'compliance', 'Kelola audit internal HR dan temuan audit', true),
  ('compliance.capa.manage', 'compliance', 'Kelola tindakan korektif dan preventif (CAPA)', false),
  ('compliance.report.export', 'compliance', 'Ekspor laporan kepatuhan CSV / PDF terotorisasi', true),
  ('compliance.alert.manage', 'compliance', 'Kelola notifikasi & eskalasi tenggat kepatuhan', false)
ON CONFLICT (code) DO NOTHING;

-- Backfill role_permissions for existing tenants without breaking custom role overrides
DO $$
DECLARE
  v_role record;
  v_perm text;
BEGIN
  FOR v_role IN
    SELECT r.id AS role_id, r.tenant_id, upper(r.code) AS role_code
    FROM public.roles r
    WHERE r.is_active = true
  LOOP
    FOR v_perm IN
      SELECT unnest(
        CASE v_role.role_code
          WHEN 'TENANT_OWNER' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.obligation.manage',
            'compliance.obligation.verify','compliance.evidence.view','compliance.evidence.upload',
            'compliance.policy.view','compliance.policy.manage','compliance.policy.publish',
            'compliance.policy.acknowledge','compliance.regulatory.manage','compliance.audit.view',
            'compliance.audit.manage','compliance.capa.manage','compliance.report.export','compliance.alert.manage'
          ]
          WHEN 'TENANT_ADMIN' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.obligation.manage',
            'compliance.obligation.verify','compliance.evidence.view','compliance.evidence.upload',
            'compliance.policy.view','compliance.policy.manage','compliance.policy.publish',
            'compliance.policy.acknowledge','compliance.regulatory.manage','compliance.audit.view',
            'compliance.audit.manage','compliance.capa.manage','compliance.report.export','compliance.alert.manage'
          ]
          WHEN 'HR_MANAGER' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.obligation.manage',
            'compliance.obligation.verify','compliance.evidence.view','compliance.evidence.upload',
            'compliance.policy.view','compliance.policy.manage','compliance.policy.publish',
            'compliance.policy.acknowledge','compliance.regulatory.manage','compliance.audit.view',
            'compliance.audit.manage','compliance.capa.manage','compliance.report.export','compliance.alert.manage'
          ]
          WHEN 'HR_ADMIN' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.obligation.manage',
            'compliance.evidence.view','compliance.evidence.upload','compliance.policy.view',
            'compliance.policy.manage','compliance.policy.acknowledge','compliance.regulatory.manage',
            'compliance.audit.view','compliance.capa.manage','compliance.report.export','compliance.alert.manage'
          ]
          WHEN 'DEPARTMENT_MANAGER' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.evidence.upload',
            'compliance.policy.view','compliance.policy.acknowledge','compliance.capa.manage'
          ]
          WHEN 'BRANCH_MANAGER' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.evidence.upload',
            'compliance.policy.view','compliance.policy.acknowledge','compliance.capa.manage'
          ]
          WHEN 'SUPERVISOR' THEN ARRAY[
            'compliance.dashboard.view','compliance.obligation.view','compliance.policy.view',
            'compliance.policy.acknowledge'
          ]
          ELSE ARRAY[
            'compliance.policy.view','compliance.policy.acknowledge'
          ]
        END
      )
    LOOP
      INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
      VALUES (v_role.tenant_id, v_role.role_id, v_perm)
      ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
    END LOOP;
  END LOOP;
END $$;

-- 2. Tenant Compliance Governance Settings
CREATE TABLE IF NOT EXISTS public.compliance_tenant_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE CASCADE,
  default_reminder_days integer[] NOT NULL DEFAULT ARRAY[60, 30, 14, 7, 0]::integer[],
  auto_escalate_overdue boolean NOT NULL DEFAULT true,
  max_evidence_size_bytes bigint NOT NULL DEFAULT 10485760 CHECK (max_evidence_size_bytes BETWEEN 1024 AND 10485760),
  signed_url_ttl_seconds integer NOT NULL DEFAULT 120 CHECK (signed_url_ttl_seconds BETWEEN 30 AND 120),
  require_dual_control_verification boolean NOT NULL DEFAULT true CHECK (require_dual_control_verification = true),
  score_methodology_version text NOT NULL DEFAULT 'APPLICABLE_RATIO_V1',
  updated_by uuid,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Compliance Obligation Registry & Immutable Status History
CREATE TABLE IF NOT EXISTS public.compliance_obligations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  regulatory_obligation_id uuid REFERENCES public.regulatory_obligations(id) ON DELETE SET NULL,
  regulatory_source_id uuid REFERENCES public.regulatory_sources(id) ON DELETE SET NULL,
  code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  domain_category text NOT NULL CHECK (domain_category IN (
    'EMPLOYMENT_AGREEMENT', 'PKWT_PKWTT', 'WORKING_HOURS_REST', 'OVERTIME',
    'LEAVE_ENTITLEMENT', 'MINIMUM_WAGE', 'THR', 'BPJS',
    'EMPLOYEE_REGISTRATION_DOCS', 'TERMINATION_SEVERANCE', 'K3_SAFETY',
    'MANDATORY_REPORTING', 'OTHER'
  )),
  legal_source_ref text NOT NULL DEFAULT '',
  scope_type text NOT NULL DEFAULT 'COMPANY' CHECK (scope_type IN ('COMPANY', 'DEPARTMENT', 'BRANCH', 'EMPLOYEE_GROUP')),
  department_id uuid REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid REFERENCES public.branches(id) ON DELETE SET NULL,
  assigned_employee_id uuid REFERENCES public.employees(id) ON DELETE SET NULL,
  recurrence text NOT NULL DEFAULT 'NONE' CHECK (recurrence IN ('NONE', 'MONTHLY', 'QUARTERLY', 'SEMI_ANNUAL', 'ANNUAL')),
  due_date date NOT NULL,
  reminder_days_before integer NOT NULL DEFAULT 14 CHECK (reminder_days_before BETWEEN 0 AND 180),
  status text NOT NULL DEFAULT 'NOT_STARTED' CHECK (status IN (
    'NOT_STARTED', 'IN_PROGRESS', 'PENDING_VERIFICATION',
    'COMPLIANT', 'NON_COMPLIANT', 'OVERDUE', 'NOT_APPLICABLE'
  )),
  severity text NOT NULL DEFAULT 'HIGH' CHECK (severity IN ('CRITICAL', 'MAJOR', 'MINOR', 'OBSERVATION', 'HIGH', 'MEDIUM', 'LOW')),
  verification_notes text NOT NULL DEFAULT '',
  verified_by_user_id uuid,
  verified_at timestamptz,
  escalated_at timestamptz,
  created_by_user_id uuid,
  updated_by_user_id uuid,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE INDEX IF NOT EXISTS idx_cmp_obligations_tenant_status_due
  ON public.compliance_obligations (tenant_id, status, due_date);
CREATE INDEX IF NOT EXISTS idx_cmp_obligations_tenant_dept_branch
  ON public.compliance_obligations (tenant_id, department_id, branch_id);

CREATE TABLE IF NOT EXISTS public.compliance_status_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  obligation_id uuid NOT NULL REFERENCES public.compliance_obligations(id) ON DELETE CASCADE,
  previous_status text,
  new_status text NOT NULL,
  notes text NOT NULL DEFAULT '',
  changed_by_user_id uuid NOT NULL,
  changed_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cmp_status_history_obligation
  ON public.compliance_status_history (tenant_id, obligation_id, changed_at DESC);

-- 4. Private Compliance Supporting Evidence
CREATE TABLE IF NOT EXISTS public.compliance_evidence (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL CHECK (entity_type IN ('OBLIGATION', 'AUDIT_FINDING', 'CAPA', 'POLICY')),
  entity_id uuid NOT NULL,
  title text NOT NULL,
  storage_bucket text NOT NULL DEFAULT 'compliance-evidence-private',
  storage_path text NOT NULL,
  original_filename text NOT NULL,
  mime_type text NOT NULL,
  file_size_bytes bigint NOT NULL CHECK (file_size_bytes BETWEEN 1 AND 10485760),
  sha256_checksum text NOT NULL DEFAULT '',
  uploaded_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cmp_evidence_entity
  ON public.compliance_evidence (tenant_id, entity_type, entity_id);

-- 5. Company HR Policies, Immutable Published Versions & Acknowledgments
CREATE TABLE IF NOT EXISTS public.hr_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  policy_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL CHECK (category IN (
    'EMPLOYMENT_TERMS', 'WORKING_HOURS_OVERTIME', 'LEAVE_ABSENCE', 'COMPENSATION_BENEFITS',
    'HEALTH_SAFETY_K3', 'CODE_OF_CONDUCT', 'DATA_PRIVACY_PDP', 'DISCIPLINARY', 'OTHER'
  )),
  audience_scope text NOT NULL DEFAULT 'ALL_EMPLOYEES' CHECK (audience_scope IN ('ALL_EMPLOYEES', 'DEPARTMENT', 'BRANCH', 'MANAGERS_ONLY')),
  department_id uuid REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid REFERENCES public.branches(id) ON DELETE SET NULL,
  owner_employee_id uuid REFERENCES public.employees(id) ON DELETE SET NULL,
  requires_acknowledgment boolean NOT NULL DEFAULT true,
  review_cycle_months integer NOT NULL DEFAULT 12 CHECK (review_cycle_months BETWEEN 1 AND 60),
  is_archived boolean NOT NULL DEFAULT false,
  created_by_user_id uuid,
  updated_by_user_id uuid,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, policy_code)
);

CREATE TABLE IF NOT EXISTS public.hr_policy_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  policy_id uuid NOT NULL REFERENCES public.hr_policies(id) ON DELETE CASCADE,
  enterprise_policy_version_id uuid REFERENCES public.enterprise_policy_versions(id) ON DELETE SET NULL,
  version_number integer NOT NULL CHECK (version_number >= 1),
  summary text NOT NULL DEFAULT '',
  content_body text NOT NULL,
  change_notes text NOT NULL DEFAULT '',
  effective_date date NOT NULL,
  expiration_date date,
  next_review_date date,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'PUBLISHED', 'SUPERSEDED', 'ARCHIVED')),
  authored_by_user_id uuid NOT NULL,
  approved_by_user_id uuid,
  published_by_user_id uuid,
  published_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (policy_id, version_number),
  CHECK (expiration_date IS NULL OR expiration_date >= effective_date)
);
CREATE INDEX IF NOT EXISTS idx_hr_policy_versions_lookup
  ON public.hr_policy_versions (tenant_id, policy_id, status, version_number DESC);

CREATE TABLE IF NOT EXISTS public.hr_policy_acknowledgments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  policy_id uuid NOT NULL REFERENCES public.hr_policies(id) ON DELETE CASCADE,
  policy_version_id uuid NOT NULL REFERENCES public.hr_policy_versions(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  user_id uuid NOT NULL,
  acknowledgment_note text NOT NULL DEFAULT '',
  acknowledged_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (policy_version_id, employee_id)
);
CREATE INDEX IF NOT EXISTS idx_hr_policy_ack_tenant_emp
  ON public.hr_policy_acknowledgments (tenant_id, employee_id, acknowledged_at DESC);

-- 6. Internal Compliance Audits, Checklists, Findings & CAPA
CREATE TABLE IF NOT EXISTS public.compliance_audits (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  audit_code text NOT NULL,
  title text NOT NULL,
  audit_type text NOT NULL DEFAULT 'INTERNAL_HR' CHECK (audit_type IN ('INTERNAL_HR', 'STATUTORY_PREP', 'THEMATIC_K3', 'CONTRACT_REVIEW')),
  scope_summary text NOT NULL DEFAULT '',
  department_id uuid REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid REFERENCES public.branches(id) ON DELETE SET NULL,
  lead_auditor_user_id uuid NOT NULL,
  scheduled_date date NOT NULL,
  completed_date date,
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'ARCHIVED')),
  summary_notes text NOT NULL DEFAULT '',
  created_by_user_id uuid,
  updated_by_user_id uuid,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, audit_code)
);

CREATE TABLE IF NOT EXISTS public.compliance_audit_checklists (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  audit_id uuid NOT NULL REFERENCES public.compliance_audits(id) ON DELETE CASCADE,
  obligation_id uuid REFERENCES public.compliance_obligations(id) ON DELETE SET NULL,
  item_title text NOT NULL,
  check_result text NOT NULL DEFAULT 'PENDING' CHECK (check_result IN ('PENDING', 'PASS', 'FAIL', 'NA')),
  notes text NOT NULL DEFAULT '',
  checked_by_user_id uuid,
  checked_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.compliance_audit_findings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  audit_id uuid NOT NULL REFERENCES public.compliance_audits(id) ON DELETE CASCADE,
  checklist_item_id uuid REFERENCES public.compliance_audit_checklists(id) ON DELETE SET NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  severity text NOT NULL DEFAULT 'MINOR' CHECK (severity IN ('CRITICAL', 'MAJOR', 'MINOR', 'OBSERVATION')),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'RESOLVED', 'VERIFIED_CLOSED')),
  owner_employee_id uuid REFERENCES public.employees(id) ON DELETE SET NULL,
  due_date date,
  resolution_notes text NOT NULL DEFAULT '',
  created_by_user_id uuid NOT NULL,
  closed_by_user_id uuid,
  closed_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cmp_findings_audit_status
  ON public.compliance_audit_findings (tenant_id, audit_id, severity, status);

CREATE TABLE IF NOT EXISTS public.compliance_corrective_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  finding_id uuid NOT NULL REFERENCES public.compliance_audit_findings(id) ON DELETE CASCADE,
  audit_id uuid NOT NULL REFERENCES public.compliance_audits(id) ON DELETE CASCADE,
  action_type text NOT NULL DEFAULT 'CORRECTIVE' CHECK (action_type IN ('CORRECTIVE', 'PREVENTIVE')),
  title text NOT NULL,
  action_plan text NOT NULL DEFAULT '',
  assigned_employee_id uuid REFERENCES public.employees(id) ON DELETE SET NULL,
  due_date date NOT NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'PENDING_VERIFICATION', 'CLOSED')),
  completion_notes text NOT NULL DEFAULT '',
  created_by_user_id uuid NOT NULL,
  verified_by_user_id uuid,
  verified_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cmp_capa_tenant_status_due
  ON public.compliance_corrective_actions (tenant_id, status, due_date);

-- 7. Compliance Alerts Bridged to Notifications
CREATE TABLE IF NOT EXISTS public.compliance_notifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  system_notification_id uuid REFERENCES public.notifications(id) ON DELETE SET NULL,
  alert_type text NOT NULL CHECK (alert_type IN (
    'OBLIGATION_DEADLINE', 'OBLIGATION_OVERDUE', 'DOCUMENT_EXPIRING',
    'POLICY_REVIEW_DUE', 'POLICY_APPROVAL_PENDING', 'AUDIT_FINDING_UNRESOLVED',
    'CAPA_OVERDUE', 'REGULATORY_CHANGE_ASSESSMENT'
  )),
  severity text NOT NULL DEFAULT 'MEDIUM' CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  reference_type text NOT NULL,
  reference_id uuid NOT NULL,
  recipient_user_id uuid,
  title text NOT NULL,
  message text NOT NULL,
  is_read boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_cmp_notifications_unread
  ON public.compliance_notifications (tenant_id, is_read, created_at DESC);

-- 8. Immutability & Governance Guard Triggers
CREATE OR REPLACE FUNCTION public.fn_cmp_prevent_immutable_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  RAISE EXCEPTION 'Catatan riwayat status kepatuhan dan persetujuan kebijakan bersifat permanen.';
END;
$$;

DROP TRIGGER IF EXISTS trg_cmp_status_history_immutable ON public.compliance_status_history;
CREATE TRIGGER trg_cmp_status_history_immutable
  BEFORE UPDATE OR DELETE ON public.compliance_status_history
  FOR EACH ROW EXECUTE FUNCTION public.fn_cmp_prevent_immutable_mutation();

DROP TRIGGER IF EXISTS trg_cmp_policy_ack_immutable ON public.hr_policy_acknowledgments;
CREATE TRIGGER trg_cmp_policy_ack_immutable
  BEFORE UPDATE OR DELETE ON public.hr_policy_acknowledgments
  FOR EACH ROW EXECUTE FUNCTION public.fn_cmp_prevent_immutable_mutation();

CREATE OR REPLACE FUNCTION public.fn_cmp_guard_published_policy()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.status IN ('PUBLISHED', 'SUPERSEDED') THEN
    RAISE EXCEPTION 'Versi kebijakan HR yang sudah terbit tidak dapat dihapus.';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.status IN ('PUBLISHED', 'SUPERSEDED') THEN
    IF NEW.content_body IS DISTINCT FROM OLD.content_body
       OR NEW.effective_date IS DISTINCT FROM OLD.effective_date
       OR NEW.version_number IS DISTINCT FROM OLD.version_number THEN
      RAISE EXCEPTION 'Isi versi kebijakan yang sudah terbit bersifat permanen; buat versi baru untuk revisi.';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_cmp_policy_version_immutable ON public.hr_policy_versions;
CREATE TRIGGER trg_cmp_policy_version_immutable
  BEFORE UPDATE OR DELETE ON public.hr_policy_versions
  FOR EACH ROW EXECUTE FUNCTION public.fn_cmp_guard_published_policy();

-- 9. Caller Context Helper (PBAC + Role Join + PLATFORM_SUPER_ADMIN Blocked)
CREATE OR REPLACE FUNCTION public.fn_cmp_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  user_id uuid,
  employee_id uuid,
  department_id uuid,
  branch_id uuid,
  role_code text,
  is_compliance_officer boolean,
  is_hr_staff boolean,
  is_manager boolean,
  can_view_dashboard boolean,
  can_manage_obligations boolean,
  can_verify_obligations boolean,
  can_manage_policies boolean,
  can_publish_policies boolean,
  can_manage_regulatory boolean,
  can_manage_audits boolean,
  can_manage_capa boolean,
  can_export_reports boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_mem record;
  v_officer boolean := false;
  v_hr boolean := false;
  v_mgr boolean := false;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan untuk mengakses Kepatuhan & Tata Kelola HR.';
  END IF;
  IF coalesce(auth.jwt() ->> 'role', '') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Platform Super Admin tidak diizinkan mengakses data kepatuhan tenant.';
  END IF;

  SELECT m.employee_id, e.department_id, e.branch_id, upper(COALESCE(r.code, '')) AS role_code
  INTO v_mem
  FROM public.memberships m
  LEFT JOIN public.roles r ON r.id = m.role_id
  LEFT JOIN public.employees e ON e.id = m.employee_id
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true
  LIMIT 1;
  IF NOT FOUND OR v_mem.role_code = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Akses tenant ditolak untuk modul Kepatuhan & Tata Kelola HR.';
  END IF;

  v_officer := v_mem.role_code IN ('HR_MANAGER', 'TENANT_OWNER', 'TENANT_ADMIN');
  v_hr := v_officer OR v_mem.role_code = 'HR_ADMIN';
  v_mgr := v_mem.role_code IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'SUPERVISOR');

  RETURN QUERY SELECT
    v_uid,
    v_mem.employee_id,
    v_mem.department_id,
    v_mem.branch_id,
    v_mem.role_code,
    v_officer,
    v_hr,
    v_mgr,
    (v_hr OR v_mgr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.dashboard.view', NULL, NULL, NULL)),
    (v_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.obligation.manage', NULL, NULL, NULL)),
    (v_officer OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.obligation.verify', NULL, NULL, NULL)),
    (v_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.policy.manage', NULL, NULL, NULL)),
    (v_officer OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.policy.publish', NULL, NULL, NULL)),
    (v_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.regulatory.manage', NULL, NULL, NULL)),
    (v_officer OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.audit.manage', NULL, NULL, NULL)),
    (v_hr OR v_mem.role_code IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER') OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.capa.manage', NULL, NULL, NULL)),
    (v_hr OR v_mem.role_code IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'FINANCE') OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.report.export', NULL, NULL, NULL));
END;
$$;

-- 10. Strict RLS on All Phase 03M Tables (zero direct client mutations, zero anon)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'compliance_tenant_settings', 'compliance_obligations', 'compliance_status_history',
    'compliance_evidence', 'hr_policies', 'hr_policy_versions', 'hr_policy_acknowledgments',
    'compliance_audits', 'compliance_audit_checklists', 'compliance_audit_findings',
    'compliance_corrective_actions', 'compliance_notifications'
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

DROP POLICY IF EXISTS cmp_settings_select ON public.compliance_tenant_settings;
CREATE POLICY cmp_settings_select ON public.compliance_tenant_settings FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_cmp_caller_context(compliance_tenant_settings.tenant_id)));

DROP POLICY IF EXISTS cmp_obligations_select ON public.compliance_obligations;
CREATE POLICY cmp_obligations_select ON public.compliance_obligations FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_obligations.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.can_manage_obligations
     OR (ctx.is_manager AND (
       compliance_obligations.scope_type = 'COMPANY'
       OR (ctx.department_id IS NOT NULL AND compliance_obligations.department_id = ctx.department_id)
       OR (ctx.branch_id IS NOT NULL AND compliance_obligations.branch_id = ctx.branch_id)
     ))
     OR (ctx.employee_id IS NOT NULL AND compliance_obligations.assigned_employee_id = ctx.employee_id)
));

DROP POLICY IF EXISTS cmp_status_hist_select ON public.compliance_status_history;
CREATE POLICY cmp_status_hist_select ON public.compliance_status_history FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_status_history.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_manager
));

DROP POLICY IF EXISTS cmp_evidence_select ON public.compliance_evidence;
CREATE POLICY cmp_evidence_select ON public.compliance_evidence FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_evidence.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_compliance_officer OR compliance_evidence.uploaded_by_user_id = ctx.user_id
));

DROP POLICY IF EXISTS cmp_policies_select ON public.hr_policies;
CREATE POLICY cmp_policies_select ON public.hr_policies FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(hr_policies.tenant_id) ctx
  WHERE ctx.is_hr_staff
     OR hr_policies.audience_scope = 'ALL_EMPLOYEES'
     OR (ctx.is_manager AND hr_policies.audience_scope = 'MANAGERS_ONLY')
     OR (ctx.department_id IS NOT NULL AND hr_policies.department_id = ctx.department_id)
     OR (ctx.branch_id IS NOT NULL AND hr_policies.branch_id = ctx.branch_id)
));

DROP POLICY IF EXISTS cmp_policy_versions_select ON public.hr_policy_versions;
CREATE POLICY cmp_policy_versions_select ON public.hr_policy_versions FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(hr_policy_versions.tenant_id) ctx
  WHERE ctx.is_hr_staff OR hr_policy_versions.status = 'PUBLISHED'
));

DROP POLICY IF EXISTS cmp_policy_acks_select ON public.hr_policy_acknowledgments;
CREATE POLICY cmp_policy_acks_select ON public.hr_policy_acknowledgments FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(hr_policy_acknowledgments.tenant_id) ctx
  WHERE ctx.is_hr_staff OR (ctx.employee_id IS NOT NULL AND hr_policy_acknowledgments.employee_id = ctx.employee_id)
));

DROP POLICY IF EXISTS cmp_audits_select ON public.compliance_audits;
CREATE POLICY cmp_audits_select ON public.compliance_audits FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_audits.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_compliance_officer OR ctx.can_manage_audits
     OR (ctx.is_manager AND ((ctx.department_id IS NOT NULL AND compliance_audits.department_id = ctx.department_id) OR (ctx.branch_id IS NOT NULL AND compliance_audits.branch_id = ctx.branch_id)))
));

DROP POLICY IF EXISTS cmp_checklists_select ON public.compliance_audit_checklists;
CREATE POLICY cmp_checklists_select ON public.compliance_audit_checklists FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_audit_checklists.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_compliance_officer OR ctx.can_manage_audits
));

DROP POLICY IF EXISTS cmp_findings_select ON public.compliance_audit_findings;
CREATE POLICY cmp_findings_select ON public.compliance_audit_findings FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_audit_findings.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_compliance_officer OR ctx.can_manage_audits
     OR (ctx.employee_id IS NOT NULL AND compliance_audit_findings.owner_employee_id = ctx.employee_id)
));

DROP POLICY IF EXISTS cmp_capa_select ON public.compliance_corrective_actions;
CREATE POLICY cmp_capa_select ON public.compliance_corrective_actions FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_corrective_actions.tenant_id) ctx
  WHERE ctx.is_hr_staff OR ctx.is_compliance_officer OR ctx.can_manage_capa
     OR (ctx.employee_id IS NOT NULL AND compliance_corrective_actions.assigned_employee_id = ctx.employee_id)
));

DROP POLICY IF EXISTS cmp_notifications_select ON public.compliance_notifications;
CREATE POLICY cmp_notifications_select ON public.compliance_notifications FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_cmp_caller_context(compliance_notifications.tenant_id) ctx
  WHERE ctx.is_hr_staff OR compliance_notifications.recipient_user_id = ctx.user_id OR compliance_notifications.recipient_user_id IS NULL
));

-- 11. Hardened SECURITY DEFINER RPCs
CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_settings_v1(
  p_tenant_id uuid,
  p_default_reminder_days integer[],
  p_auto_escalate_overdue boolean,
  p_max_evidence_size_bytes bigint,
  p_signed_url_ttl_seconds integer
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_max bigint := LEAST(GREATEST(COALESCE(p_max_evidence_size_bytes, 10485760), 1024), 10485760);
  v_ttl integer := LEAST(GREATEST(COALESCE(p_signed_url_ttl_seconds, 120), 30), 120);
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.is_compliance_officer THEN
    RAISE EXCEPTION 'Hanya Compliance Officer / HR Manager / Tenant Owner yang dapat mengubah kebijakan kepatuhan.';
  END IF;

  INSERT INTO public.compliance_tenant_settings (
    tenant_id, default_reminder_days, auto_escalate_overdue,
    max_evidence_size_bytes, signed_url_ttl_seconds, updated_by, updated_at
  ) VALUES (
    p_tenant_id, COALESCE(p_default_reminder_days, ARRAY[60, 30, 14, 7, 0]),
    COALESCE(p_auto_escalate_overdue, true), v_max, v_ttl, v_ctx.user_id, now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    default_reminder_days = EXCLUDED.default_reminder_days,
    auto_escalate_overdue = EXCLUDED.auto_escalate_overdue,
    max_evidence_size_bytes = EXCLUDED.max_evidence_size_bytes,
    signed_url_ttl_seconds = EXCLUDED.signed_url_ttl_seconds,
    updated_by = v_ctx.user_id,
    updated_at = now();

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_ctx.user_id, 'COMPLIANCE_SETTINGS_UPDATED', 'compliance_tenant_settings', p_tenant_id, jsonb_build_object('outcome', 'SUCCESS', 'reason', 'Pembaruan konfigurasi kepatuhan tenant'));

  RETURN jsonb_build_object('saved', true, 'max_evidence_size_bytes', v_max, 'signed_url_ttl_seconds', v_ttl);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_obligation_v1(
  p_tenant_id uuid,
  p_obligation_id uuid,
  p_code text,
  p_title text,
  p_description text,
  p_domain_category text,
  p_legal_source_ref text,
  p_regulatory_obligation_id uuid,
  p_regulatory_source_id uuid,
  p_scope_type text,
  p_department_id uuid,
  p_branch_id uuid,
  p_assigned_employee_id uuid,
  p_recurrence text,
  p_due_date date,
  p_reminder_days_before integer,
  p_severity text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_id uuid;
  v_code text := upper(trim(COALESCE(p_code, '')));
  v_title text := trim(COALESCE(p_title, ''));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_obligations THEN
    RAISE EXCEPTION 'Izin tidak mencukupi untuk mengelola kewajiban kepatuhan.';
  END IF;
  IF length(v_code) < 3 OR length(v_title) < 3 THEN
    RAISE EXCEPTION 'Kode dan judul kewajiban minimal 3 karakter.';
  END IF;
  IF p_due_date IS NULL THEN
    RAISE EXCEPTION 'Tenggat kepatuhan wajib diisi.';
  END IF;

  IF p_obligation_id IS NULL THEN
    INSERT INTO public.compliance_obligations (
      tenant_id, regulatory_obligation_id, regulatory_source_id, code, title, description,
      domain_category, legal_source_ref, scope_type, department_id, branch_id,
      assigned_employee_id, recurrence, due_date, reminder_days_before,
      status, severity, created_by_user_id, updated_by_user_id
    ) VALUES (
      p_tenant_id, p_regulatory_obligation_id, p_regulatory_source_id, v_code, v_title, COALESCE(trim(p_description), ''),
      p_domain_category, COALESCE(trim(p_legal_source_ref), ''), COALESCE(NULLIF(p_scope_type, ''), 'COMPANY'),
      p_department_id, p_branch_id, p_assigned_employee_id, COALESCE(NULLIF(p_recurrence, ''), 'NONE'),
      p_due_date, LEAST(GREATEST(COALESCE(p_reminder_days_before, 14), 0), 180),
      CASE WHEN p_due_date < current_date THEN 'OVERDUE' ELSE 'NOT_STARTED' END,
      COALESCE(NULLIF(p_severity, ''), 'HIGH'), v_ctx.user_id, v_ctx.user_id
    )
    RETURNING id INTO v_id;

    INSERT INTO public.compliance_status_history (tenant_id, obligation_id, previous_status, new_status, notes, changed_by_user_id)
    VALUES (p_tenant_id, v_id, NULL, CASE WHEN p_due_date < current_date THEN 'OVERDUE' ELSE 'NOT_STARTED' END, 'Registrasi kewajiban baru', v_ctx.user_id);
  ELSE
    UPDATE public.compliance_obligations
    SET code = v_code,
        title = v_title,
        description = COALESCE(trim(p_description), ''),
        domain_category = p_domain_category,
        legal_source_ref = COALESCE(trim(p_legal_source_ref), ''),
        regulatory_obligation_id = p_regulatory_obligation_id,
        regulatory_source_id = p_regulatory_source_id,
        scope_type = COALESCE(NULLIF(p_scope_type, ''), 'COMPANY'),
        department_id = p_department_id,
        branch_id = p_branch_id,
        assigned_employee_id = p_assigned_employee_id,
        recurrence = COALESCE(NULLIF(p_recurrence, ''), 'NONE'),
        due_date = p_due_date,
        reminder_days_before = LEAST(GREATEST(COALESCE(p_reminder_days_before, 14), 0), 180),
        severity = COALESCE(NULLIF(p_severity, ''), 'HIGH'),
        updated_by_user_id = v_ctx.user_id,
        updated_at = now()
    WHERE id = p_obligation_id AND tenant_id = p_tenant_id
    RETURNING id INTO v_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Kewajiban kepatuhan tidak ditemukan pada tenant.';
    END IF;
  END IF;

  RETURN jsonb_build_object('obligation_id', v_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_update_obligation_status_v1(
  p_tenant_id uuid,
  p_obligation_id uuid,
  p_target_status text,
  p_notes text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ob public.compliance_obligations%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  SELECT * INTO v_ob FROM public.compliance_obligations
  WHERE id = p_obligation_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Kewajiban tidak ditemukan.';
  END IF;

  IF p_target_status IN ('COMPLIANT', 'NON_COMPLIANT') THEN
    IF NOT v_ctx.can_verify_obligations THEN
      RAISE EXCEPTION 'Hanya Compliance Officer / HR Manager yang berhak memverifikasi status akhir.';
    END IF;
    IF v_ob.assigned_employee_id IS NOT NULL AND v_ctx.employee_id IS NOT NULL AND v_ob.assigned_employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Penanggung jawab tidak diizinkan memverifikasi kepatuhan kewajibannya sendiri.';
    END IF;
  ELSE
    IF NOT (v_ctx.can_manage_obligations OR (v_ctx.employee_id IS NOT NULL AND v_ob.assigned_employee_id = v_ctx.employee_id)) THEN
      RAISE EXCEPTION 'Izin tidak mencukupi untuk memperbarui progres kewajiban.';
    END IF;
  END IF;

  UPDATE public.compliance_obligations
  SET status = p_target_status,
      verification_notes = CASE WHEN length(trim(COALESCE(p_notes, ''))) > 0 THEN trim(p_notes) ELSE verification_notes END,
      verified_by_user_id = CASE WHEN p_target_status IN ('COMPLIANT', 'NON_COMPLIANT') THEN v_ctx.user_id ELSE verified_by_user_id END,
      verified_at = CASE WHEN p_target_status IN ('COMPLIANT', 'NON_COMPLIANT') THEN now() ELSE verified_at END,
      updated_by_user_id = v_ctx.user_id,
      updated_at = now()
  WHERE id = p_obligation_id;

  INSERT INTO public.compliance_status_history (tenant_id, obligation_id, previous_status, new_status, notes, changed_by_user_id)
  VALUES (p_tenant_id, p_obligation_id, v_ob.status, p_target_status, COALESCE(trim(p_notes), ''), v_ctx.user_id);

  RETURN jsonb_build_object('obligation_id', p_obligation_id, 'status', p_target_status);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_register_evidence_v1(
  p_tenant_id uuid,
  p_entity_type text,
  p_entity_id uuid,
  p_title text,
  p_storage_path text,
  p_original_filename text,
  p_mime_type text,
  p_file_size_bytes bigint,
  p_sha256_checksum text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT (v_ctx.can_manage_obligations OR v_ctx.can_manage_audits OR v_ctx.can_manage_capa) THEN
    RAISE EXCEPTION 'Izin unggah bukti kepatuhan ditolak.';
  END IF;
  IF p_file_size_bytes IS NULL OR p_file_size_bytes <= 0 OR p_file_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Ukuran bukti harus antara 1 byte hingga 10 MB.';
  END IF;
  IF p_storage_path LIKE '%..%' OR split_part(p_storage_path, '/', 1) <> p_tenant_id::text THEN
    RAISE EXCEPTION 'Path storage bukti kepatuhan tidak valid.';
  END IF;

  INSERT INTO public.compliance_evidence (
    tenant_id, entity_type, entity_id, title, storage_bucket, storage_path,
    original_filename, mime_type, file_size_bytes, sha256_checksum, uploaded_by_user_id
  ) VALUES (
    p_tenant_id, upper(p_entity_type), p_entity_id, COALESCE(NULLIF(trim(p_title), ''), p_original_filename),
    'compliance-evidence-private', p_storage_path, p_original_filename, lower(p_mime_type),
    p_file_size_bytes, COALESCE(trim(p_sha256_checksum), ''), v_ctx.user_id
  )
  RETURNING id INTO v_id;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_ctx.user_id, 'COMPLIANCE_EVIDENCE_REGISTERED', 'compliance_evidence', v_id, jsonb_build_object('outcome', 'SUCCESS', 'reason', 'Registrasi metadata bukti privat'));

  RETURN jsonb_build_object('evidence_id', v_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_log_evidence_access_v1(
  p_tenant_id uuid,
  p_evidence_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ev public.compliance_evidence%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT (v_ctx.is_hr_staff OR v_ctx.is_compliance_officer OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'compliance.evidence.view', NULL, NULL, NULL)) THEN
    RAISE EXCEPTION 'Akses bukti kepatuhan privat ditolak.';
  END IF;

  SELECT * INTO v_ev FROM public.compliance_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Bukti kepatuhan tidak ditemukan.';
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_ctx.user_id, 'COMPLIANCE_EVIDENCE_SIGNED_DOWNLOAD', 'compliance_evidence', p_evidence_id, jsonb_build_object('outcome', 'SUCCESS', 'reason', 'Permintaan signed URL 120 detik'));

  RETURN jsonb_build_object('evidence_id', v_ev.id, 'storage_bucket', v_ev.storage_bucket, 'storage_path', v_ev.storage_path);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_policy_v1(
  p_tenant_id uuid,
  p_policy_id uuid,
  p_policy_code text,
  p_title text,
  p_category text,
  p_audience_scope text,
  p_department_id uuid,
  p_branch_id uuid,
  p_requires_acknowledgment boolean,
  p_review_cycle_months integer,
  p_summary text,
  p_content_body text,
  p_change_notes text,
  p_effective_date date,
  p_expiration_date date
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_pol_id uuid := p_policy_id;
  v_ver_id uuid;
  v_next_ver integer;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_policies THEN
    RAISE EXCEPTION 'Izin pengelolaan kebijakan HR ditolak.';
  END IF;
  IF length(trim(COALESCE(p_title, ''))) < 3 OR length(trim(COALESCE(p_content_body, ''))) < 10 THEN
    RAISE EXCEPTION 'Judul dan isi kebijakan HR wajib diisi lengkap.';
  END IF;

  IF v_pol_id IS NULL THEN
    INSERT INTO public.hr_policies (
      tenant_id, policy_code, title, category, audience_scope,
      department_id, branch_id, owner_employee_id, requires_acknowledgment,
      review_cycle_months, created_by_user_id, updated_by_user_id
    ) VALUES (
      p_tenant_id, upper(trim(p_policy_code)), trim(p_title), p_category,
      COALESCE(NULLIF(p_audience_scope, ''), 'ALL_EMPLOYEES'), p_department_id, p_branch_id,
      v_ctx.employee_id, COALESCE(p_requires_acknowledgment, true),
      LEAST(GREATEST(COALESCE(p_review_cycle_months, 12), 1), 60), v_ctx.user_id, v_ctx.user_id
    )
    RETURNING id INTO v_pol_id;
  ELSE
    UPDATE public.hr_policies
    SET title = trim(p_title),
        category = p_category,
        audience_scope = COALESCE(NULLIF(p_audience_scope, ''), 'ALL_EMPLOYEES'),
        department_id = p_department_id,
        branch_id = p_branch_id,
        requires_acknowledgment = COALESCE(p_requires_acknowledgment, true),
        review_cycle_months = LEAST(GREATEST(COALESCE(p_review_cycle_months, 12), 1), 60),
        updated_by_user_id = v_ctx.user_id,
        updated_at = now()
    WHERE id = v_pol_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Kebijakan HR tidak ditemukan.';
    END IF;
  END IF;

  SELECT COALESCE(MAX(version_number), 0) + 1 INTO v_next_ver
  FROM public.hr_policy_versions WHERE policy_id = v_pol_id;

  INSERT INTO public.hr_policy_versions (
    tenant_id, policy_id, version_number, summary, content_body, change_notes,
    effective_date, expiration_date, next_review_date, status, authored_by_user_id
  ) VALUES (
    p_tenant_id, v_pol_id, v_next_ver, COALESCE(trim(p_summary), ''), trim(p_content_body),
    COALESCE(trim(p_change_notes), 'Draf versi baru'), COALESCE(p_effective_date, current_date),
    p_expiration_date,
    (COALESCE(p_effective_date, current_date) + make_interval(months => LEAST(GREATEST(COALESCE(p_review_cycle_months, 12), 1), 60)))::date,
    'DRAFT', v_ctx.user_id
  )
  RETURNING id INTO v_ver_id;

  RETURN jsonb_build_object('policy_id', v_pol_id, 'version_id', v_ver_id, 'version_number', v_next_ver);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_publish_policy_v1(
  p_tenant_id uuid,
  p_version_id uuid,
  p_target_status text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ver public.hr_policy_versions%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  SELECT * INTO v_ver FROM public.hr_policy_versions
  WHERE id = p_version_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Versi kebijakan tidak ditemukan.';
  END IF;

  IF p_target_status = 'PENDING_APPROVAL' THEN
    IF NOT v_ctx.can_manage_policies THEN
      RAISE EXCEPTION 'Izin pengajuan persetujuan kebijakan ditolak.';
    END IF;
    UPDATE public.hr_policy_versions SET status = 'PENDING_APPROVAL' WHERE id = p_version_id;
  ELSIF p_target_status = 'PUBLISHED' THEN
    IF NOT v_ctx.can_publish_policies THEN
      RAISE EXCEPTION 'Hanya Compliance Officer / HR Manager / Tenant Owner yang dapat menerbitkan kebijakan.';
    END IF;
    UPDATE public.hr_policy_versions
    SET status = 'SUPERSEDED'
    WHERE policy_id = v_ver.policy_id AND tenant_id = p_tenant_id AND status = 'PUBLISHED' AND id <> p_version_id;

    UPDATE public.hr_policy_versions
    SET status = 'PUBLISHED',
        approved_by_user_id = v_ctx.user_id,
        published_by_user_id = v_ctx.user_id,
        published_at = now()
    WHERE id = p_version_id;
  ELSE
    RAISE EXCEPTION 'Target status kebijakan tidak valid: %', p_target_status;
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_ctx.user_id, 'HR_POLICY_' || p_target_status, 'hr_policy_versions', p_version_id, jsonb_build_object('outcome', 'SUCCESS', 'reason', 'Perubahan siklus publikasi kebijakan HR'));

  RETURN jsonb_build_object('version_id', p_version_id, 'status', p_target_status);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_acknowledge_policy_v1(
  p_tenant_id uuid,
  p_version_id uuid,
  p_note text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ver public.hr_policy_versions%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF v_ctx.employee_id IS NULL THEN
    RAISE EXCEPTION 'Akun tidak terhubung dengan profil karyawan untuk mencatat persetujuan kebijakan.';
  END IF;
  SELECT * INTO v_ver FROM public.hr_policy_versions
  WHERE id = p_version_id AND tenant_id = p_tenant_id;
  IF NOT FOUND OR v_ver.status <> 'PUBLISHED' THEN
    RAISE EXCEPTION 'Hanya versi kebijakan berstatus Terbit (PUBLISHED) yang dapat disetujui.';
  END IF;

  INSERT INTO public.hr_policy_acknowledgments (
    tenant_id, policy_id, policy_version_id, employee_id, user_id, acknowledgment_note
  ) VALUES (
    p_tenant_id, v_ver.policy_id, v_ver.id, v_ctx.employee_id, v_ctx.user_id, COALESCE(trim(p_note), '')
  )
  ON CONFLICT (policy_version_id, employee_id) DO NOTHING;

  RETURN jsonb_build_object('acknowledged', true, 'policy_version_id', v_ver.id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_register_regulatory_change_v1(
  p_tenant_id uuid,
  p_regulation_number text,
  p_title text,
  p_issuing_institution text,
  p_category text,
  p_publication_date date,
  p_effective_date date,
  p_change_summary text,
  p_affected_process text,
  p_target_module text,
  p_impact_note text,
  p_recommended_action text,
  p_due_date date
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_source_id uuid;
  v_impact_id uuid;
  v_reg_num text := trim(COALESCE(p_regulation_number, ''));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_regulatory THEN
    RAISE EXCEPTION 'Izin pengelolaan perubahan regulasi ditolak.';
  END IF;
  IF length(v_reg_num) < 3 OR length(trim(COALESCE(p_title, ''))) < 3 THEN
    RAISE EXCEPTION 'Nomor dan judul regulasi wajib diisi.';
  END IF;

  SELECT id INTO v_source_id FROM public.regulatory_sources WHERE regulation_number = v_reg_num LIMIT 1;
  IF v_source_id IS NULL THEN
    INSERT INTO public.regulatory_sources (
      regulation_number, title, issuing_institution, category,
      publication_date, effective_date, current_status, version_label,
      verification_status, monitoring_mode, reviewer_name
    ) VALUES (
      v_reg_num, trim(p_title), COALESCE(NULLIF(trim(p_issuing_institution), ''), 'Pemerintah RI / Kemnaker'),
      COALESCE(NULLIF(trim(p_category), ''), 'KETENAGAKERJAAN'), p_publication_date, COALESCE(p_effective_date, current_date),
      'ACTIVE', 'v1.0', 'MANUALLY_REVIEWED', 'MANUAL_ONLY', v_ctx.role_code
    )
    RETURNING id INTO v_source_id;
  END IF;

  INSERT INTO public.regulatory_change_events (
    source_id, change_summary, detection_source, is_auto_detected, requires_review
  ) VALUES (
    v_source_id, COALESCE(NULLIF(trim(p_change_summary), ''), trim(p_title)),
    'MANUAL_TENANT_ADMIN_ENTRY', false, true
  );

  INSERT INTO public.regulatory_impact_assessments (
    tenant_id, source_id, affected_business_process, target_module,
    potential_discrepancy, required_review_note, recommended_action,
    responsible_role, due_date, status
  ) VALUES (
    p_tenant_id, v_source_id, COALESCE(NULLIF(trim(p_affected_process), ''), 'Operasional HR'),
    COALESCE(NULLIF(trim(p_target_module), ''), 'HR'),
    COALESCE(trim(p_change_summary), ''), COALESCE(trim(p_impact_note), ''),
    COALESCE(trim(p_recommended_action), ''), 'HR_MANAGER', p_due_date, 'PERLU_DITINJAU'
  )
  RETURNING id INTO v_impact_id;

  RETURN jsonb_build_object('source_id', v_source_id, 'impact_id', v_impact_id, 'is_auto_detected', false);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_regulatory_impact_v1(
  p_tenant_id uuid,
  p_impact_id uuid,
  p_status text,
  p_review_note text,
  p_recommended_action text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_regulatory THEN
    RAISE EXCEPTION 'Izin pembaruan penilaian dampak regulasi ditolak.';
  END IF;
  IF p_status = 'SELESAI_DIVERIFIKASI' AND NOT v_ctx.is_compliance_officer THEN
    RAISE EXCEPTION 'Hanya Compliance Officer / HR Manager yang dapat menandai regulasi selesai diverifikasi.';
  END IF;

  UPDATE public.regulatory_impact_assessments
  SET status = p_status,
      required_review_note = CASE WHEN length(trim(COALESCE(p_review_note, ''))) > 0 THEN trim(p_review_note) ELSE required_review_note END,
      recommended_action = CASE WHEN length(trim(COALESCE(p_recommended_action, ''))) > 0 THEN trim(p_recommended_action) ELSE recommended_action END,
      has_sufficient_evidence = (p_status = 'SELESAI_DIVERIFIKASI'),
      updated_at = now()
  WHERE id = p_impact_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Penilaian dampak regulasi tidak ditemukan.';
  END IF;

  RETURN jsonb_build_object('impact_id', p_impact_id, 'status', p_status);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_audit_v1(
  p_tenant_id uuid,
  p_audit_id uuid,
  p_audit_code text,
  p_title text,
  p_audit_type text,
  p_scope_summary text,
  p_department_id uuid,
  p_branch_id uuid,
  p_scheduled_date date,
  p_status text,
  p_summary_notes text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_audits THEN
    RAISE EXCEPTION 'Izin pengelolaan audit kepatuhan ditolak.';
  END IF;

  IF p_audit_id IS NULL THEN
    INSERT INTO public.compliance_audits (
      tenant_id, audit_code, title, audit_type, scope_summary, department_id, branch_id,
      lead_auditor_user_id, scheduled_date, status, summary_notes, created_by_user_id, updated_by_user_id
    ) VALUES (
      p_tenant_id, upper(trim(p_audit_code)), trim(p_title), COALESCE(NULLIF(p_audit_type, ''), 'INTERNAL_HR'),
      COALESCE(trim(p_scope_summary), ''), p_department_id, p_branch_id, v_ctx.user_id,
      COALESCE(p_scheduled_date, current_date), COALESCE(NULLIF(p_status, ''), 'PLANNED'),
      COALESCE(trim(p_summary_notes), ''), v_ctx.user_id, v_ctx.user_id
    )
    RETURNING id INTO v_id;
  ELSE
    UPDATE public.compliance_audits
    SET title = trim(p_title),
        scope_summary = COALESCE(trim(p_scope_summary), ''),
        status = COALESCE(NULLIF(p_status, ''), status),
        completed_date = CASE WHEN p_status = 'COMPLETED' THEN current_date ELSE completed_date END,
        summary_notes = COALESCE(trim(p_summary_notes), summary_notes),
        updated_by_user_id = v_ctx.user_id,
        updated_at = now()
    WHERE id = p_audit_id AND tenant_id = p_tenant_id
    RETURNING id INTO v_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Audit tidak ditemukan.';
    END IF;
  END IF;

  RETURN jsonb_build_object('audit_id', v_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_upsert_finding_v1(
  p_tenant_id uuid,
  p_audit_id uuid,
  p_title text,
  p_description text,
  p_severity text,
  p_owner_employee_id uuid,
  p_due_date date,
  p_capa_title text,
  p_capa_action_plan text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_finding_id uuid;
  v_capa_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_audits THEN
    RAISE EXCEPTION 'Izin pencatatan temuan audit ditolak.';
  END IF;

  INSERT INTO public.compliance_audit_findings (
    tenant_id, audit_id, title, description, severity, status,
    owner_employee_id, due_date, created_by_user_id
  ) VALUES (
    p_tenant_id, p_audit_id, trim(p_title), COALESCE(trim(p_description), ''),
    COALESCE(NULLIF(p_severity, ''), 'MINOR'), 'OPEN', p_owner_employee_id, p_due_date, v_ctx.user_id
  )
  RETURNING id INTO v_finding_id;

  IF length(trim(COALESCE(p_capa_title, ''))) >= 3 THEN
    INSERT INTO public.compliance_corrective_actions (
      tenant_id, finding_id, audit_id, action_type, title, action_plan,
      assigned_employee_id, due_date, status, created_by_user_id
    ) VALUES (
      p_tenant_id, v_finding_id, p_audit_id, 'CORRECTIVE', trim(p_capa_title),
      COALESCE(trim(p_capa_action_plan), ''), p_owner_employee_id,
      COALESCE(p_due_date, current_date + 14), 'OPEN', v_ctx.user_id
    )
    RETURNING id INTO v_capa_id;
  END IF;

  RETURN jsonb_build_object('finding_id', v_finding_id, 'capa_id', v_capa_id);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_transition_capa_v1(
  p_tenant_id uuid,
  p_capa_id uuid,
  p_target_status text,
  p_notes text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_capa public.compliance_corrective_actions%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  SELECT * INTO v_capa FROM public.compliance_corrective_actions
  WHERE id = p_capa_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'CAPA kepatuhan tidak ditemukan.';
  END IF;

  IF p_target_status = 'CLOSED' THEN
    IF NOT v_ctx.is_compliance_officer THEN
      RAISE EXCEPTION 'Hanya Compliance Officer / HR Manager yang berhak menutup CAPA.';
    END IF;
    IF v_capa.assigned_employee_id IS NOT NULL AND v_ctx.employee_id IS NOT NULL AND v_capa.assigned_employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Pelaksana CAPA tidak diperbolehkan menutup CAPA miliknya sendiri.';
    END IF;
  ELSIF NOT (v_ctx.can_manage_capa OR (v_ctx.employee_id IS NOT NULL AND v_capa.assigned_employee_id = v_ctx.employee_id)) THEN
    RAISE EXCEPTION 'Izin transisi CAPA ditolak.';
  END IF;

  UPDATE public.compliance_corrective_actions
  SET status = p_target_status,
      completion_notes = CASE WHEN length(trim(COALESCE(p_notes, ''))) > 0 THEN trim(p_notes) ELSE completion_notes END,
      verified_by_user_id = CASE WHEN p_target_status = 'CLOSED' THEN v_ctx.user_id ELSE verified_by_user_id END,
      verified_at = CASE WHEN p_target_status = 'CLOSED' THEN now() ELSE verified_at END,
      updated_at = now()
  WHERE id = p_capa_id;

  IF p_target_status = 'CLOSED' THEN
    UPDATE public.compliance_audit_findings
    SET status = 'VERIFIED_CLOSED',
        closed_by_user_id = v_ctx.user_id,
        closed_at = now(),
        updated_at = now()
    WHERE id = v_capa.finding_id AND tenant_id = p_tenant_id;
  END IF;

  RETURN jsonb_build_object('capa_id', p_capa_id, 'status', p_target_status);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_process_alerts_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ob record;
  v_capa record;
  v_pol record;
  v_cnt integer := 0;
  v_notif_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT (v_ctx.is_hr_staff OR v_ctx.is_compliance_officer) THEN
    RAISE EXCEPTION 'Hanya HR / Compliance Officer yang dapat memproses notifikasi kepatuhan.';
  END IF;

  -- Mark overdue obligations deterministically
  UPDATE public.compliance_obligations
  SET status = 'OVERDUE', escalated_at = now(), updated_at = now()
  WHERE tenant_id = p_tenant_id
    AND due_date < current_date
    AND status IN ('NOT_STARTED', 'IN_PROGRESS', 'PENDING_VERIFICATION');

  FOR v_ob IN
    SELECT o.id, o.title, o.due_date, o.status, o.assigned_employee_id, e.auth_user_id AS assignee_uid
    FROM public.compliance_obligations o
    LEFT JOIN public.employees e ON e.id = o.assigned_employee_id
    WHERE o.tenant_id = p_tenant_id
      AND o.status NOT IN ('COMPLIANT', 'NOT_APPLICABLE')
      AND o.due_date <= current_date + o.reminder_days_before
  LOOP
    IF NOT EXISTS (
      SELECT 1 FROM public.compliance_notifications cn
      WHERE cn.tenant_id = p_tenant_id AND cn.reference_id = v_ob.id AND cn.is_read = false
        AND cn.alert_type IN ('OBLIGATION_OVERDUE', 'OBLIGATION_DEADLINE')
    ) THEN
      v_notif_id := NULL;
      IF v_ob.assigned_employee_id IS NOT NULL THEN
        INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, status, title, body, target_type, target_ref_id)
        VALUES (
          p_tenant_id, v_ob.assigned_employee_id, 'COMPLIANCE', 'UNREAD',
          CASE WHEN v_ob.due_date < current_date THEN 'Kewajiban Kepatuhan Terlambat' ELSE 'Tenggat Kepatuhan Mendekat' END,
          v_ob.title || ' (Tenggat: ' || v_ob.due_date::text || ')',
          'COMPLIANCE_OBLIGATION', v_ob.id::text
        ) RETURNING id INTO v_notif_id;
      END IF;
      INSERT INTO public.compliance_notifications (
        tenant_id, system_notification_id, alert_type, severity, reference_type, reference_id, recipient_user_id, title, message
      ) VALUES (
        p_tenant_id, v_notif_id,
        CASE WHEN v_ob.due_date < current_date THEN 'OBLIGATION_OVERDUE' ELSE 'OBLIGATION_DEADLINE' END,
        CASE WHEN v_ob.due_date < current_date THEN 'CRITICAL' ELSE 'HIGH' END,
        'OBLIGATION', v_ob.id, v_ob.assignee_uid,
        v_ob.title, 'Tenggat kepatuhan: ' || v_ob.due_date::text
      );
      v_cnt := v_cnt + 1;
    END IF;
  END LOOP;

  FOR v_capa IN
    SELECT c.id, c.title, c.due_date, e.auth_user_id AS assignee_uid
    FROM public.compliance_corrective_actions c
    LEFT JOIN public.employees e ON e.id = c.assigned_employee_id
    WHERE c.tenant_id = p_tenant_id AND c.status <> 'CLOSED' AND c.due_date < current_date
  LOOP
    IF NOT EXISTS (
      SELECT 1 FROM public.compliance_notifications cn
      WHERE cn.tenant_id = p_tenant_id AND cn.reference_id = v_capa.id AND cn.is_read = false AND cn.alert_type = 'CAPA_OVERDUE'
    ) THEN
      INSERT INTO public.compliance_notifications (
        tenant_id, alert_type, severity, reference_type, reference_id, recipient_user_id, title, message
      ) VALUES (
        p_tenant_id, 'CAPA_OVERDUE', 'HIGH', 'CAPA', v_capa.id, v_capa.assignee_uid,
        'CAPA Terlambat: ' || v_capa.title, 'Tenggat CAPA terlewati: ' || v_capa.due_date::text
      );
      v_cnt := v_cnt + 1;
    END IF;
  END LOOP;

  FOR v_pol IN
    SELECT v.id, p.title, v.next_review_date
    FROM public.hr_policy_versions v
    JOIN public.hr_policies p ON p.id = v.policy_id
    WHERE v.tenant_id = p_tenant_id AND v.status = 'PUBLISHED'
      AND v.next_review_date IS NOT NULL AND v.next_review_date <= current_date + 30
  LOOP
    IF NOT EXISTS (
      SELECT 1 FROM public.compliance_notifications cn
      WHERE cn.tenant_id = p_tenant_id AND cn.reference_id = v_pol.id AND cn.is_read = false AND cn.alert_type = 'POLICY_REVIEW_DUE'
    ) THEN
      INSERT INTO public.compliance_notifications (
        tenant_id, alert_type, severity, reference_type, reference_id, title, message
      ) VALUES (
        p_tenant_id, 'POLICY_REVIEW_DUE', 'MEDIUM', 'POLICY_VERSION', v_pol.id,
        'Tinjauan Kebijakan HR: ' || v_pol.title, 'Jadwal tinjauan ulang: ' || v_pol.next_review_date::text
      );
      v_cnt := v_cnt + 1;
    END IF;
  END LOOP;

  RETURN jsonb_build_object('alerts_created', v_cnt);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_export_report_v1(
  p_tenant_id uuid,
  p_report_type text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_rows jsonb := '[]'::jsonb;
  v_type text := upper(trim(COALESCE(p_report_type, 'OVERVIEW')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);
  IF NOT v_ctx.can_export_reports THEN
    RAISE EXCEPTION 'Ekspor laporan kepatuhan ditolak: peran tidak berwenang.';
  END IF;

  IF v_type = 'POLICY_ACK' THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'policy_code', p.policy_code,
      'title', p.title,
      'version_number', v.version_number,
      'effective_date', v.effective_date,
      'acknowledged_count', (SELECT count(*) FROM public.hr_policy_acknowledgments a WHERE a.policy_version_id = v.id)
    ) ORDER BY p.policy_code), '[]'::jsonb)
    INTO v_rows
    FROM public.hr_policy_versions v
    JOIN public.hr_policies p ON p.id = v.policy_id
    WHERE v.tenant_id = p_tenant_id AND v.status = 'PUBLISHED';
  ELSIF v_type = 'AUDIT_CAPA' THEN
    IF NOT (v_ctx.is_hr_staff OR v_ctx.is_compliance_officer OR v_ctx.can_manage_audits) THEN
      RAISE EXCEPTION 'Ekspor detail audit hanya untuk HR / Compliance Officer.';
    END IF;
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'audit_code', a.audit_code,
      'audit_title', a.title,
      'finding_title', f.title,
      'severity', f.severity,
      'capa_status', COALESCE(c.status, 'NO_CAPA'),
      'due_date', c.due_date
    ) ORDER BY a.scheduled_date DESC), '[]'::jsonb)
    INTO v_rows
    FROM public.compliance_audit_findings f
    JOIN public.compliance_audits a ON a.id = f.audit_id
    LEFT JOIN public.compliance_corrective_actions c ON c.finding_id = f.id
    WHERE f.tenant_id = p_tenant_id;
  ELSE
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'code', o.code,
      'title', o.title,
      'domain', o.domain_category,
      'status', o.status,
      'severity', o.severity,
      'due_date', o.due_date,
      'department', COALESCE(d.name, '-'),
      'branch', COALESCE(b.name, '-')
    ) ORDER BY o.due_date ASC), '[]'::jsonb)
    INTO v_rows
    FROM public.compliance_obligations o
    LEFT JOIN public.departments d ON d.id = o.department_id
    LEFT JOIN public.branches b ON b.id = o.branch_id
    WHERE o.tenant_id = p_tenant_id
      AND (v_ctx.is_hr_staff OR (v_ctx.department_id IS NOT NULL AND o.department_id = v_ctx.department_id) OR (v_ctx.branch_id IS NOT NULL AND o.branch_id = v_ctx.branch_id));
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_ctx.user_id, 'COMPLIANCE_REPORT_EXPORTED', 'compliance_reports', p_tenant_id, jsonb_build_object('outcome', 'SUCCESS', 'report_type', v_type, 'row_count', jsonb_array_length(v_rows)));

  RETURN jsonb_build_object('report_type', v_type, 'generated_at', now(), 'rows', v_rows);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_cmp_bootstrap_v1(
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
  v_obligations jsonb;
  v_policies jsonb;
  v_reg_impacts jsonb;
  v_audits jsonb;
  v_findings jsonb;
  v_capas jsonb;
  v_evidence jsonb;
  v_alerts jsonb;
  v_departments jsonb;
  v_branches jsonb;
  v_employees jsonb;
  v_dept_scores jsonb;
  v_branch_scores jsonb;
  v_metrics jsonb;
  v_search text := lower(trim(COALESCE(p_search, '')));
  v_st text := upper(trim(COALESCE(p_status_filter, '')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_cmp_caller_context(p_tenant_id);

  SELECT COALESCE(to_jsonb(s), jsonb_build_object(
    'default_reminder_days', ARRAY[60, 30, 14, 7, 0],
    'auto_escalate_overdue', true,
    'max_evidence_size_bytes', 10485760,
    'signed_url_ttl_seconds', 120,
    'require_dual_control_verification', true,
    'score_methodology_version', 'APPLICABLE_RATIO_V1'
  )) INTO v_settings
  FROM public.compliance_tenant_settings s WHERE s.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', o.id,
    'code', o.code,
    'title', o.title,
    'description', o.description,
    'domain_category', o.domain_category,
    'legal_source_ref', o.legal_source_ref,
    'scope_type', o.scope_type,
    'department_id', o.department_id,
    'department_name', COALESCE(d.name, ''),
    'branch_id', o.branch_id,
    'branch_name', COALESCE(b.name, ''),
    'assigned_employee_id', o.assigned_employee_id,
    'assigned_employee_name', COALESCE(e.full_name, ''),
    'recurrence', o.recurrence,
    'due_date', o.due_date,
    'reminder_days_before', o.reminder_days_before,
    'status', o.status,
    'severity', o.severity,
    'verification_notes', o.verification_notes,
    'verified_at', o.verified_at
  ) ORDER BY o.due_date ASC), '[]'::jsonb)
  INTO v_obligations
  FROM public.compliance_obligations o
  LEFT JOIN public.departments d ON d.id = o.department_id
  LEFT JOIN public.branches b ON b.id = o.branch_id
  LEFT JOIN public.employees e ON e.id = o.assigned_employee_id
  WHERE o.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR (v_ctx.is_manager AND (o.scope_type = 'COMPANY' OR (v_ctx.department_id IS NOT NULL AND o.department_id = v_ctx.department_id) OR (v_ctx.branch_id IS NOT NULL AND o.branch_id = v_ctx.branch_id))) OR (v_ctx.employee_id IS NOT NULL AND o.assigned_employee_id = v_ctx.employee_id))
    AND (v_st = '' OR o.status = v_st)
    AND (v_search = '' OR lower(o.title) LIKE '%' || v_search || '%' OR lower(o.code) LIKE '%' || v_search || '%' OR lower(o.legal_source_ref) LIKE '%' || v_search || '%');

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'policy_id', p.id,
    'policy_code', p.policy_code,
    'title', p.title,
    'category', p.category,
    'audience_scope', p.audience_scope,
    'requires_acknowledgment', p.requires_acknowledgment,
    'version_id', v.id,
    'version_number', v.version_number,
    'summary', v.summary,
    'content_body', v.content_body,
    'effective_date', v.effective_date,
    'next_review_date', v.next_review_date,
    'status', v.status,
    'acknowledged_by_actor', EXISTS (
      SELECT 1 FROM public.hr_policy_acknowledgments a
      WHERE a.policy_version_id = v.id AND a.employee_id = v_ctx.employee_id
    ),
    'acknowledged_count', CASE WHEN v_ctx.is_hr_staff THEN (
      SELECT count(*) FROM public.hr_policy_acknowledgments a WHERE a.policy_version_id = v.id
    ) ELSE NULL END
  ) ORDER BY p.policy_code ASC, v.version_number DESC), '[]'::jsonb)
  INTO v_policies
  FROM public.hr_policies p
  JOIN public.hr_policy_versions v ON v.policy_id = p.id
  WHERE p.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR (v.status = 'PUBLISHED' AND (p.audience_scope = 'ALL_EMPLOYEES' OR (v_ctx.is_manager AND p.audience_scope = 'MANAGERS_ONLY'))));

  IF v_ctx.is_hr_staff OR v_ctx.can_manage_regulatory THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', i.id,
      'source_id', s.id,
      'regulation_number', s.regulation_number,
      'title', s.title,
      'issuing_institution', s.issuing_institution,
      'effective_date', s.effective_date,
      'monitoring_mode', s.monitoring_mode,
      'affected_process', i.affected_business_process,
      'target_module', i.target_module,
      'recommended_action', i.recommended_action,
      'required_review_note', i.required_review_note,
      'due_date', i.due_date,
      'status', i.status
    ) ORDER BY i.updated_at DESC), '[]'::jsonb)
    INTO v_reg_impacts
    FROM public.regulatory_impact_assessments i
    JOIN public.regulatory_sources s ON s.id = i.source_id
    WHERE i.tenant_id = p_tenant_id;
  ELSE
    v_reg_impacts := '[]'::jsonb;
  END IF;

  IF v_ctx.is_hr_staff OR v_ctx.can_manage_audits THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', a.id, 'audit_code', a.audit_code, 'title', a.title, 'audit_type', a.audit_type,
      'scope_summary', a.scope_summary, 'scheduled_date', a.scheduled_date, 'status', a.status,
      'findings_count', (SELECT count(*) FROM public.compliance_audit_findings f WHERE f.audit_id = a.id)
    ) ORDER BY a.scheduled_date DESC), '[]'::jsonb)
    INTO v_audits FROM public.compliance_audits a WHERE a.tenant_id = p_tenant_id;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', f.id, 'audit_id', f.audit_id, 'title', f.title, 'description', f.description,
      'severity', f.severity, 'status', f.status, 'due_date', f.due_date
    ) ORDER BY f.created_at DESC), '[]'::jsonb)
    INTO v_findings FROM public.compliance_audit_findings f WHERE f.tenant_id = p_tenant_id;
  ELSE
    v_audits := '[]'::jsonb;
    v_findings := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id, 'finding_id', c.finding_id, 'audit_id', c.audit_id, 'action_type', c.action_type,
    'title', c.title, 'action_plan', c.action_plan, 'assigned_employee_id', c.assigned_employee_id,
    'due_date', c.due_date, 'status', c.status, 'completion_notes', c.completion_notes
  ) ORDER BY c.due_date ASC), '[]'::jsonb)
  INTO v_capas
  FROM public.compliance_corrective_actions c
  WHERE c.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR v_ctx.can_manage_audits OR (v_ctx.employee_id IS NOT NULL AND c.assigned_employee_id = v_ctx.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ev.id, 'entity_type', ev.entity_type, 'entity_id', ev.entity_id, 'title', ev.title,
    'original_filename', ev.original_filename, 'mime_type', ev.mime_type, 'file_size_bytes', ev.file_size_bytes
  ) ORDER BY ev.created_at DESC), '[]'::jsonb)
  INTO v_evidence
  FROM public.compliance_evidence ev
  WHERE ev.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR v_ctx.is_compliance_officer OR ev.uploaded_by_user_id = v_ctx.user_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', n.id, 'alert_type', n.alert_type, 'severity', n.severity,
    'reference_type', n.reference_type, 'reference_id', n.reference_id,
    'title', n.title, 'message', n.message, 'is_read', n.is_read, 'created_at', n.created_at
  ) ORDER BY n.created_at DESC), '[]'::jsonb)
  INTO v_alerts
  FROM public.compliance_notifications n
  WHERE n.tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR n.recipient_user_id = v_ctx.user_id OR n.recipient_user_id IS NULL);

  IF v_ctx.is_hr_staff THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object('id', d.id, 'name', d.name) ORDER BY d.name), '[]'::jsonb) INTO v_departments FROM public.departments d WHERE d.tenant_id = p_tenant_id;
    SELECT COALESCE(jsonb_agg(jsonb_build_object('id', b.id, 'name', b.name) ORDER BY b.name), '[]'::jsonb) INTO v_branches FROM public.branches b WHERE b.tenant_id = p_tenant_id;
    SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'name', e.full_name) ORDER BY e.full_name), '[]'::jsonb) INTO v_employees FROM public.employees e WHERE e.tenant_id = p_tenant_id AND e.is_active = true;
  ELSE
    v_departments := '[]'::jsonb;
    v_branches := '[]'::jsonb;
    v_employees := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'scope_id', d.id,
    'scope_name', d.name,
    'total', count(o.id),
    'compliant', count(o.id) FILTER (WHERE o.status = 'COMPLIANT'),
    'score_pct', CASE WHEN count(o.id) FILTER (WHERE o.status <> 'NOT_APPLICABLE') = 0 THEN 0
      ELSE ROUND((count(o.id) FILTER (WHERE o.status = 'COMPLIANT')::numeric / count(o.id) FILTER (WHERE o.status <> 'NOT_APPLICABLE')) * 100, 1) END
  )), '[]'::jsonb) INTO v_dept_scores
  FROM public.compliance_obligations o
  JOIN public.departments d ON d.id = o.department_id
  WHERE o.tenant_id = p_tenant_id AND (v_ctx.is_hr_staff OR (v_ctx.department_id IS NOT NULL AND o.department_id = v_ctx.department_id))
  GROUP BY d.id, d.name;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'scope_id', b.id,
    'scope_name', b.name,
    'total', count(o.id),
    'compliant', count(o.id) FILTER (WHERE o.status = 'COMPLIANT'),
    'score_pct', CASE WHEN count(o.id) FILTER (WHERE o.status <> 'NOT_APPLICABLE') = 0 THEN 0
      ELSE ROUND((count(o.id) FILTER (WHERE o.status = 'COMPLIANT')::numeric / count(o.id) FILTER (WHERE o.status <> 'NOT_APPLICABLE')) * 100, 1) END
  )), '[]'::jsonb) INTO v_branch_scores
  FROM public.compliance_obligations o
  JOIN public.branches b ON b.id = o.branch_id
  WHERE o.tenant_id = p_tenant_id AND (v_ctx.is_hr_staff OR (v_ctx.branch_id IS NOT NULL AND o.branch_id = v_ctx.branch_id))
  GROUP BY b.id, b.name;

  SELECT jsonb_build_object(
    'compliance_score_pct', CASE WHEN count(*) FILTER (WHERE status <> 'NOT_APPLICABLE') = 0 THEN 0
      ELSE ROUND((count(*) FILTER (WHERE status = 'COMPLIANT')::numeric / count(*) FILTER (WHERE status <> 'NOT_APPLICABLE')) * 100, 1) END,
    'total_obligations', count(*),
    'compliant_count', count(*) FILTER (WHERE status = 'COMPLIANT'),
    'non_compliant_count', count(*) FILTER (WHERE status = 'NON_COMPLIANT'),
    'overdue_count', count(*) FILTER (WHERE status = 'OVERDUE' OR (due_date < current_date AND status NOT IN ('COMPLIANT', 'NOT_APPLICABLE'))),
    'upcoming_deadlines_count', count(*) FILTER (WHERE due_date BETWEEN current_date AND current_date + 30 AND status NOT IN ('COMPLIANT', 'NOT_APPLICABLE')),
    'open_capa_count', (SELECT count(*) FROM public.compliance_corrective_actions ca WHERE ca.tenant_id = p_tenant_id AND ca.status <> 'CLOSED'),
    'unread_alerts_count', (SELECT count(*) FROM public.compliance_notifications cn WHERE cn.tenant_id = p_tenant_id AND cn.is_read = false),
    'department_scores', v_dept_scores,
    'branch_scores', v_branch_scores
  ) INTO v_metrics
  FROM public.compliance_obligations
  WHERE tenant_id = p_tenant_id
    AND (v_ctx.is_hr_staff OR (v_ctx.is_manager AND (scope_type = 'COMPANY' OR department_id = v_ctx.department_id OR branch_id = v_ctx.branch_id)) OR assigned_employee_id = v_ctx.employee_id);

  RETURN jsonb_build_object(
    'synced_at', now(),
    'permissions', jsonb_build_object(
      'is_compliance_officer', v_ctx.is_compliance_officer,
      'is_hr_staff', v_ctx.is_hr_staff,
      'is_manager', v_ctx.is_manager,
      'can_view_dashboard', v_ctx.can_view_dashboard,
      'can_manage_obligations', v_ctx.can_manage_obligations,
      'can_verify_obligations', v_ctx.can_verify_obligations,
      'can_manage_policies', v_ctx.can_manage_policies,
      'can_publish_policies', v_ctx.can_publish_policies,
      'can_manage_regulatory', v_ctx.can_manage_regulatory,
      'can_manage_audits', v_ctx.can_manage_audits,
      'can_manage_capa', v_ctx.can_manage_capa,
      'can_export_reports', v_ctx.can_export_reports
    ),
    'settings', v_settings,
    'obligations', v_obligations,
    'policies', v_policies,
    'regulatory_impacts', v_reg_impacts,
    'audits', v_audits,
    'findings', v_findings,
    'capas', v_capas,
    'evidence', v_evidence,
    'alerts', v_alerts,
    'departments', v_departments,
    'branches', v_branches,
    'employees', v_employees,
    'metrics', v_metrics
  );
END;
$$;

-- 12. Revoke PUBLIC / anon and Grant authenticated ONLY
DO $$
DECLARE
  fn_sig text;
BEGIN
  FOREACH fn_sig IN ARRAY ARRAY[
    'public.fn_cmp_caller_context(uuid)',
    'public.rpc_cmp_upsert_settings_v1(uuid, integer[], boolean, bigint, integer)',
    'public.rpc_cmp_upsert_obligation_v1(uuid, uuid, text, text, text, text, text, uuid, uuid, text, uuid, uuid, uuid, text, date, integer, text)',
    'public.rpc_cmp_update_obligation_status_v1(uuid, uuid, text, text)',
    'public.rpc_cmp_register_evidence_v1(uuid, text, uuid, text, text, text, text, bigint, text)',
    'public.rpc_cmp_log_evidence_access_v1(uuid, uuid)',
    'public.rpc_cmp_upsert_policy_v1(uuid, uuid, text, text, text, text, uuid, uuid, boolean, integer, text, text, text, date, date)',
    'public.rpc_cmp_publish_policy_v1(uuid, uuid, text)',
    'public.rpc_cmp_acknowledge_policy_v1(uuid, uuid, text)',
    'public.rpc_cmp_register_regulatory_change_v1(uuid, text, text, text, text, date, date, text, text, text, text, text, date)',
    'public.rpc_cmp_upsert_regulatory_impact_v1(uuid, uuid, text, text, text)',
    'public.rpc_cmp_upsert_audit_v1(uuid, uuid, text, text, text, text, uuid, uuid, date, text, text)',
    'public.rpc_cmp_upsert_finding_v1(uuid, uuid, text, text, text, uuid, date, text, text)',
    'public.rpc_cmp_transition_capa_v1(uuid, uuid, text, text)',
    'public.rpc_cmp_process_alerts_v1(uuid)',
    'public.rpc_cmp_export_report_v1(uuid, text)',
    'public.rpc_cmp_bootstrap_v1(uuid, text, text)'
  ] LOOP
    EXECUTE format('REVOKE ALL ON FUNCTION %s FROM PUBLIC, anon', fn_sig);
    EXECUTE format('GRANT EXECUTE ON FUNCTION %s TO authenticated', fn_sig);
  END LOOP;
END $$;

-- 13. Private Storage Bucket `compliance-evidence-private` (public = false, 10 MB cap)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'compliance-evidence-private',
  'compliance-evidence-private',
  false,
  10485760,
  ARRAY[
    'application/pdf', 'image/png', 'image/jpeg', 'image/webp',
    'application/msword',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'text/csv', 'text/plain'
  ]::text[]
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 10485760;

DROP POLICY IF EXISTS cmp_evidence_storage_select ON storage.objects;
CREATE POLICY cmp_evidence_storage_select ON storage.objects
FOR SELECT TO authenticated
USING (
  bucket_id = 'compliance-evidence-private'
  AND name NOT LIKE '%..%'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND public.rpc_check_tenant_permission_v2(m.tenant_id, 'compliance.evidence.view', NULL, NULL, NULL)
  )
);

DROP POLICY IF EXISTS cmp_evidence_storage_insert ON storage.objects;
CREATE POLICY cmp_evidence_storage_insert ON storage.objects
FOR INSERT TO authenticated
WITH CHECK (
  bucket_id = 'compliance-evidence-private'
  AND name NOT LIKE '%..%'
  AND name NOT LIKE '%\\%'
  AND name ~* '\.(pdf|png|jpg|jpeg|webp|doc|docx|xlsx|csv|txt)$'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND public.rpc_check_tenant_permission_v2(m.tenant_id, 'compliance.evidence.upload', NULL, NULL, NULL)
  )
);

-- 14. Safe Realtime Publication (ONLY non-sensitive workflow status tables!)
DO $$
DECLARE
  tbl text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH tbl IN ARRAY ARRAY[
      'compliance_obligations',
      'hr_policy_versions',
      'compliance_audits',
      'compliance_corrective_actions',
      'regulatory_impact_assessments'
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
