-- =============================================================================
-- NexHR Migration: Phase 01A — Unified Authentication, Identity & Access Management
-- Date: 2026-12-28
-- Strictly additive, idempotent extension on top of UI-01E..UI-06, 10C, 10E & Phase 01.
-- Enforces separation of:
--   1. Authentication Identity (auth.users + auth_user_profiles)
--   2. Platform Identity (Web-only platform_super_admins)
--   3. Tenant Membership (memberships + membership_scopes + roles)
--   4. Employee Identity (employees.auth_user_id; optional for Owner/Admin)
-- Security guarantees:
--   - RLS enabled on every public table
--   - Zero policies granted to anon
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Zero plaintext passwords, recovery tokens, or invitation tokens stored
-- =============================================================================

-- 1. Seed Phase 01A IAM permissions idempotently
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('iam.session.view', 'iam', 'Lihat sesi autentikasi aktif', FALSE),
  ('iam.session.revoke', 'iam', 'Cabut sesi perangkat atau paksa logout', TRUE),
  ('iam.invitation.create', 'iam', 'Buat undangan pengguna kriptografis satu kali pakai', TRUE),
  ('iam.invitation.revoke', 'iam', 'Cabut undangan pengguna yang belum digunakan', TRUE),
  ('iam.mfa.enforce', 'iam', 'Kelola kebijakan MFA untuk akun istimewa', TRUE),
  ('iam.audit.view', 'iam', 'Lihat log audit keamanan autentikasi', TRUE),
  ('iam.tenant.switch', 'iam', 'Beralih antar tenant sesuai keanggotaan aktif', FALSE)
ON CONFLICT (code) DO NOTHING;

-- 2. Web-Only Platform Super Admin Registry (strictly separated from tenant memberships)
CREATE TABLE IF NOT EXISTS public.platform_super_admins (
  user_id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  platform_role text NOT NULL DEFAULT 'PLATFORM_SUPER_ADMIN'
    CHECK (platform_role IN ('PLATFORM_SUPER_ADMIN', 'PLATFORM_SECURITY_AUDITOR')),
  is_active boolean NOT NULL DEFAULT true,
  web_only_enforced boolean NOT NULL DEFAULT true CHECK (web_only_enforced = true),
  mfa_required boolean NOT NULL DEFAULT true,
  mfa_enrolled boolean NOT NULL DEFAULT false,
  allowed_surfaces text[] NOT NULL DEFAULT ARRAY['WEB_SUPER_ADMIN']::text[],
  granted_by_user_id uuid NULL,
  granted_at timestamptz NOT NULL DEFAULT now(),
  revoked_at timestamptz NULL,
  CHECK (NOT ('ANDROID' = ANY(allowed_surfaces)))
);

-- Guard: Platform Super Admin cannot hold tenant memberships or ownership, and vice versa
CREATE OR REPLACE FUNCTION public.tg_enforce_platform_tenant_separation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
BEGIN
  IF TG_TABLE_NAME = 'platform_super_admins' THEN
    IF EXISTS (SELECT 1 FROM public.memberships m WHERE m.user_id = NEW.user_id AND m.is_active = true)
       OR EXISTS (SELECT 1 FROM public.tenant_owners o WHERE o.user_id = NEW.user_id AND o.revoked_at IS NULL) THEN
      RAISE EXCEPTION 'Platform identity cannot overlap with active tenant membership or ownership';
    END IF;
  ELSIF TG_TABLE_NAME IN ('memberships', 'tenant_owners') THEN
    IF EXISTS (SELECT 1 FROM public.platform_super_admins p WHERE p.user_id = NEW.user_id AND p.is_active = true AND p.revoked_at IS NULL) THEN
      RAISE EXCEPTION 'Platform Super Admin cannot hold tenant membership or tenant ownership';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_platform_admin_separation ON public.platform_super_admins;
CREATE TRIGGER trg_platform_admin_separation
  BEFORE INSERT OR UPDATE ON public.platform_super_admins
  FOR EACH ROW EXECUTE FUNCTION public.tg_enforce_platform_tenant_separation();

DROP TRIGGER IF EXISTS trg_membership_platform_separation ON public.memberships;
CREATE TRIGGER trg_membership_platform_separation
  BEFORE INSERT OR UPDATE ON public.memberships
  FOR EACH ROW EXECUTE FUNCTION public.tg_enforce_platform_tenant_separation();

DROP TRIGGER IF EXISTS trg_owner_platform_separation ON public.tenant_owners;
CREATE TRIGGER trg_owner_platform_separation
  BEFORE INSERT OR UPDATE ON public.tenant_owners
  FOR EACH ROW EXECUTE FUNCTION public.tg_enforce_platform_tenant_separation();

-- Authoritative Web-Only Platform Super Admin verification helper
CREATE OR REPLACE FUNCTION public.is_platform_super_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT coalesce(auth.jwt() ->> 'client_surface', 'ANDROID') = 'WEB_SUPER_ADMIN'
     AND EXISTS (
       SELECT 1
       FROM public.platform_super_admins p
       WHERE p.user_id = auth.uid()
         AND p.is_active = true
         AND p.revoked_at IS NULL
         AND p.web_only_enforced = true
     );
$$;

REVOKE ALL ON FUNCTION public.is_platform_super_admin() FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.is_platform_super_admin() TO authenticated;

-- 3. Unified Authentication Profile Projection (non-secret identity metadata)
CREATE TABLE IF NOT EXISTS public.auth_user_profiles (
  user_id uuid PRIMARY KEY REFERENCES auth.users(id) ON DELETE CASCADE,
  email text NOT NULL,
  full_name text NOT NULL,
  auth_state text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (auth_state IN ('PENDING_VERIFICATION', 'ACTIVE', 'RECOVERY_REQUIRED', 'DISABLED', 'SUSPENDED')),
  email_verified_at timestamptz NULL,
  failed_login_count integer NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),
  locked_until timestamptz NULL,
  last_password_changed_at timestamptz NULL,
  active_tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_auth_user_profiles_email
  ON public.auth_user_profiles (lower(email));

-- 4. Extend existing public.invitations for Single-Use Cryptographic Tracking & Multi-Tenant Join
ALTER TABLE IF EXISTS public.invitations
  ADD COLUMN IF NOT EXISTS invitation_purpose text NOT NULL DEFAULT 'EMPLOYEE_JOIN'
    CHECK (invitation_purpose IN ('EMPLOYEE_JOIN', 'TENANT_ADMIN_JOIN', 'OWNER_TRANSFER')),
  ADD COLUMN IF NOT EXISTS linked_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS role_id uuid NULL REFERENCES public.roles(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS accepted_by_user_id uuid NULL,
  ADD COLUMN IF NOT EXISTS accepted_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS revoked_by_user_id uuid NULL,
  ADD COLUMN IF NOT EXISTS revoked_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS revoke_reason text NULL,
  ADD COLUMN IF NOT EXISTS consumed_jti text NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_invitations_token_hash
  ON public.invitations (token_hash);

-- 5. Extend existing public.memberships with fine-grained lifecycle & scope tier
ALTER TABLE IF EXISTS public.memberships
  ADD COLUMN IF NOT EXISTS lifecycle_state text NOT NULL DEFAULT 'ACTIVE'
    CHECK (lifecycle_state IN ('INVITED', 'PENDING_ACCEPTANCE', 'ACTIVE', 'SUSPENDED', 'REVOKED')),
  ADD COLUMN IF NOT EXISTS scope_type text NOT NULL DEFAULT 'OWN_RECORDS'
    CHECK (scope_type IN ('PLATFORM', 'TENANT', 'BRANCH', 'DEPARTMENT', 'TEAM', 'OWN_RECORDS', 'ASSIGNED_EMPLOYEES')),
  ADD COLUMN IF NOT EXISTS last_accessed_at timestamptz NULL;

-- 6. Cross-Surface Session Registry (Android + Web Tenant + Web Super Admin)
CREATE TABLE IF NOT EXISTS public.auth_user_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  active_tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE SET NULL,
  client_surface text NOT NULL CHECK (client_surface IN ('ANDROID', 'WEB_TENANT', 'WEB_SUPER_ADMIN')),
  device_label text NOT NULL,
  permission_epoch integer NOT NULL DEFAULT 1 CHECK (permission_epoch >= 1),
  last_reauth_at timestamptz NULL,
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz NULL,
  revoke_reason text NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_user_sessions_lookup
  ON public.auth_user_sessions (user_id, revoked_at, expires_at DESC);

-- 7. MFA Readiness & Enrollment Metadata (no simulated OTP codes stored)
CREATE TABLE IF NOT EXISTS public.auth_mfa_enrollments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  factor_type text NOT NULL DEFAULT 'TOTP' CHECK (factor_type IN ('TOTP')),
  status text NOT NULL DEFAULT 'NOT_CONFIGURED'
    CHECK (status IN ('NOT_CONFIGURED', 'ENROLLMENT_PENDING', 'VERIFIED', 'DISABLED')),
  is_required boolean NOT NULL DEFAULT false,
  provider_ready boolean NOT NULL DEFAULT false,
  last_verified_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (user_id, factor_type)
);

-- 8. Email Communication Templates & SMTP Delivery Readiness Status
CREATE TABLE IF NOT EXISTS public.auth_email_templates (
  template_code text PRIMARY KEY
    CHECK (template_code IN (
      'ACCOUNT_VERIFICATION',
      'EMPLOYEE_INVITATION',
      'COMPANY_OWNER_ACTIVATION',
      'PASSWORD_RECOVERY',
      'SECURITY_NOTIFICATION',
      'NEW_DEVICE_LOGIN_ALERT'
    )),
  locale text NOT NULL DEFAULT 'id-ID',
  subject_id text NOT NULL,
  delivery_status text NOT NULL DEFAULT 'NOT_READY'
    CHECK (delivery_status IN ('NOT_READY', 'SANDBOX_ONLY', 'LIVE_READY')),
  smtp_configured boolean NOT NULL DEFAULT false,
  updated_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO public.auth_email_templates (template_code, locale, subject_id, delivery_status, smtp_configured) VALUES
  ('ACCOUNT_VERIFICATION', 'id-ID', 'Verifikasi Akun NexHR Anda', 'NOT_READY', false),
  ('EMPLOYEE_INVITATION', 'id-ID', 'Undangan Bergabung ke Workspace Perusahaan di NexHR', 'NOT_READY', false),
  ('COMPANY_OWNER_ACTIVATION', 'id-ID', 'Aktivasi Akun Pemilik Perusahaan NexHR', 'NOT_READY', false),
  ('PASSWORD_RECOVERY', 'id-ID', 'Atur Ulang Kata Sandi Akun NexHR', 'NOT_READY', false),
  ('SECURITY_NOTIFICATION', 'id-ID', 'Pemberitahuan Keamanan Akun NexHR', 'NOT_READY', false),
  ('NEW_DEVICE_LOGIN_ALERT', 'id-ID', 'Aktivitas Login Perangkat Baru Terdeteksi', 'NOT_READY', false)
ON CONFLICT (template_code) DO NOTHING;

-- 9. Immutable Authentication & Security Audit Log (never stores secrets/passwords/tokens)
CREATE TABLE IF NOT EXISTS public.auth_security_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  actor_user_id uuid NULL,
  target_user_id uuid NULL,
  client_surface text NOT NULL DEFAULT 'ANDROID'
    CHECK (client_surface IN ('ANDROID', 'WEB_TENANT', 'WEB_SUPER_ADMIN', 'SYSTEM')),
  event_type text NOT NULL CHECK (event_type IN (
    'LOGIN_SUCCESS', 'LOGIN_FAILED', 'LOGOUT', 'LOGOUT_ALL',
    'PASSWORD_CHANGED', 'PASSWORD_RECOVERY_REQUESTED', 'PASSWORD_RECOVERY_COMPLETED',
    'EMAIL_VERIFIED', 'OWNER_REGISTERED', 'TENANT_PROVISIONED',
    'INVITATION_CREATED', 'INVITATION_ACCEPTED', 'INVITATION_REVOKED', 'INVITATION_REJECTED',
    'ROLE_ASSIGNED', 'ROLE_CHANGED', 'TENANT_SWITCHED',
    'MEMBERSHIP_SUSPENDED', 'MEMBERSHIP_REVOKED', 'SESSION_REVOKED',
    'MFA_UPDATED', 'PLATFORM_ADMIN_BOUNDARY_BLOCKED'
  )),
  outcome text NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE', 'DENIED')),
  summary text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_auth_sec_audit_lookup
  ON public.auth_security_audit_logs (tenant_id, actor_user_id, created_at DESC);

DROP TRIGGER IF EXISTS trg_auth_sec_audit_immutable ON public.auth_security_audit_logs;
CREATE TRIGGER trg_auth_sec_audit_immutable
  BEFORE UPDATE OR DELETE ON public.auth_security_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

-- 10. Enable Strict RLS on all Phase 01A tables
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'platform_super_admins',
    'auth_user_profiles',
    'auth_user_sessions',
    'auth_mfa_enrollments',
    'auth_email_templates',
    'auth_security_audit_logs'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- RLS Policies (strictly authenticated; zero anon policies)
DROP POLICY IF EXISTS platform_super_admins_self_web ON public.platform_super_admins;
CREATE POLICY platform_super_admins_self_web ON public.platform_super_admins
  FOR SELECT TO authenticated
  USING (user_id = auth.uid() AND public.is_platform_super_admin());

DROP POLICY IF EXISTS auth_user_profiles_select_self ON public.auth_user_profiles;
CREATE POLICY auth_user_profiles_select_self ON public.auth_user_profiles
  FOR SELECT TO authenticated
  USING (user_id = auth.uid() OR public.is_platform_super_admin());

DROP POLICY IF EXISTS auth_user_profiles_update_self ON public.auth_user_profiles;
CREATE POLICY auth_user_profiles_update_self ON public.auth_user_profiles
  FOR UPDATE TO authenticated
  USING (user_id = auth.uid())
  WITH CHECK (user_id = auth.uid());

DROP POLICY IF EXISTS auth_user_sessions_select_own ON public.auth_user_sessions;
CREATE POLICY auth_user_sessions_select_own ON public.auth_user_sessions
  FOR SELECT TO authenticated
  USING (
    user_id = auth.uid()
    OR (
      active_tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
      AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
      AND public.has_tenant_permission(active_tenant_id, 'iam.session.view')
    )
  );

DROP POLICY IF EXISTS auth_mfa_enrollments_select_own ON public.auth_mfa_enrollments;
CREATE POLICY auth_mfa_enrollments_select_own ON public.auth_mfa_enrollments
  FOR SELECT TO authenticated
  USING (user_id = auth.uid());

DROP POLICY IF EXISTS auth_email_templates_select_auth ON public.auth_email_templates;
CREATE POLICY auth_email_templates_select_auth ON public.auth_email_templates
  FOR SELECT TO authenticated
  USING (true);

DROP POLICY IF EXISTS auth_sec_audit_select_scoped ON public.auth_security_audit_logs;
CREATE POLICY auth_sec_audit_select_scoped ON public.auth_security_audit_logs
  FOR SELECT TO authenticated
  USING (
    actor_user_id = auth.uid()
    OR public.is_platform_super_admin()
    OR (
      tenant_id IS NOT NULL
      AND tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
      AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
      AND (
        public.has_tenant_permission(tenant_id, 'iam.audit.view')
        OR public.has_tenant_permission(tenant_id, 'tenant.audit.view')
      )
    )
  );

-- 11. Authoritative SECURITY DEFINER RPCs (anti-escalation, single-use invites, context & switching)

CREATE OR REPLACE FUNCTION public.rpc_create_tenant_invitation(
  p_tenant_id uuid,
  p_email text,
  p_full_name text,
  p_role_code text,
  p_token_hash text,
  p_invitation_purpose text DEFAULT 'EMPLOYEE_JOIN',
  p_branch_id uuid DEFAULT NULL,
  p_linked_employee_id uuid DEFAULT NULL,
  p_expires_hours integer DEFAULT 72
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_role_id uuid;
  v_invite_id uuid;
  v_clean_email text := lower(trim(p_email));
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Cross-tenant invitation denied';
  END IF;
  IF upper(trim(p_role_code)) = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'PLATFORM_SUPER_ADMIN cannot be invited inside a tenant';
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'tenant.user.invite')
     AND NOT public.has_tenant_permission(p_tenant_id, 'iam.invitation.create') THEN
    RAISE EXCEPTION 'Insufficient permission to invite users';
  END IF;
  IF p_token_hash IS NULL OR length(trim(p_token_hash)) < 32 THEN
    RAISE EXCEPTION 'Cryptographic SHA-256 token hash is required';
  END IF;

  SELECT id INTO v_role_id
  FROM public.roles
  WHERE tenant_id = p_tenant_id AND upper(code) = upper(trim(p_role_code)) AND is_active = true
  LIMIT 1;
  IF v_role_id IS NULL THEN
    RAISE EXCEPTION 'Target role % is invalid or inactive in tenant', p_role_code;
  END IF;

  IF p_linked_employee_id IS NOT NULL THEN
    IF NOT EXISTS (
      SELECT 1 FROM public.employees e
      WHERE e.id = p_linked_employee_id AND e.tenant_id = p_tenant_id
    ) THEN
      RAISE EXCEPTION 'Cross-tenant employee linkage denied';
    END IF;
  END IF;

  INSERT INTO public.invitations (
    tenant_id, email, full_name, role_code, role_id, branch_id,
    linked_employee_id, invitation_purpose, token_hash, status, expires_at, invited_by_user_id
  )
  VALUES (
    p_tenant_id, v_clean_email, trim(p_full_name), upper(trim(p_role_code)), v_role_id, p_branch_id,
    p_linked_employee_id, p_invitation_purpose, trim(p_token_hash), 'PENDING',
    now() + make_interval(hours => greatest(1, least(p_expires_hours, 168))),
    v_actor
  )
  RETURNING id INTO v_invite_id;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, client_surface, event_type, outcome, summary, metadata
  )
  VALUES (
    p_tenant_id, v_actor, coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    'INVITATION_CREATED', 'SUCCESS',
    'Undangan pengguna dibuat dengan token hash kriptografis satu kali pakai',
    jsonb_build_object('invitation_id', v_invite_id, 'role_code', upper(trim(p_role_code)), 'purpose', p_invitation_purpose)
  );

  RETURN v_invite_id;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_create_tenant_invitation(uuid, text, text, text, text, text, uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_create_tenant_invitation(uuid, text, text, text, text, text, uuid, uuid, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_accept_tenant_invitation(
  p_token_hash text,
  p_expected_email text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_inv public.invitations%ROWTYPE;
  v_membership_id uuid;
  v_clean_email text := lower(trim(p_expected_email));
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authenticated Supabase Auth user required to accept invitation';
  END IF;
  IF EXISTS (SELECT 1 FROM public.platform_super_admins p WHERE p.user_id = v_actor AND p.is_active = true AND p.revoked_at IS NULL) THEN
    RAISE EXCEPTION 'Platform Super Admin cannot join tenant workspaces';
  END IF;

  SELECT * INTO v_inv
  FROM public.invitations
  WHERE token_hash = trim(p_token_hash)
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Invitation token is invalid or not found';
  END IF;
  IF v_inv.status = 'ACCEPTED' THEN
    RAISE EXCEPTION 'Invitation token has already been used';
  END IF;
  IF v_inv.status = 'REVOKED' THEN
    RAISE EXCEPTION 'Invitation has been revoked';
  END IF;
  IF v_inv.status = 'EXPIRED' OR v_inv.expires_at <= now() THEN
    UPDATE public.invitations SET status = 'EXPIRED' WHERE id = v_inv.id;
    RAISE EXCEPTION 'Invitation has expired';
  END IF;
  IF lower(v_inv.email) <> v_clean_email THEN
    RAISE EXCEPTION 'Authenticated account email does not match invitation recipient';
  END IF;
  IF upper(v_inv.role_code) = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Forbidden role in tenant invitation';
  END IF;

  -- Consume invitation atomically (single-use)
  UPDATE public.invitations
  SET status = 'ACCEPTED',
      accepted_by_user_id = v_actor,
      accepted_at = now()
  WHERE id = v_inv.id;

  -- Create or reactivate membership for existing/new Auth identity without duplicating auth.users
  INSERT INTO public.memberships (
    tenant_id, user_id, employee_id, role_id, is_active, is_employee_linked, lifecycle_state, scope_type
  )
  VALUES (
    v_inv.tenant_id,
    v_actor,
    v_inv.linked_employee_id,
    v_inv.role_id,
    true,
    (v_inv.linked_employee_id IS NOT NULL),
    'ACTIVE',
    CASE
      WHEN v_inv.role_code IN ('TENANT_OWNER', 'TENANT_ADMIN', 'HR_ADMIN', 'HR_MANAGER', 'PAYROLL_ADMIN', 'FINANCE') THEN 'TENANT'
      WHEN v_inv.role_code = 'BRANCH_MANAGER' THEN 'BRANCH'
      WHEN v_inv.role_code = 'DEPARTMENT_MANAGER' THEN 'DEPARTMENT'
      WHEN v_inv.role_code = 'SUPERVISOR' THEN 'TEAM'
      ELSE 'OWN_RECORDS'
    END
  )
  ON CONFLICT (tenant_id, user_id, role_id) DO UPDATE
  SET is_active = true,
      lifecycle_state = 'ACTIVE',
      employee_id = COALESCE(EXCLUDED.employee_id, public.memberships.employee_id),
      is_employee_linked = (COALESCE(EXCLUDED.employee_id, public.memberships.employee_id) IS NOT NULL),
      revoked_at = NULL
  RETURNING id INTO v_membership_id;

  -- Link employee record ONLY when invitation is bound to an employee in the same tenant
  IF v_inv.linked_employee_id IS NOT NULL THEN
    UPDATE public.employees
    SET auth_user_id = v_actor,
        auth_account_status = 'ACTIVE',
        account_linked_at = COALESCE(account_linked_at, now()),
        updated_at = now()
    WHERE id = v_inv.linked_employee_id AND tenant_id = v_inv.tenant_id;
  END IF;

  INSERT INTO public.auth_user_profiles (user_id, email, full_name, auth_state, email_verified_at, active_tenant_id)
  VALUES (v_actor, v_clean_email, v_inv.full_name, 'ACTIVE', now(), v_inv.tenant_id)
  ON CONFLICT (user_id) DO UPDATE
  SET auth_state = 'ACTIVE',
      active_tenant_id = COALESCE(public.auth_user_profiles.active_tenant_id, v_inv.tenant_id),
      updated_at = now();

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary, metadata
  )
  VALUES (
    v_inv.tenant_id, v_actor, v_actor,
    coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    'INVITATION_ACCEPTED', 'SUCCESS',
    'Undangan diterima atomik dan membership tenant diaktifkan',
    jsonb_build_object('invitation_id', v_inv.id, 'membership_id', v_membership_id, 'role_code', v_inv.role_code)
  );

  RETURN jsonb_build_object(
    'tenant_id', v_inv.tenant_id,
    'membership_id', v_membership_id,
    'role_code', v_inv.role_code,
    'linked_employee_id', v_inv.linked_employee_id
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_accept_tenant_invitation(text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_accept_tenant_invitation(text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_revoke_tenant_invitation(
  p_tenant_id uuid,
  p_invitation_id uuid,
  p_reason text DEFAULT 'Dibatalkan oleh admin tenant'
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
BEGIN
  IF v_actor IS NULL OR p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Unauthorized cross-tenant invitation revocation';
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'tenant.user.manage')
     AND NOT public.has_tenant_permission(p_tenant_id, 'iam.invitation.revoke') THEN
    RAISE EXCEPTION 'Insufficient permission to revoke invitation';
  END IF;

  UPDATE public.invitations
  SET status = 'REVOKED',
      revoked_by_user_id = v_actor,
      revoked_at = now(),
      revoke_reason = p_reason
  WHERE id = p_invitation_id AND tenant_id = p_tenant_id AND status = 'PENDING';

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Pending invitation not found in tenant';
  END IF;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, client_surface, event_type, outcome, summary, metadata
  )
  VALUES (
    p_tenant_id, v_actor, coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    'INVITATION_REVOKED', 'SUCCESS', p_reason,
    jsonb_build_object('invitation_id', p_invitation_id)
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_revoke_tenant_invitation(uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_revoke_tenant_invitation(uuid, uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_resolve_unified_auth_context(
  p_requested_tenant_id uuid DEFAULT NULL,
  p_client_surface text DEFAULT 'ANDROID'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_is_super_admin boolean := false;
  v_memberships jsonb;
  v_active_tenant uuid;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;

  SELECT EXISTS (
    SELECT 1 FROM public.platform_super_admins p
    WHERE p.user_id = v_actor AND p.is_active = true AND p.revoked_at IS NULL
  ) INTO v_is_super_admin;

  IF v_is_super_admin AND p_client_surface <> 'WEB_SUPER_ADMIN' THEN
    INSERT INTO public.auth_security_audit_logs (
      tenant_id, actor_user_id, client_surface, event_type, outcome, summary
    )
    VALUES (
      NULL, v_actor, p_client_surface, 'PLATFORM_ADMIN_BOUNDARY_BLOCKED', 'DENIED',
      'Platform Super Admin ditolak pada client surface non-web'
    );
    RAISE EXCEPTION 'Platform Super Admin access is restricted strictly to the web portal';
  END IF;

  IF v_is_super_admin THEN
    RETURN jsonb_build_object(
      'user_id', v_actor,
      'identity_kind', 'PLATFORM_SUPER_ADMIN',
      'client_surface', p_client_surface,
      'active_tenant_id', NULL,
      'memberships', '[]'::jsonb
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'membership_id', m.id,
    'tenant_id', m.tenant_id,
    'tenant_name', t.display_name,
    'tenant_status', t.status,
    'role_code', r.code,
    'scope_type', m.scope_type,
    'employee_id', m.employee_id,
    'lifecycle_state', m.lifecycle_state,
    'permission_epoch', m.permission_epoch
  ) ORDER BY m.created_at), '[]'::jsonb)
  INTO v_memberships
  FROM public.memberships m
  JOIN public.tenants t ON t.id = m.tenant_id
  JOIN public.roles r ON r.id = m.role_id
  WHERE m.user_id = v_actor
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
    AND r.code <> 'PLATFORM_SUPER_ADMIN';

  IF p_requested_tenant_id IS NOT NULL THEN
    IF NOT EXISTS (
      SELECT 1 FROM public.memberships m
      JOIN public.tenants t ON t.id = m.tenant_id
      WHERE m.user_id = v_actor
        AND m.tenant_id = p_requested_tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
    ) THEN
      RAISE EXCEPTION 'Requested tenant membership is missing, suspended, or revoked';
    END IF;
    v_active_tenant := p_requested_tenant_id;
  ELSE
    SELECT m.tenant_id INTO v_active_tenant
    FROM public.memberships m
    JOIN public.tenants t ON t.id = m.tenant_id
    WHERE m.user_id = v_actor
      AND m.is_active = true
      AND m.lifecycle_state = 'ACTIVE'
      AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
    ORDER BY m.created_at
    LIMIT 1;
  END IF;

  RETURN jsonb_build_object(
    'user_id', v_actor,
    'identity_kind', 'TENANT_USER',
    'client_surface', p_client_surface,
    'active_tenant_id', v_active_tenant,
    'memberships', v_memberships
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_switch_active_tenant(
  p_target_tenant_id uuid,
  p_session_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_ctx jsonb;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;

  v_ctx := public.rpc_resolve_unified_auth_context(p_target_tenant_id, coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'));

  UPDATE public.auth_user_profiles
  SET active_tenant_id = p_target_tenant_id,
      updated_at = now()
  WHERE user_id = v_actor;

  IF p_session_id IS NOT NULL THEN
    UPDATE public.auth_user_sessions
    SET active_tenant_id = p_target_tenant_id
    WHERE id = p_session_id AND user_id = v_actor AND revoked_at IS NULL;
  END IF;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary
  )
  VALUES (
    p_target_tenant_id, v_actor, v_actor,
    coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    'TENANT_SWITCHED', 'SUCCESS',
    'Pengguna beralih tenant setelah validasi membership server'
  );

  RETURN v_ctx;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_switch_active_tenant(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_switch_active_tenant(uuid, uuid) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_revoke_auth_sessions(
  p_target_user_id uuid,
  p_tenant_id uuid DEFAULT NULL,
  p_revoke_all boolean DEFAULT true,
  p_reason text DEFAULT 'Session revoked'
)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_count integer := 0;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;

  IF v_actor <> p_target_user_id THEN
    IF p_tenant_id IS NULL
       OR p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid
       OR (NOT public.has_tenant_permission(p_tenant_id, 'iam.session.revoke')
           AND NOT public.has_tenant_permission(p_tenant_id, 'tenant.security.manage')) THEN
      RAISE EXCEPTION 'Insufficient permission to revoke another user session';
    END IF;
  END IF;

  UPDATE public.auth_user_sessions
  SET revoked_at = now(),
      revoke_reason = p_reason
  WHERE user_id = p_target_user_id
    AND revoked_at IS NULL
    AND (p_revoke_all = true OR active_tenant_id = p_tenant_id);

  GET DIAGNOSTICS v_count = ROW_COUNT;

  IF p_tenant_id IS NOT NULL THEN
    UPDATE public.memberships
    SET permission_epoch = permission_epoch + 1
    WHERE tenant_id = p_tenant_id AND user_id = p_target_user_id;

    INSERT INTO public.user_session_revocations (
      tenant_id, target_user_id, revoked_before, min_valid_permission_epoch, reason, revoked_by_user_id
    )
    VALUES (
      p_tenant_id, p_target_user_id, now(), 2, p_reason, v_actor
    );
  END IF;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary, metadata
  )
  VALUES (
    p_tenant_id, v_actor, p_target_user_id,
    coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    CASE WHEN v_actor = p_target_user_id AND p_revoke_all THEN 'LOGOUT_ALL' ELSE 'SESSION_REVOKED' END,
    'SUCCESS', p_reason, jsonb_build_object('revoked_count', v_count)
  );

  RETURN v_count;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_revoke_auth_sessions(uuid, uuid, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_revoke_auth_sessions(uuid, uuid, boolean, text) TO authenticated;
