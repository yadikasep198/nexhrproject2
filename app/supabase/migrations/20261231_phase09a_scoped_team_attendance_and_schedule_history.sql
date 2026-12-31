-- Phase 09A-R23: preserve branch/department/team access in team attendance and schedule history without widening visibility.
CREATE OR REPLACE FUNCTION public.rpc_get_team_attendance(p_tenant_id uuid,p_work_date date DEFAULT NULL)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_membership record; v_actor_emp record;
 v_target_date date:=COALESCE(p_work_date,current_date); v_rows jsonb;
BEGIN
 SELECT m.* INTO v_membership FROM public.memberships m
 WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id
  AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
  AND (m.expires_at IS NULL OR m.expires_at>now()) LIMIT 1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.'; END IF;
 IF v_membership.employee_id IS NOT NULL THEN
  SELECT e.* INTO v_actor_emp FROM public.employees e
  WHERE e.id=v_membership.employee_id AND e.tenant_id=p_tenant_id LIMIT 1;
 END IF;
 IF NOT public.rpc_check_tenant_permission_v2(
  p_tenant_id,'attendance.read.team',v_actor_emp.branch_id,v_actor_emp.department_id,v_membership.employee_id
 ) THEN RAISE EXCEPTION 'Akses ditolak: Anda tidak memiliki izin melihat kehadiran tim pada cakupan ini.'; END IF;
 SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY r.check_in_at DESC NULLS LAST),'[]'::jsonb) INTO v_rows
 FROM public.attendance_records r JOIN public.employees e ON e.id=r.employee_id AND e.tenant_id=p_tenant_id
 WHERE r.tenant_id=p_tenant_id AND r.work_date=v_target_date
 AND (v_membership.scope_type='TENANT'
  OR (v_membership.scope_type='BRANCH' AND e.branch_id=v_actor_emp.branch_id)
  OR (v_membership.scope_type='DEPARTMENT' AND e.department_id=v_actor_emp.department_id)
  OR (v_membership.scope_type IN ('TEAM','ASSIGNED_EMPLOYEES') AND
      (e.manager_employee_id=v_membership.employee_id OR e.id=v_membership.employee_id)));
 RETURN jsonb_build_object('work_date',v_target_date,'records',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_list_schedule_history(
 p_tenant_id uuid,p_scope_target_id uuid DEFAULT NULL,p_limit integer DEFAULT 50
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_membership record; v_can_view_all boolean:=false; v_rows jsonb;
BEGIN
 SELECT m.* INTO v_membership FROM public.memberships m
 WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id AND m.is_active=true
  AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
  AND (m.expires_at IS NULL OR m.expires_at>now()) LIMIT 1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.'; END IF;
 v_can_view_all:=public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.schedule.assign')
  OR public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.schedule.view_team')
  OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage');
 SELECT COALESCE(jsonb_agg(to_jsonb(h) ORDER BY h.recorded_at DESC),'[]'::jsonb) INTO v_rows
 FROM (
  SELECT sh.* FROM public.schedule_assignment_history sh
  WHERE sh.tenant_id=p_tenant_id
   AND (p_scope_target_id IS NULL OR sh.scope_target_id=p_scope_target_id)
   AND (v_can_view_all
    OR (sh.scope_type='EMPLOYEE' AND sh.scope_target_id=v_membership.employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.schedule.view_team',
      CASE WHEN sh.scope_type='BRANCH' THEN sh.scope_target_id END,
      CASE WHEN sh.scope_type='DEPARTMENT' THEN sh.scope_target_id END,
      CASE WHEN sh.scope_type IN ('EMPLOYEE','TEAM') THEN sh.scope_target_id END)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.schedule.assign',
      CASE WHEN sh.scope_type='BRANCH' THEN sh.scope_target_id END,
      CASE WHEN sh.scope_type='DEPARTMENT' THEN sh.scope_target_id END,
      CASE WHEN sh.scope_type IN ('EMPLOYEE','TEAM') THEN sh.scope_target_id END))
  ORDER BY sh.recorded_at DESC LIMIT LEAST(GREATEST(COALESCE(p_limit,50),1),100)
 ) h;
 RETURN jsonb_build_object('history',v_rows);
END;$function$;
