-- NexHR security remediation: pin search_path on privileged utility and trigger functions.
ALTER FUNCTION public.fn_haversine_distance_meters(double precision, double precision, double precision, double precision)
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.fn_is_valid_polygon(jsonb)
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.fn_point_in_polygon(double precision, double precision, jsonb)
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.prevent_audit_log_mutation()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.prevent_finalized_snapshot_mutation()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.prevent_finalized_trace_mutation()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.tg_protect_finalized_invoices()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.tg_protect_finalized_line_items()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.tg_protect_issued_employment_docs()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.tg_protect_published_policies()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.tg_protect_system_roles()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.trg_block_anomaly_tampering()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
ALTER FUNCTION public.trg_guard_wf_version_immutability()
  SET search_path = pg_catalog, public, auth, extensions, pg_temp;
