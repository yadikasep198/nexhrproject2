-- Phase 09A-R24: pin search_path for SECURITY DEFINER RPCs touched by scoped-authorization repairs.
DO $migration$
DECLARE r record;
BEGIN
 FOR r IN
  SELECT p.proname,oidvectortypes(p.proargtypes) AS arg_types
  FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace
  WHERE n.nspname='public' AND p.prokind='f'
   AND p.proname=ANY(ARRAY[
    'rpc_get_attendance_detail','rpc_get_attendance_summary','rpc_get_employee_attendance',
    'rpc_export_overtime_to_payroll','rpc_get_team_attendance','rpc_list_geofence_fraud_events',
    'rpc_mark_selfie_deleted','rpc_review_geofence_fraud_event','rpc_review_location_event',
    'rpc_list_schedule_history','rpc_upsert_shift_definition','rpc_upsert_work_location',
    'rpc_upsert_work_location_v2','rpc_upsert_geofence_policy','rpc_upsert_selfie_policy',
    'rpc_upsert_work_schedule','rpc_assign_work_schedule'
   ])
 LOOP
  EXECUTE format('ALTER FUNCTION public.%I(%s) SET search_path TO pg_catalog, public, auth, pg_temp',r.proname,r.arg_types);
 END LOOP;
END$migration$;
