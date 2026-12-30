-- =============================================================================
-- NexHR Stage 1 — Live PostgreSQL Staging Verification Script
-- Run after stage1_run_migrations.sh to assert RLS coverage, zero anon policies,
-- SECURITY DEFINER search_path hardening, and internal table lockdown.
-- =============================================================================

DO $$
DECLARE
  v_missing_rls_count INT;
  v_missing_rls_list TEXT;
  v_anon_policy_count INT;
  v_unsafe_sec_def_count INT;
  v_unsafe_sec_def_list TEXT;
  v_internal_open_count INT;
BEGIN
  -- 1. Every table in public schema MUST have Row-Level Security enabled
  SELECT COUNT(*), COALESCE(string_agg(c.relname, ', ' ORDER BY c.relname), '')
  INTO v_missing_rls_count, v_missing_rls_list
  FROM pg_class c
  JOIN pg_namespace n ON n.oid = c.relnamespace
  WHERE n.nspname = 'public'
    AND c.relkind = 'r'
    AND c.relrowsecurity = FALSE;

  IF v_missing_rls_count > 0 THEN
    RAISE EXCEPTION 'STAGE1_VERIFY_FAIL: % public tables lack RLS: %', v_missing_rls_count, v_missing_rls_list;
  END IF;

  -- 2. Zero policies granted to anon on public schema tables
  SELECT COUNT(*)
  INTO v_anon_policy_count
  FROM pg_policies
  WHERE schemaname = 'public'
    AND 'anon' = ANY(roles);

  IF v_anon_policy_count > 0 THEN
    RAISE EXCEPTION 'STAGE1_VERIFY_FAIL: % policies on public schema allow role anon', v_anon_policy_count;
  END IF;

  -- 3. All SECURITY DEFINER functions in public MUST pin search_path
  SELECT COUNT(*), COALESCE(string_agg(p.proname, ', ' ORDER BY p.proname), '')
  INTO v_unsafe_sec_def_count, v_unsafe_sec_def_list
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.prosecdef = TRUE
    AND (
      p.proconfig IS NULL
      OR NOT EXISTS (
        SELECT 1
        FROM unnest(p.proconfig) cfg
        WHERE cfg LIKE 'search_path=%'
      )
    );

  IF v_unsafe_sec_def_count > 0 THEN
    RAISE EXCEPTION 'STAGE1_VERIFY_FAIL: % SECURITY DEFINER functions lack search_path: %',
      v_unsafe_sec_def_count, v_unsafe_sec_def_list;
  END IF;

  -- 4. Operational internal-only tables MUST NOT expose permissive SELECT policies
  SELECT COUNT(*)
  INTO v_internal_open_count
  FROM pg_policies
  WHERE schemaname = 'public'
    AND tablename IN (
      'operational_background_jobs',
      'operational_health_snapshots',
      'operational_incidents',
      'schema_migration_checks'
    )
    AND qual IS DISTINCT FROM 'false';

  IF v_internal_open_count > 0 THEN
    RAISE EXCEPTION 'STAGE1_VERIFY_FAIL: % operational internal policies do not evaluate to false', v_internal_open_count;
  END IF;
END $$;

-- 5. Summary metrics for audit log
SELECT
  (SELECT COUNT(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r') AS public_table_count,
  (SELECT COUNT(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace WHERE n.nspname = 'public' AND c.relkind = 'r' AND c.relrowsecurity = TRUE) AS rls_enabled_table_count,
  (SELECT COUNT(*) FROM pg_policies WHERE schemaname = 'public') AS public_policy_count,
  (SELECT COUNT(*) FROM public.schema_migration_checks) AS recorded_migrations;
