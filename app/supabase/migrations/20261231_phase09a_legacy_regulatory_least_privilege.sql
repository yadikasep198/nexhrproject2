-- Phase 09A: close legacy regulatory table grants that bypassed least-privilege design.
-- RLS policies remain the row boundary; SQL grants now prevent anonymous access and direct
-- authenticated writes. The explicit read allowlist contains catalogue/read models only.
DO $$
DECLARE
  v_table record;
BEGIN
  FOR v_table IN
    SELECT c.relname
    FROM pg_class c
    JOIN pg_namespace n ON n.oid = c.relnamespace
    WHERE n.nspname = 'public'
      AND c.relkind IN ('r','p')
      AND c.relname LIKE 'regulatory\_%' ESCAPE '\'
  LOOP
    EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.%I FROM anon', v_table.relname);
    EXECUTE format('REVOKE ALL PRIVILEGES ON TABLE public.%I FROM authenticated', v_table.relname);
  END LOOP;
END
$$;

-- Authenticated read-only catalogue and scoped tenant read models.
GRANT SELECT ON TABLE
  public.regulatory_sources,
  public.regulatory_versions,
  public.regulatory_articles,
  public.regulatory_relationships,
  public.regulatory_change_events,
  public.regulatory_analysis,
  public.regulatory_obligations,
  public.regulatory_references,
  public.regulatory_impact_assessments,
  public.regulatory_action_items,
  public.regulatory_review_comments,
  public.regulatory_verification_records
TO authenticated;

-- Document metadata is restricted to the dedicated web-only platform legal reviewer.
DROP POLICY IF EXISTS reg_docs_select_auth ON public.regulatory_documents;
CREATE POLICY reg_docs_select_platform_reviewer
ON public.regulatory_documents
FOR SELECT TO authenticated
USING (public.is_platform_super_admin());

-- Verification events are immutable internal audit material; no direct client access.
REVOKE ALL PRIVILEGES ON TABLE public.regulatory_obligation_verification_events FROM anon, authenticated;
