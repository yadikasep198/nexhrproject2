-- Phase 09A: least-privilege table grants for the regulatory and tenant compliance data model.
-- RLS remains the row-level boundary; SQL grants now expose only operations that the UI needs.

REVOKE ALL PRIVILEGES ON TABLE
  public.regulatory_sources,
  public.regulatory_versions,
  public.regulatory_documents,
  public.regulatory_obligations,
  public.tenant_compliance_profiles,
  public.tenant_compliance_assessments
FROM anon, authenticated;

GRANT SELECT ON TABLE
  public.regulatory_sources,
  public.regulatory_versions,
  public.regulatory_documents,
  public.regulatory_obligations
TO authenticated;

GRANT SELECT, INSERT, UPDATE ON TABLE
  public.tenant_compliance_profiles,
  public.tenant_compliance_assessments
TO authenticated;

DO $$
BEGIN
  IF to_regclass('public.regulatory_obligation_verification_events') IS NOT NULL THEN
    EXECUTE 'REVOKE ALL PRIVILEGES ON TABLE public.regulatory_obligation_verification_events FROM anon, authenticated';
  END IF;
END
$$;
