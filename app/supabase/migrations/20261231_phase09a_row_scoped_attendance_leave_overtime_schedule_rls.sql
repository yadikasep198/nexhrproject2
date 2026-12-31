-- Phase 09A-R17: row-level organization scope for attendance, leave, overtime and schedules.
-- Explicit employee/branch/department targets replace legacy NULL authorization arguments.

DO $migration$
DECLARE v_row record; v_qual text; v_new text; v_expr text;
BEGIN
  FOR v_row IN
    SELECT * FROM (VALUES
      ('attendance_break_events','attendance_break_events_scoped_read','attendance_break_events'),
      ('attendance_daily_summaries','att_summaries_tenant_read','attendance_daily_summaries'),
      ('attendance_events','att_events_tenant_read','attendance_events'),
      ('attendance_location_events','att_location_events_restricted_read','attendance_location_events'),
      ('geofence_fraud_events','geofence_fraud_events_admin_read','geofence_fraud_events'),
      ('geofence_offline_submissions','geofence_offline_subs_read','geofence_offline_submissions')
    ) AS x(table_name,policy_name,row_alias)
  LOOP
    SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename=v_row.table_name AND policyname=v_row.policy_name;
    IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing policy %.%',v_row.table_name,v_row.policy_name; END IF;
    v_expr := format('(SELECT e.branch_id FROM public.employees e WHERE e.id = %I.employee_id AND e.tenant_id = %I.tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id = %I.employee_id AND e.tenant_id = %I.tenant_id), %I.employee_id',v_row.row_alias,v_row.row_alias,v_row.row_alias,v_row.row_alias,v_row.row_alias);
    v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',v_expr);
    IF v_new = v_qual THEN RAISE EXCEPTION 'No NULL target in %.%',v_row.table_name,v_row.policy_name; END IF;
    EXECUTE format('ALTER POLICY %I ON public.%I USING (%s)',v_row.policy_name,v_row.table_name,v_new);
  END LOOP;

  SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename='employee_work_locations' AND policyname='emp_work_locations_read';
  IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing employee_work_locations policy'; END IF;
  v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',
    '(SELECT e.branch_id FROM public.employees e WHERE e.id = employee_work_locations.employee_id AND e.tenant_id = employee_work_locations.tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id = employee_work_locations.employee_id AND e.tenant_id = employee_work_locations.tenant_id), employee_work_locations.employee_id');
  IF v_new = v_qual THEN RAISE EXCEPTION 'No employee work location target calls'; END IF;
  EXECUTE format('ALTER POLICY %I ON public.employee_work_locations USING (%s)','emp_work_locations_read',v_new);

  FOR v_row IN
    SELECT * FROM (VALUES
      ('leave_request_balance_references','leave_bal_ref_select_scoped','leave_request_balance_references'),
      ('overtime_calculation_results','ot_calc_select_scoped','overtime_calculation_results'),
      ('overtime_execution_records','ot_exec_select_scoped','overtime_execution_records'),
      ('overtime_payroll_references','ot_payroll_ref_select_scoped','overtime_payroll_references')
    ) AS x(table_name,policy_name,row_alias)
  LOOP
    SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename=v_row.table_name AND policyname=v_row.policy_name;
    IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing policy %.%',v_row.table_name,v_row.policy_name; END IF;
    v_expr := format('(SELECT e.branch_id FROM public.employees e WHERE e.id = %I.employee_id AND e.tenant_id = %I.tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id = %I.employee_id AND e.tenant_id = %I.tenant_id), %I.employee_id',v_row.row_alias,v_row.row_alias,v_row.row_alias,v_row.row_alias,v_row.row_alias);
    v_new := replace(v_qual,'NULL::uuid, NULL::uuid, '||v_row.row_alias||'.employee_id',v_expr);
    IF v_new = v_qual THEN RAISE EXCEPTION 'No employee target in %.%',v_row.table_name,v_row.policy_name; END IF;
    EXECUTE format('ALTER POLICY %I ON public.%I USING (%s)',v_row.policy_name,v_row.table_name,v_new);
  END LOOP;

  SELECT qual INTO v_qual FROM pg_policies WHERE schemaname='public' AND tablename='schedule_exceptions' AND policyname='schedule_exceptions_tenant_read';
  IF v_qual IS NULL THEN RAISE EXCEPTION 'Missing schedule_exceptions policy'; END IF;
  v_new := replace(v_qual,'NULL::uuid, NULL::uuid, NULL::uuid',
    'schedule_exceptions.branch_id, (SELECT e.department_id FROM public.employees e WHERE e.id = schedule_exceptions.employee_id AND e.tenant_id = schedule_exceptions.tenant_id), schedule_exceptions.employee_id');
  IF v_new = v_qual THEN RAISE EXCEPTION 'No schedule exception target calls'; END IF;
  EXECUTE format('ALTER POLICY %I ON public.schedule_exceptions USING (%s)','schedule_exceptions_tenant_read',v_new);
END
$migration$;

DROP POLICY IF EXISTS schedule_assignments_scoped_read ON public.schedule_assignments;
CREATE POLICY schedule_assignments_scoped_read ON public.schedule_assignments FOR SELECT TO authenticated
USING (EXISTS (
 SELECT 1 FROM public.memberships m
 WHERE m.user_id=auth.uid() AND m.tenant_id=schedule_assignments.tenant_id
 AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
 AND (m.expires_at IS NULL OR m.expires_at>now())
 AND (
   (schedule_assignments.scope_type='EMPLOYEE' AND m.employee_id=schedule_assignments.scope_target_id)
   OR public.rpc_check_tenant_permission_v2(schedule_assignments.tenant_id,'attendance.schedule.view_team',
      CASE WHEN schedule_assignments.scope_type='BRANCH' THEN schedule_assignments.scope_target_id END,
      CASE WHEN schedule_assignments.scope_type='DEPARTMENT' THEN schedule_assignments.scope_target_id END,
      CASE WHEN schedule_assignments.scope_type='EMPLOYEE' THEN schedule_assignments.scope_target_id END)
   OR public.rpc_check_tenant_permission_v2(schedule_assignments.tenant_id,'attendance.schedule.assign',
      CASE WHEN schedule_assignments.scope_type='BRANCH' THEN schedule_assignments.scope_target_id END,
      CASE WHEN schedule_assignments.scope_type='DEPARTMENT' THEN schedule_assignments.scope_target_id END,
      CASE WHEN schedule_assignments.scope_type='EMPLOYEE' THEN schedule_assignments.scope_target_id END)
 )));
DROP POLICY IF EXISTS schedule_history_admin_read ON public.schedule_assignment_history;
CREATE POLICY schedule_history_admin_read ON public.schedule_assignment_history FOR SELECT TO authenticated
USING (EXISTS (
 SELECT 1 FROM public.memberships m
 WHERE m.user_id=auth.uid() AND m.tenant_id=schedule_assignment_history.tenant_id
 AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
 AND (m.expires_at IS NULL OR m.expires_at>now())
 AND (
   (schedule_assignment_history.scope_type='EMPLOYEE' AND m.employee_id=schedule_assignment_history.scope_target_id)
   OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id,'attendance.schedule.assign',
      CASE WHEN schedule_assignment_history.scope_type='BRANCH' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='DEPARTMENT' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='EMPLOYEE' THEN schedule_assignment_history.scope_target_id END)
   OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id,'attendance.schedule.view_team',
      CASE WHEN schedule_assignment_history.scope_type='BRANCH' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='DEPARTMENT' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='EMPLOYEE' THEN schedule_assignment_history.scope_target_id END)
   OR public.rpc_check_tenant_permission_v2(schedule_assignment_history.tenant_id,'tenant.manage',
      CASE WHEN schedule_assignment_history.scope_type='BRANCH' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='DEPARTMENT' THEN schedule_assignment_history.scope_target_id END,
      CASE WHEN schedule_assignment_history.scope_type='EMPLOYEE' THEN schedule_assignment_history.scope_target_id END)
 )));
COMMENT ON POLICY schedule_assignments_scoped_read ON public.schedule_assignments IS
'Only employee-self, matching branch/department scope, or tenant-wide permission can read. TEAM rows require explicit tenant-wide permission until team target mapping exists.';
COMMENT ON POLICY schedule_history_admin_read ON public.schedule_assignment_history IS
'History is scoped to matching employee/branch/department or tenant-wide permission; no blanket scope-type visibility.';
