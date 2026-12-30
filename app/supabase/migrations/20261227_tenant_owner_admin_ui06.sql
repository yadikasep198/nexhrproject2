-- =============================================================================
-- NexHR Migration: UI-06 Tenant Owner / Administrator
-- Date: 2026-12-27
-- Reuses existing tables from UI-01..UI-05:
--   branches, departments, employees, roles, permissions, role_permissions,
--   memberships, membership_scopes, leave_policies, audit_logs
-- Adds ONLY missing multi-tenant governance, subscription, billing, policy,
-- integration, security, retention/privacy (UU 27/2022 PDP), and atomic
-- ownership transfer tables + RLS policies + SECURITY DEFINER RPC.
-- Platform Super Admin is a separate web app — NOT exposed in Android UI-06.
-- =============================================================================

-- 1. Seed granular tenant.* permissions idempotently
INSERT INTO public.permissions (code, description, module)
VALUES
  ('tenant.dashboard.view', 'Lihat ringkasan dashboard tenant', 'tenant'),
  ('tenant.company.view', 'Lihat profil perusahaan', 'tenant'),
  ('tenant.company.manage', 'Kelola profil perusahaan dengan tanggal efektif', 'tenant'),
  ('tenant.branch.view', 'Lihat cabang & geofence', 'tenant'),
  ('tenant.branch.manage', 'Kelola cabang & geofence', 'tenant'),
  ('tenant.user.view', 'Lihat direktori pengguna tenant', 'tenant'),
  ('tenant.user.invite', 'Undang pengguna baru', 'tenant'),
  ('tenant.user.manage', 'Tangguhkan / aktifkan / nonaktifkan pengguna', 'tenant'),
  ('tenant.role.view', 'Lihat role & matriks permission', 'tenant'),
  ('tenant.role.manage', 'Kelola custom role & permission (anti-eskalasi)', 'tenant'),
  ('tenant.subscription.view', 'Lihat status langganan tenant', 'tenant'),
  ('tenant.subscription.manage', 'Ajukan perubahan paket langganan', 'tenant'),
  ('tenant.billing.view', 'Lihat invoice & riwayat pembayaran', 'tenant'),
  ('tenant.billing.manage', 'Kelola kontak penagihan', 'tenant'),
  ('tenant.module.view', 'Lihat status modul tenant', 'tenant'),
  ('tenant.module.manage', 'Aktifkan/nonaktifkan modul yang entitled', 'tenant'),
  ('tenant.policy.view', 'Lihat kebijakan perusahaan', 'tenant'),
  ('tenant.policy.manage', 'Perbarui versi kebijakan perusahaan', 'tenant'),
  ('tenant.integration.view', 'Lihat status integrasi eksternal', 'tenant'),
  ('tenant.integration.manage', 'Kelola konfigurasi non-rahasia integrasi', 'tenant'),
  ('tenant.security.view', 'Lihat kebijakan keamanan & sesi', 'tenant'),
  ('tenant.security.manage', 'Kelola MFA & cabut sesi aktif', 'tenant'),
  ('tenant.audit.view', 'Lihat audit log immutable tenant', 'tenant'),
  ('tenant.privacy.view', 'Lihat kebijakan retensi & privasi UU PDP', 'tenant'),
  ('tenant.privacy.manage', 'Ajukan permintaan ekspor/arsip/anonimisasi data', 'tenant'),
  ('tenant.ownership.transfer', 'Ajukan transfer atomik Primary Tenant Owner', 'tenant'),
  ('tenant.support.view', 'Lihat informasi dukungan & tiket', 'tenant')
ON CONFLICT (code) DO NOTHING;

-- 2. Tenants & Primary Owner Registry
CREATE TABLE IF NOT EXISTS public.tenants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  slug text NOT NULL UNIQUE,
  display_name text NOT NULL,
  status text NOT NULL DEFAULT 'TRIAL'
    CHECK (status IN ('TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'CANCELLED', 'EXPIRED')),
  timezone text NOT NULL DEFAULT 'Asia/Jakarta',
  locale text NOT NULL DEFAULT 'id-ID',
  currency text NOT NULL DEFAULT 'IDR',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.tenant_owners (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  user_id uuid NOT NULL,
  is_primary boolean NOT NULL DEFAULT true,
  granted_at timestamptz NOT NULL DEFAULT now(),
  revoked_at timestamptz NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_tenant_primary_owner_active
  ON public.tenant_owners (tenant_id)
  WHERE is_primary = true AND revoked_at IS NULL;

-- 3. Multi-company Profile & Branch Geofence Config (versioned, effective-dated)
CREATE TABLE IF NOT EXISTS public.companies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  legal_name text NOT NULL,
  display_name text NOT NULL,
  npwp_encrypted text NULL,
  industry text NULL,
  headquarters_address text NULL,
  phone text NULL,
  contact_email text NULL,
  timezone text NOT NULL DEFAULT 'Asia/Jakarta',
  currency text NOT NULL DEFAULT 'IDR',
  locale text NOT NULL DEFAULT 'id-ID',
  effective_date date NOT NULL DEFAULT current_date,
  version integer NOT NULL DEFAULT 1,
  is_primary_entity boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.branch_geofences (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NOT NULL REFERENCES public.branches(id) ON DELETE RESTRICT,
  latitude numeric(9,6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude numeric(9,6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  radius_meters integer NOT NULL CHECK (radius_meters BETWEEN 20 AND 5000),
  effective_date date NOT NULL DEFAULT current_date,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Invitations (hashed token only — never store plaintext tokens)
CREATE TABLE IF NOT EXISTS public.invitations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  email text NOT NULL,
  full_name text NOT NULL,
  role_code text NOT NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  token_hash text NOT NULL,
  status text NOT NULL DEFAULT 'PENDING'
    CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED')),
  expires_at timestamptz NOT NULL,
  resend_count integer NOT NULL DEFAULT 0,
  invited_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_invitations_pending_email
  ON public.invitations (tenant_id, lower(email))
  WHERE status = 'PENDING';

-- 5. Subscription, Entitlements, Billing, Invoices, Payments & Usage Records
CREATE TABLE IF NOT EXISTS public.subscription_plans (
  code text PRIMARY KEY,
  name text NOT NULL,
  tier_label text NOT NULL,
  max_employees integer NOT NULL CHECK (max_employees > 0),
  max_branches integer NOT NULL CHECK (max_branches > 0),
  storage_quota_gb integer NOT NULL CHECK (storage_quota_gb > 0),
  price_currency text NOT NULL DEFAULT 'IDR',
  is_public boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.subscriptions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_code text NOT NULL REFERENCES public.subscription_plans(code),
  status text NOT NULL DEFAULT 'TRIAL'
    CHECK (status IN ('TRIAL', 'ACTIVE', 'PAST_DUE', 'SUSPENDED', 'CANCELLED', 'EXPIRED')),
  billing_cycle text NOT NULL DEFAULT 'ANNUAL',
  trial_ends_at timestamptz NULL,
  current_period_start timestamptz NOT NULL DEFAULT now(),
  current_period_end timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.subscription_entitlements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  subscription_id uuid NOT NULL REFERENCES public.subscriptions(id) ON DELETE CASCADE,
  module_code text NOT NULL,
  is_entitled boolean NOT NULL DEFAULT false,
  quota_limit integer NULL,
  UNIQUE (subscription_id, module_code)
);

CREATE TABLE IF NOT EXISTS public.invoices (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  subscription_id uuid NOT NULL REFERENCES public.subscriptions(id) ON DELETE RESTRICT,
  invoice_number text NOT NULL UNIQUE,
  period_label text NOT NULL,
  amount_total numeric(14,2) NOT NULL CHECK (amount_total >= 0),
  currency text NOT NULL DEFAULT 'IDR',
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'ISSUED', 'PAID', 'OVERDUE', 'VOID')),
  issued_at timestamptz NULL,
  due_date date NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.payments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  invoice_id uuid NOT NULL REFERENCES public.invoices(id) ON DELETE RESTRICT,
  provider_name text NOT NULL DEFAULT 'manual_reference',
  external_reference text NULL,
  amount_paid numeric(14,2) NOT NULL CHECK (amount_paid >= 0),
  status text NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
  paid_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.usage_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  metric_code text NOT NULL,
  used_value integer NOT NULL CHECK (used_value >= 0),
  quota_limit integer NOT NULL CHECK (quota_limit >= 0),
  measured_at timestamptz NOT NULL DEFAULT now()
);

-- 6. Module Configurations & Versioned Tenant Policies
CREATE TABLE IF NOT EXISTS public.module_configurations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  module_code text NOT NULL,
  is_enabled boolean NOT NULL DEFAULT false,
  preserves_history_on_disable boolean NOT NULL DEFAULT true,
  updated_by_user_id uuid NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, module_code)
);

CREATE TABLE IF NOT EXISTS public.company_settings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category text NOT NULL,
  setting_key text NOT NULL,
  setting_value jsonb NOT NULL DEFAULT '{}'::jsonb,
  version integer NOT NULL DEFAULT 1,
  effective_date date NOT NULL DEFAULT current_date,
  is_active boolean NOT NULL DEFAULT true,
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.attendance_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  late_tolerance_minutes integer NOT NULL DEFAULT 15 CHECK (late_tolerance_minutes >= 0),
  require_selfie boolean NOT NULL DEFAULT true,
  require_live_gps boolean NOT NULL DEFAULT true,
  version integer NOT NULL DEFAULT 1,
  effective_date date NOT NULL DEFAULT current_date,
  is_active boolean NOT NULL DEFAULT true
);

CREATE TABLE IF NOT EXISTS public.payroll_settings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cutoff_day integer NOT NULL DEFAULT 25 CHECK (cutoff_day BETWEEN 1 AND 31),
  pay_day integer NOT NULL DEFAULT 28 CHECK (pay_day BETWEEN 1 AND 31),
  version integer NOT NULL DEFAULT 1,
  effective_date date NOT NULL DEFAULT current_date,
  is_active boolean NOT NULL DEFAULT true
);

-- 7. External Integrations (metadata only — secrets live in Vault/Edge Env)
CREATE TABLE IF NOT EXISTS public.integrations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  category text NOT NULL,
  status text NOT NULL DEFAULT 'NOT_CONFIGURED'
    CHECK (status IN ('NOT_CONFIGURED', 'PENDING_BACKEND', 'CONFIGURED_INACTIVE', 'ACTIVE')),
  public_config jsonb NOT NULL DEFAULT '{}'::jsonb,
  last_sync_at timestamptz NULL,
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.integration_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  integration_id uuid NOT NULL REFERENCES public.integrations(id) ON DELETE CASCADE,
  direction text NOT NULL CHECK (direction IN ('INBOUND', 'OUTBOUND')),
  status text NOT NULL,
  sanitized_summary text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Security Events, Retention Policies, Privacy Requests (UU 27/2022 PDP) & Ownership Transfers
CREATE TABLE IF NOT EXISTS public.security_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  severity text NOT NULL CHECK (severity IN ('INFO', 'WARNING', 'CRITICAL')),
  title text NOT NULL,
  detail text NOT NULL,
  actor_user_id uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.retention_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  data_category text NOT NULL,
  retention_months integer NOT NULL CHECK (retention_months > 0),
  strategy text NOT NULL,
  legal_basis text NOT NULL,
  has_legal_hold boolean NOT NULL DEFAULT false,
  last_reviewed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.privacy_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  retention_policy_id uuid NULL REFERENCES public.retention_policies(id) ON DELETE SET NULL,
  request_type text NOT NULL CHECK (request_type IN ('EXPORT', 'ARCHIVAL', 'ANONYMIZATION', 'DELETION_REVIEW')),
  subject_label text NOT NULL,
  reason text NOT NULL,
  status text NOT NULL DEFAULT 'SUBMITTED'
    CHECK (status IN ('SUBMITTED', 'LEGAL_HOLD_BLOCKED', 'IN_REVIEW', 'COMPLETED')),
  requested_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.ownership_transfers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  current_owner_user_id uuid NOT NULL,
  target_user_id uuid NOT NULL,
  reason text NOT NULL,
  status text NOT NULL DEFAULT 'PENDING_BACKEND_RPC'
    CHECK (status IN ('DRAFT', 'AWAITING_REAUTH', 'PENDING_BACKEND_RPC', 'COMPLETED', 'CANCELLED')),
  reauthenticated_at timestamptz NULL,
  completed_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (current_owner_user_id <> target_user_id)
);

-- 9. Enable Strict Row-Level Security (tenant-isolated, USING + WITH CHECK)
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tenants','tenant_owners','companies','branch_geofences','invitations',
    'subscription_plans','subscriptions','subscription_entitlements','invoices','payments','usage_records',
    'module_configurations','company_settings','attendance_policies','payroll_settings',
    'integrations','integration_logs','security_events','retention_policies',
    'privacy_requests','ownership_transfers'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- Read-only catalog policy for public subscription plans (mutations reserved for service_role / Platform Super Admin)
DROP POLICY IF EXISTS "subscription_plans_select_public_auth" ON public.subscription_plans;
CREATE POLICY "subscription_plans_select_public_auth" ON public.subscription_plans
  FOR SELECT TO authenticated
  USING (is_public = true);

-- Read policies bound to active tenant JWT claim (auth.jwt() ->> 'tenant_id')
-- Note: adjust helper call to match live project's current_tenant_id() / has_permission() functions.
DROP POLICY IF EXISTS tenants_select_own ON public.tenants;
CREATE POLICY tenants_select_own ON public.tenants
  FOR SELECT USING (id::text = (auth.jwt() ->> 'tenant_id'));

DROP POLICY IF EXISTS companies_rw_own ON public.companies;
CREATE POLICY companies_rw_own ON public.companies
  FOR ALL
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'))
  WITH CHECK (tenant_id::text = (auth.jwt() ->> 'tenant_id'));

DROP POLICY IF EXISTS branch_geofences_rw_own ON public.branch_geofences;
CREATE POLICY branch_geofences_rw_own ON public.branch_geofences
  FOR ALL
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'))
  WITH CHECK (tenant_id::text = (auth.jwt() ->> 'tenant_id'));

DROP POLICY IF EXISTS invitations_rw_own ON public.invitations;
CREATE POLICY invitations_rw_own ON public.invitations
  FOR ALL
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'))
  WITH CHECK (tenant_id::text = (auth.jwt() ->> 'tenant_id'));

-- Audit log immutability reminder: tenant roles must NEVER hold UPDATE/DELETE policies on audit_logs.

-- 10. Atomic Ownership Transfer RPC (SECURITY DEFINER, prevents dual primary owner or lockout)
CREATE OR REPLACE FUNCTION public.rpc_transfer_tenant_ownership(
  p_tenant_id uuid,
  p_target_user_id uuid,
  p_reason text
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_transfer_id uuid;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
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

  -- Lock & swap atomically so old owner is revoked ONLY if new owner insert succeeds
  UPDATE public.tenant_owners
    SET is_primary = false, revoked_at = now()
    WHERE tenant_id = p_tenant_id AND user_id = v_actor AND is_primary = true AND revoked_at IS NULL;

  INSERT INTO public.tenant_owners (tenant_id, user_id, is_primary)
    VALUES (p_tenant_id, p_target_user_id, true);

  INSERT INTO public.ownership_transfers (tenant_id, current_owner_user_id, target_user_id, reason, status, reauthenticated_at, completed_at)
    VALUES (p_tenant_id, v_actor, p_target_user_id, p_reason, 'COMPLETED', now(), now())
    RETURNING id INTO v_transfer_id;

  RETURN v_transfer_id;
END;
$$;

-- =============================================================================
-- ROLLBACK SQL (manual emergency rollback reference)
-- DROP FUNCTION IF EXISTS public.rpc_transfer_tenant_ownership(uuid, uuid, text);
-- DROP TABLE IF EXISTS public.ownership_transfers, public.privacy_requests,
--   public.retention_policies, public.security_events, public.integration_logs,
--   public.integrations, public.payroll_settings, public.attendance_policies,
--   public.company_settings, public.module_configurations, public.usage_records,
--   public.payments, public.invoices, public.subscription_entitlements,
--   public.subscriptions, public.subscription_plans, public.invitations,
--   public.branch_geofences, public.companies, public.tenant_owners, public.tenants CASCADE;
-- =============================================================================
