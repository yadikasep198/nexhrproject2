-- =============================================================================
-- NexHR Migration: Phase 10F — Customer Onboarding & Support Ecosystem
-- Date: 2026-12-28
-- Strictly additive, idempotent extension of Phase 10C/10D/10E & UI-01..06.
-- Reuses existing tables (NO duplicates):
--   tenants, tenant_onboarding_steps (10C), platform_support_access_grants (10C/10E),
--   notifications (UI-01F), notification_delivery_logs (09G), audit_logs (UI-02/10E).
-- Avoids collision with employee onboarding tables (ui04: onboarding_processes/tasks)
--   by prefixing customer/tenant tables with tenant_onboarding_*.
-- Note: Draft SQL in repository — live Supabase execution, Storage buckets,
--   email/push gateways, and pg_cron SLA monitors require live project setup.
-- =============================================================================

-- 1. 16-Stage Customer Onboarding Journeys (extends Phase 10C tenant_onboarding_steps)
CREATE TABLE IF NOT EXISTS public.tenant_onboarding_journeys (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  current_stage text NOT NULL DEFAULT 'SUBSCRIPTION_SELECTION' CHECK (current_stage IN (
    'SUBSCRIPTION_SELECTION', 'COMPANY_REGISTRATION', 'TENANT_PROVISIONING',
    'ACCOUNT_VERIFICATION', 'TENANT_OWNER_ACTIVATION', 'COMPANY_PROFILE_SETUP',
    'BRANCH_LOCATION_SETUP', 'ORG_STRUCTURE_SETUP', 'POSITION_JOB_LEVEL_SETUP',
    'WORK_SCHEDULE_CONFIG', 'ATTENDANCE_LEAVE_POLICY', 'EMPLOYEE_DATA_MIGRATION',
    'ROLE_PERMISSION_CONFIG', 'APPROVAL_WORKFLOW_SETUP', 'INITIAL_VALIDATION',
    'GO_LIVE_READINESS'
  )),
  is_go_live_ready boolean NOT NULL DEFAULT false,
  go_live_confirmed_at timestamptz NULL,
  go_live_confirmed_by_user_id uuid NULL,
  applied_template_code text NULL,
  revision_number integer NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Tenant Onboarding Task Management (distinct from UI-04 employee onboarding_tasks)
CREATE TABLE IF NOT EXISTS public.tenant_onboarding_tasks (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  stage_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  ownership_type text NOT NULL CHECK (ownership_type IN ('CUSTOMER', 'NEXHR_INTERNAL')),
  owner_user_id uuid NULL,
  priority text NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'BLOCKED', 'COMPLETED', 'SKIPPED_OPTIONAL')),
  is_optional boolean NOT NULL DEFAULT false,
  depends_on_task_id uuid NULL REFERENCES public.tenant_onboarding_tasks(id) ON DELETE SET NULL,
  due_date date NULL,
  notes text NOT NULL DEFAULT '',
  completion_evidence_ref text NULL,
  reminder_enabled boolean NOT NULL DEFAULT true,
  reminder_days_before integer NOT NULL DEFAULT 2 CHECK (reminder_days_before BETWEEN 0 AND 30),
  completed_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_tenant_onb_tasks_tenant_status
  ON public.tenant_onboarding_tasks (tenant_id, status, due_date);

-- 3. Guided Setup Wizard Drafts (save/resume, draft validation before publish)
CREATE TABLE IF NOT EXISTS public.tenant_setup_wizard_drafts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  active_step_index integer NOT NULL DEFAULT 0 CHECK (active_step_index >= 0),
  draft_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  validation_errors jsonb NOT NULL DEFAULT '[]'::jsonb,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'VALIDATED', 'PUBLISHED')),
  revision_number integer NOT NULL DEFAULT 1,
  last_saved_by_user_id uuid NULL,
  published_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Optional Editable Industry Onboarding Templates (NOT verified legal mandates)
CREATE TABLE IF NOT EXISTS public.industry_onboarding_templates (
  code text PRIMARY KEY,
  industry_name text NOT NULL,
  description text NOT NULL,
  departments_payload jsonb NOT NULL DEFAULT '[]'::jsonb,
  roles_payload jsonb NOT NULL DEFAULT '[]'::jsonb,
  policy_suggestions_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  is_legal_advice boolean NOT NULL DEFAULT false CHECK (is_legal_advice = false),
  is_active boolean NOT NULL DEFAULT true,
  version_number integer NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Employee & HR Data Import Jobs (safe batch processing + idempotency)
CREATE TABLE IF NOT EXISTS public.data_import_jobs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL CHECK (entity_type IN (
    'EMPLOYEES', 'ORG_STRUCTURE', 'ATTENDANCE_HISTORY',
    'LEAVE_BALANCES', 'PAYROLL_OPENING_BALANCES', 'DOCUMENTS'
  )),
  source_format text NOT NULL CHECK (source_format IN ('CSV', 'XLSX')),
  source_filename text NOT NULL,
  source_system_label text NOT NULL DEFAULT 'Spreadsheet',
  column_mapping jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL DEFAULT 'UPLOADED' CHECK (status IN (
    'UPLOADED', 'VALIDATED', 'PREVIEWED', 'PROCESSING',
    'COMPLETED', 'PARTIAL_FAILURE', 'FAILED'
  )),
  total_rows integer NOT NULL DEFAULT 0 CHECK (total_rows >= 0),
  valid_rows integer NOT NULL DEFAULT 0 CHECK (valid_rows >= 0),
  imported_rows integer NOT NULL DEFAULT 0 CHECK (imported_rows >= 0),
  duplicate_rows integer NOT NULL DEFAULT 0 CHECK (duplicate_rows >= 0),
  error_rows integer NOT NULL DEFAULT 0 CHECK (error_rows >= 0),
  retry_of_job_id uuid NULL REFERENCES public.data_import_jobs(id) ON DELETE SET NULL,
  idempotency_key text NOT NULL,
  created_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  completed_at timestamptz NULL,
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_data_import_jobs_tenant_created
  ON public.data_import_jobs (tenant_id, created_at DESC);

-- 6. Import Row Records (never silently discard invalid or duplicate rows)
CREATE TABLE IF NOT EXISTS public.data_import_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  job_id uuid NOT NULL REFERENCES public.data_import_jobs(id) ON DELETE CASCADE,
  row_number integer NOT NULL CHECK (row_number >= 1),
  dedup_key text NULL,
  raw_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  normalized_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL CHECK (status IN ('VALID', 'INVALID', 'DUPLICATE', 'IMPORTED', 'SKIPPED')),
  error_messages jsonb NOT NULL DEFAULT '[]'::jsonb,
  retry_count integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (job_id, row_number)
);
CREATE INDEX IF NOT EXISTS idx_data_import_records_job_status
  ON public.data_import_records (job_id, status);

-- 7. Immutable Data Migration Audit Trail
CREATE TABLE IF NOT EXISTS public.migration_audit_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  job_id uuid NULL REFERENCES public.data_import_jobs(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  source_label text NOT NULL,
  source_to_target_mapping jsonb NOT NULL DEFAULT '{}'::jsonb,
  checksum_sha256 text NULL,
  affected_rows integer NOT NULL DEFAULT 0,
  outcome text NOT NULL CHECK (outcome IN ('SUCCESS', 'PARTIAL', 'FAILED', 'ROLLED_BACK')),
  actor_user_id uuid NOT NULL,
  reason text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);
DROP TRIGGER IF EXISTS trg_migration_audit_immutable ON public.migration_audit_records;
CREATE TRIGGER trg_migration_audit_immutable
  BEFORE UPDATE OR DELETE ON public.migration_audit_records
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

-- 8. Help Center & Knowledge Base (distinct from AI Copilot RAG docs)
CREATE TABLE IF NOT EXISTS public.kb_articles (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  slug text NOT NULL UNIQUE,
  category text NOT NULL CHECK (category IN (
    'GETTING_STARTED', 'COMPANY_SETUP', 'EMPLOYEE_MANAGEMENT', 'ATTENDANCE',
    'LEAVE', 'PAYROLL', 'ORGANIZATION_MANAGEMENT', 'SUBSCRIPTION_BILLING',
    'SECURITY_ADMIN', 'TROUBLESHOOTING'
  )),
  title text NOT NULL,
  summary text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
  is_official_verified boolean NOT NULL DEFAULT false,
  current_version integer NOT NULL DEFAULT 1,
  audience text NOT NULL DEFAULT 'TENANT_ALL' CHECK (audience IN ('PUBLIC', 'TENANT_ALL', 'TENANT_ADMIN', 'INTERNAL_ONLY')),
  related_slugs jsonb NOT NULL DEFAULT '[]'::jsonb,
  helpful_count integer NOT NULL DEFAULT 0,
  not_helpful_count integer NOT NULL DEFAULT 0,
  updated_at timestamptz NOT NULL DEFAULT now(),
  published_at timestamptz NULL
);

CREATE TABLE IF NOT EXISTS public.kb_article_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  article_id uuid NOT NULL REFERENCES public.kb_articles(id) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  body_markdown text NOT NULL,
  change_note text NOT NULL DEFAULT '',
  authored_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (article_id, version_number)
);

CREATE TABLE IF NOT EXISTS public.kb_article_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  article_id uuid NOT NULL REFERENCES public.kb_articles(id) ON DELETE CASCADE,
  user_id uuid NOT NULL,
  is_helpful boolean NOT NULL,
  comment text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, article_id, user_id)
);

-- 9. Configurable Support SLA Policies (separate from actual measured metrics)
CREATE TABLE IF NOT EXISTS public.support_sla_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  plan_code text NULL,
  priority text NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
  business_hours_label text NOT NULL DEFAULT 'Senin-Jumat 09:00-17:00 WIB',
  first_response_target_minutes integer NOT NULL CHECK (first_response_target_minutes > 0),
  resolution_target_minutes integer NOT NULL CHECK (resolution_target_minutes >= first_response_target_minutes),
  escalation_after_minutes integer NOT NULL CHECK (escalation_after_minutes > 0),
  is_commercially_committed boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_support_sla_plan_priority
  ON public.support_sla_policies (COALESCE(plan_code, '__DEFAULT__'), priority);

-- 10. Support Tickets (7-state lifecycle, tenant isolated)
CREATE TABLE IF NOT EXISTS public.support_tickets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  ticket_number text NOT NULL UNIQUE,
  category text NOT NULL CHECK (category IN (
    'ONBOARDING', 'IMPORT_MIGRATION', 'ATTENDANCE', 'LEAVE',
    'PAYROLL', 'BILLING', 'SECURITY_ACCESS', 'BUG', 'FEATURE_REQUEST', 'OTHER'
  )),
  subject text NOT NULL,
  description text NOT NULL,
  priority text NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'URGENT')),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN (
    'OPEN', 'TRIAGED', 'IN_PROGRESS', 'WAITING_FOR_CUSTOMER',
    'WAITING_FOR_NEXHR', 'RESOLVED', 'CLOSED'
  )),
  created_by_user_id uuid NOT NULL,
  assigned_agent_user_id uuid NULL,
  sla_response_target_at timestamptz NULL,
  sla_resolution_target_at timestamptz NULL,
  first_responded_at timestamptz NULL,
  resolved_at timestamptz NULL,
  closed_at timestamptz NULL,
  reopened_count integer NOT NULL DEFAULT 0,
  revision_number integer NOT NULL DEFAULT 1,
  idempotency_key text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_support_tickets_idempotency
  ON public.support_tickets (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_support_tickets_tenant_status
  ON public.support_tickets (tenant_id, status, updated_at DESC);

-- 11. Ticket Messages (strict CUSTOMER_VISIBLE vs INTERNAL_NOTE separation)
CREATE TABLE IF NOT EXISTS public.support_ticket_messages (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  ticket_id uuid NOT NULL REFERENCES public.support_tickets(id) ON DELETE CASCADE,
  author_user_id uuid NOT NULL,
  author_side text NOT NULL CHECK (author_side IN ('CUSTOMER', 'NEXHR_SUPPORT')),
  visibility text NOT NULL CHECK (visibility IN ('CUSTOMER_VISIBLE', 'INTERNAL_NOTE')),
  body text NOT NULL,
  attachment_refs jsonb NOT NULL DEFAULT '[]'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_support_ticket_msgs_ticket
  ON public.support_ticket_messages (ticket_id, created_at ASC);

CREATE TABLE IF NOT EXISTS public.support_ticket_assignments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  ticket_id uuid NOT NULL REFERENCES public.support_tickets(id) ON DELETE CASCADE,
  assigned_to_user_id uuid NULL,
  assigned_by_user_id uuid NOT NULL,
  note text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.support_escalation_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  ticket_id uuid NOT NULL REFERENCES public.support_tickets(id) ON DELETE CASCADE,
  reason text NOT NULL,
  escalated_to_level text NOT NULL DEFAULT 'L2_SUPPORT',
  triggered_by_user_id uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 12. Internal Customer Success Management (STRICTLY HIDDEN from tenant users)
CREATE TABLE IF NOT EXISTS public.customer_success_profiles (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE RESTRICT,
  csm_owner_user_id uuid NULL,
  health_indicator text NOT NULL DEFAULT 'UNKNOWN' CHECK (health_indicator IN ('UNKNOWN', 'HEALTHY', 'WATCH', 'AT_RISK')),
  adoption_score_note text NOT NULL DEFAULT 'Belum ada telemetri live.',
  renewal_risk_note text NOT NULL DEFAULT '',
  internal_notes text NOT NULL DEFAULT '',
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.customer_success_tasks (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assigned_csm_user_id uuid NULL,
  title text NOT NULL,
  due_date date NULL,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'COMPLETED', 'CANCELED')),
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 13. Customer Feedback & Satisfaction (no fabricated metrics)
CREATE TABLE IF NOT EXISTS public.customer_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  submitted_by_user_id uuid NOT NULL,
  category text NOT NULL CHECK (category IN (
    'SUPPORT_TICKET', 'KNOWLEDGE_ARTICLE', 'ONBOARDING', 'PRODUCT', 'FEATURE_REQUEST'
  )),
  related_entity_id uuid NULL,
  rating integer NULL CHECK (rating IS NULL OR (rating BETWEEN 1 AND 5)),
  written_feedback text NOT NULL DEFAULT '',
  follow_up_status text NOT NULL DEFAULT 'NEW' CHECK (follow_up_status IN ('NEW', 'REVIEWED', 'ACTIONED', 'CLOSED')),
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_customer_feedback_tenant
  ON public.customer_feedback (tenant_id, created_at DESC);

-- 14. Deduplicated Support & Onboarding Notification Events
CREATE TABLE IF NOT EXISTS public.support_notification_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  recipient_user_id uuid NOT NULL,
  event_type text NOT NULL,
  channel text NOT NULL CHECK (channel IN ('IN_APP', 'EMAIL', 'PUSH', 'WHATSAPP')),
  delivery_status text NOT NULL DEFAULT 'QUEUED' CHECK (delivery_status IN ('QUEUED', 'DELIVERED', 'FAILED', 'PROVIDER_NOT_CONFIGURED')),
  title text NOT NULL,
  body text NOT NULL,
  idempotency_key text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

-- 15. Enable Strict RLS on all Phase 10F tables
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tenant_onboarding_journeys',
    'tenant_onboarding_tasks',
    'tenant_setup_wizard_drafts',
    'industry_onboarding_templates',
    'data_import_jobs',
    'data_import_records',
    'migration_audit_records',
    'kb_articles',
    'kb_article_versions',
    'kb_article_feedback',
    'support_sla_policies',
    'support_tickets',
    'support_ticket_messages',
    'support_ticket_assignments',
    'support_escalation_events',
    'customer_success_profiles',
    'customer_success_tasks',
    'customer_feedback',
    'support_notification_events'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- Tenant-scoped policies (strictly exclude PLATFORM_SUPER_ADMIN from tenant client surface)
DROP POLICY IF EXISTS t_onb_journeys_select_own ON public.tenant_onboarding_journeys;
CREATE POLICY t_onb_journeys_select_own ON public.tenant_onboarding_journeys
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.view')
  );

DROP POLICY IF EXISTS t_onb_tasks_select_own ON public.tenant_onboarding_tasks;
CREATE POLICY t_onb_tasks_select_own ON public.tenant_onboarding_tasks
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND ownership_type = 'CUSTOMER'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.view')
  );

DROP POLICY IF EXISTS t_wizard_drafts_select_own ON public.tenant_setup_wizard_drafts;
CREATE POLICY t_wizard_drafts_select_own ON public.tenant_setup_wizard_drafts
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.view')
  );

DROP POLICY IF EXISTS ind_templates_select_active ON public.industry_onboarding_templates;
CREATE POLICY ind_templates_select_active ON public.industry_onboarding_templates
  FOR SELECT TO authenticated USING (is_active = true);

DROP POLICY IF EXISTS import_jobs_select_own ON public.data_import_jobs;
CREATE POLICY import_jobs_select_own ON public.data_import_jobs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.user.manage')
  );

DROP POLICY IF EXISTS import_records_select_own ON public.data_import_records;
CREATE POLICY import_records_select_own ON public.data_import_records
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.user.manage')
  );

DROP POLICY IF EXISTS migration_audit_select_own ON public.migration_audit_records;
CREATE POLICY migration_audit_select_own ON public.migration_audit_records
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.audit.view')
  );

DROP POLICY IF EXISTS kb_articles_select_published ON public.kb_articles;
CREATE POLICY kb_articles_select_published ON public.kb_articles
  FOR SELECT TO authenticated USING (
    status = 'PUBLISHED'
    AND audience IN ('PUBLIC', 'TENANT_ALL', 'TENANT_ADMIN')
  );

DROP POLICY IF EXISTS kb_versions_select_published ON public.kb_article_versions;
CREATE POLICY kb_versions_select_published ON public.kb_article_versions
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.kb_articles a
      WHERE a.id = kb_article_versions.article_id
        AND a.status = 'PUBLISHED'
        AND a.audience IN ('PUBLIC', 'TENANT_ALL', 'TENANT_ADMIN')
    )
  );

DROP POLICY IF EXISTS kb_feedback_select_own ON public.kb_article_feedback;
CREATE POLICY kb_feedback_select_own ON public.kb_article_feedback
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND user_id = auth.uid()
  );

DROP POLICY IF EXISTS sla_policies_select_active ON public.support_sla_policies;
CREATE POLICY sla_policies_select_active ON public.support_sla_policies
  FOR SELECT TO authenticated USING (is_active = true);

DROP POLICY IF EXISTS support_tickets_select_own ON public.support_tickets;
CREATE POLICY support_tickets_select_own ON public.support_tickets
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      created_by_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'tenant.dashboard.view')
    )
  );

-- CRITICAL PRIVACY BARRIER: Tenant users can ONLY read CUSTOMER_VISIBLE messages!
DROP POLICY IF EXISTS support_msgs_select_customer_only ON public.support_ticket_messages;
CREATE POLICY support_msgs_select_customer_only ON public.support_ticket_messages
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND visibility = 'CUSTOMER_VISIBLE'
    AND EXISTS (
      SELECT 1 FROM public.support_tickets t
      WHERE t.id = support_ticket_messages.ticket_id
        AND t.tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    )
  );

-- Strictly deny internal support assignments, escalations & Customer Success tables to tenant users
DROP POLICY IF EXISTS support_assign_deny_tenant ON public.support_ticket_assignments;
CREATE POLICY support_assign_deny_tenant ON public.support_ticket_assignments
  FOR SELECT USING (false);

DROP POLICY IF EXISTS support_esc_deny_tenant ON public.support_escalation_events;
CREATE POLICY support_esc_deny_tenant ON public.support_escalation_events
  FOR SELECT USING (false);

DROP POLICY IF EXISTS cs_profiles_deny_tenant ON public.customer_success_profiles;
CREATE POLICY cs_profiles_deny_tenant ON public.customer_success_profiles
  FOR SELECT USING (false);

DROP POLICY IF EXISTS cs_tasks_deny_tenant ON public.customer_success_tasks;
CREATE POLICY cs_tasks_deny_tenant ON public.customer_success_tasks
  FOR SELECT USING (false);

DROP POLICY IF EXISTS customer_feedback_select_own ON public.customer_feedback;
CREATE POLICY customer_feedback_select_own ON public.customer_feedback
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      submitted_by_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'tenant.audit.view')
    )
  );

DROP POLICY IF EXISTS support_notif_select_own ON public.support_notification_events;
CREATE POLICY support_notif_select_own ON public.support_notification_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND recipient_user_id = auth.uid()
  );

-- 16. Hardened SECURITY DEFINER RPCs
CREATE OR REPLACE FUNCTION public.rpc_transition_support_ticket(
  p_tenant_id uuid,
  p_ticket_id uuid,
  p_target_status text,
  p_expected_revision integer,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_ticket public.support_tickets%ROWTYPE;
  v_allowed boolean := false;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant or unauthorized ticket transition denied';
  END IF;

  SELECT * INTO v_ticket FROM public.support_tickets
  WHERE id = p_ticket_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Support ticket not found in tenant';
  END IF;
  IF v_ticket.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale support ticket revision';
  END IF;

  -- Customer-side permitted transitions only (triage/assign/resolve stay internal NexHR support)
  v_allowed := (
    (v_ticket.status = 'WAITING_FOR_CUSTOMER' AND p_target_status = 'WAITING_FOR_NEXHR')
    OR (v_ticket.status = 'RESOLVED' AND p_target_status IN ('CLOSED', 'OPEN'))
    OR (v_ticket.status IN ('OPEN', 'WAITING_FOR_CUSTOMER', 'WAITING_FOR_NEXHR') AND p_target_status = 'CLOSED')
  );
  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Transition % -> % is not permitted for tenant user', v_ticket.status, p_target_status;
  END IF;

  UPDATE public.support_tickets
  SET status = p_target_status,
      reopened_count = CASE WHEN v_ticket.status = 'RESOLVED' AND p_target_status = 'OPEN' THEN reopened_count + 1 ELSE reopened_count END,
      closed_at = CASE WHEN p_target_status = 'CLOSED' THEN now() ELSE closed_at END,
      revision_number = revision_number + 1,
      updated_at = now()
  WHERE id = p_ticket_id;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, outcome, reason, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'SUPPORT_TICKET_' || p_target_status, 'support_tickets', p_ticket_id,
    'SUCCESS', coalesce(nullif(trim(p_reason), ''), 'Customer ticket transition'),
    jsonb_build_object('from_status', v_ticket.status, 'to_status', p_target_status)
  );

  RETURN jsonb_build_object('ticket_id', p_ticket_id, 'status', p_target_status, 'revision', v_ticket.revision_number + 1);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_transition_support_ticket(uuid, uuid, text, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_transition_support_ticket(uuid, uuid, text, integer, text) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.rpc_add_ticket_message(
  p_tenant_id uuid,
  p_ticket_id uuid,
  p_visibility text,
  p_body text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_msg_id uuid;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant or unauthorized ticket reply denied';
  END IF;
  IF p_visibility <> 'CUSTOMER_VISIBLE' THEN
    RAISE EXCEPTION 'Tenant callers cannot create INTERNAL_NOTE messages';
  END IF;
  IF length(coalesce(trim(p_body), '')) < 2 THEN
    RAISE EXCEPTION 'Message body cannot be empty';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.support_tickets WHERE id = p_ticket_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Support ticket not found in tenant';
  END IF;

  INSERT INTO public.support_ticket_messages (
    tenant_id, ticket_id, author_user_id, author_side, visibility, body
  ) VALUES (
    p_tenant_id, p_ticket_id, auth.uid(), 'CUSTOMER', 'CUSTOMER_VISIBLE', trim(p_body)
  ) RETURNING id INTO v_msg_id;

  UPDATE public.support_tickets
  SET status = CASE WHEN status = 'WAITING_FOR_CUSTOMER' THEN 'WAITING_FOR_NEXHR' ELSE status END,
      revision_number = revision_number + 1,
      updated_at = now()
  WHERE id = p_ticket_id;

  RETURN jsonb_build_object('message_id', v_msg_id, 'visibility', 'CUSTOMER_VISIBLE');
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_add_ticket_message(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_add_ticket_message(uuid, uuid, text, text) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.rpc_submit_customer_feedback(
  p_tenant_id uuid,
  p_category text,
  p_related_entity_id uuid,
  p_rating integer,
  p_written_feedback text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_id uuid;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant feedback submission denied';
  END IF;
  IF p_rating IS NOT NULL AND (p_rating < 1 OR p_rating > 5) THEN
    RAISE EXCEPTION 'Rating must be between 1 and 5';
  END IF;

  INSERT INTO public.customer_feedback (
    tenant_id, submitted_by_user_id, category, related_entity_id, rating, written_feedback
  ) VALUES (
    p_tenant_id, auth.uid(), p_category, p_related_entity_id, p_rating, coalesce(trim(p_written_feedback), '')
  ) RETURNING id INTO v_id;

  RETURN jsonb_build_object('feedback_id', v_id, 'status', 'NEW');
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_submit_customer_feedback(uuid, text, uuid, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_customer_feedback(uuid, text, uuid, integer, text) TO authenticated, service_role;

-- =============================================================================
-- MANUAL ROLLBACK NOTES (execute only if reverting Phase 10F):
-- DROP FUNCTION IF EXISTS public.rpc_submit_customer_feedback(uuid, text, uuid, integer, text);
-- DROP FUNCTION IF EXISTS public.rpc_add_ticket_message(uuid, uuid, text, text);
-- DROP FUNCTION IF EXISTS public.rpc_transition_support_ticket(uuid, uuid, text, integer, text);
-- DROP TRIGGER IF EXISTS trg_migration_audit_immutable ON public.migration_audit_records;
-- DROP TABLE IF EXISTS public.support_notification_events, public.customer_feedback,
--   public.customer_success_tasks, public.customer_success_profiles,
--   public.support_escalation_events, public.support_ticket_assignments,
--   public.support_ticket_messages, public.support_tickets, public.support_sla_policies,
--   public.kb_article_feedback, public.kb_article_versions, public.kb_articles,
--   public.migration_audit_records, public.data_import_records, public.data_import_jobs,
--   public.industry_onboarding_templates, public.tenant_setup_wizard_drafts,
--   public.tenant_onboarding_tasks, public.tenant_onboarding_journeys CASCADE;
-- =============================================================================
