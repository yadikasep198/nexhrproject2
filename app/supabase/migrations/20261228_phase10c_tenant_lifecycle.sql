-- =============================================================================
-- NexHR Migration: Phase 10C — SaaS Tenant Lifecycle Management
-- Date: 2026-12-28
-- Strictly additive, idempotent, non-destructive extension of UI-06 schema.
-- Reuses existing tables: tenants, tenant_owners, companies, subscriptions,
--   company_settings, attendance_policies, payroll_settings, retention_policies,
--   invitations, ownership_transfers, audit_logs.
-- Note: Draft SQL in repository — deployment to live Supabase is BLOCKED
--   until Supabase project credentials/CLI access are provided.
-- =============================================================================

-- 1. Extend public.tenants for the 11-state lifecycle state machine & concurrency
ALTER TABLE IF EXISTS public.tenants
  DROP CONSTRAINT IF EXISTS tenants_status_check;
ALTER TABLE IF EXISTS public.tenants
  ADD CONSTRAINT tenants_status_check
  CHECK (status IN (
    'REGISTRATION_PENDING',
    'VERIFICATION_PENDING',
    'ACTIVATION_PENDING',
    'ACTIVE',
    'TRIAL',
    'PAYMENT_RESTRICTED',
    'SUSPENDED',
    'REACTIVATION_PENDING',
    'CLOSURE_PENDING',
    'CLOSED',
    'ARCHIVED'
  ));

ALTER TABLE IF EXISTS public.tenants
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS suspension_reason text NULL
    CHECK (suspension_reason IS NULL OR suspension_reason IN (
      'PAYMENT_RESTRICTION',
      'SECURITY_INCIDENT',
      'ADMINISTRATIVE_REQUEST',
      'CONTRACT_TERMINATION',
      'POLICY_VIOLATION'
    )),
  ADD COLUMN IF NOT EXISTS suspension_started_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS onboarding_completed_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS closure_grace_ends_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS closed_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS archived_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS template_code text NULL;

-- Explicit separation: Tenant Owner application role is NOT automatically an employee
ALTER TABLE IF EXISTS public.tenant_owners
  ADD COLUMN IF NOT EXISTS is_employee_profile_linked boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS requires_attendance_obligation boolean NOT NULL DEFAULT false;

-- 2. Company Registrations (unverified intake — NOT yet an activated tenant)
CREATE TABLE IF NOT EXISTS public.tenant_registrations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  idempotency_key text NOT NULL UNIQUE,
  legal_name text NOT NULL,
  display_name text NOT NULL,
  normalized_legal_name text NOT NULL,
  business_email text NOT NULL,
  normalized_email text NOT NULL,
  business_phone text NOT NULL,
  company_address text NOT NULL,
  business_sector text NOT NULL,
  company_size_tier text NOT NULL,
  contact_person_name text NOT NULL,
  contact_person_title text NOT NULL,
  npwp_hash text NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL DEFAULT 'REGISTRATION_PENDING'
    CHECK (status IN ('REGISTRATION_PENDING', 'VERIFICATION_PENDING', 'VERIFIED', 'PROVISIONED', 'REJECTED', 'EXPIRED')),
  email_verified_at timestamptz NULL,
  provisioned_tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  rejection_reason text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_tenant_reg_active_email
  ON public.tenant_registrations (normalized_email)
  WHERE status IN ('REGISTRATION_PENDING', 'VERIFICATION_PENDING', 'VERIFIED', 'PROVISIONED');
CREATE UNIQUE INDEX IF NOT EXISTS uq_tenant_reg_active_legal_name
  ON public.tenant_registrations (normalized_legal_name)
  WHERE status IN ('REGISTRATION_PENDING', 'VERIFICATION_PENDING', 'VERIFIED', 'PROVISIONED');

-- 3. Idempotent Tenant Provisioning Jobs (atomic or safely recoverable)
CREATE TABLE IF NOT EXISTS public.tenant_provisioning_jobs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  idempotency_key text NOT NULL UNIQUE,
  registration_id uuid NULL REFERENCES public.tenant_registrations(id) ON DELETE RESTRICT,
  tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  owner_user_id uuid NOT NULL,
  status text NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'IN_PROGRESS', 'PARTIAL_FAILURE', 'COMPLETED', 'FAILED')),
  steps_state jsonb NOT NULL DEFAULT '{}'::jsonb,
  attempt_count integer NOT NULL DEFAULT 1 CHECK (attempt_count >= 1),
  last_error text NULL,
  started_at timestamptz NOT NULL DEFAULT now(),
  completed_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Immutable Tenant Lifecycle Transition History (append-only)
CREATE TABLE IF NOT EXISTS public.tenant_lifecycle_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  from_state text NOT NULL,
  to_state text NOT NULL,
  actor_user_id uuid NULL,
  actor_class text NOT NULL
    CHECK (actor_class IN ('PUBLIC_APPLICANT', 'TENANT_OWNER', 'TENANT_ADMIN', 'PLATFORM_SUPER_ADMIN_WEB', 'SYSTEM_BILLING_SERVER')),
  suspension_reason text NULL,
  reason text NOT NULL,
  idempotency_key text NULL,
  revision_number integer NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_lifecycle_events_idempotency
  ON public.tenant_lifecycle_events (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_lifecycle_events_tenant_created
  ON public.tenant_lifecycle_events (tenant_id, created_at DESC);

-- 5. Observable Onboarding Progress (10 steps, save & resume, optional editable template)
CREATE TABLE IF NOT EXISTS public.tenant_onboarding_steps (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  step_code text NOT NULL
    CHECK (step_code IN (
      'COMPANY_PROFILE',
      'BRANCHES_LOCATIONS',
      'ORG_STRUCTURE',
      'DEPARTMENTS_DIVISIONS',
      'POSITIONS_LEVELS',
      'WORK_SCHEDULES',
      'COMPANY_POLICIES',
      'EMPLOYEE_RECORDS',
      'ROLES_PERMISSIONS',
      'OPERATIONAL_READINESS'
    )),
  is_completed boolean NOT NULL DEFAULT false,
  is_optional boolean NOT NULL DEFAULT false,
  template_code text NULL,
  note text NULL,
  completed_by_user_id uuid NULL,
  completed_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, step_code)
);

-- 6. Primary Owner Recovery Requests (lost-access workflow)
CREATE TABLE IF NOT EXISTS public.tenant_owner_recovery_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  requested_by_email text NOT NULL,
  candidate_owner_user_id uuid NULL,
  reason text NOT NULL,
  verification_evidence_ref text NULL,
  status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (status IN ('PENDING_VERIFICATION', 'UNDER_REVIEW', 'APPROVED', 'REJECTED', 'COMPLETED')),
  reviewed_by_platform_admin uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Safe Tenant Closure Requests (no immediate hard delete; retention-aware)
CREATE TABLE IF NOT EXISTS public.tenant_closure_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  requested_by_user_id uuid NOT NULL,
  reason text NOT NULL,
  status text NOT NULL DEFAULT 'REQUESTED'
    CHECK (status IN ('REQUESTED', 'APPROVED', 'CONFIRMED_GRACE_PERIOD', 'CLOSED', 'ARCHIVED', 'CANCELLED')),
  has_active_legal_hold boolean NOT NULL DEFAULT false,
  approved_by_user_id uuid NULL,
  grace_period_days integer NOT NULL DEFAULT 30 CHECK (grace_period_days >= 0),
  grace_ends_at timestamptz NULL,
  scheduled_archive_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Tenant Data Export & Portability Jobs (private storage, checksum, expiry)
CREATE TABLE IF NOT EXISTS public.tenant_export_jobs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  requested_by_user_id uuid NOT NULL,
  category text NOT NULL
    CHECK (category IN (
      'COMPANY_PROFILE',
      'EMPLOYEES',
      'ORG_STRUCTURE',
      'ATTENDANCE',
      'LEAVE',
      'PAYROLL',
      'DOCUMENTS',
      'WORKFLOW_HISTORY',
      'AUDIT_HISTORY'
    )),
  status text NOT NULL DEFAULT 'QUEUED'
    CHECK (status IN ('QUEUED', 'PROCESSING', 'READY', 'FAILED', 'EXPIRED')),
  private_storage_path text NULL,
  sha256_checksum text NULL,
  row_count integer NOT NULL DEFAULT 0,
  error_message text NULL,
  expires_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  completed_at timestamptz NULL
);
CREATE INDEX IF NOT EXISTS idx_tenant_export_jobs_tenant_created
  ON public.tenant_export_jobs (tenant_id, created_at DESC);

-- 9. Controlled, Auditable Platform Super Admin Support Access Grants (Web-Only)
CREATE TABLE IF NOT EXISTS public.platform_support_access_grants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  platform_admin_user_id uuid NOT NULL,
  approved_by_owner_user_id uuid NOT NULL,
  ticket_reference text NOT NULL,
  scope_summary text NOT NULL,
  reason text NOT NULL,
  starts_at timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz NULL,
  CHECK (expires_at > starts_at)
);

-- 10. Enable Strict RLS on all Phase 10C tables
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tenant_registrations',
    'tenant_provisioning_jobs',
    'tenant_lifecycle_events',
    'tenant_onboarding_steps',
    'tenant_owner_recovery_requests',
    'tenant_closure_requests',
    'tenant_export_jobs',
    'platform_support_access_grants'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- RLS Policies: Strictly bound to JWT tenant_id, excluding PLATFORM_SUPER_ADMIN from tenant client surface
DROP POLICY IF EXISTS t_lifecycle_events_select_own ON public.tenant_lifecycle_events;
CREATE POLICY t_lifecycle_events_select_own ON public.tenant_lifecycle_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.audit.view')
  );

DROP POLICY IF EXISTS t_onboarding_select_own ON public.tenant_onboarding_steps;
CREATE POLICY t_onboarding_select_own ON public.tenant_onboarding_steps
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.view')
  );

DROP POLICY IF EXISTS t_onboarding_update_own ON public.tenant_onboarding_steps;
CREATE POLICY t_onboarding_update_own ON public.tenant_onboarding_steps
  FOR UPDATE USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.manage')
  ) WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.company.manage')
  );

DROP POLICY IF EXISTS t_closure_select_own ON public.tenant_closure_requests;
CREATE POLICY t_closure_select_own ON public.tenant_closure_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.privacy.view')
  );

DROP POLICY IF EXISTS t_export_jobs_select_own ON public.tenant_export_jobs;
CREATE POLICY t_export_jobs_select_own ON public.tenant_export_jobs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.privacy.view')
  );

DROP POLICY IF EXISTS t_recovery_select_own ON public.tenant_owner_recovery_requests;
CREATE POLICY t_recovery_select_own ON public.tenant_owner_recovery_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.security.view')
  );

DROP POLICY IF EXISTS t_support_grants_select_own ON public.platform_support_access_grants;
CREATE POLICY t_support_grants_select_own ON public.platform_support_access_grants
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.security.view')
  );

-- 11. Atomic & Idempotent Tenant Provisioning RPC (server-side only)
CREATE OR REPLACE FUNCTION public.rpc_provision_tenant_idempotent(
  p_idempotency_key text,
  p_registration_id uuid,
  p_slug text,
  p_legal_name text,
  p_display_name text,
  p_owner_user_id uuid,
  p_plan_code text DEFAULT 'starter',
  p_template_code text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_existing_job public.tenant_provisioning_jobs%ROWTYPE;
  v_tenant_id uuid;
  v_company_id uuid;
  v_sub_id uuid;
BEGIN
  IF p_idempotency_key IS NULL OR length(trim(p_idempotency_key)) < 8 THEN
    RAISE EXCEPTION 'Valid idempotency key is required';
  END IF;

  SELECT * INTO v_existing_job
  FROM public.tenant_provisioning_jobs
  WHERE idempotency_key = p_idempotency_key;
  IF FOUND AND v_existing_job.status = 'COMPLETED' THEN
    RETURN jsonb_build_object(
      'tenant_id', v_existing_job.tenant_id,
      'job_id', v_existing_job.id,
      'status', 'COMPLETED',
      'idempotent_replay', true
    );
  END IF;

  INSERT INTO public.tenants (slug, display_name, status, template_code)
  VALUES (lower(trim(p_slug)), trim(p_display_name), 'ACTIVATION_PENDING', p_template_code)
  RETURNING id INTO v_tenant_id;

  INSERT INTO public.companies (tenant_id, legal_name, display_name, is_primary_entity)
  VALUES (v_tenant_id, trim(p_legal_name), trim(p_display_name), true)
  RETURNING id INTO v_company_id;

  INSERT INTO public.tenant_owners (tenant_id, user_id, is_primary, is_employee_profile_linked, requires_attendance_obligation)
  VALUES (v_tenant_id, p_owner_user_id, true, false, false);

  INSERT INTO public.subscriptions (tenant_id, plan_code, status, current_period_end)
  VALUES (v_tenant_id, p_plan_code, 'TRIAL', now() + interval '14 days')
  RETURNING id INTO v_sub_id;

  INSERT INTO public.attendance_policies (tenant_id) VALUES (v_tenant_id);
  INSERT INTO public.payroll_settings (tenant_id) VALUES (v_tenant_id);

  INSERT INTO public.tenant_onboarding_steps (tenant_id, step_code, template_code)
  SELECT v_tenant_id, code, p_template_code
  FROM unnest(ARRAY[
    'COMPANY_PROFILE','BRANCHES_LOCATIONS','ORG_STRUCTURE','DEPARTMENTS_DIVISIONS',
    'POSITIONS_LEVELS','WORK_SCHEDULES','COMPANY_POLICIES','EMPLOYEE_RECORDS',
    'ROLES_PERMISSIONS','OPERATIONAL_READINESS'
  ]) AS code
  ON CONFLICT (tenant_id, step_code) DO NOTHING;

  INSERT INTO public.tenant_lifecycle_events (
    tenant_id, from_state, to_state, actor_user_id, actor_class, reason, idempotency_key, revision_number
  ) VALUES (
    v_tenant_id, 'VERIFICATION_PENDING', 'ACTIVATION_PENDING', p_owner_user_id,
    'SYSTEM_BILLING_SERVER', 'Initial atomic tenant provisioning', p_idempotency_key, 1
  );

  INSERT INTO public.tenant_provisioning_jobs (
    idempotency_key, registration_id, tenant_id, owner_user_id, status, completed_at,
    steps_state
  ) VALUES (
    p_idempotency_key, p_registration_id, v_tenant_id, p_owner_user_id, 'COMPLETED', now(),
    jsonb_build_object('tenant', true, 'company', true, 'owner', true, 'subscription', true, 'policies', true, 'onboarding', true)
  )
  ON CONFLICT (idempotency_key) DO UPDATE
    SET tenant_id = EXCLUDED.tenant_id, status = 'COMPLETED', completed_at = now(), updated_at = now();

  IF p_registration_id IS NOT NULL THEN
    UPDATE public.tenant_registrations
    SET status = 'PROVISIONED', provisioned_tenant_id = v_tenant_id, updated_at = now()
    WHERE id = p_registration_id;
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (v_tenant_id, p_owner_user_id, 'TENANT_PROVISIONED', 'tenants', v_tenant_id,
    jsonb_build_object('company_id', v_company_id, 'subscription_id', v_sub_id, 'plan_code', p_plan_code));

  RETURN jsonb_build_object('tenant_id', v_tenant_id, 'company_id', v_company_id, 'status', 'COMPLETED', 'idempotent_replay', false);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_provision_tenant_idempotent(text, uuid, text, text, text, uuid, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.rpc_provision_tenant_idempotent(text, uuid, text, text, text, uuid, text, text) FROM anon;
REVOKE ALL ON FUNCTION public.rpc_provision_tenant_idempotent(text, uuid, text, text, text, uuid, text, text) FROM authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_provision_tenant_idempotent(text, uuid, text, text, text, uuid, text, text) TO service_role;

-- 12. Server-Side Authorized Tenant Lifecycle Transition RPC (row-locked & versioned)
CREATE OR REPLACE FUNCTION public.rpc_transition_tenant_lifecycle(
  p_tenant_id uuid,
  p_target_state text,
  p_expected_revision integer,
  p_reason text,
  p_suspension_reason text DEFAULT NULL,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_tenant public.tenants%ROWTYPE;
  v_actor_role text := coalesce(auth.jwt() ->> 'role', 'EMPLOYEE');
  v_allowed boolean := false;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF p_reason IS NULL OR length(trim(p_reason)) < 8 THEN
    RAISE EXCEPTION 'Lifecycle transition reason (min 8 chars) is required';
  END IF;
  IF v_actor_role <> 'PLATFORM_SUPER_ADMIN' AND (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant lifecycle transition denied';
  END IF;

  -- Replay check
  IF p_idempotency_key IS NOT NULL AND EXISTS (
    SELECT 1 FROM public.tenant_lifecycle_events
    WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  ) THEN
    SELECT * INTO v_tenant FROM public.tenants WHERE id = p_tenant_id;
    RETURN jsonb_build_object('tenant_id', p_tenant_id, 'status', v_tenant.status, 'revision', v_tenant.revision_number, 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_tenant
  FROM public.tenants
  WHERE id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Tenant not found';
  END IF;
  IF v_tenant.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale tenant lifecycle revision: refresh required';
  END IF;

  -- Explicit transition matrix enforcement
  v_allowed := CASE
    WHEN v_tenant.status = 'REGISTRATION_PENDING' AND p_target_state IN ('VERIFICATION_PENDING', 'CLOSED') THEN true
    WHEN v_tenant.status = 'VERIFICATION_PENDING' AND p_target_state IN ('ACTIVATION_PENDING', 'CLOSED') THEN true
    WHEN v_tenant.status = 'ACTIVATION_PENDING' AND p_target_state IN ('TRIAL', 'ACTIVE', 'CLOSED') THEN true
    WHEN v_tenant.status = 'TRIAL' AND p_target_state IN ('ACTIVE', 'PAYMENT_RESTRICTED', 'SUSPENDED', 'CLOSURE_PENDING') THEN true
    WHEN v_tenant.status = 'ACTIVE' AND p_target_state IN ('PAYMENT_RESTRICTED', 'SUSPENDED', 'CLOSURE_PENDING') THEN true
    WHEN v_tenant.status = 'PAYMENT_RESTRICTED' AND p_target_state IN ('ACTIVE', 'SUSPENDED', 'CLOSURE_PENDING') THEN true
    WHEN v_tenant.status = 'SUSPENDED' AND p_target_state IN ('REACTIVATION_PENDING', 'CLOSURE_PENDING') THEN true
    WHEN v_tenant.status = 'REACTIVATION_PENDING' AND p_target_state IN ('ACTIVE', 'SUSPENDED', 'CLOSURE_PENDING') THEN true
    WHEN v_tenant.status = 'CLOSURE_PENDING' AND p_target_state IN ('ACTIVE', 'CLOSED') THEN true
    WHEN v_tenant.status = 'CLOSED' AND p_target_state = 'ARCHIVED' THEN true
    ELSE false
  END;

  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Illegal tenant lifecycle transition from % to %', v_tenant.status, p_target_state;
  END IF;

  -- Sensitive transitions require web Platform Super Admin / service_role
  IF p_target_state IN ('SUSPENDED', 'PAYMENT_RESTRICTED', 'CLOSED', 'ARCHIVED')
     AND v_actor_role <> 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Transition to % requires authorized server/platform operation', p_target_state;
  END IF;

  IF p_target_state = 'SUSPENDED' AND p_suspension_reason IS NULL THEN
    RAISE EXCEPTION 'Suspension reason is required when suspending a tenant';
  END IF;

  IF p_target_state = 'CLOSED' AND EXISTS (
    SELECT 1 FROM public.tenant_closure_requests
    WHERE tenant_id = p_tenant_id AND has_active_legal_hold = true AND status <> 'CANCELLED'
  ) THEN
    RAISE EXCEPTION 'Final closure is blocked by an active Legal Hold';
  END IF;

  UPDATE public.tenants
  SET status = p_target_state,
      revision_number = revision_number + 1,
      suspension_reason = CASE WHEN p_target_state = 'SUSPENDED' THEN p_suspension_reason ELSE NULL END,
      suspension_started_at = CASE WHEN p_target_state = 'SUSPENDED' THEN now() ELSE suspension_started_at END,
      closed_at = CASE WHEN p_target_state = 'CLOSED' THEN now() ELSE closed_at END,
      archived_at = CASE WHEN p_target_state = 'ARCHIVED' THEN now() ELSE archived_at END,
      updated_at = now()
  WHERE id = p_tenant_id;

  INSERT INTO public.tenant_lifecycle_events (
    tenant_id, from_state, to_state, actor_user_id, actor_class, suspension_reason, reason, idempotency_key, revision_number
  ) VALUES (
    p_tenant_id, v_tenant.status, p_target_state, auth.uid(),
    CASE WHEN v_actor_role = 'PLATFORM_SUPER_ADMIN' THEN 'PLATFORM_SUPER_ADMIN_WEB' ELSE 'TENANT_OWNER' END,
    p_suspension_reason, trim(p_reason), p_idempotency_key, v_tenant.revision_number + 1
  );

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, auth.uid(), 'TENANT_LIFECYCLE_' || p_target_state, 'tenants', p_tenant_id,
    jsonb_build_object('from_state', v_tenant.status, 'suspension_reason', p_suspension_reason, 'revision', v_tenant.revision_number + 1));

  RETURN jsonb_build_object('tenant_id', p_tenant_id, 'status', p_target_state, 'revision', v_tenant.revision_number + 1, 'idempotent_replay', false);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_transition_tenant_lifecycle(uuid, text, integer, text, text, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.rpc_transition_tenant_lifecycle(uuid, text, integer, text, text, text) FROM anon;
GRANT EXECUTE ON FUNCTION public.rpc_transition_tenant_lifecycle(uuid, text, integer, text, text, text) TO authenticated, service_role;

-- 13. Harden rpc_transfer_tenant_ownership with tenant JWT check & immutable audit log
CREATE OR REPLACE FUNCTION public.rpc_transfer_tenant_ownership(
  p_tenant_id uuid,
  p_target_user_id uuid,
  p_reason text
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_transfer_id uuid;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant ownership transfer denied';
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 8 THEN
    RAISE EXCEPTION 'Transfer reason (min 8 chars) is required';
  END IF;
  IF v_actor = p_target_user_id THEN
    RAISE EXCEPTION 'Cannot transfer ownership to self';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.tenant_owners
    WHERE tenant_id = p_tenant_id AND user_id = v_actor AND is_primary = true AND revoked_at IS NULL
  ) THEN
    RAISE EXCEPTION 'Only active primary tenant owner can transfer ownership';
  END IF;
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships
    WHERE tenant_id = p_tenant_id AND user_id = p_target_user_id AND is_active = true
  ) THEN
    RAISE EXCEPTION 'Target user must be an active member of this tenant';
  END IF;

  UPDATE public.tenant_owners
    SET is_primary = false, revoked_at = now()
    WHERE tenant_id = p_tenant_id AND user_id = v_actor AND is_primary = true AND revoked_at IS NULL;

  INSERT INTO public.tenant_owners (tenant_id, user_id, is_primary, is_employee_profile_linked, requires_attendance_obligation)
    VALUES (p_tenant_id, p_target_user_id, true, false, false);

  INSERT INTO public.ownership_transfers (
    tenant_id, current_owner_user_id, target_user_id, reason, status, reauthenticated_at, completed_at
  ) VALUES (
    p_tenant_id, v_actor, p_target_user_id, trim(p_reason), 'COMPLETED', now(), now()
  ) RETURNING id INTO v_transfer_id;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, v_actor, 'TENANT_OWNERSHIP_TRANSFERRED', 'tenant_owners', v_transfer_id,
    jsonb_build_object('previous_owner', v_actor, 'new_owner', p_target_user_id));

  RETURN v_transfer_id;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_transfer_tenant_ownership(uuid, uuid, text) FROM PUBLIC;
REVOKE ALL ON FUNCTION public.rpc_transfer_tenant_ownership(uuid, uuid, text) FROM anon;
GRANT EXECUTE ON FUNCTION public.rpc_transfer_tenant_ownership(uuid, uuid, text) TO authenticated, service_role;

-- =============================================================================
-- MANUAL ROLLBACK NOTES (execute only if reverting Phase 10C):
-- DROP FUNCTION IF EXISTS public.rpc_transition_tenant_lifecycle(uuid, text, integer, text, text, text);
-- DROP FUNCTION IF EXISTS public.rpc_provision_tenant_idempotent(text, uuid, text, text, text, uuid, text, text);
-- DROP TABLE IF EXISTS public.platform_support_access_grants, public.tenant_export_jobs,
--   public.tenant_closure_requests, public.tenant_owner_recovery_requests,
--   public.tenant_onboarding_steps, public.tenant_lifecycle_events,
--   public.tenant_provisioning_jobs, public.tenant_registrations CASCADE;
-- =============================================================================
