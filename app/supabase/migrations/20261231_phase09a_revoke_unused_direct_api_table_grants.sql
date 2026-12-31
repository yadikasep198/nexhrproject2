-- Phase 09A security follow-up: revoke unused direct API privileges on RLS-deny tables.
-- These tables intentionally have no client policies; privileged server-side workflows remain
-- available through their audited RPC/Edge Function paths. RLS does not govern TRUNCATE.
REVOKE ALL PRIVILEGES ON TABLE
  public.ai_model_configs,
  public.ai_provider_configs,
  public.billing_discounts,
  public.billing_quotations,
  public.billing_renewal_jobs,
  public.billing_tax_configs,
  public.payment_events,
  public.role_permissions,
  public.roles,
  public.subscription_plans,
  public.tenant_provisioning_jobs,
  public.tenant_registrations,
  public.workflows
FROM anon, authenticated;

COMMENT ON TABLE public.ai_model_configs IS
  'Server-managed AI configuration; no direct anon/authenticated table access. Use audited server workflows.';
COMMENT ON TABLE public.ai_provider_configs IS
  'Server-managed AI provider configuration; no direct anon/authenticated table access.';
COMMENT ON TABLE public.billing_discounts IS
  'Server-managed billing configuration; no direct anon/authenticated table access.';
COMMENT ON TABLE public.billing_quotations IS
  'Server-managed billing quotations; no direct anon/authenticated table access.';
COMMENT ON TABLE public.billing_renewal_jobs IS
  'Internal billing renewal jobs; no direct anon/authenticated table access.';
COMMENT ON TABLE public.billing_tax_configs IS
  'Server-managed billing tax configuration; no direct anon/authenticated table access.';
COMMENT ON TABLE public.payment_events IS
  'Server-managed payment events; no direct anon/authenticated table access.';
COMMENT ON TABLE public.role_permissions IS
  'Server-managed IAM permission catalog; access only through audited auth-context workflows.';
COMMENT ON TABLE public.roles IS
  'Server-managed IAM role catalog; access only through audited auth-context workflows.';
COMMENT ON TABLE public.subscription_plans IS
  'Server-managed subscription plan catalog; access only through audited onboarding/billing workflows.';
COMMENT ON TABLE public.tenant_provisioning_jobs IS
  'Internal tenant provisioning jobs; no direct anon/authenticated table access.';
COMMENT ON TABLE public.tenant_registrations IS
  'Server-managed tenant registrations; access only through audited registration workflows.';
COMMENT ON TABLE public.workflows IS
  'Server-managed workflow definitions; no direct anon/authenticated table access.';
