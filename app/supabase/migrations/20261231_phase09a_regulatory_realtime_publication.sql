-- Phase 09A: publish only RLS-protected regulatory tables required by live clients.
DO $$
DECLARE
  v_table text;
  v_tables text[] := ARRAY[
    'regulatory_sources',
    'regulatory_versions',
    'regulatory_articles',
    'regulatory_relationships',
    'regulatory_change_events',
    'regulatory_analysis',
    'regulatory_obligations',
    'regulatory_references',
    'regulatory_verification_records',
    'regulatory_impact_assessments',
    'regulatory_action_items',
    'regulatory_review_comments'
  ];
  v_rls boolean;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    RAISE EXCEPTION 'supabase_realtime publication is unavailable';
  END IF;

  FOREACH v_table IN ARRAY v_tables LOOP
    IF to_regclass(format('public.%I', v_table)) IS NULL THEN
      RAISE EXCEPTION 'Required regulatory realtime table public.% is missing', v_table;
    END IF;

    SELECT c.relrowsecurity INTO v_rls
    FROM pg_class c
    WHERE c.oid = to_regclass(format('public.%I', v_table));

    IF NOT coalesce(v_rls, false) THEN
      RAISE EXCEPTION 'RLS must be enabled before publishing public.%', v_table;
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM pg_publication_tables
      WHERE pubname = 'supabase_realtime'
        AND schemaname = 'public'
        AND tablename = v_table
    ) THEN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', v_table);
    END IF;
  END LOOP;
END
$$;
