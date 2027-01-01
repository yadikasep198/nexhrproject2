-- ============================================================================
-- NEXHR PHASE 03K — MIGRATION #65
-- EMPLOYEE RELATIONS & CASE MANAGEMENT ENGINE
--
-- Production invariants:
-- 1. Zero `anon` policies, zero `anon` EXECUTE grants, zero direct mutations.
-- 2. Default reporting privacy: CONFIDENTIAL & IDENTIFIED enabled,
--    ANONYMOUS disabled by default (tenant-configurable) with full isolated
--    identity vault (`confidential_report_identities`) & decoupled schema.
-- 3. Default k-anonymity minimum aggregation threshold = 5 cases (min 3, max 50)
--    enforced server-side inside analytics bootstrap RPC.
-- 4. Reuses existing `public.regulatory_references` via `er_case_policy_links`.
-- 5. Revision-locked finalized investigation findings (immutable trigger).
-- 6. Private Storage bucket `er-case-evidence` (public = false, 10 MB cap,
--    MIME allowlist, short-lived signed URLs via Edge Gateway, access logged).
-- 7. Non-automatic disciplinary workflow (`auto_action_blocked = true`,
--    `payroll_impact_blocked = true`) separating allegation/finding/decision.
-- 8. Safe Realtime enrolls ONLY non-sensitive workflow metadata tables.
-- ============================================================================

-- 1. Tenant Settings (Confidential & Identified ON, Anonymous OFF by default)
CREATE TABLE IF NOT EXISTS public.er_tenant_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE RESTRICT,
  allow_identified_reporting boolean NOT NULL DEFAULT true,
  allow_confidential_reporting boolean NOT NULL DEFAULT true,
  allow_anonymous_reporting boolean NOT NULL DEFAULT false,
  min_aggregation_threshold integer NOT NULL DEFAULT 5 CHECK (min_aggregation_threshold BETWEEN 3 AND 50),
  signed_url_ttl_seconds integer NOT NULL DEFAULT 120 CHECK (signed_url_ttl_seconds BETWEEN 30 AND 120),
  default_sla_days integer NOT NULL DEFAULT 14 CHECK (default_sla_days BETWEEN 1 AND 180),
  auto_disciplinary_blocked boolean NOT NULL DEFAULT true CHECK (auto_disciplinary_blocked = true),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Configurable Case Categories
CREATE TABLE IF NOT EXISTS public.employee_relations_case_categories (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  description text NOT NULL DEFAULT '',
  requires_whistleblower_protection boolean NOT NULL DEFAULT false,
  default_severity text NOT NULL DEFAULT 'MEDIUM' CHECK (default_severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  is_active boolean NOT NULL DEFAULT true,
  display_order integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

-- 3. Core Employee Relations Cases (No reporter identity when ANONYMOUS)
CREATE TABLE IF NOT EXISTS public.employee_relations_cases (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_number text NOT NULL,
  category_id uuid NULL REFERENCES public.employee_relations_case_categories(id) ON DELETE SET NULL,
  category_code text NOT NULL DEFAULT 'OTHER',
  case_type text NOT NULL DEFAULT 'COMPLAINT' CHECK (case_type IN (
    'COMPLAINT', 'GRIEVANCE', 'DISPUTE', 'INDUSTRIAL_RELATIONS',
    'MISCONDUCT', 'HARASSMENT', 'DISCRIMINATION', 'VIOLENCE', 'POLICY_VIOLATION', 'OTHER'
  )),
  privacy_mode text NOT NULL DEFAULT 'CONFIDENTIAL' CHECK (privacy_mode IN ('IDENTIFIED', 'CONFIDENTIAL', 'ANONYMOUS')),
  severity text NOT NULL DEFAULT 'MEDIUM' CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  priority text NOT NULL DEFAULT 'NORMAL' CHECK (priority IN ('LOW', 'NORMAL', 'HIGH', 'URGENT')),
  status text NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN (
    'DRAFT', 'SUBMITTED', 'RECEIVED', 'UNDER_REVIEW', 'INVESTIGATION',
    'MEDIATION', 'AWAITING_DECISION', 'RESOLVED', 'CLOSED', 'REJECTED', 'WITHDRAWN'
  )),
  workflow_stage text NOT NULL DEFAULT 'SUBMISSION',
  title text NOT NULL,
  summary text NOT NULL,
  is_whistleblower boolean NOT NULL DEFAULT false,
  retaliation_concern boolean NOT NULL DEFAULT false,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  -- Reporter fields populated ONLY when privacy_mode = 'IDENTIFIED'
  identified_reporter_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  identified_reporter_user_id uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  subject_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  case_owner_user_id uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  due_date date NULL,
  decision_summary text NOT NULL DEFAULT '',
  resolution_feedback text NOT NULL DEFAULT '',
  resolved_at timestamptz NULL,
  closed_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, case_number),
  CHECK (privacy_mode = 'IDENTIFIED' OR (identified_reporter_employee_id IS NULL AND identified_reporter_user_id IS NULL))
);
CREATE INDEX IF NOT EXISTS idx_er_cases_tenant_status ON public.employee_relations_cases (tenant_id, status, severity);
CREATE INDEX IF NOT EXISTS idx_er_cases_tenant_dept ON public.employee_relations_cases (tenant_id, department_id, branch_id);

-- 4. Isolated Confidential Report Identity Vault (Strictly Restricted)
CREATE TABLE IF NOT EXISTS public.confidential_report_identities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL UNIQUE REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  reporter_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  reporter_user_id uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  is_whistleblower boolean NOT NULL DEFAULT false,
  retaliation_concern boolean NOT NULL DEFAULT false,
  access_classification text NOT NULL DEFAULT 'CONFIDENTIAL_VAULT',
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Case Assignments (Owner / Investigator / Mediator / Reviewer + COI)
CREATE TABLE IF NOT EXISTS public.employee_relations_case_assignments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  assignee_user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE RESTRICT,
  assignee_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  assignment_role text NOT NULL CHECK (assignment_role IN ('OWNER', 'INVESTIGATOR', 'MEDIATOR', 'REVIEWER')),
  conflict_declared boolean NOT NULL DEFAULT false,
  conflict_note text NOT NULL DEFAULT '',
  conflict_verified_clear boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  assigned_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (case_id, assignee_user_id, assignment_role)
);

-- 6. Explicit Case Participants (Access Control List)
CREATE TABLE IF NOT EXISTS public.employee_relations_case_participants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  participant_user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  participant_role text NOT NULL CHECK (participant_role IN ('REPORTER', 'SUBJECT', 'WITNESS', 'MANAGER_AUTHORIZED', 'HR_HANDLER', 'INVESTIGATOR', 'MEDIATOR')),
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (case_id, participant_user_id)
);

-- 7. Immutable Case History (Metadata Only — No Sensitive Prose)
CREATE TABLE IF NOT EXISTS public.employee_relations_case_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  from_status text NULL,
  to_status text NOT NULL,
  event_code text NOT NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Internal Investigations
CREATE TABLE IF NOT EXISTS public.employee_relations_investigations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  lead_investigator_user_id uuid NULL REFERENCES auth.users(id),
  scope text NOT NULL DEFAULT '',
  allegation_summary text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'PENDING_REVIEW', 'FINALIZED', 'CLOSED')),
  conclusion_summary text NOT NULL DEFAULT '',
  started_at timestamptz NOT NULL DEFAULT now(),
  finalized_at timestamptz NULL,
  approved_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 9. Investigation Tasks
CREATE TABLE IF NOT EXISTS public.investigation_tasks (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  investigation_id uuid NOT NULL REFERENCES public.employee_relations_investigations(id) ON DELETE CASCADE,
  title text NOT NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
  assigned_to_user_id uuid NULL REFERENCES auth.users(id),
  due_date date NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 10. Investigation Interviews
CREATE TABLE IF NOT EXISTS public.investigation_interviews (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  investigation_id uuid NOT NULL REFERENCES public.employee_relations_investigations(id) ON DELETE CASCADE,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  interviewee_role text NOT NULL CHECK (interviewee_role IN ('WITNESS', 'SUBJECT', 'REPORTER', 'MANAGER', 'OTHER')),
  interviewee_label text NOT NULL,
  scheduled_at timestamptz NULL,
  statement_summary text NOT NULL DEFAULT '',
  conducted_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 11. Revision-Locked Investigation Findings
CREATE TABLE IF NOT EXISTS public.investigation_findings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  investigation_id uuid NOT NULL REFERENCES public.employee_relations_investigations(id) ON DELETE CASCADE,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  parent_finding_id uuid NULL REFERENCES public.investigation_findings(id) ON DELETE RESTRICT,
  revision_no integer NOT NULL DEFAULT 1 CHECK (revision_no >= 1),
  finding_summary text NOT NULL,
  determination_status text NOT NULL DEFAULT 'UNVERIFIED' CHECK (determination_status IN ('UNVERIFIED', 'SUBSTANTIATED', 'UNSUBSTANTIATED', 'INCONCLUSIVE')),
  is_finalized boolean NOT NULL DEFAULT false,
  finalized_at timestamptz NULL,
  finalized_by uuid NULL REFERENCES auth.users(id),
  revision_reason text NOT NULL DEFAULT '',
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 12. Private Evidence Metadata (No public URLs!)
CREATE TABLE IF NOT EXISTS public.investigation_evidence (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  investigation_id uuid NULL REFERENCES public.employee_relations_investigations(id) ON DELETE SET NULL,
  bucket_id text NOT NULL DEFAULT 'er-case-evidence' CHECK (bucket_id = 'er-case-evidence'),
  object_path text NOT NULL UNIQUE,
  original_filename text NOT NULL,
  description text NOT NULL DEFAULT '',
  category text NOT NULL DEFAULT 'SUPPORTING',
  mime_type text NOT NULL,
  file_size_bytes bigint NOT NULL CHECK (file_size_bytes > 0 AND file_size_bytes <= 10485760),
  version_no integer NOT NULL DEFAULT 1 CHECK (version_no >= 1),
  sha256_checksum text NOT NULL DEFAULT '',
  uploaded_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 13. Immutable Evidence Access Audit Log
CREATE TABLE IF NOT EXISTS public.er_evidence_access_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  evidence_id uuid NOT NULL REFERENCES public.investigation_evidence(id) ON DELETE CASCADE,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  access_type text NOT NULL CHECK (access_type IN ('SIGNED_UPLOAD_URL', 'SIGNED_DOWNLOAD_URL', 'METADATA_VIEW')),
  accessed_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 14. Internal Mediation Sessions (Never official court/government rulings)
CREATE TABLE IF NOT EXISTS public.mediation_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  mediator_user_id uuid NULL REFERENCES auth.users(id),
  scheduled_at timestamptz NOT NULL,
  status text NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED', 'IN_PROGRESS', 'AGREEMENT_REACHED', 'UNRESOLVED', 'CANCELLED', 'COMPLETED')),
  session_notes text NOT NULL DEFAULT '',
  unresolved_issues text NOT NULL DEFAULT '',
  is_internal_only boolean NOT NULL DEFAULT true CHECK (is_internal_only = true),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.mediation_participants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.mediation_sessions(id) ON DELETE CASCADE,
  participant_label text NOT NULL,
  participant_role text NOT NULL DEFAULT 'PARTY',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.mediation_agreements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.mediation_sessions(id) ON DELETE CASCADE,
  agreement_summary text NOT NULL,
  agreed_at timestamptz NOT NULL DEFAULT now(),
  created_by uuid NULL REFERENCES auth.users(id)
);

-- 15. Disciplinary Cases & Authorized Decisions (Zero Auto Payroll/Termination)
CREATE TABLE IF NOT EXISTS public.disciplinary_cases (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  allegation_summary text NOT NULL,
  policy_reference_text text NOT NULL DEFAULT '',
  employee_response text NOT NULL DEFAULT '',
  finding_summary text NOT NULL DEFAULT '',
  recommendation_summary text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'ALLEGATION_RECORDED' CHECK (status IN ('ALLEGATION_RECORDED', 'UNDER_REVIEW', 'AWAITING_DECISION', 'DECIDED', 'CLOSED', 'DISMISSED')),
  auto_action_blocked boolean NOT NULL DEFAULT true CHECK (auto_action_blocked = true),
  payroll_impact_blocked boolean NOT NULL DEFAULT true CHECK (payroll_impact_blocked = true),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.disciplinary_decisions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  disciplinary_case_id uuid NOT NULL REFERENCES public.disciplinary_cases(id) ON DELETE CASCADE,
  decision_type text NOT NULL CHECK (decision_type IN ('NO_ACTION', 'VERBAL_COACHING', 'WRITTEN_WARNING_1', 'WRITTEN_WARNING_2', 'WRITTEN_WARNING_3', 'ESCALATE_ADMINISTRATION')),
  decision_summary text NOT NULL,
  effective_note text NOT NULL DEFAULT 'Memerlukan proses administrasi resmi terpisah; tidak memicu pemotongan gaji otomatis.',
  decided_by uuid NOT NULL REFERENCES auth.users(id),
  decided_at timestamptz NOT NULL DEFAULT now()
);

-- 16. Corrective & Preventive Actions (CAPA)
CREATE TABLE IF NOT EXISTS public.corrective_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  owner_user_id uuid NULL REFERENCES auth.users(id),
  owner_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'PENDING_VERIFICATION', 'COMPLETED', 'OVERDUE', 'CANCELLED')),
  due_date date NULL,
  effectiveness_note text NOT NULL DEFAULT '',
  verified_by uuid NULL REFERENCES auth.users(id),
  verified_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.preventive_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  owner_user_id uuid NULL REFERENCES auth.users(id),
  owner_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'PENDING_VERIFICATION', 'COMPLETED', 'OVERDUE', 'CANCELLED')),
  due_date date NULL,
  effectiveness_note text NOT NULL DEFAULT '',
  verified_by uuid NULL REFERENCES auth.users(id),
  verified_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 17. Policy Links (Reuses existing public.regulatory_references!)
CREATE TABLE IF NOT EXISTS public.er_case_policy_links (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  regulatory_reference_id uuid NULL REFERENCES public.regulatory_references(id) ON DELETE SET NULL,
  policy_source_type text NOT NULL CHECK (policy_source_type IN ('STATUTORY_REF', 'COMPANY_REGULATION', 'PKB', 'EMPLOYMENT_CONTRACT', 'INTERNAL_SOP')),
  reference_title text NOT NULL,
  clause_note text NOT NULL DEFAULT '',
  source_url text NOT NULL DEFAULT '',
  is_legal_advice boolean NOT NULL DEFAULT false CHECK (is_legal_advice = false),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 18. Authorized Case Communications
CREATE TABLE IF NOT EXISTS public.case_communications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NOT NULL REFERENCES public.employee_relations_cases(id) ON DELETE CASCADE,
  sender_user_id uuid NULL REFERENCES auth.users(id),
  sender_role_label text NOT NULL DEFAULT 'HR',
  message_body text NOT NULL,
  is_confidential_internal boolean NOT NULL DEFAULT false,
  notification_preview_redacted boolean NOT NULL DEFAULT true CHECK (notification_preview_redacted = true),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 19. Immutable Metadata-Only Audit Events (NO sensitive content or identity)
CREATE TABLE IF NOT EXISTS public.case_audit_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  case_id uuid NULL REFERENCES public.employee_relations_cases(id) ON DELETE SET NULL,
  event_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 20. Immutability Triggers
CREATE OR REPLACE FUNCTION public.fn_er_block_immutable_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Catatan historis/audit Relasi Karyawan bersifat immutable dan tidak dapat diubah atau dihapus.';
END;
$$;

CREATE OR REPLACE FUNCTION public.fn_er_lock_finalized_finding()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
BEGIN
  IF OLD.is_finalized = true THEN
    RAISE EXCEPTION 'Temuan investigasi yang sudah difinalisasi tidak dapat diubah. Buat revisi baru untuk koreksi yang dapat diaudit.';
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_er_history_immutable ON public.employee_relations_case_history;
CREATE TRIGGER trg_er_history_immutable BEFORE UPDATE OR DELETE ON public.employee_relations_case_history
FOR EACH ROW EXECUTE FUNCTION public.fn_er_block_immutable_mutation();

DROP TRIGGER IF EXISTS trg_er_audit_immutable ON public.case_audit_events;
CREATE TRIGGER trg_er_audit_immutable BEFORE UPDATE OR DELETE ON public.case_audit_events
FOR EACH ROW EXECUTE FUNCTION public.fn_er_block_immutable_mutation();

DROP TRIGGER IF EXISTS trg_er_ev_log_immutable ON public.er_evidence_access_logs;
CREATE TRIGGER trg_er_ev_log_immutable BEFORE UPDATE OR DELETE ON public.er_evidence_access_logs
FOR EACH ROW EXECUTE FUNCTION public.fn_er_block_immutable_mutation();

DROP TRIGGER IF EXISTS trg_er_disc_dec_immutable ON public.disciplinary_decisions;
CREATE TRIGGER trg_er_disc_dec_immutable BEFORE UPDATE OR DELETE ON public.disciplinary_decisions
FOR EACH ROW EXECUTE FUNCTION public.fn_er_block_immutable_mutation();

DROP TRIGGER IF EXISTS trg_er_finding_finalized_lock ON public.investigation_findings;
CREATE TRIGGER trg_er_finding_finalized_lock BEFORE UPDATE OR DELETE ON public.investigation_findings
FOR EACH ROW EXECUTE FUNCTION public.fn_er_lock_finalized_finding();

-- 21. Caller Context & Case-Level Authorization Helpers
CREATE OR REPLACE FUNCTION public.fn_er_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  user_id uuid,
  employee_id uuid,
  department_id uuid,
  branch_id uuid,
  is_hr_admin boolean,
  can_view_confidential_vault boolean,
  can_manage_cases boolean,
  can_investigate boolean,
  can_mediate boolean,
  can_manage_disciplinary boolean,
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
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Autentikasi diperlukan untuk mengakses Relasi Karyawan.';
  END IF;
  SELECT m.employee_id, e.department_id, e.branch_id, m.role
  INTO v_mem
  FROM public.memberships m
  LEFT JOIN public.employees e ON e.id = m.employee_id
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses tenant ditolak untuk modul Relasi Karyawan.';
  END IF;

  v_is_hr := upper(COALESCE(v_mem.role, '')) IN ('HR_ADMIN', 'HR_MANAGER', 'TENANT_OWNER', 'TENANT_ADMIN')
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  RETURN QUERY SELECT
    v_uid,
    v_mem.employee_id,
    v_mem.department_id,
    v_mem.branch_id,
    v_is_hr,
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.whistleblower.view', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.case.manage', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.investigation.manage', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.mediation.manage', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.disciplinary.manage', NULL, NULL, NULL)),
    (v_is_hr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'er.analytics.view', NULL, NULL, NULL));
END;
$$;

CREATE OR REPLACE FUNCTION public.fn_er_can_access_case(p_tenant_id uuid, p_case_id uuid)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_case public.employee_relations_cases%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  SELECT * INTO v_case FROM public.employee_relations_cases WHERE id = p_case_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RETURN false; END IF;
  IF v_ctx.can_manage_cases THEN RETURN true; END IF;
  IF v_case.identified_reporter_user_id = v_ctx.user_id THEN RETURN true; END IF;
  IF EXISTS (
    SELECT 1 FROM public.confidential_report_identities ci
    WHERE ci.case_id = p_case_id AND ci.tenant_id = p_tenant_id AND ci.reporter_user_id = v_ctx.user_id
  ) THEN RETURN true; END IF;
  IF EXISTS (
    SELECT 1 FROM public.employee_relations_case_assignments a
    WHERE a.case_id = p_case_id AND a.tenant_id = p_tenant_id AND a.assignee_user_id = v_ctx.user_id AND a.is_active = true
  ) THEN RETURN true; END IF;
  IF EXISTS (
    SELECT 1 FROM public.employee_relations_case_participants p
    WHERE p.case_id = p_case_id AND p.tenant_id = p_tenant_id AND p.participant_user_id = v_ctx.user_id AND p.is_active = true
  ) THEN RETURN true; END IF;
  RETURN false;
END;
$$;

-- 22. Enable Strict RLS on ALL 23 Tables (ZERO TO anon, ZERO direct mutations)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'er_tenant_settings', 'employee_relations_case_categories', 'employee_relations_cases',
    'confidential_report_identities', 'employee_relations_case_assignments',
    'employee_relations_case_participants', 'employee_relations_case_history',
    'employee_relations_investigations', 'investigation_tasks', 'investigation_interviews',
    'investigation_findings', 'investigation_evidence', 'er_evidence_access_logs',
    'mediation_sessions', 'mediation_participants', 'mediation_agreements',
    'disciplinary_cases', 'disciplinary_decisions', 'corrective_actions',
    'preventive_actions', 'er_case_policy_links', 'case_communications', 'case_audit_events'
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

-- Read policies (strict tenant & case-level scoping, ZERO TO anon)
DROP POLICY IF EXISTS er_settings_read ON public.er_tenant_settings;
CREATE POLICY er_settings_read ON public.er_tenant_settings FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_er_caller_context(er_tenant_settings.tenant_id)));

DROP POLICY IF EXISTS er_categories_read ON public.employee_relations_case_categories;
CREATE POLICY er_categories_read ON public.employee_relations_case_categories FOR SELECT TO authenticated
USING (EXISTS (SELECT 1 FROM public.fn_er_caller_context(employee_relations_case_categories.tenant_id)));

DROP POLICY IF EXISTS er_cases_read ON public.employee_relations_cases;
CREATE POLICY er_cases_read ON public.employee_relations_cases FOR SELECT TO authenticated
USING (public.fn_er_can_access_case(employee_relations_cases.tenant_id, employee_relations_cases.id));

-- Isolated identity vault: ONLY explicit whistleblower-vault authorized callers
DROP POLICY IF EXISTS er_identity_vault_read ON public.confidential_report_identities;
CREATE POLICY er_identity_vault_read ON public.confidential_report_identities FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_er_caller_context(confidential_report_identities.tenant_id) ctx
  WHERE ctx.can_view_confidential_vault
));

DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'employee_relations_case_assignments', 'employee_relations_case_participants',
    'employee_relations_case_history', 'employee_relations_investigations',
    'investigation_tasks', 'investigation_interviews', 'investigation_findings',
    'investigation_evidence', 'er_evidence_access_logs', 'mediation_sessions',
    'disciplinary_cases', 'corrective_actions', 'preventive_actions',
    'er_case_policy_links', 'case_communications'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', tbl || '_case_read', tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR SELECT TO authenticated USING (public.fn_er_can_access_case(%I.tenant_id, %I.case_id))', tbl || '_case_read', tbl, tbl, tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS er_med_part_read ON public.mediation_participants;
CREATE POLICY er_med_part_read ON public.mediation_participants FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.mediation_sessions s
  WHERE s.id = mediation_participants.session_id AND public.fn_er_can_access_case(s.tenant_id, s.case_id)
));

DROP POLICY IF EXISTS er_med_agree_read ON public.mediation_agreements;
CREATE POLICY er_med_agree_read ON public.mediation_agreements FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.mediation_sessions s
  WHERE s.id = mediation_agreements.session_id AND public.fn_er_can_access_case(s.tenant_id, s.case_id)
));

DROP POLICY IF EXISTS er_disc_dec_read ON public.disciplinary_decisions;
CREATE POLICY er_disc_dec_read ON public.disciplinary_decisions FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.disciplinary_cases d
  WHERE d.id = disciplinary_decisions.disciplinary_case_id AND public.fn_er_can_access_case(d.tenant_id, d.case_id)
));

DROP POLICY IF EXISTS er_audit_read ON public.case_audit_events;
CREATE POLICY er_audit_read ON public.case_audit_events FOR SELECT TO authenticated
USING (EXISTS (
  SELECT 1 FROM public.fn_er_caller_context(case_audit_events.tenant_id) ctx
  WHERE ctx.can_manage_cases
));

-- 23. RPC: Upsert Tenant Settings
CREATE OR REPLACE FUNCTION public.rpc_er_upsert_settings_v1(
  p_tenant_id uuid,
  p_allow_identified boolean DEFAULT true,
  p_allow_confidential boolean DEFAULT true,
  p_allow_anonymous boolean DEFAULT false,
  p_min_aggregation_threshold integer DEFAULT 5,
  p_signed_url_ttl_seconds integer DEFAULT 120,
  p_default_sla_days integer DEFAULT 14
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.er_tenant_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT v_ctx.is_hr_admin THEN
    RAISE EXCEPTION 'Hanya HR Admin atau Tenant Admin yang dapat mengubah kebijakan Relasi Karyawan.';
  END IF;
  INSERT INTO public.er_tenant_settings(
    tenant_id, allow_identified_reporting, allow_confidential_reporting, allow_anonymous_reporting,
    min_aggregation_threshold, signed_url_ttl_seconds, default_sla_days, auto_disciplinary_blocked, updated_by, updated_at
  ) VALUES (
    p_tenant_id, COALESCE(p_allow_identified, true), COALESCE(p_allow_confidential, true), COALESCE(p_allow_anonymous, false),
    LEAST(GREATEST(COALESCE(p_min_aggregation_threshold, 5), 3), 50),
    LEAST(GREATEST(COALESCE(p_signed_url_ttl_seconds, 120), 30), 120),
    LEAST(GREATEST(COALESCE(p_default_sla_days, 14), 1), 180),
    true, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    allow_identified_reporting = EXCLUDED.allow_identified_reporting,
    allow_confidential_reporting = EXCLUDED.allow_confidential_reporting,
    allow_anonymous_reporting = EXCLUDED.allow_anonymous_reporting,
    min_aggregation_threshold = EXCLUDED.min_aggregation_threshold,
    signed_url_ttl_seconds = EXCLUDED.signed_url_ttl_seconds,
    default_sla_days = EXCLUDED.default_sla_days,
    auto_disciplinary_blocked = true,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.case_audit_events(tenant_id, event_type, entity_type, actor_user_id)
  VALUES (p_tenant_id, 'SETTINGS_UPDATED', 'er_tenant_settings', auth.uid());

  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 24. RPC: Submit Case / Confidential / Anonymous Report (Default: Confidential & Identified ON, Anonymous OFF)
CREATE OR REPLACE FUNCTION public.rpc_er_submit_case_v1(
  p_tenant_id uuid,
  p_title text,
  p_summary text,
  p_category_code text DEFAULT 'OTHER',
  p_case_type text DEFAULT 'COMPLAINT',
  p_privacy_mode text DEFAULT 'CONFIDENTIAL',
  p_severity text DEFAULT 'MEDIUM',
  p_priority text DEFAULT 'NORMAL',
  p_is_whistleblower boolean DEFAULT false,
  p_retaliation_concern boolean DEFAULT false,
  p_subject_employee_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings public.er_tenant_settings%ROWTYPE;
  v_mode text := upper(trim(COALESCE(p_privacy_mode, 'CONFIDENTIAL')));
  v_case_no text;
  v_case public.employee_relations_cases%ROWTYPE;
  v_cat_id uuid;
  v_sla integer := 14;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  SELECT * INTO v_settings FROM public.er_tenant_settings WHERE tenant_id = p_tenant_id;
  IF FOUND THEN
    v_sla := v_settings.default_sla_days;
    IF v_mode = 'IDENTIFIED' AND NOT v_settings.allow_identified_reporting THEN
      RAISE EXCEPTION 'Mode laporan teridentifikasi sedang dinonaktifkan oleh tenant.';
    END IF;
    IF v_mode = 'CONFIDENTIAL' AND NOT v_settings.allow_confidential_reporting THEN
      RAISE EXCEPTION 'Mode laporan rahasia sedang dinonaktifkan oleh tenant.';
    END IF;
    IF v_mode = 'ANONYMOUS' AND NOT v_settings.allow_anonymous_reporting THEN
      RAISE EXCEPTION 'Mode laporan anonim sedang dinonaktifkan oleh kebijakan tenant.';
    END IF;
  ELSE
    -- Default policy when tenant settings row does not exist yet: confidential & identified only
    IF v_mode = 'ANONYMOUS' THEN
      RAISE EXCEPTION 'Mode laporan anonim dinonaktifkan secara default. Gunakan mode Rahasia atau Teridentifikasi.';
    END IF;
  END IF;

  IF trim(COALESCE(p_title, '')) = '' OR trim(COALESCE(p_summary, '')) = '' THEN
    RAISE EXCEPTION 'Judul dan uraian laporan wajib diisi.';
  END IF;

  SELECT id INTO v_cat_id FROM public.employee_relations_case_categories
  WHERE tenant_id = p_tenant_id AND code = upper(trim(p_category_code)) LIMIT 1;

  v_case_no := 'ER-' || to_char(now(), 'YYYYMMDD') || '-' || upper(substr(gen_random_uuid()::text, 1, 6));

  INSERT INTO public.employee_relations_cases(
    tenant_id, case_number, category_id, category_code, case_type, privacy_mode,
    severity, priority, status, workflow_stage, title, summary,
    is_whistleblower, retaliation_concern, department_id, branch_id,
    identified_reporter_employee_id, identified_reporter_user_id,
    subject_employee_id, due_date
  ) VALUES (
    p_tenant_id, v_case_no, v_cat_id, upper(trim(p_category_code)), upper(trim(p_case_type)), v_mode,
    upper(trim(p_severity)), upper(trim(p_priority)), 'SUBMITTED', 'INITIAL_ASSESSMENT',
    left(trim(p_title), 200), left(trim(p_summary), 4000),
    COALESCE(p_is_whistleblower, false), COALESCE(p_retaliation_concern, false),
    v_ctx.department_id, v_ctx.branch_id,
    CASE WHEN v_mode = 'IDENTIFIED' THEN v_ctx.employee_id ELSE NULL END,
    CASE WHEN v_mode = 'IDENTIFIED' THEN v_ctx.user_id ELSE NULL END,
    p_subject_employee_id, CURRENT_DATE + v_sla
  ) RETURNING * INTO v_case;

  -- Isolate reporter identity in confidential vault (NEVER stored when ANONYMOUS!)
  IF v_mode = 'CONFIDENTIAL' THEN
    INSERT INTO public.confidential_report_identities(
      tenant_id, case_id, reporter_employee_id, reporter_user_id, is_whistleblower, retaliation_concern
    ) VALUES (
      p_tenant_id, v_case.id, v_ctx.employee_id, v_ctx.user_id,
      COALESCE(p_is_whistleblower, false), COALESCE(p_retaliation_concern, false)
    );
  END IF;

  INSERT INTO public.employee_relations_case_history(tenant_id, case_id, from_status, to_status, event_code, actor_user_id)
  VALUES (p_tenant_id, v_case.id, NULL, 'SUBMITTED', 'CASE_SUBMITTED', CASE WHEN v_mode = 'ANONYMOUS' THEN NULL ELSE v_ctx.user_id END);

  INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
  VALUES (p_tenant_id, v_case.id, 'CASE_SUBMITTED', 'employee_relations_cases', v_case.id, CASE WHEN v_mode = 'ANONYMOUS' THEN NULL ELSE v_ctx.user_id END);

  RETURN jsonb_build_object(
    'case_id', v_case.id,
    'case_number', v_case.case_number,
    'status', v_case.status,
    'privacy_mode', v_case.privacy_mode,
    'privacy_notice', CASE
      WHEN v_mode = 'CONFIDENTIAL' THEN 'Identitas pelapor disimpan terpisah di brankas rahasia dan hanya dapat diakses personel berwenang.'
      WHEN v_mode = 'ANONYMOUS' THEN 'Identitas pelapor tidak disimpan bersama isi laporan. Hindari menulis detail yang dapat mengidentifikasi diri sendiri.'
      ELSE 'Laporan teridentifikasi tercatat dan hanya dapat diakses peserta kasus yang berwenang.'
    END
  );
END;
$$;

-- 25. RPC: Manage Case Lifecycle, Assignments, Policy Links & Resolution Feedback
CREATE OR REPLACE FUNCTION public.rpc_er_manage_case_v1(
  p_tenant_id uuid,
  p_case_id uuid,
  p_operation text,
  p_target_status text DEFAULT NULL,
  p_assignee_user_id uuid DEFAULT NULL,
  p_assignment_role text DEFAULT 'INVESTIGATOR',
  p_conflict_declared boolean DEFAULT false,
  p_conflict_note text DEFAULT '',
  p_decision_summary text DEFAULT '',
  p_resolution_feedback text DEFAULT '',
  p_regulatory_reference_id uuid DEFAULT NULL,
  p_policy_source_type text DEFAULT 'COMPANY_REGULATION',
  p_reference_title text DEFAULT '',
  p_clause_note text DEFAULT '',
  p_source_url text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_case public.employee_relations_cases%ROWTYPE;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_next text := upper(trim(COALESCE(p_target_status, '')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  SELECT * INTO v_case FROM public.employee_relations_cases WHERE id = p_case_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kasus tidak ditemukan.'; END IF;

  IF v_op = 'SUBMIT_FEEDBACK' THEN
    IF NOT public.fn_er_can_access_case(p_tenant_id, p_case_id) THEN
      RAISE EXCEPTION 'Akses ditolak untuk memberi umpan balik kasus ini.';
    END IF;
    UPDATE public.employee_relations_cases SET resolution_feedback = left(COALESCE(p_resolution_feedback, ''), 2000), updated_at = now()
    WHERE id = p_case_id AND tenant_id = p_tenant_id RETURNING * INTO v_case;
    RETURN jsonb_build_object('case_id', v_case.id, 'status', v_case.status);
  END IF;

  IF NOT v_ctx.can_manage_cases THEN
    RAISE EXCEPTION 'Hanya HR atau pengelola kasus berwenang yang dapat melakukan tindakan ini.';
  END IF;

  IF v_op = 'TRANSITION' THEN
    IF v_next NOT IN ('RECEIVED', 'UNDER_REVIEW', 'INVESTIGATION', 'MEDIATION', 'AWAITING_DECISION', 'RESOLVED', 'CLOSED', 'REJECTED', 'WITHDRAWN') THEN
      RAISE EXCEPTION 'Status tujuan % tidak valid.', v_next;
    END IF;
    UPDATE public.employee_relations_cases SET
      status = v_next,
      decision_summary = CASE WHEN trim(COALESCE(p_decision_summary, '')) <> '' THEN left(p_decision_summary, 2000) ELSE decision_summary END,
      resolved_at = CASE WHEN v_next = 'RESOLVED' THEN now() ELSE resolved_at END,
      closed_at = CASE WHEN v_next = 'CLOSED' THEN now() ELSE closed_at END,
      updated_at = now()
    WHERE id = p_case_id AND tenant_id = p_tenant_id;

    INSERT INTO public.employee_relations_case_history(tenant_id, case_id, from_status, to_status, event_code, actor_user_id)
    VALUES (p_tenant_id, p_case_id, v_case.status, v_next, 'STATUS_CHANGED', v_ctx.user_id);
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'STATUS_' || v_next, 'employee_relations_cases', p_case_id, v_ctx.user_id);
    RETURN jsonb_build_object('case_id', p_case_id, 'status', v_next);
  END IF;

  IF v_op = 'ASSIGN' THEN
    IF p_assignee_user_id IS NULL THEN RAISE EXCEPTION 'User penerima tugas wajib dipilih.'; END IF;
    IF COALESCE(p_conflict_declared, false) THEN
      RAISE EXCEPTION 'Benturan kepentingan dilaporkan; penugasan investigator/mediator harus diganti.';
    END IF;
    INSERT INTO public.employee_relations_case_assignments(
      tenant_id, case_id, assignee_user_id, assignment_role, conflict_declared, conflict_note,
      conflict_verified_clear, assigned_by, is_active
    ) VALUES (
      p_tenant_id, p_case_id, p_assignee_user_id, upper(trim(p_assignment_role)), false, left(COALESCE(p_conflict_note, ''), 500),
      true, v_ctx.user_id, true
    )
    ON CONFLICT (case_id, assignee_user_id, assignment_role) DO UPDATE SET
      is_active = true, conflict_verified_clear = true, updated_at = now();
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'CASE_ASSIGNED', 'employee_relations_case_assignments', p_case_id, v_ctx.user_id);
    RETURN jsonb_build_object('case_id', p_case_id, 'assigned', true);
  END IF;

  IF v_op = 'LINK_POLICY' THEN
    IF trim(COALESCE(p_reference_title, '')) = '' THEN RAISE EXCEPTION 'Judul referensi kebijakan wajib diisi.'; END IF;
    INSERT INTO public.er_case_policy_links(
      tenant_id, case_id, regulatory_reference_id, policy_source_type, reference_title, clause_note, source_url, is_legal_advice
    ) VALUES (
      p_tenant_id, p_case_id, p_regulatory_reference_id, upper(trim(p_policy_source_type)),
      left(trim(p_reference_title), 200), left(COALESCE(p_clause_note, ''), 1000), left(COALESCE(p_source_url, ''), 500), false
    );
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'POLICY_LINKED', 'er_case_policy_links', p_case_id, v_ctx.user_id);
    RETURN jsonb_build_object('case_id', p_case_id, 'policy_linked', true);
  END IF;

  IF v_op = 'REOPEN' THEN
    IF NOT v_ctx.is_hr_admin THEN RAISE EXCEPTION 'Hanya HR Admin yang dapat membuka kembali kasus tertutup.'; END IF;
    UPDATE public.employee_relations_cases SET status = 'UNDER_REVIEW', closed_at = NULL, updated_at = now()
    WHERE id = p_case_id AND tenant_id = p_tenant_id;
    INSERT INTO public.employee_relations_case_history(tenant_id, case_id, from_status, to_status, event_code, actor_user_id)
    VALUES (p_tenant_id, p_case_id, v_case.status, 'UNDER_REVIEW', 'CASE_REOPENED', v_ctx.user_id);
    RETURN jsonb_build_object('case_id', p_case_id, 'status', 'UNDER_REVIEW');
  END IF;

  RAISE EXCEPTION 'Operasi kasus % tidak valid.', v_op;
END;
$$;

-- 26. RPC: Investigation Lifecycle & Revision-Locked Findings
CREATE OR REPLACE FUNCTION public.rpc_er_manage_investigation_v1(
  p_tenant_id uuid,
  p_operation text,
  p_case_id uuid,
  p_investigation_id uuid DEFAULT NULL,
  p_finding_id uuid DEFAULT NULL,
  p_scope text DEFAULT '',
  p_allegation_summary text DEFAULT '',
  p_task_title text DEFAULT '',
  p_interviewee_role text DEFAULT 'WITNESS',
  p_interviewee_label text DEFAULT '',
  p_statement_summary text DEFAULT '',
  p_finding_summary text DEFAULT '',
  p_determination_status text DEFAULT 'UNVERIFIED',
  p_revision_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_inv public.employee_relations_investigations%ROWTYPE;
  v_old_f public.investigation_findings%ROWTYPE;
  v_new_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT (v_ctx.can_investigate OR public.fn_er_can_access_case(p_tenant_id, p_case_id)) THEN
    RAISE EXCEPTION 'Akses investigasi ditolak.';
  END IF;
  IF NOT (v_ctx.can_investigate OR v_ctx.can_manage_cases) THEN
    RAISE EXCEPTION 'Hanya investigator atau HR berwenang yang dapat mengelola investigasi.';
  END IF;

  IF v_op = 'CREATE' THEN
    INSERT INTO public.employee_relations_investigations(tenant_id, case_id, lead_investigator_user_id, scope, allegation_summary, status)
    VALUES (p_tenant_id, p_case_id, v_ctx.user_id, left(COALESCE(p_scope, ''), 2000), left(COALESCE(p_allegation_summary, ''), 2000), 'OPEN')
    RETURNING * INTO v_inv;
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'INVESTIGATION_CREATED', 'employee_relations_investigations', v_inv.id, v_ctx.user_id);
    RETURN jsonb_build_object('investigation_id', v_inv.id);
  END IF;

  IF v_op = 'ADD_TASK' THEN
    INSERT INTO public.investigation_tasks(tenant_id, case_id, investigation_id, title, status, assigned_to_user_id)
    VALUES (p_tenant_id, p_case_id, p_investigation_id, left(trim(p_task_title), 250), 'OPEN', v_ctx.user_id)
    RETURNING id INTO v_new_id;
    RETURN jsonb_build_object('task_id', v_new_id);
  END IF;

  IF v_op = 'ADD_INTERVIEW' THEN
    INSERT INTO public.investigation_interviews(tenant_id, investigation_id, case_id, interviewee_role, interviewee_label, statement_summary, conducted_by)
    VALUES (p_tenant_id, p_investigation_id, p_case_id, upper(trim(p_interviewee_role)), left(trim(p_interviewee_label), 120), left(COALESCE(p_statement_summary, ''), 3000), v_ctx.user_id)
    RETURNING id INTO v_new_id;
    RETURN jsonb_build_object('interview_id', v_new_id);
  END IF;

  IF v_op = 'ADD_FINDING' THEN
    INSERT INTO public.investigation_findings(tenant_id, investigation_id, case_id, finding_summary, determination_status, is_finalized, created_by)
    VALUES (p_tenant_id, p_investigation_id, p_case_id, left(trim(p_finding_summary), 3000), upper(trim(p_determination_status)), false, v_ctx.user_id)
    RETURNING id INTO v_new_id;
    RETURN jsonb_build_object('finding_id', v_new_id);
  END IF;

  IF v_op = 'FINALIZE_FINDING' THEN
    UPDATE public.investigation_findings SET is_finalized = true, finalized_at = now(), finalized_by = v_ctx.user_id
    WHERE id = p_finding_id AND case_id = p_case_id AND tenant_id = p_tenant_id AND is_finalized = false
    RETURNING id INTO v_new_id;
    IF v_new_id IS NULL THEN RAISE EXCEPTION 'Temuan tidak ditemukan atau sudah difinalisasi.'; END IF;
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'FINDING_FINALIZED', 'investigation_findings', v_new_id, v_ctx.user_id);
    RETURN jsonb_build_object('finding_id', v_new_id, 'is_finalized', true);
  END IF;

  IF v_op = 'REVISE_FINDING' THEN
    SELECT * INTO v_old_f FROM public.investigation_findings WHERE id = p_finding_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Temuan asal tidak ditemukan.'; END IF;
    INSERT INTO public.investigation_findings(
      tenant_id, investigation_id, case_id, parent_finding_id, revision_no,
      finding_summary, determination_status, is_finalized, revision_reason, created_by
    ) VALUES (
      p_tenant_id, v_old_f.investigation_id, v_old_f.case_id, v_old_f.id, v_old_f.revision_no + 1,
      left(trim(p_finding_summary), 3000), upper(trim(p_determination_status)), false, left(COALESCE(p_revision_reason, ''), 500), v_ctx.user_id
    ) RETURNING id INTO v_new_id;
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, v_old_f.case_id, 'FINDING_REVISED', 'investigation_findings', v_new_id, v_ctx.user_id);
    RETURN jsonb_build_object('finding_id', v_new_id, 'revision_no', v_old_f.revision_no + 1);
  END IF;

  RAISE EXCEPTION 'Operasi investigasi % tidak valid.', v_op;
END;
$$;

-- 27. RPC: Evidence Registration & Access Logging (Private Bucket Only)
CREATE OR REPLACE FUNCTION public.rpc_er_register_evidence_v1(
  p_tenant_id uuid,
  p_case_id uuid,
  p_investigation_id uuid DEFAULT NULL,
  p_object_path text DEFAULT '',
  p_original_filename text DEFAULT '',
  p_description text DEFAULT '',
  p_category text DEFAULT 'SUPPORTING',
  p_mime_type text DEFAULT 'application/pdf',
  p_file_size_bytes bigint DEFAULT 1
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ev public.investigation_evidence%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT public.fn_er_can_access_case(p_tenant_id, p_case_id) THEN
    RAISE EXCEPTION 'Akses kasus ditolak untuk mengunggah bukti.';
  END IF;
  IF p_file_size_bytes <= 0 OR p_file_size_bytes > 10485760 THEN
    RAISE EXCEPTION 'Ukuran file bukti melebihi batas maksimal 10 MB.';
  END IF;
  INSERT INTO public.investigation_evidence(
    tenant_id, case_id, investigation_id, bucket_id, object_path, original_filename,
    description, category, mime_type, file_size_bytes, uploaded_by
  ) VALUES (
    p_tenant_id, p_case_id, p_investigation_id, 'er-case-evidence', trim(p_object_path),
    left(trim(p_original_filename), 200), left(COALESCE(p_description, ''), 500),
    upper(trim(p_category)), lower(trim(p_mime_type)), p_file_size_bytes, v_ctx.user_id
  ) RETURNING * INTO v_ev;
  INSERT INTO public.er_evidence_access_logs(tenant_id, evidence_id, case_id, access_type, accessed_by)
  VALUES (p_tenant_id, v_ev.id, p_case_id, 'SIGNED_UPLOAD_URL', v_ctx.user_id);
  RETURN jsonb_build_object('evidence_id', v_ev.id, 'object_path', v_ev.object_path);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_er_log_evidence_access_v1(
  p_tenant_id uuid,
  p_evidence_id uuid,
  p_access_type text DEFAULT 'SIGNED_DOWNLOAD_URL'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_ev public.investigation_evidence%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  SELECT * INTO v_ev FROM public.investigation_evidence WHERE id = p_evidence_id AND tenant_id = p_tenant_id;
  IF NOT FOUND OR NOT public.fn_er_can_access_case(p_tenant_id, v_ev.case_id) THEN
    RAISE EXCEPTION 'Akses bukti ditolak.';
  END IF;
  INSERT INTO public.er_evidence_access_logs(tenant_id, evidence_id, case_id, access_type, accessed_by)
  VALUES (p_tenant_id, v_ev.id, v_ev.case_id, upper(trim(p_access_type)), v_ctx.user_id);
  RETURN jsonb_build_object('object_path', v_ev.object_path, 'bucket_id', v_ev.bucket_id, 'mime_type', v_ev.mime_type);
END;
$$;

-- 28. RPC: Mediation, Disciplinary (Non-Auto), CAPA, & Communications
CREATE OR REPLACE FUNCTION public.rpc_er_manage_mediation_v1(
  p_tenant_id uuid,
  p_operation text,
  p_case_id uuid,
  p_session_id uuid DEFAULT NULL,
  p_scheduled_at timestamptz DEFAULT now(),
  p_status text DEFAULT 'SCHEDULED',
  p_notes text DEFAULT '',
  p_agreement_summary text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT (v_ctx.can_mediate OR v_ctx.can_manage_cases) THEN
    RAISE EXCEPTION 'Hanya mediator atau HR berwenang yang dapat mengelola mediasi internal.';
  END IF;
  IF v_op = 'CREATE' THEN
    INSERT INTO public.mediation_sessions(tenant_id, case_id, mediator_user_id, scheduled_at, status, session_notes, is_internal_only)
    VALUES (p_tenant_id, p_case_id, v_ctx.user_id, COALESCE(p_scheduled_at, now()), 'SCHEDULED', left(COALESCE(p_notes, ''), 2000), true)
    RETURNING id INTO v_id;
    RETURN jsonb_build_object('session_id', v_id);
  ELSIF v_op = 'UPDATE_STATUS' THEN
    UPDATE public.mediation_sessions SET status = upper(trim(p_status)), session_notes = left(COALESCE(p_notes, session_notes), 2000), updated_at = now()
    WHERE id = p_session_id AND tenant_id = p_tenant_id;
    RETURN jsonb_build_object('session_id', p_session_id, 'status', upper(trim(p_status)));
  ELSIF v_op = 'ADD_AGREEMENT' THEN
    INSERT INTO public.mediation_agreements(tenant_id, session_id, agreement_summary, created_by)
    VALUES (p_tenant_id, p_session_id, left(trim(p_agreement_summary), 2000), v_ctx.user_id)
    RETURNING id INTO v_id;
    RETURN jsonb_build_object('agreement_id', v_id);
  END IF;
  RAISE EXCEPTION 'Operasi mediasi % tidak valid.', v_op;
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_er_manage_disciplinary_v1(
  p_tenant_id uuid,
  p_operation text,
  p_case_id uuid,
  p_disciplinary_case_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_allegation_summary text DEFAULT '',
  p_policy_reference_text text DEFAULT '',
  p_finding_summary text DEFAULT '',
  p_recommendation_summary text DEFAULT '',
  p_decision_type text DEFAULT 'NO_ACTION',
  p_decision_summary text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_disciplinary THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat mengelola administrasi disiplin.';
  END IF;
  IF v_op = 'CREATE' THEN
    INSERT INTO public.disciplinary_cases(
      tenant_id, case_id, employee_id, allegation_summary, policy_reference_text,
      finding_summary, recommendation_summary, status, auto_action_blocked, payroll_impact_blocked
    ) VALUES (
      p_tenant_id, p_case_id, p_employee_id, left(trim(p_allegation_summary), 2000),
      left(COALESCE(p_policy_reference_text, ''), 500), left(COALESCE(p_finding_summary, ''), 2000),
      left(COALESCE(p_recommendation_summary, ''), 2000), 'ALLEGATION_RECORDED', true, true
    ) RETURNING id INTO v_id;
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'DISCIPLINARY_CREATED', 'disciplinary_cases', v_id, v_ctx.user_id);
    RETURN jsonb_build_object('disciplinary_case_id', v_id, 'auto_action_blocked', true);
  ELSIF v_op = 'RECORD_DECISION' THEN
    INSERT INTO public.disciplinary_decisions(tenant_id, disciplinary_case_id, decision_type, decision_summary, decided_by)
    VALUES (p_tenant_id, p_disciplinary_case_id, upper(trim(p_decision_type)), left(trim(p_decision_summary), 2000), v_ctx.user_id)
    RETURNING id INTO v_id;
    UPDATE public.disciplinary_cases SET status = 'DECIDED', updated_at = now()
    WHERE id = p_disciplinary_case_id AND tenant_id = p_tenant_id;
    INSERT INTO public.case_audit_events(tenant_id, case_id, event_type, entity_type, entity_id, actor_user_id)
    VALUES (p_tenant_id, p_case_id, 'DISCIPLINARY_DECIDED', 'disciplinary_decisions', v_id, v_ctx.user_id);
    RETURN jsonb_build_object('decision_id', v_id, 'payroll_impact_blocked', true);
  END IF;
  RAISE EXCEPTION 'Operasi disiplin % tidak valid.', v_op;
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_er_manage_capa_v1(
  p_tenant_id uuid,
  p_operation text,
  p_action_kind text DEFAULT 'CORRECTIVE',
  p_case_id uuid DEFAULT NULL,
  p_action_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_description text DEFAULT '',
  p_owner_employee_id uuid DEFAULT NULL,
  p_due_date date DEFAULT NULL,
  p_status text DEFAULT 'OPEN',
  p_effectiveness_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_kind text := upper(trim(COALESCE(p_action_kind, 'CORRECTIVE')));
  v_id uuid;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_cases THEN
    RAISE EXCEPTION 'Hanya pengelola kasus atau HR berwenang yang dapat mengelola tindakan korektif/preventif.';
  END IF;
  IF v_kind = 'CORRECTIVE' THEN
    IF v_op = 'CREATE' THEN
      INSERT INTO public.corrective_actions(tenant_id, case_id, title, description, owner_employee_id, due_date, status)
      VALUES (p_tenant_id, p_case_id, left(trim(p_title), 250), left(COALESCE(p_description, ''), 1500), p_owner_employee_id, p_due_date, 'OPEN')
      RETURNING id INTO v_id;
      RETURN jsonb_build_object('action_id', v_id);
    ELSE
      UPDATE public.corrective_actions SET status = upper(trim(p_status)),
        effectiveness_note = left(COALESCE(p_effectiveness_note, effectiveness_note), 1000),
        verified_by = CASE WHEN upper(trim(p_status)) = 'COMPLETED' THEN v_ctx.user_id ELSE verified_by END,
        verified_at = CASE WHEN upper(trim(p_status)) = 'COMPLETED' THEN now() ELSE verified_at END,
        updated_at = now()
      WHERE id = p_action_id AND tenant_id = p_tenant_id;
      RETURN jsonb_build_object('action_id', p_action_id, 'status', upper(trim(p_status)));
    END IF;
  ELSE
    IF v_op = 'CREATE' THEN
      INSERT INTO public.preventive_actions(tenant_id, case_id, title, description, owner_employee_id, due_date, status)
      VALUES (p_tenant_id, p_case_id, left(trim(p_title), 250), left(COALESCE(p_description, ''), 1500), p_owner_employee_id, p_due_date, 'OPEN')
      RETURNING id INTO v_id;
      RETURN jsonb_build_object('action_id', v_id);
    ELSE
      UPDATE public.preventive_actions SET status = upper(trim(p_status)),
        effectiveness_note = left(COALESCE(p_effectiveness_note, effectiveness_note), 1000),
        verified_by = CASE WHEN upper(trim(p_status)) = 'COMPLETED' THEN v_ctx.user_id ELSE verified_by END,
        verified_at = CASE WHEN upper(trim(p_status)) = 'COMPLETED' THEN now() ELSE verified_at END,
        updated_at = now()
      WHERE id = p_action_id AND tenant_id = p_tenant_id;
      RETURN jsonb_build_object('action_id', p_action_id, 'status', upper(trim(p_status)));
    END IF;
  END IF;
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_er_post_message_v1(
  p_tenant_id uuid,
  p_case_id uuid,
  p_message_body text,
  p_is_confidential_internal boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_id uuid;
  v_role_label text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);
  IF NOT public.fn_er_can_access_case(p_tenant_id, p_case_id) THEN
    RAISE EXCEPTION 'Akses komunikasi ditolak untuk kasus ini.';
  END IF;
  IF trim(COALESCE(p_message_body, '')) = '' THEN RAISE EXCEPTION 'Pesan tidak boleh kosong.'; END IF;
  v_role_label := CASE WHEN v_ctx.is_hr_admin THEN 'HR' WHEN v_ctx.can_investigate THEN 'Investigator' ELSE 'Pelapor' END;
  INSERT INTO public.case_communications(
    tenant_id, case_id, sender_user_id, sender_role_label, message_body, is_confidential_internal, notification_preview_redacted
  ) VALUES (
    p_tenant_id, p_case_id, v_ctx.user_id, v_role_label, left(trim(p_message_body), 2000),
    (COALESCE(p_is_confidential_internal, false) AND (v_ctx.can_manage_cases OR v_ctx.can_investigate)), true
  ) RETURNING id INTO v_id;
  RETURN jsonb_build_object('message_id', v_id);
END;
$$;

-- 29. RPC: Filtered Hub Bootstrap with Strict k-Anonymity = 5 & Vault Redaction
CREATE OR REPLACE FUNCTION public.rpc_er_bootstrap_filtered_v1(
  p_tenant_id uuid,
  p_department_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_severity text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_threshold integer := 5;
  v_cases jsonb;
  v_categories jsonb;
  v_investigations jsonb;
  v_findings jsonb;
  v_evidence jsonb;
  v_mediations jsonb;
  v_disciplinary jsonb;
  v_corrective jsonb;
  v_preventive jsonb;
  v_policy_links jsonb;
  v_reg_refs jsonb;
  v_comms jsonb;
  v_departments jsonb;
  v_branches jsonb;
  v_employees jsonb;
  v_total_cases integer := 0;
  v_open_cases integer := 0;
  v_closed_cases integer := 0;
  v_overdue_cases integer := 0;
  v_suppressed boolean := false;
  v_by_severity jsonb := '{}'::jsonb;
  v_by_category jsonb := '{}'::jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_er_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*), s.min_aggregation_threshold INTO v_settings, v_threshold
  FROM public.er_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_threshold := 5;
    v_settings := jsonb_build_object(
      'allow_identified_reporting', true,
      'allow_confidential_reporting', true,
      'allow_anonymous_reporting', false,
      'min_aggregation_threshold', 5,
      'signed_url_ttl_seconds', 120,
      'default_sla_days', 14,
      'auto_disciplinary_blocked', true
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id, 'case_number', c.case_number, 'category_code', c.category_code,
    'case_type', c.case_type, 'privacy_mode', c.privacy_mode, 'severity', c.severity,
    'priority', c.priority, 'status', c.status, 'workflow_stage', c.workflow_stage,
    'title', c.title, 'summary', c.summary, 'is_whistleblower', c.is_whistleblower,
    'retaliation_concern', c.retaliation_concern, 'due_date', c.due_date,
    'decision_summary', c.decision_summary, 'resolution_feedback', c.resolution_feedback,
    'reporter_display', CASE
      WHEN c.privacy_mode = 'ANONYMOUS' THEN 'Anonim'
      WHEN c.privacy_mode = 'CONFIDENTIAL' AND NOT v_ctx.can_view_confidential_vault THEN 'Dilindungi (Rahasia)'
      ELSE COALESCE((SELECT e.full_name FROM public.employees e WHERE e.id = c.identified_reporter_employee_id), 'Pelapor Terverifikasi')
    END,
    'created_at', c.created_at
  ) ORDER BY c.updated_at DESC), '[]'::jsonb) INTO v_cases
  FROM public.employee_relations_cases c
  WHERE c.tenant_id = p_tenant_id AND public.fn_er_can_access_case(c.tenant_id, c.id);

  SELECT COALESCE(jsonb_agg(to_jsonb(cat.*) ORDER BY cat.display_order, cat.name), '[]'::jsonb)
  INTO v_categories FROM public.employee_relations_case_categories cat
  WHERE cat.tenant_id = p_tenant_id AND cat.is_active = true;

  SELECT COALESCE(jsonb_agg(to_jsonb(inv.*) ORDER BY inv.updated_at DESC), '[]'::jsonb)
  INTO v_investigations FROM public.employee_relations_investigations inv
  WHERE inv.tenant_id = p_tenant_id AND public.fn_er_can_access_case(inv.tenant_id, inv.case_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(f.*) ORDER BY f.created_at DESC), '[]'::jsonb)
  INTO v_findings FROM public.investigation_findings f
  WHERE f.tenant_id = p_tenant_id AND public.fn_er_can_access_case(f.tenant_id, f.case_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ev.id, 'case_id', ev.case_id, 'original_filename', ev.original_filename,
    'description', ev.description, 'category', ev.category, 'mime_type', ev.mime_type,
    'file_size_bytes', ev.file_size_bytes, 'version_no', ev.version_no, 'created_at', ev.created_at
  ) ORDER BY ev.created_at DESC), '[]'::jsonb)
  INTO v_evidence FROM public.investigation_evidence ev
  WHERE ev.tenant_id = p_tenant_id AND public.fn_er_can_access_case(ev.tenant_id, ev.case_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(ms.*) ORDER BY ms.scheduled_at DESC), '[]'::jsonb)
  INTO v_mediations FROM public.mediation_sessions ms
  WHERE ms.tenant_id = p_tenant_id AND public.fn_er_can_access_case(ms.tenant_id, ms.case_id);

  IF v_ctx.can_manage_disciplinary THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(dc.*) ORDER BY dc.updated_at DESC), '[]'::jsonb)
    INTO v_disciplinary FROM public.disciplinary_cases dc WHERE dc.tenant_id = p_tenant_id;
  ELSE
    v_disciplinary := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(ca.*) ORDER BY ca.created_at DESC), '[]'::jsonb)
  INTO v_corrective FROM public.corrective_actions ca
  WHERE ca.tenant_id = p_tenant_id AND public.fn_er_can_access_case(ca.tenant_id, ca.case_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(pa.*) ORDER BY pa.created_at DESC), '[]'::jsonb)
  INTO v_preventive FROM public.preventive_actions pa
  WHERE pa.tenant_id = p_tenant_id AND public.fn_er_can_access_case(pa.tenant_id, pa.case_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(pl.*) ORDER BY pl.created_at DESC), '[]'::jsonb)
  INTO v_policy_links FROM public.er_case_policy_links pl
  WHERE pl.tenant_id = p_tenant_id AND public.fn_er_can_access_case(pl.tenant_id, pl.case_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', rr.id, 'code', rr.code, 'title', rr.title, 'source_tier', rr.source_tier,
    'effective_date', rr.effective_date, 'version', rr.version
  ) ORDER BY rr.code), '[]'::jsonb)
  INTO v_reg_refs FROM public.regulatory_references rr
  WHERE rr.tenant_id IS NULL OR rr.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(to_jsonb(cm.*) ORDER BY cm.created_at ASC), '[]'::jsonb)
  INTO v_comms FROM public.case_communications cm
  WHERE cm.tenant_id = p_tenant_id AND public.fn_er_can_access_case(cm.tenant_id, cm.case_id)
    AND (NOT cm.is_confidential_internal OR v_ctx.can_manage_cases OR v_ctx.can_investigate);

  -- Analytics with strict k-anonymity threshold = 5 default
  IF v_ctx.can_view_analytics THEN
    SELECT
      COUNT(*)::int,
      COUNT(*) FILTER (WHERE c.status NOT IN ('CLOSED', 'RESOLVED', 'REJECTED', 'WITHDRAWN'))::int,
      COUNT(*) FILTER (WHERE c.status IN ('CLOSED', 'RESOLVED'))::int,
      COUNT(*) FILTER (WHERE c.due_date < CURRENT_DATE AND c.status NOT IN ('CLOSED', 'RESOLVED', 'REJECTED', 'WITHDRAWN'))::int
    INTO v_total_cases, v_open_cases, v_closed_cases, v_overdue_cases
    FROM public.employee_relations_cases c
    WHERE c.tenant_id = p_tenant_id
      AND (p_department_id IS NULL OR c.department_id = p_department_id)
      AND (p_branch_id IS NULL OR c.branch_id = p_branch_id)
      AND (NULLIF(trim(COALESCE(p_severity, '')), '') IS NULL OR c.severity = upper(trim(p_severity)));

    v_suppressed := (v_total_cases > 0 AND v_total_cases < v_threshold);
    IF NOT v_suppressed AND v_total_cases >= v_threshold THEN
      SELECT COALESCE(jsonb_object_agg(sev, cnt), '{}'::jsonb) INTO v_by_severity
      FROM (
        SELECT severity AS sev, COUNT(*)::int AS cnt FROM public.employee_relations_cases c
        WHERE c.tenant_id = p_tenant_id
          AND (p_department_id IS NULL OR c.department_id = p_department_id)
          AND (p_branch_id IS NULL OR c.branch_id = p_branch_id)
        GROUP BY severity
      ) s;
      SELECT COALESCE(jsonb_object_agg(cat, cnt), '{}'::jsonb) INTO v_by_category
      FROM (
        SELECT category_code AS cat, COUNT(*)::int AS cnt FROM public.employee_relations_cases c
        WHERE c.tenant_id = p_tenant_id
          AND (p_department_id IS NULL OR c.department_id = p_department_id)
          AND (p_branch_id IS NULL OR c.branch_id = p_branch_id)
        GROUP BY category_code
      ) g;
    END IF;
  ELSE
    v_suppressed := true;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', d.id, 'name', d.name) ORDER BY d.name), '[]'::jsonb)
  INTO v_departments FROM public.departments d WHERE d.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', b.id, 'name', b.name) ORDER BY b.name), '[]'::jsonb)
  INTO v_branches FROM public.branches b WHERE b.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'full_name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
  INTO v_employees FROM public.employees e WHERE e.tenant_id = p_tenant_id AND e.is_active = true;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'is_hr_admin', v_ctx.is_hr_admin,
      'can_view_confidential_vault', v_ctx.can_view_confidential_vault,
      'can_manage_cases', v_ctx.can_manage_cases,
      'can_investigate', v_ctx.can_investigate,
      'can_mediate', v_ctx.can_mediate,
      'can_manage_disciplinary', v_ctx.can_manage_disciplinary,
      'can_view_analytics', v_ctx.can_view_analytics
    ),
    'cases', v_cases,
    'categories', v_categories,
    'investigations', v_investigations,
    'findings', v_findings,
    'evidence_items', v_evidence,
    'mediation_sessions', v_mediations,
    'disciplinary_cases', v_disciplinary,
    'corrective_actions', v_corrective,
    'preventive_actions', v_preventive,
    'policy_links', v_policy_links,
    'regulatory_references', v_reg_refs,
    'communications', v_comms,
    'departments', v_departments,
    'branches', v_branches,
    'employees', v_employees,
    'analytics', jsonb_build_object(
      'total_cases', CASE WHEN v_suppressed THEN 0 ELSE v_total_cases END,
      'open_cases', CASE WHEN v_suppressed THEN 0 ELSE v_open_cases END,
      'closed_cases', CASE WHEN v_suppressed THEN 0 ELSE v_closed_cases END,
      'overdue_cases', CASE WHEN v_suppressed THEN 0 ELSE v_overdue_cases END,
      'min_aggregation_threshold', v_threshold,
      'suppressed', v_suppressed,
      'by_severity', v_by_severity,
      'by_category', v_by_category,
      'privacy_notice', CASE WHEN v_suppressed
        THEN 'Analitik kelompok disembunyikan untuk melindungi privasi karena jumlah kasus di bawah ambang minimal (' || v_threshold || ').'
        ELSE 'Menampilkan agregat kasus terotorisasi tanpa mengekspos identitas pelapor.' END
    )
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_er_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb LANGUAGE sql SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$ SELECT public.rpc_er_bootstrap_filtered_v1(p_tenant_id, NULL, NULL, NULL); $$;

-- 30. Least-Privilege EXECUTE Grants (ZERO anon / PUBLIC)
REVOKE EXECUTE ON FUNCTION public.fn_er_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_er_can_access_case(uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_upsert_settings_v1(uuid, boolean, boolean, boolean, integer, integer, integer) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_submit_case_v1(uuid, text, text, text, text, text, text, text, boolean, boolean, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_manage_case_v1(uuid, uuid, text, text, uuid, text, boolean, text, text, text, uuid, text, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_manage_investigation_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, text, text, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_register_evidence_v1(uuid, uuid, uuid, text, text, text, text, text, bigint) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_log_evidence_access_v1(uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_manage_mediation_v1(uuid, text, uuid, uuid, timestamptz, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_manage_disciplinary_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_manage_capa_v1(uuid, text, text, uuid, uuid, text, text, uuid, date, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_post_message_v1(uuid, uuid, text, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_bootstrap_filtered_v1(uuid, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_er_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_er_upsert_settings_v1(uuid, boolean, boolean, boolean, integer, integer, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_submit_case_v1(uuid, text, text, text, text, text, text, text, boolean, boolean, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_manage_case_v1(uuid, uuid, text, text, uuid, text, boolean, text, text, text, uuid, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_manage_investigation_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, text, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_register_evidence_v1(uuid, uuid, uuid, text, text, text, text, text, bigint) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_log_evidence_access_v1(uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_manage_mediation_v1(uuid, text, uuid, uuid, timestamptz, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_manage_disciplinary_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_manage_capa_v1(uuid, text, text, uuid, uuid, text, text, uuid, date, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_post_message_v1(uuid, uuid, text, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_bootstrap_filtered_v1(uuid, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_er_bootstrap_v1(uuid) TO authenticated;

-- 31. Private Storage Bucket `er-case-evidence` (public = false, 10 MB cap)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'er-case-evidence', 'er-case-evidence', false, 10485760,
  ARRAY[
    'application/pdf', 'image/png', 'image/jpeg', 'image/webp',
    'text/plain', 'application/msword',
    'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
    'audio/mpeg', 'audio/mp4', 'audio/wav'
  ]
)
ON CONFLICT (id) DO NOTHING;

DROP POLICY IF EXISTS "er_evidence_storage_select" ON storage.objects;
CREATE POLICY "er_evidence_storage_select" ON storage.objects
FOR SELECT TO authenticated USING (
  bucket_id = 'er-case-evidence'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND public.fn_er_can_access_case(m.tenant_id, NULLIF(split_part(name, '/', 2), '')::uuid)
  )
);

DROP POLICY IF EXISTS "er_evidence_storage_insert" ON storage.objects;
CREATE POLICY "er_evidence_storage_insert" ON storage.objects
FOR INSERT TO authenticated WITH CHECK (
  bucket_id = 'er-case-evidence'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND public.fn_er_can_access_case(m.tenant_id, NULLIF(split_part(name, '/', 2), '')::uuid)
  )
);

-- 32. Safe Realtime Publication (ONLY non-sensitive workflow metadata tables!)
DO $$
DECLARE
  tbl text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH tbl IN ARRAY ARRAY[
      'employee_relations_cases',
      'employee_relations_case_assignments',
      'investigation_tasks',
      'mediation_sessions',
      'corrective_actions',
      'preventive_actions'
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
