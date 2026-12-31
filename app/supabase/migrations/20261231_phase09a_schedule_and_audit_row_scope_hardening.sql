-- Phase 09A-R18: close remaining row-level policy gaps in schedule and audit evidence.

DROP POLICY IF EXISTS schedule_exceptions_tenant_read ON public.schedule_exceptions;
CREATE POLICY schedule_exceptions_tenant_read ON public.schedule_exceptions FOR SELECT TO authenticated
USING (EXISTS (
 SELECT 1 FROM public.memberships m
 WHERE m.user_id=auth.uid() AND m.tenant_id=schedule_exceptions.tenant_id
 AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
 AND (m.expires_at IS NULL OR m.expires_at>now())
 AND (
   (schedule_exceptions.employee_id IS NOT NULL AND m.employee_id=schedule_exceptions.employee_id)
   OR public.rpc_check_tenant_permission_v2(schedule_exceptions.tenant_id,'attendance.schedule.view_team',
      schedule_exceptions.branch_id,
      (SELECT e.department_id FROM public.employees e WHERE e.id=schedule_exceptions.employee_id AND e.tenant_id=schedule_exceptions.tenant_id),
      schedule_exceptions.employee_id)
   OR public.rpc_check_tenant_permission_v2(schedule_exceptions.tenant_id,'attendance.schedule.manage',
      schedule_exceptions.branch_id,
      (SELECT e.department_id FROM public.employees e WHERE e.id=schedule_exceptions.employee_id AND e.tenant_id=schedule_exceptions.tenant_id),
      schedule_exceptions.employee_id)
 )));
DO $migration$
DECLARE v_qual text; v_new text;
BEGIN
  SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename='attendance_audit_logs' AND policyname='att_audit_logs_admin_read';
  IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing attendance audit policy'; END IF;
  v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',
    '(SELECT e.branch_id FROM public.employees e WHERE e.id=attendance_audit_logs.employee_id AND e.tenant_id=attendance_audit_logs.tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=attendance_audit_logs.employee_id AND e.tenant_id=attendance_audit_logs.tenant_id), attendance_audit_logs.employee_id');
  IF v_new=v_qual THEN RAISE EXCEPTION 'Attendance audit scope targets not found'; END IF;
  EXECUTE format('ALTER POLICY %I ON public.attendance_audit_logs USING (%s)','att_audit_logs_admin_read',v_new);
END
$migration$;
DO $migration$
DECLARE v_qual text; v_new text;
BEGIN
  SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename='geofence_versions' AND policyname='geofence_versions_admin_read';
  IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing geofence versions policy'; END IF;
  v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',
    '(SELECT w.branch_id FROM public.work_locations w WHERE w.id=geofence_versions.work_location_id AND w.tenant_id=geofence_versions.tenant_id), NULL::uuid, NULL::uuid');
  IF v_new=v_qual THEN RAISE EXCEPTION 'Geofence version branch target not found'; END IF;
  EXECUTE format('ALTER POLICY %I ON public.geofence_versions USING (%s)','geofence_versions_admin_read',v_new);
END
$migration$;
DO $migration$
DECLARE v_qual text; v_new text;
BEGIN
  SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename='overtime_audit_logs' AND policyname='ot_audit_select_hr';
  IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing overtime audit policy'; END IF;
  v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',
    '(SELECT r.branch_id FROM public.overtime_requests r WHERE r.id=overtime_audit_logs.overtime_request_id AND r.tenant_id=overtime_audit_logs.tenant_id), (SELECT r.department_id FROM public.overtime_requests r WHERE r.id=overtime_audit_logs.overtime_request_id AND r.tenant_id=overtime_audit_logs.tenant_id), (SELECT r.employee_id FROM public.overtime_requests r WHERE r.id=overtime_audit_logs.overtime_request_id AND r.tenant_id=overtime_audit_logs.tenant_id)');
  IF v_new=v_qual THEN RAISE EXCEPTION 'Overtime audit scope targets not found'; END IF;
  EXECUTE format('ALTER POLICY %I ON public.overtime_audit_logs USING (%s)','ot_audit_select_hr',v_new);
END
$migration$;
