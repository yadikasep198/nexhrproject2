-- =============================================================================
-- NexHR Migration: Phase 10D — Subscription & Billing Engine
-- Date: 2026-12-28
-- Strictly additive, idempotent extension of UI-06 & Phase 10C schema.
-- Reuses existing tables: tenants, companies, subscription_plans, subscriptions,
--   subscription_entitlements, invoices, payments, usage_records, audit_logs.
-- Note: Draft SQL in repository — live Supabase deployment, Storage PDF export,
--   pg_cron scheduling, SMTP/push notifications, and payment gateway webhooks
--   remain BLOCKED until backend credentials and provider setup exist.
-- =============================================================================

-- 1. Plan Versioning & Flexible Commercial Plan Configuration (No Client Hardcoding)
CREATE TABLE IF NOT EXISTS public.subscription_plan_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  plan_code text NOT NULL REFERENCES public.subscription_plans(code) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  plan_name text NOT NULL,
  description text NOT NULL DEFAULT '',
  currency text NOT NULL DEFAULT 'IDR',
  monthly_base_price numeric(18,2) NOT NULL CHECK (monthly_base_price >= 0),
  annual_base_price numeric(18,2) NOT NULL CHECK (annual_base_price >= 0),
  price_per_employee_monthly numeric(18,2) NOT NULL DEFAULT 0 CHECK (price_per_employee_monthly >= 0),
  price_per_branch_monthly numeric(18,2) NOT NULL DEFAULT 0 CHECK (price_per_branch_monthly >= 0),
  employee_limit integer NOT NULL CHECK (employee_limit > 0),
  branch_limit integer NOT NULL CHECK (branch_limit > 0),
  storage_quota_gb integer NOT NULL CHECK (storage_quota_gb > 0),
  included_modules jsonb NOT NULL DEFAULT '[]'::jsonb,
  feature_entitlements jsonb NOT NULL DEFAULT '{}'::jsonb,
  trial_days integer NOT NULL DEFAULT 0 CHECK (trial_days >= 0),
  is_available boolean NOT NULL DEFAULT true,
  tax_mode text NOT NULL DEFAULT 'EXCLUSIVE' CHECK (tax_mode IN ('EXCLUSIVE', 'INCLUSIVE')),
  effective_from date NOT NULL DEFAULT current_date,
  effective_until date NULL,
  created_by_user_id uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (plan_code, version_number)
);

CREATE TABLE IF NOT EXISTS public.subscription_addons (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code text NOT NULL UNIQUE,
  name text NOT NULL,
  description text NOT NULL DEFAULT '',
  currency text NOT NULL DEFAULT 'IDR',
  monthly_price numeric(18,2) NOT NULL CHECK (monthly_price >= 0),
  annual_price numeric(18,2) NOT NULL CHECK (annual_price >= 0),
  grants_module_code text NULL,
  extra_employees integer NOT NULL DEFAULT 0 CHECK (extra_employees >= 0),
  extra_branches integer NOT NULL DEFAULT 0 CHECK (extra_branches >= 0),
  extra_storage_gb integer NOT NULL DEFAULT 0 CHECK (extra_storage_gb >= 0),
  is_available boolean NOT NULL DEFAULT true,
  effective_from date NOT NULL DEFAULT current_date,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Versioned Indonesian Tax Configuration (No Hardcoded Unverified Tax Rates)
CREATE TABLE IF NOT EXISTS public.billing_tax_configs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code text NOT NULL,
  version_number integer NOT NULL CHECK (version_number >= 1),
  jurisdiction text NOT NULL DEFAULT 'ID',
  label text NOT NULL,
  rate_percent numeric(6,4) NOT NULL CHECK (rate_percent >= 0 AND rate_percent <= 100),
  tax_mode text NOT NULL DEFAULT 'EXCLUSIVE' CHECK (tax_mode IN ('EXCLUSIVE', 'INCLUSIVE')),
  regulation_reference text NOT NULL,
  effective_from date NOT NULL,
  effective_until date NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (code, version_number)
);

-- 3. Tenant Billing Accounts (Legal Entity & Tax Reference Metadata)
CREATE TABLE IF NOT EXISTS public.billing_accounts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  legal_entity_name text NOT NULL,
  billing_email text NOT NULL,
  billing_address text NOT NULL,
  npwp_reference text NULL,
  tax_exempt boolean NOT NULL DEFAULT false,
  preferred_currency text NOT NULL DEFAULT 'IDR',
  updated_by_user_id uuid NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Discounts / Promo Codes
CREATE TABLE IF NOT EXISTS public.billing_discounts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  code text NOT NULL UNIQUE,
  label text NOT NULL,
  discount_type text NOT NULL CHECK (discount_type IN ('PERCENT', 'FIXED')),
  discount_value numeric(18,4) NOT NULL CHECK (discount_value >= 0),
  currency text NOT NULL DEFAULT 'IDR',
  max_redemptions integer NULL CHECK (max_redemptions IS NULL OR max_redemptions > 0),
  redemption_count integer NOT NULL DEFAULT 0 CHECK (redemption_count >= 0),
  valid_from date NOT NULL DEFAULT current_date,
  valid_until date NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- Normalize legacy UI-06 status labels before enforcing 11-state check constraint
UPDATE public.subscriptions SET status = 'TRIALING' WHERE status = 'TRIAL';
UPDATE public.subscriptions SET status = 'CANCELED' WHERE status = 'CANCELLED';

-- 5. Extend public.subscriptions to 11-State Lifecycle & Historical Term Snapshots
ALTER TABLE IF EXISTS public.subscriptions
  DROP CONSTRAINT IF EXISTS subscriptions_status_check;
ALTER TABLE IF EXISTS public.subscriptions
  ADD CONSTRAINT subscriptions_status_check
  CHECK (status IN (
    'DRAFT',
    'PENDING',
    'TRIALING',
    'ACTIVE',
    'PAST_DUE',
    'PAYMENT_RETRY',
    'GRACE_PERIOD',
    'SUSPENDED',
    'CANCEL_AT_PERIOD_END',
    'CANCELED',
    'EXPIRED'
  ));

ALTER TABLE IF EXISTS public.subscriptions
  ADD COLUMN IF NOT EXISTS plan_version_id uuid NULL REFERENCES public.subscription_plan_versions(id) ON DELETE RESTRICT,
  ADD COLUMN IF NOT EXISTS snapshot_plan_name text NULL,
  ADD COLUMN IF NOT EXISTS snapshot_base_price numeric(18,2) NULL CHECK (snapshot_base_price IS NULL OR snapshot_base_price >= 0),
  ADD COLUMN IF NOT EXISTS snapshot_currency text NOT NULL DEFAULT 'IDR',
  ADD COLUMN IF NOT EXISTS snapshot_employee_limit integer NULL,
  ADD COLUMN IF NOT EXISTS snapshot_branch_limit integer NULL,
  ADD COLUMN IF NOT EXISTS snapshot_storage_quota_gb integer NULL,
  ADD COLUMN IF NOT EXISTS snapshot_modules jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS cancel_at_period_end boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS grace_ends_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS next_renewal_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS pending_plan_code text NULL,
  ADD COLUMN IF NOT EXISTS pending_change_effective_at timestamptz NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_subscriptions_idempotency
  ON public.subscriptions (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

-- 6. Server-Computed Billing Quotations (Immutable Pricing Inputs)
CREATE TABLE IF NOT EXISTS public.billing_quotations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  idempotency_key text NOT NULL UNIQUE,
  plan_version_id uuid NOT NULL REFERENCES public.subscription_plan_versions(id) ON DELETE RESTRICT,
  billing_interval text NOT NULL CHECK (billing_interval IN ('MONTHLY', 'ANNUAL')),
  calculation_inputs jsonb NOT NULL,
  gross_amount numeric(18,2) NOT NULL CHECK (gross_amount >= 0),
  discount_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
  taxable_base numeric(18,2) NOT NULL CHECK (taxable_base >= 0),
  tax_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (tax_amount >= 0),
  credits_applied numeric(18,2) NOT NULL DEFAULT 0 CHECK (credits_applied >= 0),
  amount_due numeric(18,2) NOT NULL CHECK (amount_due >= 0),
  currency text NOT NULL DEFAULT 'IDR',
  tax_config_id uuid NULL REFERENCES public.billing_tax_configs(id) ON DELETE RESTRICT,
  rounding_rule text NOT NULL DEFAULT 'HALF_UP_2DP',
  status text NOT NULL DEFAULT 'QUOTED' CHECK (status IN ('QUOTED', 'CONFIRMED', 'EXPIRED', 'CANCELED')),
  expires_at timestamptz NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Extend public.invoices for Deterministic Breakdown, Immutability & Server Numbering
CREATE SEQUENCE IF NOT EXISTS public.invoice_number_seq START WITH 1 INCREMENT BY 1;

ALTER TABLE IF EXISTS public.invoices
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS period_start date NULL,
  ADD COLUMN IF NOT EXISTS period_end date NULL,
  ADD COLUMN IF NOT EXISTS gross_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (gross_amount >= 0),
  ADD COLUMN IF NOT EXISTS discount_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (discount_amount >= 0),
  ADD COLUMN IF NOT EXISTS taxable_base numeric(18,2) NOT NULL DEFAULT 0 CHECK (taxable_base >= 0),
  ADD COLUMN IF NOT EXISTS tax_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (tax_amount >= 0),
  ADD COLUMN IF NOT EXISTS tax_rate_percent numeric(6,4) NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS tax_mode text NOT NULL DEFAULT 'EXCLUSIVE' CHECK (tax_mode IN ('EXCLUSIVE', 'INCLUSIVE')),
  ADD COLUMN IF NOT EXISTS credits_applied numeric(18,2) NOT NULL DEFAULT 0 CHECK (credits_applied >= 0),
  ADD COLUMN IF NOT EXISTS amount_paid numeric(18,2) NOT NULL DEFAULT 0 CHECK (amount_paid >= 0),
  ADD COLUMN IF NOT EXISTS outstanding_balance numeric(18,2) NOT NULL DEFAULT 0 CHECK (outstanding_balance >= 0),
  ADD COLUMN IF NOT EXISTS customer_snapshot jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS tax_invoice_reference text NULL,
  ADD COLUMN IF NOT EXISTS pdf_storage_path text NULL,
  ADD COLUMN IF NOT EXISTS calculation_audit jsonb NOT NULL DEFAULT '{}'::jsonb,
  ADD COLUMN IF NOT EXISTS finalized_at timestamptz NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uq_invoices_idempotency
  ON public.invoices (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.invoice_line_items (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  invoice_id uuid NOT NULL REFERENCES public.invoices(id) ON DELETE RESTRICT,
  item_type text NOT NULL CHECK (item_type IN ('PLAN_BASE', 'ADDON', 'SEAT_OVERAGE', 'BRANCH_OVERAGE', 'PRORATION_CREDIT', 'DISCOUNT', 'ADJUSTMENT')),
  description text NOT NULL,
  quantity numeric(12,4) NOT NULL CHECK (quantity >= 0),
  unit_price numeric(18,2) NOT NULL,
  line_amount numeric(18,2) NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- Enforce Immutability on Finalized Invoices (Allow status/settlement fields only, block financial edits & deletes)
CREATE OR REPLACE FUNCTION public.tg_protect_finalized_invoices()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.finalized_at IS NOT NULL THEN
    RAISE EXCEPTION 'Finalized invoices are immutable and cannot be deleted; issue a credit note instead';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.finalized_at IS NOT NULL THEN
    IF NEW.invoice_number IS DISTINCT FROM OLD.invoice_number
       OR NEW.gross_amount IS DISTINCT FROM OLD.gross_amount
       OR NEW.discount_amount IS DISTINCT FROM OLD.discount_amount
       OR NEW.taxable_base IS DISTINCT FROM OLD.taxable_base
       OR NEW.tax_amount IS DISTINCT FROM OLD.tax_amount
       OR NEW.credits_applied IS DISTINCT FROM OLD.credits_applied
       OR NEW.amount_total IS DISTINCT FROM OLD.amount_total
       OR NEW.currency IS DISTINCT FROM OLD.currency
       OR NEW.customer_snapshot IS DISTINCT FROM OLD.customer_snapshot THEN
      RAISE EXCEPTION 'Finalized invoice financial fields are immutable; use credit_notes for adjustments';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_finalized_invoices ON public.invoices;
CREATE TRIGGER trg_protect_finalized_invoices
  BEFORE UPDATE OR DELETE ON public.invoices
  FOR EACH ROW EXECUTE FUNCTION public.tg_protect_finalized_invoices();

CREATE OR REPLACE FUNCTION public.tg_protect_finalized_line_items()
RETURNS trigger
LANGUAGE plpgsql
AS $$
DECLARE
  v_invoice_id uuid := CASE WHEN TG_OP = 'INSERT' THEN NEW.invoice_id ELSE OLD.invoice_id END;
BEGIN
  IF EXISTS (SELECT 1 FROM public.invoices WHERE id = v_invoice_id AND finalized_at IS NOT NULL) THEN
    RAISE EXCEPTION 'Line items belonging to a finalized invoice are immutable';
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_finalized_line_items ON public.invoice_line_items;
CREATE TRIGGER trg_protect_finalized_line_items
  BEFORE INSERT OR UPDATE OR DELETE ON public.invoice_line_items
  FOR EACH ROW EXECUTE FUNCTION public.tg_protect_finalized_line_items();

-- 8. Credit Notes (Immutable Corrections / Refunds)
CREATE TABLE IF NOT EXISTS public.credit_notes (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  invoice_id uuid NOT NULL REFERENCES public.invoices(id) ON DELETE RESTRICT,
  credit_note_number text NOT NULL UNIQUE,
  reason text NOT NULL,
  amount numeric(18,2) NOT NULL CHECK (amount > 0),
  currency text NOT NULL DEFAULT 'IDR',
  status text NOT NULL DEFAULT 'ISSUED' CHECK (status IN ('ISSUED', 'APPLIED', 'REFUNDED')),
  issued_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 9. Payment Webhook Events (Replay-Safe, Signature Verified Server-Side)
ALTER TABLE IF EXISTS public.payments
  ADD COLUMN IF NOT EXISTS idempotency_key text NULL,
  ADD COLUMN IF NOT EXISTS reconciliation_status text NOT NULL DEFAULT 'UNRECONCILED'
    CHECK (reconciliation_status IN ('UNRECONCILED', 'MATCHED', 'MISMATCH', 'DISPUTED')),
  ADD COLUMN IF NOT EXISTS refunded_amount numeric(18,2) NOT NULL DEFAULT 0 CHECK (refunded_amount >= 0),
  ADD COLUMN IF NOT EXISTS metadata jsonb NOT NULL DEFAULT '{}'::jsonb;

CREATE UNIQUE INDEX IF NOT EXISTS uq_payments_idempotency
  ON public.payments (tenant_id, idempotency_key)
  WHERE idempotency_key IS NOT NULL;

CREATE TABLE IF NOT EXISTS public.payment_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  provider_name text NOT NULL,
  external_event_id text NOT NULL,
  tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  payment_id uuid NULL REFERENCES public.payments(id) ON DELETE RESTRICT,
  event_type text NOT NULL,
  signature_verified boolean NOT NULL DEFAULT false,
  processing_status text NOT NULL DEFAULT 'RECEIVED'
    CHECK (processing_status IN ('RECEIVED', 'PROCESSED', 'DUPLICATE_IGNORED', 'REJECTED_SIGNATURE', 'FAILED')),
  sanitized_payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  error_message text NULL,
  received_at timestamptz NOT NULL DEFAULT now(),
  processed_at timestamptz NULL,
  UNIQUE (provider_name, external_event_id)
);

-- 10. Automatic Renewal & Retry Jobs (Server-Side Scheduling Contract)
CREATE TABLE IF NOT EXISTS public.billing_renewal_jobs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  subscription_id uuid NOT NULL REFERENCES public.subscriptions(id) ON DELETE RESTRICT,
  idempotency_key text NOT NULL UNIQUE,
  scheduled_for timestamptz NOT NULL,
  attempt_number integer NOT NULL DEFAULT 1 CHECK (attempt_number >= 1),
  max_attempts integer NOT NULL DEFAULT 3 CHECK (max_attempts >= 1),
  status text NOT NULL DEFAULT 'SCHEDULED'
    CHECK (status IN ('SCHEDULED', 'RUNNING', 'SUCCEEDED', 'RETRY_PENDING', 'EXHAUSTED_GRACE', 'CANCELED')),
  generated_invoice_id uuid NULL REFERENCES public.invoices(id) ON DELETE RESTRICT,
  last_error text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 11. Billing Audit Events & Deduplicated Billing Notifications
CREATE TABLE IF NOT EXISTS public.billing_audit_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id text NOT NULL,
  action text NOT NULL,
  actor_user_id uuid NULL,
  actor_class text NOT NULL,
  reason text NOT NULL,
  sanitized_snapshot jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.billing_notifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  event_key text NOT NULL,
  notification_type text NOT NULL CHECK (notification_type IN (
    'INVOICE_ISSUED', 'PAYMENT_REMINDER', 'PAYMENT_SUCCEEDED', 'PAYMENT_FAILED',
    'RENEWAL_APPROACHING', 'SUBSCRIPTION_RENEWED', 'PLAN_CHANGED',
    'GRACE_PERIOD_STARTED', 'SUBSCRIPTION_SUSPENDED', 'CANCELLATION_CONFIRMED'
  )),
  channel text NOT NULL DEFAULT 'IN_APP' CHECK (channel IN ('IN_APP', 'EMAIL', 'PUSH', 'WHATSAPP')),
  delivery_status text NOT NULL DEFAULT 'PENDING_PROVIDER'
    CHECK (delivery_status IN ('RECORDED_IN_APP', 'PENDING_PROVIDER', 'SENT', 'FAILED')),
  title text NOT NULL,
  body text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, event_key, channel)
);

-- 12. Strict RLS (Bound to JWT tenant_id, Deny PLATFORM_SUPER_ADMIN on Tenant Client Surface)
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'subscription_plan_versions',
    'subscription_addons',
    'billing_tax_configs',
    'billing_accounts',
    'billing_discounts',
    'billing_quotations',
    'invoice_line_items',
    'credit_notes',
    'payment_events',
    'billing_renewal_jobs',
    'billing_audit_events',
    'billing_notifications'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- Public catalog read (authenticated tenant users only; NO client writes)
DROP POLICY IF EXISTS plan_versions_select_auth ON public.subscription_plan_versions;
CREATE POLICY plan_versions_select_auth ON public.subscription_plan_versions
  FOR SELECT USING (auth.uid() IS NOT NULL AND is_available = true);

DROP POLICY IF EXISTS addons_select_auth ON public.subscription_addons;
CREATE POLICY addons_select_auth ON public.subscription_addons
  FOR SELECT USING (auth.uid() IS NOT NULL AND is_available = true);

-- Tenant Owner billing read/profile policies (NO direct client writes to financial ledger!)
DROP POLICY IF EXISTS billing_accounts_select_own ON public.billing_accounts;
CREATE POLICY billing_accounts_select_own ON public.billing_accounts
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS billing_accounts_update_own ON public.billing_accounts;
CREATE POLICY billing_accounts_update_own ON public.billing_accounts
  FOR UPDATE USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.manage')
  ) WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.manage')
  );

DROP POLICY IF EXISTS invoice_items_select_own ON public.invoice_line_items;
CREATE POLICY invoice_items_select_own ON public.invoice_line_items
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS credit_notes_select_own ON public.credit_notes;
CREATE POLICY credit_notes_select_own ON public.credit_notes
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS billing_audit_select_own ON public.billing_audit_events;
CREATE POLICY billing_audit_select_own ON public.billing_audit_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS billing_notif_select_own ON public.billing_notifications;
CREATE POLICY billing_notif_select_own ON public.billing_notifications
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'tenant.subscription.view')
  );

-- 13. Server-Authoritative Atomic Invoice Number RPC
CREATE OR REPLACE FUNCTION public.rpc_finalize_invoice_number()
RETURNS text
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_seq bigint := nextval('public.invoice_number_seq');
BEGIN
  RETURN 'INV/NEX/' || to_char(now(), 'YYYY/MM') || '/' || lpad(v_seq::text, 5, '0');
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_finalize_invoice_number() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_finalize_invoice_number() TO service_role;

-- 14. Centralized Server-Authoritative Entitlement Enforcement RPC
CREATE OR REPLACE FUNCTION public.rpc_check_tenant_entitlement(
  p_tenant_id uuid,
  p_module_code text,
  p_requested_employees integer DEFAULT 0,
  p_requested_branches integer DEFAULT 0,
  p_requested_storage_gb integer DEFAULT 0
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_sub public.subscriptions%ROWTYPE;
  v_entitled boolean := false;
  v_reason text := NULL;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Cross-tenant entitlement check denied';
  END IF;

  SELECT * INTO v_sub
  FROM public.subscriptions
  WHERE tenant_id = p_tenant_id
  ORDER BY created_at DESC
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN jsonb_build_object('allowed', false, 'reason', 'No subscription found');
  END IF;

  IF v_sub.status NOT IN ('TRIALING', 'ACTIVE', 'PAST_DUE', 'PAYMENT_RETRY', 'GRACE_PERIOD', 'CANCEL_AT_PERIOD_END') THEN
    RETURN jsonb_build_object('allowed', false, 'reason', 'Subscription status blocks access: ' || v_sub.status);
  END IF;

  SELECT coalesce(is_entitled, false) INTO v_entitled
  FROM public.subscription_entitlements
  WHERE subscription_id = v_sub.id AND module_code = p_module_code;

  IF NOT v_entitled THEN
    v_reason := 'Module not entitled by active subscription plan: ' || p_module_code;
  ELSIF v_sub.snapshot_employee_limit IS NOT NULL AND p_requested_employees > v_sub.snapshot_employee_limit THEN
    v_entitled := false;
    v_reason := 'Employee limit exceeded';
  ELSIF v_sub.snapshot_branch_limit IS NOT NULL AND p_requested_branches > v_sub.snapshot_branch_limit THEN
    v_entitled := false;
    v_reason := 'Branch limit exceeded';
  ELSIF v_sub.snapshot_storage_quota_gb IS NOT NULL AND p_requested_storage_gb > v_sub.snapshot_storage_quota_gb THEN
    v_entitled := false;
    v_reason := 'Storage quota exceeded';
  END IF;

  RETURN jsonb_build_object(
    'allowed', v_entitled,
    'subscription_status', v_sub.status,
    'plan_code', v_sub.plan_code,
    'reason', v_reason
  );
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_check_tenant_entitlement(uuid, text, integer, integer, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_tenant_entitlement(uuid, text, integer, integer, integer) TO authenticated, service_role;

-- 15. Server-Authoritative Subscription Lifecycle Transition RPC (Row-Locked, Versioned)
CREATE OR REPLACE FUNCTION public.rpc_transition_subscription_lifecycle(
  p_subscription_id uuid,
  p_target_state text,
  p_expected_revision integer,
  p_reason text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_sub public.subscriptions%ROWTYPE;
  v_role text := coalesce(auth.jwt() ->> 'role', 'EMPLOYEE');
  v_allowed boolean := false;
  v_tenant_state text := NULL;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 8 THEN
    RAISE EXCEPTION 'Transition reason (min 8 chars) is required';
  END IF;

  SELECT * INTO v_sub FROM public.subscriptions WHERE id = p_subscription_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Subscription not found';
  END IF;
  IF v_role <> 'PLATFORM_SUPER_ADMIN' AND (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM v_sub.tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant subscription transition denied';
  END IF;
  IF v_role <> 'PLATFORM_SUPER_ADMIN' AND NOT public.has_tenant_permission(v_sub.tenant_id, 'tenant.subscription.manage') THEN
    RAISE EXCEPTION 'Missing permission tenant.subscription.manage';
  END IF;
  IF v_sub.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale subscription revision';
  END IF;

  v_allowed := CASE
    WHEN v_sub.status = 'DRAFT' AND p_target_state IN ('PENDING', 'CANCELED') THEN true
    WHEN v_sub.status = 'PENDING' AND p_target_state IN ('TRIALING', 'ACTIVE', 'EXPIRED', 'CANCELED') THEN true
    WHEN v_sub.status = 'TRIALING' AND p_target_state IN ('ACTIVE', 'PAST_DUE', 'CANCEL_AT_PERIOD_END', 'CANCELED', 'EXPIRED') THEN true
    WHEN v_sub.status = 'ACTIVE' AND p_target_state IN ('PAST_DUE', 'CANCEL_AT_PERIOD_END', 'SUSPENDED') THEN true
    WHEN v_sub.status = 'PAST_DUE' AND p_target_state IN ('ACTIVE', 'PAYMENT_RETRY', 'GRACE_PERIOD', 'SUSPENDED') THEN true
    WHEN v_sub.status = 'PAYMENT_RETRY' AND p_target_state IN ('ACTIVE', 'GRACE_PERIOD', 'SUSPENDED') THEN true
    WHEN v_sub.status = 'GRACE_PERIOD' AND p_target_state IN ('ACTIVE', 'SUSPENDED', 'EXPIRED') THEN true
    WHEN v_sub.status = 'SUSPENDED' AND p_target_state IN ('ACTIVE', 'CANCELED', 'EXPIRED') THEN true
    WHEN v_sub.status = 'CANCEL_AT_PERIOD_END' AND p_target_state IN ('ACTIVE', 'CANCELED', 'EXPIRED') THEN true
    ELSE false
  END;

  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Illegal subscription transition from % to %', v_sub.status, p_target_state;
  END IF;

  -- Paid activation & suspension require server/platform authority
  IF p_target_state IN ('ACTIVE', 'SUSPENDED', 'PAST_DUE', 'PAYMENT_RETRY', 'GRACE_PERIOD')
     AND v_role <> 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Server/platform authority required for transition to %', p_target_state;
  END IF;

  UPDATE public.subscriptions
  SET status = p_target_state,
      revision_number = revision_number + 1,
      cancel_at_period_end = (p_target_state = 'CANCEL_AT_PERIOD_END'),
      updated_at = now()
  WHERE id = p_subscription_id;

  -- Sync with Phase 10C tenant lifecycle WITHOUT equating billing failure to immediate closure
  v_tenant_state := CASE
    WHEN p_target_state IN ('PAST_DUE', 'PAYMENT_RETRY', 'GRACE_PERIOD') THEN 'PAYMENT_RESTRICTED'
    WHEN p_target_state = 'SUSPENDED' THEN 'SUSPENDED'
    WHEN p_target_state = 'ACTIVE' THEN 'ACTIVE'
    ELSE NULL
  END;

  INSERT INTO public.billing_audit_events (
    tenant_id, entity_type, entity_id, action, actor_user_id, actor_class, reason, sanitized_snapshot
  ) VALUES (
    v_sub.tenant_id, 'subscriptions', p_subscription_id::text,
    'SUBSCRIPTION_' || p_target_state, auth.uid(), v_role, trim(p_reason),
    jsonb_build_object('from', v_sub.status, 'to', p_target_state, 'recommended_tenant_state', v_tenant_state, 'revision', v_sub.revision_number + 1)
  );

  RETURN jsonb_build_object('subscription_id', p_subscription_id, 'status', p_target_state, 'revision', v_sub.revision_number + 1, 'recommended_tenant_state', v_tenant_state);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_transition_subscription_lifecycle(uuid, text, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_transition_subscription_lifecycle(uuid, text, integer, text) TO authenticated, service_role;

-- 16. Replay-Safe Payment Webhook Processing RPC (service_role ONLY — NEVER client)
CREATE OR REPLACE FUNCTION public.rpc_process_payment_webhook(
  p_provider_name text,
  p_external_event_id text,
  p_tenant_id uuid,
  p_invoice_id uuid,
  p_amount_paid numeric(18,2),
  p_signature_verified boolean,
  p_event_type text,
  p_sanitized_payload jsonb DEFAULT '{}'::jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_inv public.invoices%ROWTYPE;
  v_payment_id uuid;
  v_new_paid numeric(18,2);
  v_new_balance numeric(18,2);
BEGIN
  IF NOT p_signature_verified THEN
    INSERT INTO public.payment_events (provider_name, external_event_id, tenant_id, event_type, signature_verified, processing_status, sanitized_payload, error_message)
    VALUES (p_provider_name, p_external_event_id, p_tenant_id, p_event_type, false, 'REJECTED_SIGNATURE', p_sanitized_payload, 'Invalid webhook HMAC signature')
    ON CONFLICT (provider_name, external_event_id) DO NOTHING;
    RAISE EXCEPTION 'Webhook signature verification failed';
  END IF;

  -- Replay protection
  IF EXISTS (
    SELECT 1 FROM public.payment_events
    WHERE provider_name = p_provider_name AND external_event_id = p_external_event_id
      AND processing_status = 'PROCESSED'
  ) THEN
    RETURN jsonb_build_object('status', 'DUPLICATE_IGNORED', 'external_event_id', p_external_event_id);
  END IF;

  IF p_event_type NOT IN ('payment.paid', 'payment.succeeded', 'payment.settled') THEN
    INSERT INTO public.payment_events (provider_name, external_event_id, tenant_id, event_type, signature_verified, processing_status, sanitized_payload, processed_at)
    VALUES (p_provider_name, p_external_event_id, p_tenant_id, p_event_type, true, 'PROCESSED', p_sanitized_payload, now())
    ON CONFLICT (provider_name, external_event_id) DO NOTHING;
    RETURN jsonb_build_object('status', 'NON_SETTLEMENT_EVENT_RECORDED', 'event_type', p_event_type);
  END IF;

  IF p_amount_paid IS NULL OR p_amount_paid <= 0 THEN
    RAISE EXCEPTION 'Payment settlement amount must be positive';
  END IF;

  SELECT * INTO v_inv FROM public.invoices WHERE id = p_invoice_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Invoice not found for tenant';
  END IF;

  INSERT INTO public.payments (tenant_id, invoice_id, provider_name, external_reference, amount_paid, status, reconciliation_status, paid_at)
  VALUES (p_tenant_id, p_invoice_id, p_provider_name, p_external_event_id, p_amount_paid, 'SUCCEEDED',
    CASE WHEN p_amount_paid = v_inv.outstanding_balance THEN 'MATCHED' ELSE 'MISMATCH' END, now())
  RETURNING id INTO v_payment_id;

  v_new_paid := v_inv.amount_paid + p_amount_paid;
  v_new_balance := GREATEST(0, v_inv.amount_total - v_new_paid);

  UPDATE public.invoices
  SET amount_paid = v_new_paid,
      outstanding_balance = v_new_balance,
      status = CASE WHEN v_new_balance = 0 THEN 'PAID' ELSE status END
  WHERE id = p_invoice_id;

  INSERT INTO public.payment_events (provider_name, external_event_id, tenant_id, payment_id, event_type, signature_verified, processing_status, sanitized_payload, processed_at)
  VALUES (p_provider_name, p_external_event_id, p_tenant_id, v_payment_id, p_event_type, true, 'PROCESSED', p_sanitized_payload, now())
  ON CONFLICT (provider_name, external_event_id) DO UPDATE
    SET processing_status = 'PROCESSED', payment_id = EXCLUDED.payment_id, processed_at = now();

  RETURN jsonb_build_object('status', 'PROCESSED', 'payment_id', v_payment_id, 'outstanding_balance', v_new_balance);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_process_payment_webhook(text, text, uuid, uuid, numeric, boolean, text, jsonb) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_process_payment_webhook(text, text, uuid, uuid, numeric, boolean, text, jsonb) TO service_role;

-- =============================================================================
-- MANUAL ROLLBACK NOTES (execute only if reverting Phase 10D):
-- DROP FUNCTION IF EXISTS public.rpc_process_payment_webhook(text, text, uuid, uuid, numeric, boolean, text, jsonb);
-- DROP FUNCTION IF EXISTS public.rpc_transition_subscription_lifecycle(uuid, text, integer, text);
-- DROP FUNCTION IF EXISTS public.rpc_check_tenant_entitlement(uuid, text, integer, integer, integer);
-- DROP FUNCTION IF EXISTS public.rpc_finalize_invoice_number();
-- DROP TRIGGER IF EXISTS trg_protect_finalized_line_items ON public.invoice_line_items;
-- DROP TRIGGER IF EXISTS trg_protect_finalized_invoices ON public.invoices;
-- DROP TABLE IF EXISTS public.billing_notifications, public.billing_audit_events,
--   public.billing_renewal_jobs, public.payment_events, public.credit_notes,
--   public.invoice_line_items, public.billing_quotations, public.billing_discounts,
--   public.billing_accounts, public.billing_tax_configs, public.subscription_addons,
--   public.subscription_plan_versions CASCADE;
-- =============================================================================
