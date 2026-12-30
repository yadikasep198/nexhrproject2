-- =============================================================================
-- NexHR Migration: Phase 01B — Auth Backend Completion, Provisioning & RBAC v2
-- Date: 2026-12-29
-- Strictly additive, idempotent extension on top of UI-01E..UI-06, 10C, 10E,
-- Phase 00, Phase 01 & Phase 01A.
-- Reuses existing tables (ZERO duplicate auth/tenant/invitation/audit tables):
--   auth.users, public.auth_user_profiles, public.tenants, public.tenant_owners,
--   public.tenant_registrations, public.tenant_provisioning_jobs, public.roles,
--   public.permissions, public.role_permissions, public.memberships,
--   public.membership_scopes, public.invitations, public.auth_user_sessions,
--   public.user_session_revocations, public.auth_security_audit_logs, public.audit_logs.
-- Security guarantees:
--   - RLS enabled on every public table
--   - Zero policies granted to anon
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Tenants are NEVER activated solely from submitting a registration form
--   - Atomic provisioning transaction seeds roles, permissions & non-employee owner
-- =============================================================================

-- 1. Seed canonical Phase 01B dot-permission codes idempotently
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('employee.read.self', 'employee', 'Baca profil dan data kepegawaian pribadi', FALSE),
  ('employee.read.team', 'employee', 'Baca data anggota tim sesuai cakupan', FALSE),
  ('employee.create', 'employee', 'Buat data induk karyawan baru', TRUE),
  ('employee.update', 'employee', 'Perbarui data kepegawaian sesuai izin', TRUE),
  ('employee.invite', 'employee', 'Terbitkan undangan aktivasi akun karyawan', TRUE),
  ('organization.manage', 'organization', 'Kelola cabang, departemen, divisi, dan struktur organisasi', TRUE),
  ('attendance.read.self', 'attendance', 'Baca riwayat kehadiran pribadi', FALSE),
  ('attendance.read.team', 'attendance', 'Baca kehadiran tim sesuai cakupan', FALSE),
  ('leave.approve', 'leave', 'Setujui atau tolak pengajuan cuti dalam cakupan', FALSE),
  ('payroll.read', 'payroll', 'Baca data payroll dan laporan kompensasi', TRUE),
  ('payroll.manage', 'payroll', 'Kelola perhitungan dan finalisasi payroll', TRUE),
  ('tenant.manage', 'tenant', 'Kelola konfigurasi dan kebijakan perusahaan/tenant', TRUE),
  ('tenant.members.manage', 'tenant', 'Kelola keanggotaan, suspensi, dan pencabutan akses tenant', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Server-controlled Provisioning Policy (blocks unauthorized auto-activation)
CREATE TABLE IF NOT EXISTS public.tenant_provisioning_policies (
  policy_code text PRIMARY KEY DEFAULT 'DEFAULT',
  auto_provision_enabled boolean NOT NULL DEFAULT false,
  require_platform_super_admin_approval boolean NOT NULL DEFAULT true,
  default_plan_code text NOT NULL DEFAULT 'starter',
  default_trial_days integer NOT NULL DEFAULT 14 CHECK (default_trial_days BETWEEN 0 AND 90),
  max_pending_registrations_per_email integer NOT NULL DEFAULT 1 CHECK (max_pending_registrations_per_email >= 1),
  updated_by_user_id uuid NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

INSERT INTO public.tenant_provisioning_policies (
  policy_code, auto_provision_enabled, require_platform_super_admin_approval, default_plan_code, default_trial_days
) VALUES ('DEFAULT', false, true, 'starter', 14)
ON CONFLICT (policy_code) DO NOTHING;

-- 3. Extend existing public.tenant_registrations for approval workflow & owner invite linkage
ALTER TABLE IF EXISTS public.tenant_registrations
  ADD COLUMN IF NOT EXISTS approval_status text NOT NULL DEFAULT 'PENDING_APPROVAL'
    CHECK (approval_status IN ('PENDING_APPROVAL', 'AUTO_APPROVED', 'APPROVED', 'REJECTED')),
  ADD COLUMN IF NOT EXISTS auto_provision_allowed boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS approved_by_user_id uuid NULL,
  ADD COLUMN IF NOT EXISTS approved_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS owner_invitation_id uuid NULL REFERENCES public.invitations(id) ON DELETE SET NULL;

-- 4. Extend public.auth_user_profiles with complete account lifecycle tracking
ALTER TABLE IF EXISTS public.auth_user_profiles
  ADD COLUMN IF NOT EXISTS account_lifecycle_status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (account_lifecycle_status IN (
      'PENDING_INVITATION', 'PENDING_VERIFICATION', 'ACTIVE',
      'SUSPENDED', 'DISABLED', 'REVOKED', 'DEACTIVATED'
    )),
  ADD COLUMN IF NOT EXISTS status_reason text NULL,
  ADD COLUMN IF NOT EXISTS status_updated_at timestamptz NULL;

-- 5. Extend public.memberships with optional expiration & owner profile completion timestamp
ALTER TABLE IF EXISTS public.memberships
  ADD COLUMN IF NOT EXISTS expires_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS profile_completed_at timestamptz NULL;

-- 6. Server-side Rate-Limit Buckets (internal-only; RLS denies all client reads/writes)
CREATE TABLE IF NOT EXISTS public.auth_rate_limit_buckets (
  bucket_key text PRIMARY KEY,
  action_name text NOT NULL,
  hit_count integer NOT NULL DEFAULT 1 CHECK (hit_count >= 1),
  window_started_at timestamptz NOT NULL DEFAULT now(),
  blocked_until timestamptz NULL
);
CREATE INDEX IF NOT EXISTS idx_auth_rate_limit_window
  ON public.auth_rate_limit_buckets (action_name, window_started_at DESC);

-- 7. Enable RLS on new Phase 01B tables (strict zero-anon, internal lockdown)
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tenant_provisioning_policies',
    'auth_rate_limit_buckets'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS tenant_prov_policy_web_admin_only ON public.tenant_provisioning_policies;
CREATE POLICY tenant_prov_policy_web_admin_only ON public.tenant_provisioning_policies
  FOR SELECT TO authenticated
  USING (public.is_platform_super_admin());

DROP POLICY IF EXISTS auth_rate_limit_internal_only ON public.auth_rate_limit_buckets;
CREATE POLICY auth_rate_limit_internal_only ON public.auth_rate_limit_buckets
  FOR SELECT TO authenticated
  USING (false);

-- 8. Server-side rate limit helper RPC (service_role only)
CREATE OR REPLACE FUNCTION public.rpc_check_auth_rate_limit(
  p_bucket_key text,
  p_action_name text,
  p_max_attempts integer DEFAULT 10,
  p_window_seconds integer DEFAULT 60,
  p_block_seconds integer DEFAULT 300
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_row public.auth_rate_limit_buckets%ROWTYPE;
BEGIN
  SELECT * INTO v_row
  FROM public.auth_rate_limit_buckets
  WHERE bucket_key = p_bucket_key
  FOR UPDATE;

  IF NOT FOUND THEN
    INSERT INTO public.auth_rate_limit_buckets (bucket_key, action_name, hit_count, window_started_at)
    VALUES (p_bucket_key, p_action_name, 1, now());
    RETURN true;
  END IF;

  IF v_row.blocked_until IS NOT NULL AND v_row.blocked_until > now() THEN
    RETURN false;
  END IF;

  IF v_row.window_started_at + make_interval(secs => p_window_seconds) <= now() THEN
    UPDATE public.auth_rate_limit_buckets
    SET hit_count = 1, window_started_at = now(), blocked_until = NULL
    WHERE bucket_key = p_bucket_key;
    RETURN true;
  END IF;

  IF v_row.hit_count + 1 > p_max_attempts THEN
    UPDATE public.auth_rate_limit_buckets
    SET hit_count = v_row.hit_count + 1,
        blocked_until = now() + make_interval(secs => p_block_seconds)
    WHERE bucket_key = p_bucket_key;
    RETURN false;
  END IF;

  UPDATE public.auth_rate_limit_buckets
  SET hit_count = v_row.hit_count + 1
  WHERE bucket_key = p_bucket_key;
  RETURN true;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_auth_rate_limit(text, text, integer, integer, integer) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_check_auth_rate_limit(text, text, integer, integer, integer) TO service_role;

-- 9. Idempotent Tenant RBAC Role & Permission Seeder (called inside atomic provisioning)
CREATE OR REPLACE FUNCTION public.rpc_seed_tenant_rbac_defaults(p_tenant_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_role_id uuid;
  v_role RECORD;
  v_perm text;
BEGIN
  FOR v_role IN
    SELECT * FROM (VALUES
      ('TENANT_OWNER', 'Tenant Owner', 'Pemilik perusahaan dan pengendali tata kelola tenant', true),
      ('TENANT_ADMIN', 'Tenant Admin', 'Administrator teknis dan konfigurasi tenant', true),
      ('HR_ADMIN', 'HR Admin', 'Pengelola administrasi kepegawaian', true),
      ('HR_MANAGER', 'HR Manager', 'Pengelola kebijakan dan siklus hidup SDM', true),
      ('PAYROLL_ADMIN', 'Payroll Admin', 'Pengelola perhitungan dan slip gaji', true),
      ('FINANCE', 'Finance', 'Pengawas biaya SDM dan laporan keuangan', true),
      ('BRANCH_MANAGER', 'Branch Manager', 'Pengelola operasional tingkat cabang', true),
      ('DEPARTMENT_MANAGER', 'Department Manager', 'Pengelola departemen sesuai cakupan', true),
      ('SUPERVISOR', 'Supervisor', 'Pengawas tim langsung', true),
      ('EMPLOYEE', 'Employee', 'Pengguna layanan mandiri karyawan', true)
    ) AS t(code, name, description, is_system)
  LOOP
    INSERT INTO public.roles (tenant_id, code, name, description, is_system, is_active)
    VALUES (p_tenant_id, v_role.code, v_role.name, v_role.description, v_role.is_system, true)
    ON CONFLICT (tenant_id, code) DO UPDATE SET name = EXCLUDED.name
    RETURNING id INTO v_role_id;

    -- Assign Phase 01B canonical permissions + core tenant/iam permissions per role
    FOR v_perm IN
      SELECT unnest(CASE v_role.code
        WHEN 'TENANT_OWNER' THEN ARRAY[
          'employee.read.self','employee.read.team','employee.create','employee.update','employee.invite',
          'organization.manage','attendance.read.self','attendance.read.team','leave.approve',
          'payroll.read','tenant.manage','tenant.members.manage',
          'tenant.dashboard.view','tenant.company.view','tenant.company.manage',
          'tenant.user.view','tenant.user.invite','tenant.user.manage',
          'tenant.role.view','tenant.role.manage','tenant.security.view','tenant.security.manage',
          'tenant.audit.view','iam.session.view','iam.session.revoke',
          'iam.invitation.create','iam.invitation.revoke','iam.mfa.enforce','iam.audit.view','iam.tenant.switch'
        ]
        WHEN 'TENANT_ADMIN' THEN ARRAY[
          'employee.read.team','employee.invite','organization.manage',
          'tenant.manage','tenant.members.manage',
          'tenant.dashboard.view','tenant.company.view','tenant.company.manage',
          'tenant.user.view','tenant.user.invite','tenant.user.manage',
          'tenant.role.view','tenant.role.manage','tenant.security.view','tenant.security.manage',
          'tenant.audit.view','iam.session.view','iam.session.revoke',
          'iam.invitation.create','iam.invitation.revoke','iam.audit.view','iam.tenant.switch'
        ]
        WHEN 'HR_ADMIN' THEN ARRAY[
          'employee.read.self','employee.read.team','employee.create','employee.update','employee.invite',
          'organization.manage','attendance.read.self','attendance.read.team','leave.approve',
          'tenant.user.invite','iam.invitation.create','iam.tenant.switch'
        ]
        WHEN 'HR_MANAGER' THEN ARRAY[
          'employee.read.self','employee.read.team','employee.create','employee.update','employee.invite',
          'organization.manage','attendance.read.self','attendance.read.team','leave.approve',
          'tenant.user.invite','iam.invitation.create','iam.tenant.switch'
        ]
        WHEN 'PAYROLL_ADMIN' THEN ARRAY[
          'employee.read.self','attendance.read.self','attendance.read.team',
          'payroll.read','payroll.manage','iam.tenant.switch'
        ]
        WHEN 'FINANCE' THEN ARRAY[
          'employee.read.self','payroll.read','iam.tenant.switch'
        ]
        WHEN 'BRANCH_MANAGER' THEN ARRAY[
          'employee.read.self','employee.read.team','attendance.read.self','attendance.read.team',
          'leave.approve','iam.tenant.switch'
        ]
        WHEN 'DEPARTMENT_MANAGER' THEN ARRAY[
          'employee.read.self','employee.read.team','attendance.read.self','attendance.read.team',
          'leave.approve','iam.tenant.switch'
        ]
        WHEN 'SUPERVISOR' THEN ARRAY[
          'employee.read.self','employee.read.team','attendance.read.self','attendance.read.team',
          'leave.approve','iam.tenant.switch'
        ]
        ELSE ARRAY[
          'employee.read.self','attendance.read.self','iam.tenant.switch'
        ]
      END)
    LOOP
      IF EXISTS (SELECT 1 FROM public.permissions WHERE code = v_perm) THEN
        INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
        VALUES (p_tenant_id, v_role_id, v_perm)
        ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
      END IF;
    END LOOP;
  END LOOP;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_seed_tenant_rbac_defaults(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_seed_tenant_rbac_defaults(uuid) TO service_role;

-- 10. Company Registration Intake RPC (strictly service_role via rate-limited Edge Function)
-- Enforces validation, duplicate detection, and server provisioning policy (NO instant active tenant).
CREATE OR REPLACE FUNCTION public.rpc_submit_company_registration(
  p_idempotency_key text,
  p_legal_name text,
  p_display_name text,
  p_business_email text,
  p_business_phone text,
  p_company_address text,
  p_business_sector text,
  p_company_size_tier text,
  p_contact_person_name text,
  p_contact_person_title text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_norm_email text := lower(trim(p_business_email));
  v_norm_legal text := lower(regexp_replace(trim(p_legal_name), '\s+', ' ', 'g'));
  v_policy public.tenant_provisioning_policies%ROWTYPE;
  v_existing public.tenant_registrations%ROWTYPE;
  v_reg_id uuid;
BEGIN
  IF p_idempotency_key IS NULL OR length(trim(p_idempotency_key)) < 8 THEN
    RAISE EXCEPTION 'Valid idempotency key is required';
  END IF;
  IF length(trim(coalesce(p_legal_name, ''))) < 3 OR length(trim(coalesce(p_display_name, ''))) < 2 THEN
    RAISE EXCEPTION 'Company legal name and display name are required';
  END IF;
  IF v_norm_email NOT LIKE '%_@__%.__%' THEN
    RAISE EXCEPTION 'Invalid business email format';
  END IF;
  IF length(trim(coalesce(p_business_phone, ''))) < 8 OR length(trim(coalesce(p_company_address, ''))) < 5 THEN
    RAISE EXCEPTION 'Business phone and company address are required';
  END IF;
  IF length(trim(coalesce(p_contact_person_name, ''))) < 2 THEN
    RAISE EXCEPTION 'Registration contact person name is required';
  END IF;

  -- Idempotent replay
  SELECT * INTO v_existing FROM public.tenant_registrations WHERE idempotency_key = p_idempotency_key;
  IF FOUND THEN
    RETURN jsonb_build_object(
      'registration_id', v_existing.id,
      'status', v_existing.status,
      'approval_status', v_existing.approval_status,
      'auto_provision_allowed', v_existing.auto_provision_allowed,
      'idempotent_replay', true
    );
  END IF;

  -- Duplicate check on active registrations
  IF EXISTS (
    SELECT 1 FROM public.tenant_registrations
    WHERE (normalized_email = v_norm_email OR normalized_legal_name = v_norm_legal)
      AND status IN ('REGISTRATION_PENDING', 'VERIFICATION_PENDING', 'VERIFIED', 'PROVISIONED')
  ) THEN
    RAISE EXCEPTION 'A company registration with this business email or legal name already exists';
  END IF;

  SELECT * INTO v_policy FROM public.tenant_provisioning_policies WHERE policy_code = 'DEFAULT';
  IF NOT FOUND THEN
    v_policy.auto_provision_enabled := false;
    v_policy.require_platform_super_admin_approval := true;
  END IF;

  INSERT INTO public.tenant_registrations (
    idempotency_key, legal_name, display_name, normalized_legal_name,
    business_email, normalized_email, business_phone, company_address,
    business_sector, company_size_tier, contact_person_name, contact_person_title,
    status, approval_status, auto_provision_allowed
  ) VALUES (
    p_idempotency_key, trim(p_legal_name), trim(p_display_name), v_norm_legal,
    v_norm_email, v_norm_email, trim(p_business_phone), trim(p_company_address),
    coalesce(nullif(trim(p_business_sector), ''), 'GENERAL'),
    coalesce(nullif(trim(p_company_size_tier), ''), 'SME'),
    trim(p_contact_person_name),
    coalesce(nullif(trim(p_contact_person_title), ''), 'Pemilik / Direktur'),
    'VERIFICATION_PENDING',
    CASE WHEN v_policy.auto_provision_enabled AND NOT v_policy.require_platform_super_admin_approval THEN 'AUTO_APPROVED' ELSE 'PENDING_APPROVAL' END,
    (v_policy.auto_provision_enabled AND NOT v_policy.require_platform_super_admin_approval)
  )
  RETURNING id INTO v_reg_id;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, client_surface, event_type, outcome, summary, metadata
  ) VALUES (
    NULL, NULL, 'SYSTEM', 'OWNER_REGISTERED', 'SUCCESS',
    'Permintaan pendaftaran perusahaan disimpan (tenant belum diaktifkan sampai otorisasi provisioning).',
    jsonb_build_object('registration_id', v_reg_id, 'auto_provision_allowed', (v_policy.auto_provision_enabled AND NOT v_policy.require_platform_super_admin_approval))
  );

  RETURN jsonb_build_object(
    'registration_id', v_reg_id,
    'status', 'VERIFICATION_PENDING',
    'approval_status', CASE WHEN v_policy.auto_provision_enabled AND NOT v_policy.require_platform_super_admin_approval THEN 'AUTO_APPROVED' ELSE 'PENDING_APPROVAL' END,
    'auto_provision_allowed', (v_policy.auto_provision_enabled AND NOT v_policy.require_platform_super_admin_approval),
    'idempotent_replay', false
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_submit_company_registration(text, text, text, text, text, text, text, text, text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_submit_company_registration(text, text, text, text, text, text, text, text, text, text) TO service_role;

-- 11. Atomic Approved Provisioning RPC (Web Platform Super Admin OR service_role ONLY)
-- Runs inside ONE PostgreSQL transaction: tenant + company + RBAC defaults + non-employee owner
-- membership + single-use owner activation invitation hash. Zero half-formed tenants on failure.
CREATE OR REPLACE FUNCTION public.rpc_approve_and_provision_company(
  p_registration_id uuid,
  p_owner_user_id uuid,
  p_owner_invite_token_hash text,
  p_tenant_slug text,
  p_plan_code text DEFAULT 'starter',
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_reg public.tenant_registrations%ROWTYPE;
  v_idem text := coalesce(p_idempotency_key, 'prov-' || p_registration_id::text);
  v_prov_res jsonb;
  v_tenant_id uuid;
  v_owner_role_id uuid;
  v_inv_id uuid;
  v_caller_role text := coalesce(current_setting('request.jwt.claim.role', true), '');
BEGIN
  IF v_caller_role <> 'service_role' AND NOT public.is_platform_super_admin() THEN
    RAISE EXCEPTION 'Unauthorized: company provisioning approval requires Platform Super Admin (Web) or trusted server';
  END IF;
  IF p_owner_invite_token_hash IS NULL OR length(trim(p_owner_invite_token_hash)) < 32 THEN
    RAISE EXCEPTION 'Valid SHA-256 owner activation token hash is required';
  END IF;

  SELECT * INTO v_reg FROM public.tenant_registrations WHERE id = p_registration_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Company registration request not found';
  END IF;
  IF v_reg.status = 'REJECTED' THEN
    RAISE EXCEPTION 'Cannot provision a rejected registration request';
  END IF;
  IF v_reg.status = 'PROVISIONED' AND v_reg.provisioned_tenant_id IS NOT NULL THEN
    RETURN jsonb_build_object(
      'tenant_id', v_reg.provisioned_tenant_id,
      'owner_invitation_id', v_reg.owner_invitation_id,
      'status', 'PROVISIONED',
      'idempotent_replay', true
    );
  END IF;

  -- Execute atomic provisioning from Phase 10C
  v_prov_res := public.rpc_provision_tenant_idempotent(
    v_idem,
    p_registration_id,
    p_tenant_slug,
    v_reg.legal_name,
    v_reg.display_name,
    p_owner_user_id,
    p_plan_code,
    NULL
  );
  v_tenant_id := (v_prov_res ->> 'tenant_id')::uuid;

  -- Seed tenant roles & canonical Phase 01B permissions atomically
  PERFORM public.rpc_seed_tenant_rbac_defaults(v_tenant_id);

  SELECT id INTO v_owner_role_id
  FROM public.roles
  WHERE tenant_id = v_tenant_id AND code = 'TENANT_OWNER'
  LIMIT 1;

  -- Create Tenant Owner membership as PENDING_ACCEPTANCE with employee_id = NULL (non-employee)
  INSERT INTO public.memberships (
    tenant_id, user_id, employee_id, role_id, is_active, is_employee_linked, lifecycle_state, scope_type
  ) VALUES (
    v_tenant_id, p_owner_user_id, NULL, v_owner_role_id, false, false, 'PENDING_ACCEPTANCE', 'TENANT'
  )
  ON CONFLICT (tenant_id, user_id, role_id) DO NOTHING;

  -- Create single-use cryptographic owner activation invitation
  INSERT INTO public.invitations (
    tenant_id, email, full_name, role_code, role_id, linked_employee_id,
    invitation_purpose, token_hash, status, expires_at, invited_by_user_id
  ) VALUES (
    v_tenant_id, v_reg.normalized_email, v_reg.contact_person_name, 'TENANT_OWNER', v_owner_role_id, NULL,
    'OWNER_TRANSFER', trim(p_owner_invite_token_hash), 'PENDING', now() + interval '72 hours',
    coalesce(auth.uid(), p_owner_user_id)
  )
  RETURNING id INTO v_inv_id;

  UPDATE public.tenant_registrations
  SET approval_status = 'APPROVED',
      approved_by_user_id = auth.uid(),
      approved_at = now(),
      owner_invitation_id = v_inv_id,
      updated_at = now()
  WHERE id = p_registration_id;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary, metadata
  ) VALUES (
    v_tenant_id, auth.uid(), p_owner_user_id,
    CASE WHEN v_caller_role = 'service_role' THEN 'SYSTEM' ELSE 'WEB_SUPER_ADMIN' END,
    'TENANT_PROVISIONED', 'SUCCESS',
    'Tenant diprovisioning atomik dengan RBAC default & undangan aktivasi Owner (non-karyawan).',
    jsonb_build_object('registration_id', p_registration_id, 'owner_invitation_id', v_inv_id)
  );

  RETURN jsonb_build_object(
    'tenant_id', v_tenant_id,
    'owner_invitation_id', v_inv_id,
    'owner_role_id', v_owner_role_id,
    'status', 'PROVISIONED',
    'idempotent_replay', false
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_approve_and_provision_company(uuid, uuid, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_approve_and_provision_company(uuid, uuid, text, text, text, text) TO authenticated, service_role;

-- 12. Owner Activation & Profile Completion RPC (single-use invite, non-employee Owner)
CREATE OR REPLACE FUNCTION public.rpc_activate_owner_account(
  p_token_hash text,
  p_expected_email text,
  p_full_name text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_inv public.invitations%ROWTYPE;
  v_clean_email text := lower(trim(p_expected_email));
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authenticated Supabase Auth user required';
  END IF;
  IF EXISTS (SELECT 1 FROM public.platform_super_admins p WHERE p.user_id = v_actor AND p.is_active = true AND p.revoked_at IS NULL) THEN
    RAISE EXCEPTION 'Platform Super Admin cannot activate a tenant owner account';
  END IF;

  SELECT * INTO v_inv FROM public.invitations WHERE token_hash = trim(p_token_hash) FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Owner activation token is invalid';
  END IF;
  IF v_inv.role_code <> 'TENANT_OWNER' THEN
    RAISE EXCEPTION 'Token is not a Tenant Owner activation invitation';
  END IF;
  IF v_inv.status = 'ACCEPTED' THEN
    RAISE EXCEPTION 'Owner activation token has already been used';
  END IF;
  IF v_inv.status = 'REVOKED' THEN
    RAISE EXCEPTION 'Owner activation invitation was revoked';
  END IF;
  IF v_inv.expires_at <= now() THEN
    UPDATE public.invitations SET status = 'EXPIRED' WHERE id = v_inv.id;
    RAISE EXCEPTION 'Owner activation invitation has expired';
  END IF;
  IF lower(v_inv.email) <> v_clean_email THEN
    RAISE EXCEPTION 'Authenticated email does not match owner invitation recipient';
  END IF;

  UPDATE public.invitations
  SET status = 'ACCEPTED', accepted_by_user_id = v_actor, accepted_at = now()
  WHERE id = v_inv.id;

  UPDATE public.memberships
  SET is_active = true,
      lifecycle_state = 'ACTIVE',
      is_employee_linked = false,
      employee_id = NULL,
      profile_completed_at = now(),
      revoked_at = NULL
  WHERE tenant_id = v_inv.tenant_id AND user_id = v_actor AND role_id = v_inv.role_id;

  UPDATE public.tenants
  SET status = CASE WHEN status = 'ACTIVATION_PENDING' THEN 'TRIAL' ELSE status END,
      revision_number = revision_number + 1,
      updated_at = now()
  WHERE id = v_inv.tenant_id;

  INSERT INTO public.auth_user_profiles (
    user_id, email, full_name, auth_state, account_lifecycle_status, email_verified_at, active_tenant_id
  ) VALUES (
    v_actor, v_clean_email, coalesce(nullif(trim(p_full_name), ''), v_inv.full_name),
    'ACTIVE', 'ACTIVE', now(), v_inv.tenant_id
  )
  ON CONFLICT (user_id) DO UPDATE
  SET full_name = EXCLUDED.full_name,
      auth_state = 'ACTIVE',
      account_lifecycle_status = 'ACTIVE',
      active_tenant_id = EXCLUDED.active_tenant_id,
      updated_at = now();

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary
  ) VALUES (
    v_inv.tenant_id, v_actor, v_actor, coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    'INVITATION_ACCEPTED', 'SUCCESS',
    'Akun Tenant Owner diaktifkan atomik (tanpa auto-profil karyawan).'
  );

  RETURN jsonb_build_object(
    'tenant_id', v_inv.tenant_id,
    'role_code', 'TENANT_OWNER',
    'is_employee_linked', false,
    'status', 'ACTIVE'
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_activate_owner_account(text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_activate_owner_account(text, text, text) TO authenticated;

-- 13. Membership Lifecycle Management RPC (Suspend / Disable / Revoke / Deactivate / Reactivate)
-- Protects sole primary owner from self-lockout, bumps permission_epoch & revokes old sessions.
CREATE OR REPLACE FUNCTION public.rpc_manage_tenant_membership_status(
  p_tenant_id uuid,
  p_membership_id uuid,
  p_new_status text,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_mem public.memberships%ROWTYPE;
  v_role_code text;
  v_active_flag boolean := (p_new_status = 'ACTIVE');
  v_lifecycle text := CASE p_new_status
    WHEN 'ACTIVE' THEN 'ACTIVE'
    WHEN 'SUSPENDED' THEN 'SUSPENDED'
    ELSE 'REVOKED'
  END;
  v_other_owners integer;
BEGIN
  IF v_actor IS NULL OR p_tenant_id <> (auth.jwt() ->> 'tenant_id')::uuid THEN
    RAISE EXCEPTION 'Unauthorized cross-tenant membership mutation';
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'tenant.members.manage')
     AND NOT public.has_tenant_permission(p_tenant_id, 'tenant.user.manage') THEN
    RAISE EXCEPTION 'Insufficient permission to manage tenant memberships';
  END IF;
  IF p_new_status NOT IN ('ACTIVE', 'SUSPENDED', 'DISABLED', 'REVOKED', 'DEACTIVATED') THEN
    RAISE EXCEPTION 'Invalid target membership status: %', p_new_status;
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 5 THEN
    RAISE EXCEPTION 'Audit reason (min 5 chars) is required';
  END IF;

  SELECT m.* INTO v_mem
  FROM public.memberships m
  WHERE m.id = p_membership_id AND m.tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Membership not found in tenant';
  END IF;

  SELECT code INTO v_role_code FROM public.roles WHERE id = v_mem.role_id;
  IF v_role_code = 'TENANT_OWNER' AND p_new_status <> 'ACTIVE' THEN
    SELECT COUNT(*) INTO v_other_owners
    FROM public.memberships m
    JOIN public.roles r ON r.id = m.role_id
    WHERE m.tenant_id = p_tenant_id
      AND r.code = 'TENANT_OWNER'
      AND m.id <> v_mem.id
      AND m.is_active = true
      AND m.lifecycle_state = 'ACTIVE';
    IF v_other_owners = 0 THEN
      RAISE EXCEPTION 'Cannot suspend or revoke the sole active Tenant Owner; transfer ownership first';
    END IF;
  END IF;

  UPDATE public.memberships
  SET is_active = v_active_flag,
      lifecycle_state = v_lifecycle,
      status = CASE WHEN v_active_flag THEN 'ACTIVE' WHEN p_new_status = 'SUSPENDED' THEN 'SUSPENDED' ELSE 'DEACTIVATED' END,
      permission_epoch = permission_epoch + 1,
      revoked_at = CASE WHEN v_active_flag THEN NULL ELSE now() END,
      revoked_by_user_id = CASE WHEN v_active_flag THEN NULL ELSE v_actor END,
      status_reason = trim(p_reason)
  WHERE id = v_mem.id;

  IF NOT v_active_flag THEN
    UPDATE public.auth_user_sessions
    SET revoked_at = now(), revoke_reason = trim(p_reason)
    WHERE user_id = v_mem.user_id AND active_tenant_id = p_tenant_id AND revoked_at IS NULL;

    INSERT INTO public.user_session_revocations (
      tenant_id, target_user_id, revoked_before, min_valid_permission_epoch, reason, revoked_by_user_id
    ) VALUES (
      p_tenant_id, v_mem.user_id, now(), v_mem.permission_epoch + 1, trim(p_reason), v_actor
    );
  END IF;

  INSERT INTO public.auth_security_audit_logs (
    tenant_id, actor_user_id, target_user_id, client_surface, event_type, outcome, summary, metadata
  ) VALUES (
    p_tenant_id, v_actor, v_mem.user_id, coalesce(auth.jwt() ->> 'client_surface', 'ANDROID'),
    CASE WHEN p_new_status = 'SUSPENDED' THEN 'MEMBERSHIP_SUSPENDED'
         WHEN p_new_status = 'ACTIVE' THEN 'ROLE_CHANGED'
         ELSE 'MEMBERSHIP_REVOKED' END,
    'SUCCESS', trim(p_reason),
    jsonb_build_object('membership_id', p_membership_id, 'new_status', p_new_status, 'new_epoch', v_mem.permission_epoch + 1)
  );

  RETURN jsonb_build_object(
    'membership_id', p_membership_id,
    'status', p_new_status,
    'permission_epoch', v_mem.permission_epoch + 1
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_manage_tenant_membership_status(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_manage_tenant_membership_status(uuid, uuid, text, text) TO authenticated;

-- 14. Authoritative Server Permission & Scope Check v2 (Phase 01B)
CREATE OR REPLACE FUNCTION public.rpc_check_tenant_permission_v2(
  p_tenant_id uuid,
  p_permission_code text,
  p_target_branch_id uuid DEFAULT NULL,
  p_target_department_id uuid DEFAULT NULL,
  p_target_employee_id uuid DEFAULT NULL
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'client_surface', 'ANDROID') <> 'WEB_SUPER_ADMIN'
     AND NOT public.is_platform_super_admin()
     AND EXISTS (
       SELECT 1
       FROM public.memberships m
       JOIN public.tenants t ON t.id = m.tenant_id
       JOIN public.roles r ON r.id = m.role_id
       JOIN public.role_permissions rp ON rp.role_id = m.role_id AND rp.tenant_id = m.tenant_id
       WHERE m.tenant_id = p_tenant_id
         AND m.user_id = auth.uid()
         AND m.is_active = true
         AND m.lifecycle_state = 'ACTIVE'
         AND (m.expires_at IS NULL OR m.expires_at > now())
         AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
         AND r.is_active = true
         AND r.code <> 'PLATFORM_SUPER_ADMIN'
         AND rp.permission_code = p_permission_code
         AND (
           m.scope_type IN ('TENANT', 'PLATFORM')
           OR (m.scope_type = 'OWN_RECORDS' AND (p_target_employee_id IS NULL OR p_target_employee_id = m.employee_id))
           OR (m.scope_type = 'BRANCH' AND (p_target_branch_id IS NULL OR EXISTS (
             SELECT 1 FROM public.membership_scopes ms
             WHERE ms.membership_id = m.id AND ms.scope_type = 'BRANCH' AND ms.scope_ref_id = p_target_branch_id
           )))
           OR (m.scope_type = 'DEPARTMENT' AND (p_target_department_id IS NULL OR EXISTS (
             SELECT 1 FROM public.membership_scopes ms
             WHERE ms.membership_id = m.id AND ms.scope_type = 'DEPARTMENT' AND ms.scope_ref_id = p_target_department_id
           )))
           OR (m.scope_type IN ('TEAM', 'ASSIGNED_EMPLOYEES') AND (
             p_target_employee_id IS NULL
             OR p_target_employee_id = m.employee_id
             OR EXISTS (
               SELECT 1 FROM public.membership_scopes ms
               WHERE ms.membership_id = m.id AND ms.scope_type IN ('DIRECT_TEAM', 'REPORTING_LINE')
                 AND ms.scope_ref_id = p_target_employee_id
             )
           ))
         )
     );
$$;

REVOKE ALL ON FUNCTION public.rpc_check_tenant_permission_v2(uuid, text, uuid, uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_tenant_permission_v2(uuid, text, uuid, uuid, uuid) TO authenticated;
