-- Phase 09A-R20: prevent cross-branch assignment through employee-targeted RPCs.
CREATE OR REPLACE FUNCTION public.rpc_assign_employee_work_location(
 p_tenant_id uuid,p_employee_id uuid,p_work_location_id uuid,
 p_is_primary boolean DEFAULT false,p_is_active boolean DEFAULT true
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_row record; v_emp record; v_location_branch uuid;
BEGIN
 SELECT e.id,e.branch_id,e.department_id INTO v_emp FROM public.employees e
 WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;
 SELECT w.branch_id INTO v_location_branch FROM public.work_locations w
 WHERE w.id=p_work_location_id AND w.tenant_id=p_tenant_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Lokasi kerja tidak ditemukan pada tenant ini.'; END IF;
 IF NOT (
   (public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.location.manage',v_emp.branch_id,v_emp.department_id,v_emp.id)
    AND (v_location_branch IS NULL OR public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.location.manage',v_location_branch,NULL,NULL)))
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage')
 ) THEN RAISE EXCEPTION 'Akses ditolak: cakupan karyawan dan lokasi kerja tidak diizinkan.'; END IF;
 IF p_is_primary THEN
   UPDATE public.employee_work_locations SET is_primary=false WHERE tenant_id=p_tenant_id AND employee_id=p_employee_id;
 END IF;
 INSERT INTO public.employee_work_locations(tenant_id,employee_id,work_location_id,is_primary,is_active,created_by)
 VALUES(p_tenant_id,p_employee_id,p_work_location_id,COALESCE(p_is_primary,false),COALESCE(p_is_active,true),v_uid)
 ON CONFLICT(tenant_id,employee_id,work_location_id) DO UPDATE
 SET is_primary=EXCLUDED.is_primary,is_active=EXCLUDED.is_active RETURNING * INTO v_row;
 RETURN jsonb_build_object('assignment',to_jsonb(v_row));
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_upsert_schedule_exception(
 p_tenant_id uuid,p_exception_date date,p_exception_type text,p_employee_id uuid DEFAULT NULL,
 p_branch_id uuid DEFAULT NULL,p_override_shift_id uuid DEFAULT NULL,p_note text DEFAULT ''
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_row record; v_emp record; v_branch_id uuid; v_department_id uuid;
BEGIN
 IF p_employee_id IS NOT NULL THEN
   SELECT e.branch_id,e.department_id INTO v_emp FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id;
   IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;
   IF p_branch_id IS NOT NULL AND p_branch_id IS DISTINCT FROM v_emp.branch_id THEN
     RAISE EXCEPTION 'Cabang pengecualian harus sama dengan cabang karyawan target.';
   END IF;
   v_branch_id:=v_emp.branch_id; v_department_id:=v_emp.department_id;
 ELSE v_branch_id:=p_branch_id; END IF;
 IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.schedule.manage',v_branch_id,v_department_id,p_employee_id)
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage')) THEN
   RAISE EXCEPTION 'Akses ditolak: izin pengelolaan pengecualian jadwal diperlukan.';
 END IF;
 IF p_employee_id IS NULL AND p_branch_id IS NULL THEN RAISE EXCEPTION 'Target cabang atau karyawan wajib diisi.'; END IF;
 IF p_exception_type NOT IN ('HOLIDAY','REST_DAY','SHIFT_SWAP','TEMPORARY_SHIFT','SPECIAL_HOURS') THEN
   RAISE EXCEPTION 'Tipe pengecualian jadwal tidak valid.';
 END IF;
 INSERT INTO public.schedule_exceptions(tenant_id,employee_id,branch_id,exception_date,exception_type,override_shift_id,note,is_active,created_by)
 VALUES(p_tenant_id,p_employee_id,v_branch_id,p_exception_date,p_exception_type,p_override_shift_id,COALESCE(p_note,''),true,v_uid)
 RETURNING * INTO v_row;
 INSERT INTO public.schedule_assignment_history(tenant_id,assignment_id,action,scope_type,scope_target_id,new_shift_id,effective_from,reason,actor_user_id)
 VALUES(p_tenant_id,NULL,'EXCEPTION_CREATED',CASE WHEN p_employee_id IS NOT NULL THEN 'EMPLOYEE' ELSE 'BRANCH' END,
  COALESCE(p_employee_id,v_branch_id),p_override_shift_id,p_exception_date,COALESCE(p_note,p_exception_type),v_uid);
 RETURN jsonb_build_object('exception',to_jsonb(v_row));
END;$function$;
