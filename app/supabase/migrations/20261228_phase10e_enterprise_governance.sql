-- =============================================================================
-- NexHR Migration: Phase 10E — Enterprise Administration & Governance
-- Date: 2026-12-28
-- Strictly additive, idempotent extension of UI-02/03/04/05/06, 09D, 10C & 10D.
-- Reuses existing tables (NO duplicate RBAC, workflow, or audit systems):
--   roles, permissions, role_permissions, memberships, membership_scopes,
--   approval_instances, workflow_definitions, workflow_events, audit_logs,
--   security_events, company_settings, platform_support_access_grants.
-- Note: Draft SQL in repository — live Supabase execution, Auth MFA/SSO config,
--   and pg_cron expiry jobs require live Supabase project setup.
-- =============================================================================

-- 1. Extend existing public.roles for lifecycle, custom roles & optimistic concurrency
ALTER TABLE IF EXISTS public.roles
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS parent_role_code text NULL,
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS created_by_user_id uuid NULL,
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

-- Protect built-in system roles from deletion or unsafe code/system-flag mutation
CREATE OR REPLACE FUNCTION public.tg_protect_system_roles()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.is_system THEN
    RAISE EXCEPTION 'Built-in system roles cannot be deleted';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.is_system THEN
    IF NEW.code IS DISTINCT FROM OLD.code
       OR NEW.is_system IS DISTINCT FROM OLD.is_system
       OR NEW.is_active = false THEN
      RAISE EXCEPTION 'Built-in system role code, flag, and active status are protected';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_system_roles ON public.roles;
CREATE TRIGGER trg_protect_system_roles
  BEFORE UPDATE OR DELETE ON public.roles
  FOR EACH ROW EXECUTE FUNCTION public.tg_protect_system_roles();

-- 2. Extend public.memberships to support non-employee admins & instant permission epoch revocation
ALTER TABLE IF EXISTS public.memberships
  ALTER COLUMN employee_id DROP NOT NULL;

ALTER TABLE IF EXISTS public.memberships
  ADD COLUMN IF NOT EXISTS is_employee_linked boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'ACTIVE'
    CHECK (status IN ('ACTIVE', 'SUSPENDED', 'DEACTIVATED')),
  ADD COLUMN IF NOT EXISTS permission_epoch integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS revoked_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS revoked_by_user_id uuid NULL,
  ADD COLUMN IF NOT EXISTS status_reason text NULL;

-- 3. Immutable Role & Permission Change History (append-only)
CREATE TABLE IF NOT EXISTS public.role_permission_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  role_id uuid NOT NULL REFERENCES public.roles(id) ON DELETE RESTRICT,
  role_code text NOT NULL,
  action text NOT NULL CHECK (action IN ('ROLE_CREATED', 'ROLE_UPDATED', 'ROLE_DUPLICATED', 'PERMISSION_GRANTED', 'PERMISSION_REVOKED', 'ROLE_ACTIVATED', 'ROLE_DEACTIVATED')),
  permission_code text NULL,
  actor_user_id uuid NOT NULL,
  actor_class text NOT NULL,
  reason text NOT NULL,
  correlation_id text NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_role_perm_history_tenant_created
  ON public.role_permission_history (tenant_id, created_at DESC);

-- 4. Enterprise Security Policy Governance (bound to supported Supabase Auth controls)
CREATE TABLE IF NOT EXISTS public.tenant_security_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  password_min_length integer NOT NULL DEFAULT 12 CHECK (password_min_length BETWEEN 8 AND 64),
  require_password_complexity boolean NOT NULL DEFAULT true,
  mfa_required_for_admins boolean NOT NULL DEFAULT true,
  mfa_required_for_all_users boolean NOT NULL DEFAULT false,
  session_timeout_minutes integer NOT NULL DEFAULT 60 CHECK (session_timeout_minutes BETWEEN 15 AND 1440),
  max_concurrent_sessions integer NOT NULL DEFAULT 3 CHECK (max_concurrent_sessions BETWEEN 1 AND 10),
  max_failed_login_attempts integer NOT NULL DEFAULT 5 CHECK (max_failed_login_attempts BETWEEN 3 AND 15),
  lockout_duration_minutes integer NOT NULL DEFAULT 30 CHECK (lockout_duration_minutes BETWEEN 5 AND 1440),
  require_reauth_for_sensitive_ops boolean NOT NULL DEFAULT true,
  is_published boolean NOT NULL DEFAULT false,
  revision_number integer NOT NULL DEFAULT 1,
  published_by_user_id uuid NULL,
  effective_from date NOT NULL DEFAULT current_date,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, version_number)
);

-- 5. Server-Authoritative Session & Token Epoch Revocation Registry
CREATE TABLE IF NOT EXISTS public.user_session_revocations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  target_user_id uuid NOT NULL,
  revoked_before timestamptz NOT NULL DEFAULT now(),
  min_valid_permission_epoch integer NOT NULL DEFAULT 1,
  reason text NOT NULL,
  revoked_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_user_sess_rev_lookup
  ON public.user_session_revocations (tenant_id, target_user_id, revoked_before DESC);

-- 6. Unified Organization-Wide Versioned Policy Governance (All 10 Categories + Scope Precedence)
CREATE TABLE IF NOT EXISTS public.enterprise_policy_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category text NOT NULL CHECK (category IN (
    'ATTENDANCE', 'LEAVE', 'SCHEDULE', 'OVERTIME', 'PAYROLL',
    'EMPLOYEE_DATA', 'DOCUMENT', 'APPROVAL_ROUTING', 'SECURITY', 'NOTIFICATIONS'
  )),
  policy_key text NOT NULL,
  version_number integer NOT NULL CHECK (version_number >= 1),
  scope_level text NOT NULL CHECK (scope_level IN (
    'PLATFORM_DEFAULT', 'PLAN_DEFAULT', 'TENANT', 'BRANCH', 'DEPARTMENT', 'USER_PREF'
  )),
  scope_ref_id uuid NULL,
  title text NOT NULL,
  policy_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED', 'SUPERSEDED', 'ARCHIVED')),
  revision_number integer NOT NULL DEFAULT 1,
  effective_from date NOT NULL,
  effective_until date NULL,
  authored_by_user_id uuid NOT NULL,
  published_by_user_id uuid NULL,
  published_at timestamptz NULL,
  change_reason text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (effective_until IS NULL OR effective_until >= effective_from)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_enterprise_policy_version
  ON public.enterprise_policy_versions (
    tenant_id, category, policy_key, scope_level,
    COALESCE(scope_ref_id, '00000000-0000-0000-0000-000000000000'::uuid),
    version_number
  );
CREATE UNIQUE INDEX IF NOT EXISTS uq_enterprise_policy_active_effective
  ON public.enterprise_policy_versions (
    tenant_id, category, policy_key, scope_level,
    COALESCE(scope_ref_id, '00000000-0000-0000-0000-000000000000'::uuid),
    effective_from
  )
  WHERE status = 'PUBLISHED';

-- Immutable published policy history (policy changes never silently rewrite historical versions)
CREATE OR REPLACE FUNCTION public.tg_protect_published_policies()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.status IN ('PUBLISHED', 'SUPERSEDED') THEN
    RAISE EXCEPTION 'Published or superseded policy versions cannot be deleted';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.status = 'PUBLISHED' THEN
    IF NEW.policy_payload IS DISTINCT FROM OLD.policy_payload
       OR NEW.effective_from IS DISTINCT FROM OLD.effective_from
       OR NEW.scope_level IS DISTINCT FROM OLD.scope_level THEN
      RAISE EXCEPTION 'Published policy content is immutable; create a new version instead';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_published_policies ON public.enterprise_policy_versions;
CREATE TRIGGER trg_protect_published_policies
  BEFORE UPDATE OR DELETE ON public.enterprise_policy_versions
  FOR EACH ROW EXECUTE FUNCTION public.tg_protect_published_policies();

-- 7. Privileged Operation Requests (Integrated with Universal Workflow Engine 09D — NO duplicate engine)
CREATE TABLE IF NOT EXISTS public.privileged_operation_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  workflow_instance_id uuid NULL REFERENCES public.approval_instances(id) ON DELETE RESTRICT,
  operation_type text NOT NULL CHECK (operation_type IN (
    'PAYROLL_FINALIZATION', 'PAYROLL_CORRECTION', 'EMPLOYEE_BULK_EXPORT',
    'MASS_EMPLOYEE_UPDATE', 'ROLE_PERMISSION_CHANGE', 'TENANT_SUSPENSION',
    'OWNERSHIP_TRANSFER', 'SUBSCRIPTION_ADMIN', 'SECURITY_POLICY_CHANGE',
    'SENSITIVE_DOCUMENT_ACCESS', 'TENANT_CLOSURE'
  )),
  target_resource_type text NOT NULL,
  target_resource_id text NOT NULL,
  requested_by_user_id uuid NOT NULL,
  justification text NOT NULL,
  required_approvals integer NOT NULL DEFAULT 2 CHECK (required_approvals BETWEEN 1 AND 5),
  approval_mode text NOT NULL DEFAULT 'SEQUENTIAL' CHECK (approval_mode IN ('SEQUENTIAL', 'PARALLEL')),
  approvals_received jsonb NOT NULL DEFAULT '[]'::jsonb,
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'CANCELED')),
  revision_number integer NOT NULL DEFAULT 1,
  idempotency_key text NOT NULL,
  correlation_id text NULL,
  expires_at timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  resolved_at timestamptz NULL,
  UNIQUE (tenant_id, idempotency_key)
);

-- 8. Enrich existing immutable audit_logs with accountability metadata
ALTER TABLE IF EXISTS public.audit_logs
  ADD COLUMN IF NOT EXISTS actor_class text NULL,
  ADD COLUMN IF NOT EXISTS outcome text NOT NULL DEFAULT 'SUCCESS',
  ADD COLUMN IF NOT EXISTS reason text NULL,
  ADD COLUMN IF NOT EXISTS correlation_id text NULL;

-- Protect role_permission_history immutability using existing prevent_audit_log_mutation()
DROP TRIGGER IF EXISTS trg_role_perm_history_immutable ON public.role_permission_history;
CREATE TRIGGER trg_role_perm_history_immutable
  BEFORE UPDATE OR DELETE ON public.role_permission_history
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

-- 9. Strict RLS on all Phase 10E tables (JWT tenant binding + exclude PLATFORM_SUPER_ADMIN from tenant surface)
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'role_permission_history',
    'tenant_security_policies',
    'user_session_revocations',
    'enterprise_policy_versions',
    'privileged_operation_requests'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS role_perm_hist_select_own ON public.role_permission_history;
CREATE POLICY role_perm_hist_select_own ON public.role_permission_history
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.role.view')
      OR public.has_tenant_permission(tenant_id, 'tenant.audit.view')
    )
  );

DROP POLICY IF EXISTS sec_policies_select_own ON public.tenant_security_policies;
CREATE POLICY sec_policies_select_own ON public.tenant_security_policies
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.security.view')
  );

DROP POLICY IF EXISTS sess_revocations_select_own ON public.user_session_revocations;
CREATE POLICY sess_revocations_select_own ON public.user_session_revocations
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      target_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'tenant.security.view')
    )
  );

DROP POLICY IF EXISTS ent_policies_select_own ON public.enterprise_policy_versions;
CREATE POLICY ent_policies_select_own ON public.enterprise_policy_versions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      status = 'PUBLISHED'
      OR public.has_tenant_permission(tenant_id, 'tenant.policy.view')
    )
  );

DROP POLICY IF EXISTS priv_ops_select_own ON public.privileged_operation_requests;
CREATE POLICY priv_ops_select_own ON public.privileged_operation_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      requested_by_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'tenant.security.view')
      OR public.has_tenant_permission(tenant_id, 'tenant.audit.view')
    )
  );

-- 10. Hardened SECURITY DEFINER RPCs
CREATE OR REPLACE FUNCTION public.rpc_revoke_membership_access(
  p_tenant_id uuid,
  p_membership_id uuid,
  p_target_status text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_mem public.memberships%ROWTYPE;
  v_role_code text;
  v_other_owners integer;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant or unauthorized membership mutation denied';
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'tenant.user.manage') THEN
    RAISE EXCEPTION 'Missing permission tenant.user.manage';
  END IF;
  IF p_target_status NOT IN ('ACTIVE', 'SUSPENDED', 'DEACTIVATED') THEN
    RAISE EXCEPTION 'Invalid target membership status';
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 8 THEN
    RAISE EXCEPTION 'Reason (min 8 chars) is required';
  END IF;

  SELECT * INTO v_mem FROM public.memberships
  WHERE id = p_membership_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Membership not found in tenant';
  END IF;

  SELECT code INTO v_role_code FROM public.roles WHERE id = v_mem.role_id;
  IF v_role_code = 'TENANT_OWNER' AND p_target_status <> 'ACTIVE' THEN
    SELECT count(*) INTO v_other_owners
    FROM public.memberships m
    JOIN public.roles r ON r.id = m.role_id
    WHERE m.tenant_id = p_tenant_id
      AND r.code = 'TENANT_OWNER'
      AND m.is_active = true
      AND m.status = 'ACTIVE'
      AND m.id <> p_membership_id;
    IF v_other_owners = 0 THEN
      RAISE EXCEPTION 'Cannot suspend or deactivate the last effective TENANT_OWNER';
    END IF;
  END IF;

  -- Non-destructive: NEVER deletes employee or payroll history!
  UPDATE public.memberships
  SET is_active = (p_target_status = 'ACTIVE'),
      status = p_target_status,
      permission_epoch = permission_epoch + 1,
      revoked_at = CASE WHEN p_target_status = 'ACTIVE' THEN NULL ELSE now() END,
      revoked_by_user_id = CASE WHEN p_target_status = 'ACTIVE' THEN NULL ELSE auth.uid() END,
      status_reason = trim(p_reason)
  WHERE id = p_membership_id;

  IF p_target_status <> 'ACTIVE' THEN
    INSERT INTO public.user_session_revocations (
      tenant_id, target_user_id, min_valid_permission_epoch, reason, revoked_by_user_id
    ) VALUES (
      p_tenant_id, v_mem.user_id, v_mem.permission_epoch + 1, trim(p_reason), auth.uid()
    );
  END IF;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, outcome, reason, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'MEMBERSHIP_' || p_target_status, 'memberships', p_membership_id,
    'SUCCESS', trim(p_reason), jsonb_build_object('role_code', v_role_code, 'permission_epoch', v_mem.permission_epoch + 1)
  );

  RETURN jsonb_build_object('membership_id', p_membership_id, 'status', p_target_status, 'permission_epoch', v_mem.permission_epoch + 1);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_revoke_membership_access(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_revoke_membership_access(uuid, uuid, text, text) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.rpc_decide_privileged_operation(
  p_tenant_id uuid,
  p_request_id uuid,
  p_decision text,
  p_expected_revision integer,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_req public.privileged_operation_requests%ROWTYPE;
  v_approvals jsonb;
  v_new_status text;
  v_actor_text text := auth.uid()::text;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant or unauthorized approval denied';
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'tenant.security.manage') THEN
    RAISE EXCEPTION 'Missing permission tenant.security.manage';
  END IF;
  IF p_decision NOT IN ('APPROVE', 'REJECT') THEN
    RAISE EXCEPTION 'Invalid decision';
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 8 THEN
    RAISE EXCEPTION 'Decision reason (min 8 chars) is required';
  END IF;

  SELECT * INTO v_req FROM public.privileged_operation_requests
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Privileged operation request not found';
  END IF;
  IF v_req.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale privileged operation revision';
  END IF;
  IF v_req.status <> 'PENDING' THEN
    RAISE EXCEPTION 'Operation request is already resolved: %', v_req.status;
  END IF;
  IF v_req.expires_at <= now() THEN
    UPDATE public.privileged_operation_requests SET status = 'EXPIRED', revision_number = revision_number + 1 WHERE id = p_request_id;
    RAISE EXCEPTION 'Privileged operation request has expired';
  END IF;
  IF v_req.requested_by_user_id = auth.uid() THEN
    RAISE EXCEPTION 'Self-approval is strictly prohibited for privileged operations';
  END IF;
  IF v_req.approvals_received ? v_actor_text THEN
    RAISE EXCEPTION 'Duplicate approval by same actor is prohibited';
  END IF;

  IF p_decision = 'REJECT' THEN
    v_approvals := v_req.approvals_received;
    v_new_status := 'REJECTED';
  ELSE
    v_approvals := v_req.approvals_received || jsonb_build_array(v_actor_text);
    v_new_status := CASE
      WHEN jsonb_array_length(v_approvals) >= v_req.required_approvals THEN 'APPROVED'
      ELSE 'PENDING'
    END;
  END IF;

  UPDATE public.privileged_operation_requests
  SET approvals_received = v_approvals,
      status = v_new_status,
      revision_number = revision_number + 1,
      resolved_at = CASE WHEN v_new_status IN ('APPROVED', 'REJECTED') THEN now() ELSE NULL END
  WHERE id = p_request_id;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, outcome, reason, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'PRIV_OP_' || p_decision, 'privileged_operation_requests', p_request_id,
    'SUCCESS', trim(p_reason), jsonb_build_object('operation_type', v_req.operation_type, 'status', v_new_status, 'approvals_count', jsonb_array_length(v_approvals))
  );

  RETURN jsonb_build_object('request_id', p_request_id, 'status', v_new_status, 'approvals_count', jsonb_array_length(v_approvals), 'revision', v_req.revision_number + 1);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_decide_privileged_operation(uuid, uuid, text, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_decide_privileged_operation(uuid, uuid, text, integer, text) TO authenticated, service_role;

CREATE OR REPLACE FUNCTION public.rpc_revoke_support_access_grant(
  p_tenant_id uuid,
  p_grant_id uuid,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN'
     OR NOT public.has_tenant_permission(p_tenant_id, 'tenant.security.manage') THEN
    RAISE EXCEPTION 'Unauthorized support access revocation';
  END IF;

  UPDATE public.platform_support_access_grants
  SET revoked_at = now()
  WHERE id = p_grant_id AND tenant_id = p_tenant_id AND revoked_at IS NULL;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Active support grant not found';
  END IF;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, outcome, reason, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'SUPPORT_ACCESS_REVOKED', 'platform_support_access_grants', p_grant_id,
    'SUCCESS', coalesce(nullif(trim(p_reason), ''), 'Revoked by tenant owner'), '{}'::jsonb
  );

  RETURN jsonb_build_object('grant_id', p_grant_id, 'revoked', true);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_revoke_support_access_grant(uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_revoke_support_access_grant(uuid, uuid, text) TO authenticated, service_role;

-- =============================================================================
-- MANUAL ROLLBACK NOTES (execute only if reverting Phase 10E):
-- DROP FUNCTION IF EXISTS public.rpc_revoke_support_access_grant(uuid, uuid, text);
-- DROP FUNCTION IF EXISTS public.rpc_decide_privileged_operation(uuid, uuid, text, integer, text);
-- DROP FUNCTION IF EXISTS public.rpc_revoke_membership_access(uuid, uuid, text, text);
-- DROP TRIGGER IF EXISTS trg_role_perm_history_immutable ON public.role_permission_history;
-- DROP TRIGGER IF EXISTS trg_protect_published_policies ON public.enterprise_policy_versions;
-- DROP TRIGGER IF EXISTS trg_protect_system_roles ON public.roles;
-- DROP TABLE IF EXISTS public.privileged_operation_requests, public.enterprise_policy_versions,
--   public.user_session_revocations, public.tenant_security_policies,
--   public.role_permission_history CASCADE;
-- =============================================================================
