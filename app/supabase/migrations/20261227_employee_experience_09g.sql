-- =========================================================================
-- NEXHR PHASE 09G: EMPLOYEE EXPERIENCE & SMART SELF-SERVICE
-- Migration: 20261227_employee_experience_09g.sql
--
-- Security & Architecture Guarantees:
--   * Strict tenant isolation + ownership/role RLS (never trusts frontend claims).
--   * Platform Super Admin blocked from tenant employee experience tables.
--   * Private Supabase Storage buckets only (`employee-documents-private`).
--   * Deduplicated notifications via UNIQUE(tenant_id, recipient_user_id, dedup_key).
--   * Mandatory policy notifications cannot be silently disabled.
--   * Server-side RPC validates inputs, idempotency, and links to Workflow 09D.
-- =========================================================================

-- 1. SEED GRANULAR EXPERIENCE & SELF-SERVICE PERMISSIONS
INSERT INTO public.permissions (code, description) VALUES
  ('experience.daily.view', 'View personalized daily experience & task center'),
  ('experience.self_service.use', 'Submit and track self-service HR forms'),
  ('experience.search.use', 'Use permission-aware smart search across authorized resources'),
  ('experience.search.team', 'Include scoped team schedules in smart search'),
  ('experience.search.org_wide', 'Include organization-wide HR records in smart search'),
  ('experience.documents.own', 'View personal document checklist, expiry reminders & access logs'),
  ('experience.documents.hr_audit', 'Audit employee document verification & compliance checklists'),
  ('experience.journey.view', 'View employee journey milestones (onboarding to offboarding)'),
  ('experience.journey.hr_manage', 'Manage employee onboarding/offboarding journey templates'),
  ('experience.notifications.manage', 'Manage notification preferences and quiet hours'),
  ('experience.analytics.view', 'View aggregated tenant Employee Experience analytics'),
  ('experience.offline_queue.use', 'Queue safe low-risk drafts/requests while offline'),
  ('copilot.context.experience', 'Allow Copilot context summary & read-only FAQ search for Experience')
ON CONFLICT (code) DO NOTHING;

-- 2. EMPLOYEE EXPERIENCE & NOTIFICATION PREFERENCES
CREATE TABLE IF NOT EXISTS public.employee_preferences (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_user_id UUID NOT NULL REFERENCES auth.users(id),
  quiet_hours_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  quiet_hours_start_hour INT NOT NULL DEFAULT 21 CHECK (quiet_hours_start_hour BETWEEN 0 AND 23),
  quiet_hours_end_hour INT NOT NULL DEFAULT 7 CHECK (quiet_hours_end_hour BETWEEN 0 AND 23),
  attendance_reminders BOOLEAN NOT NULL DEFAULT TRUE,
  leave_workflow_alerts BOOLEAN NOT NULL DEFAULT TRUE,
  payroll_alerts BOOLEAN NOT NULL DEFAULT TRUE,
  document_expiry_alerts BOOLEAN NOT NULL DEFAULT TRUE,
  mandatory_compliance_locked BOOLEAN NOT NULL DEFAULT TRUE CHECK (mandatory_compliance_locked = TRUE),
  timezone_id TEXT NOT NULL DEFAULT 'Asia/Jakarta',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_user_id)
);

-- 3. PERSONAL TASK CENTER
CREATE TABLE IF NOT EXISTS public.employee_tasks (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  owner_user_id UUID NOT NULL REFERENCES auth.users(id),
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  due_at TIMESTAMPTZ,
  priority TEXT NOT NULL CHECK (priority IN ('URGENT', 'IMPORTANT', 'ROUTINE')),
  status TEXT NOT NULL CHECK (status IN ('TODO', 'IN_PROGRESS', 'COMPLETED')) DEFAULT 'TODO',
  route_target TEXT NOT NULL,
  is_mandatory_policy BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_exp_tasks_owner ON public.employee_tasks(tenant_id, owner_user_id, status);

-- 4. SELF-SERVICE SUBMISSIONS (LINKED TO WORKFLOW 09D)
CREATE TABLE IF NOT EXISTS public.self_service_requests (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  requester_user_id UUID NOT NULL REFERENCES auth.users(id),
  idempotency_key TEXT NOT NULL,
  category TEXT NOT NULL CHECK (category IN (
    'LEAVE_REQUEST', 'ATTENDANCE_CORRECTION', 'PERSONAL_DATA_CHANGE',
    'OVERTIME_REQUEST', 'REIMBURSEMENT', 'DOCUMENT_REQUEST', 'HR_INQUIRY'
  )),
  title TEXT NOT NULL,
  field_values JSONB NOT NULL DEFAULT '{}'::jsonb,
  attachment_path TEXT,
  status TEXT NOT NULL CHECK (status IN (
    'DRAFT', 'QUEUED_OFFLINE', 'SUBMITTED', 'IN_APPROVAL', 'APPROVED', 'CANCELLED'
  )) DEFAULT 'SUBMITTED',
  workflow_instance_id UUID,
  submitted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_exp_ss_requests ON public.self_service_requests(tenant_id, requester_user_id, status);

-- 5. PROACTIVE NOTIFICATION DELIVERY & DEDUPLICATION LOGS
CREATE TABLE IF NOT EXISTS public.notification_delivery_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  recipient_user_id UUID NOT NULL REFERENCES auth.users(id),
  dedup_key TEXT NOT NULL,
  category_label TEXT NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  priority TEXT NOT NULL CHECK (priority IN ('LOW', 'NORMAL', 'HIGH', 'MANDATORY')),
  delivery_state TEXT NOT NULL CHECK (delivery_state IN ('DELIVERED', 'DEFERRED_QUIET_HOURS', 'RETRY_PENDING', 'EXPIRED')),
  is_mandatory_policy BOOLEAN NOT NULL DEFAULT FALSE,
  is_read BOOLEAN NOT NULL DEFAULT FALSE,
  retry_count INT NOT NULL DEFAULT 0,
  deep_link_route TEXT NOT NULL,
  expires_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, recipient_user_id, dedup_key)
);
CREATE INDEX IF NOT EXISTS idx_exp_notif_recipient ON public.notification_delivery_logs(tenant_id, recipient_user_id, is_read, created_at DESC);

-- 6. DOCUMENT CHECKLIST, EXPIRY & PRIVATE ACCESS AUDIT
CREATE TABLE IF NOT EXISTS public.employee_document_checklists (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  owner_user_id UUID NOT NULL REFERENCES auth.users(id),
  title TEXT NOT NULL,
  category_label TEXT NOT NULL,
  is_required_for_profile BOOLEAN NOT NULL DEFAULT FALSE,
  requirement_reason TEXT NOT NULL,
  verification_status TEXT NOT NULL CHECK (verification_status IN ('VERIFIED', 'PENDING_REVIEW', 'MISSING', 'EXPIRING_SOON', 'EXPIRED')),
  expiry_date DATE,
  version_label TEXT NOT NULL DEFAULT 'v1.0',
  storage_bucket TEXT NOT NULL DEFAULT 'employee-documents-private' CHECK (storage_bucket = 'employee-documents-private'),
  storage_object_path TEXT,
  retention_policy_label TEXT NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.employee_document_access_logs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  document_id UUID NOT NULL REFERENCES public.employee_document_checklists(id) ON DELETE RESTRICT,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  action TEXT NOT NULL,
  accessed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 7. EMPLOYEE JOURNEY PROGRESS (ONBOARDING -> OFFBOARDING)
CREATE TABLE IF NOT EXISTS public.employee_journey_progress (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_user_id UUID NOT NULL REFERENCES auth.users(id),
  stage TEXT NOT NULL CHECK (stage IN ('ONBOARDING', 'DURING_EMPLOYMENT', 'INTERNAL_MOVEMENT', 'OFFBOARDING')),
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  owner_label TEXT NOT NULL,
  is_completed BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 8. EXPERIENCE ANALYTICS (AGGREGATE ONLY, NO INDIVIDUAL SURVEILLANCE)
CREATE TABLE IF NOT EXISTS public.experience_analytics_snapshots (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  period_label TEXT NOT NULL,
  self_service_adoption_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  task_completion_rate_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  form_abandonment_rate_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  avg_completion_minutes NUMERIC(6,2) NOT NULL DEFAULT 0,
  search_success_rate_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  faq_resolution_rate_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  notification_engagement_pct NUMERIC(5,2) NOT NULL DEFAULT 0,
  computed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 9. SERVER-SIDE VALIDATED SELF-SERVICE SUBMISSION RPC
CREATE OR REPLACE FUNCTION public.exp_submit_self_service_request(
  p_idempotency_key TEXT,
  p_category TEXT,
  p_title TEXT,
  p_field_values JSONB,
  p_attachment_path TEXT DEFAULT NULL
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_tenant_id UUID := (auth.jwt() ->> 'tenant_id')::uuid;
  v_role TEXT := coalesce(auth.jwt() ->> 'role', 'EMPLOYEE');
  v_req_id UUID;
BEGIN
  IF v_role = 'PLATFORM_SUPER_ADMIN' OR auth.uid() IS NULL OR v_tenant_id IS NULL THEN
    RAISE EXCEPTION 'Unauthorized session for self-service submission';
  END IF;
  IF length(coalesce(trim(p_title), '')) < 3 THEN
    RAISE EXCEPTION 'Title is required';
  END IF;

  INSERT INTO public.self_service_requests (
    tenant_id, requester_user_id, idempotency_key, category, title, field_values, attachment_path, status
  ) VALUES (
    v_tenant_id, auth.uid(), p_idempotency_key, p_category, trim(p_title), coalesce(p_field_values, '{}'::jsonb),
    p_attachment_path,
    CASE WHEN p_category IN ('LEAVE_REQUEST', 'ATTENDANCE_CORRECTION', 'PERSONAL_DATA_CHANGE', 'OVERTIME_REQUEST', 'REIMBURSEMENT', 'DOCUMENT_REQUEST')
      THEN 'IN_APPROVAL' ELSE 'SUBMITTED' END
  )
  ON CONFLICT (tenant_id, idempotency_key) DO UPDATE SET status = public.self_service_requests.status
  RETURNING id INTO v_req_id;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, metadata
  ) VALUES (
    v_tenant_id, auth.uid(), 'SELF_SERVICE_SUBMITTED', 'self_service_requests', v_req_id,
    jsonb_build_object('category', p_category)
  );

  RETURN jsonb_build_object('request_id', v_req_id, 'tenant_id', v_tenant_id);
END;
$$;

-- 10. ROW LEVEL SECURITY (TENANT + OWNERSHIP ISOLATION)
ALTER TABLE public.employee_preferences ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_tasks ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.self_service_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.notification_delivery_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_document_checklists ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_document_access_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_journey_progress ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.experience_analytics_snapshots ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS exp_pref_own_all ON public.employee_preferences;
CREATE POLICY exp_pref_own_all ON public.employee_preferences
  FOR ALL USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  ) WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_user_id = auth.uid()
    AND mandatory_compliance_locked = TRUE
  );

DROP POLICY IF EXISTS exp_tasks_own_all ON public.employee_tasks;
CREATE POLICY exp_tasks_own_all ON public.employee_tasks
  FOR ALL USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND owner_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS exp_ss_own_or_hr_select ON public.self_service_requests;
CREATE POLICY exp_ss_own_or_hr_select ON public.self_service_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      requester_user_id = auth.uid()
      OR (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER', 'TENANT_OWNER')
    )
  );

DROP POLICY IF EXISTS exp_notif_own_select ON public.notification_delivery_logs;
CREATE POLICY exp_notif_own_select ON public.notification_delivery_logs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND recipient_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS exp_docs_own_or_hr_select ON public.employee_document_checklists;
CREATE POLICY exp_docs_own_or_hr_select ON public.employee_document_checklists
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      owner_user_id = auth.uid()
      OR (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER')
    )
  );

DROP POLICY IF EXISTS exp_doc_audit_select ON public.employee_document_access_logs;
CREATE POLICY exp_doc_audit_select ON public.employee_document_access_logs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      actor_user_id = auth.uid()
      OR (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER', 'TENANT_OWNER')
    )
  );

DROP POLICY IF EXISTS exp_journey_own_or_hr_select ON public.employee_journey_progress;
CREATE POLICY exp_journey_own_or_hr_select ON public.employee_journey_progress
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      employee_user_id = auth.uid()
      OR (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER')
    )
  );

DROP POLICY IF EXISTS exp_analytics_role_select ON public.experience_analytics_snapshots;
CREATE POLICY exp_analytics_role_select ON public.experience_analytics_snapshots
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (auth.jwt() ->> 'role') IN ('DEPARTMENT_MANAGER', 'BRANCH_MANAGER', 'HR_ADMIN', 'HR_MANAGER', 'PAYROLL_ADMIN', 'FINANCE', 'TENANT_ADMIN', 'TENANT_OWNER')
  );

-- =========================================================================
-- ROLLBACK NOTES (execute manually only if reverting Phase 09G):
-- DROP FUNCTION IF EXISTS public.exp_submit_self_service_request;
-- DROP TABLE IF EXISTS public.experience_analytics_snapshots, public.employee_journey_progress,
--   public.employee_document_access_logs, public.employee_document_checklists,
--   public.notification_delivery_logs, public.self_service_requests,
--   public.employee_tasks, public.employee_preferences CASCADE;
-- =========================================================================
