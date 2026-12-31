-- Phase 09A-R19: repair remaining scoped RPC and audit-policy authorization paths.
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

CREATE OR REPLACE FUNCTION public.rpc_list_geofence_audit_logs(p_tenant_id uuid,p_limit integer DEFAULT 100)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_rows jsonb;
BEGIN
 IF NOT (public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.location.manage')
      OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage')) THEN
  RAISE EXCEPTION 'Akses ditolak: izin audit log geofence tenant-wide diperlukan.';
 END IF;
 SELECT COALESCE(jsonb_agg(to_jsonb(a) ORDER BY a.created_at DESC),'[]'::jsonb) INTO v_rows
 FROM (SELECT * FROM public.geofence_audit_logs WHERE tenant_id=p_tenant_id
       ORDER BY created_at DESC LIMIT LEAST(GREATEST(COALESCE(p_limit,100),1),200)) a;
 RETURN jsonb_build_object('audit_logs',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_list_geofence_versions(p_tenant_id uuid,p_work_location_id uuid DEFAULT NULL,p_limit integer DEFAULT 50)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_rows jsonb; v_tenant_wide boolean;
BEGIN
 v_tenant_wide := public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.location.manage')
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage');
 IF p_work_location_id IS NOT NULL AND NOT EXISTS(
   SELECT 1 FROM public.work_locations w WHERE w.id=p_work_location_id AND w.tenant_id=p_tenant_id
 ) THEN RAISE EXCEPTION 'Lokasi kerja tidak ditemukan pada tenant ini.'; END IF;
 SELECT COALESCE(jsonb_agg(to_jsonb(v) ORDER BY v.created_at DESC),'[]'::jsonb) INTO v_rows
 FROM (
   SELECT gv.* FROM public.geofence_versions gv
   JOIN public.work_locations w ON w.id=gv.work_location_id AND w.tenant_id=gv.tenant_id
   WHERE gv.tenant_id=p_tenant_id
     AND (p_work_location_id IS NULL OR gv.work_location_id=p_work_location_id)
     AND (v_tenant_wide OR public.rpc_check_tenant_permission_v2(
       p_tenant_id,'attendance.location.manage',w.branch_id,NULL,NULL))
   ORDER BY gv.created_at DESC
   LIMIT LEAST(GREATEST(COALESCE(p_limit,50),1),200)
 ) v;
 RETURN jsonb_build_object('versions',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_list_location_events(p_tenant_id uuid,p_employee_id uuid DEFAULT NULL,p_limit integer DEFAULT 50)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_membership record; v_target_emp record; v_target_emp_id uuid;
 v_can_view_all boolean:=false; v_rows jsonb;
BEGIN
 SELECT m.* INTO v_membership FROM public.memberships m
 WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id AND m.is_active=true
 AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
 AND (m.expires_at IS NULL OR m.expires_at>now()) LIMIT 1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.'; END IF;
 v_target_emp_id:=COALESCE(p_employee_id,v_membership.employee_id);
 IF v_target_emp_id IS NULL THEN RAISE EXCEPTION 'Target karyawan tidak valid.'; END IF;
 SELECT e.id,e.branch_id,e.department_id INTO v_target_emp FROM public.employees e
 WHERE e.id=v_target_emp_id AND e.tenant_id=p_tenant_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan target tidak ditemukan pada tenant ini.'; END IF;
 v_can_view_all:=public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.location.view_sensitive',
   v_target_emp.branch_id,v_target_emp.department_id,v_target_emp.id)
   OR public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.location.manage',
   v_target_emp.branch_id,v_target_emp.department_id,v_target_emp.id)
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage');
 IF NOT v_can_view_all AND v_target_emp_id IS DISTINCT FROM v_membership.employee_id THEN
   RAISE EXCEPTION 'Privasi lokasi: Anda tidak berwenang melihat koordinat karyawan lain.';
 END IF;
 SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.server_recorded_at DESC),'[]'::jsonb) INTO v_rows
 FROM (SELECT * FROM public.attendance_location_events
       WHERE tenant_id=p_tenant_id AND employee_id=v_target_emp_id
       ORDER BY server_recorded_at DESC LIMIT LEAST(GREATEST(COALESCE(p_limit,50),1),200)) ev;
 RETURN jsonb_build_object('events',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_list_work_locations(p_tenant_id uuid,p_include_inactive boolean DEFAULT false)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_can_manage_all boolean:=false; v_rows jsonb;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM public.memberships m WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id
   AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
   AND (m.expires_at IS NULL OR m.expires_at>now())) THEN
   RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
 END IF;
 v_can_manage_all:=public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.location.manage')
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage');
 SELECT COALESCE(jsonb_agg(to_jsonb(w) ORDER BY w.is_active DESC,w.name ASC),'[]'::jsonb) INTO v_rows
 FROM public.work_locations w
 WHERE w.tenant_id=p_tenant_id
   AND (w.is_active=true OR (p_include_inactive AND v_can_manage_all))
   AND (v_can_manage_all OR public.rpc_check_tenant_permission_v2(
     p_tenant_id,'attendance.location.manage',w.branch_id,NULL,NULL));
 RETURN jsonb_build_object('locations',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_set_work_location_active(p_tenant_id uuid,p_location_id uuid,p_is_active boolean)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_row record; v_branch_id uuid;
BEGIN
 SELECT branch_id INTO v_branch_id FROM public.work_locations WHERE id=p_location_id AND tenant_id=p_tenant_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Lokasi kerja tidak ditemukan atau milik tenant lain.'; END IF;
 IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id,'attendance.location.manage',v_branch_id,NULL,NULL)
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage')) THEN
   RAISE EXCEPTION 'Akses ditolak: izin pengelolaan lokasi kerja diperlukan.';
 END IF;
 UPDATE public.work_locations SET is_active=COALESCE(p_is_active,is_active),updated_by=v_uid,updated_at=now()
 WHERE id=p_location_id AND tenant_id=p_tenant_id RETURNING * INTO v_row;
 RETURN jsonb_build_object('location',to_jsonb(v_row));
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_list_shift_definitions(p_tenant_id uuid,p_include_inactive boolean DEFAULT false)
RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_can_manage boolean:=false; v_rows jsonb;
BEGIN
 IF NOT EXISTS(SELECT 1 FROM public.memberships m WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id
   AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
   AND (m.expires_at IS NULL OR m.expires_at>now())) THEN
   RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
 END IF;
 v_can_manage:=public.rpc_check_tenant_wide_permission(p_tenant_id,'attendance.shift.manage')
   OR public.rpc_check_tenant_wide_permission(p_tenant_id,'tenant.manage');
 SELECT COALESCE(jsonb_agg(to_jsonb(s) ORDER BY s.is_active DESC,s.code ASC),'[]'::jsonb) INTO v_rows
 FROM public.shifts s WHERE s.tenant_id=p_tenant_id
 AND (s.is_active=true OR (p_include_inactive AND v_can_manage));
 RETURN jsonb_build_object('shifts',v_rows);
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_upsert_leave_type(
 p_tenant_id uuid,p_id uuid DEFAULT NULL,p_code text DEFAULT NULL,p_name text DEFAULT NULL,
 p_description text DEFAULT '',p_category_tier text DEFAULT 'COMPANY_BENEFIT',p_is_paid boolean DEFAULT true,
 p_unit text DEFAULT 'DAY',p_accent_color_key text DEFAULT 'emerald',p_is_active boolean DEFAULT true,
 p_uses_balance boolean DEFAULT true,p_allow_half_day boolean DEFAULT false,p_requires_attachment boolean DEFAULT false,
 p_attachment_required_after_days integer DEFAULT NULL,p_requires_approval boolean DEFAULT true,
 p_eligible_employment_statuses text[] DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
 p_effective_from date DEFAULT CURRENT_DATE,p_effective_to date DEFAULT NULL
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_row record; v_action text;
BEGIN
 IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
 IF NOT public.rpc_check_tenant_wide_permission(p_tenant_id,'leave.types.manage') THEN
   RAISE EXCEPTION 'Tidak memiliki izin tenant-wide mengelola jenis cuti.';
 END IF;
 IF trim(COALESCE(p_code,''))='' OR trim(COALESCE(p_name,''))='' THEN RAISE EXCEPTION 'Kode dan nama jenis cuti wajib diisi.'; END IF;
 IF p_effective_to IS NOT NULL AND p_effective_to<p_effective_from THEN RAISE EXCEPTION 'Tanggal akhir tidak boleh sebelum tanggal efektif.'; END IF;
 IF p_id IS NULL THEN
   IF EXISTS(SELECT 1 FROM public.leave_types WHERE tenant_id=p_tenant_id AND upper(code)=upper(trim(p_code))) THEN
     RAISE EXCEPTION 'Kode jenis cuti % sudah digunakan pada tenant ini.',upper(trim(p_code));
   END IF;
   INSERT INTO public.leave_types(tenant_id,code,name,description,category_tier,is_paid,unit,accent_color_key,is_active,
    uses_balance,allow_half_day,requires_attachment,attachment_required_after_days,requires_approval,
    eligible_employment_statuses,effective_from,effective_to,updated_by_user_id)
   VALUES(p_tenant_id,upper(trim(p_code)),trim(p_name),COALESCE(p_description,''),p_category_tier,p_is_paid,p_unit,
    COALESCE(p_accent_color_key,'emerald'),p_is_active,p_uses_balance,p_allow_half_day,p_requires_attachment,
    p_attachment_required_after_days,p_requires_approval,p_eligible_employment_statuses,p_effective_from,p_effective_to,v_uid)
   RETURNING * INTO v_row; v_action:='LEAVE_TYPE_CREATED';
 ELSE
   UPDATE public.leave_types SET name=trim(p_name),description=COALESCE(p_description,''),category_tier=p_category_tier,
    is_paid=p_is_paid,unit=p_unit,accent_color_key=COALESCE(p_accent_color_key,accent_color_key),is_active=p_is_active,
    uses_balance=p_uses_balance,allow_half_day=p_allow_half_day,requires_attachment=p_requires_attachment,
    attachment_required_after_days=p_attachment_required_after_days,requires_approval=p_requires_approval,
    eligible_employment_statuses=p_eligible_employment_statuses,effective_from=p_effective_from,effective_to=p_effective_to,
    updated_by_user_id=v_uid,updated_at=now() WHERE id=p_id AND tenant_id=p_tenant_id RETURNING * INTO v_row;
   IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.'; END IF;
   v_action:=CASE WHEN p_is_active THEN 'LEAVE_TYPE_UPDATED' ELSE 'LEAVE_TYPE_DEACTIVATED' END;
 END IF;
 INSERT INTO public.leave_audit_logs(tenant_id,entity_type,entity_id,action,actor_user_id,actor_role,summary)
 VALUES(p_tenant_id,'LEAVE_TYPE',v_row.id,v_action,v_uid,'HR_ADMIN',v_action||': '||v_row.code||' ('||v_row.name||')');
 RETURN jsonb_build_object('leave_type',to_jsonb(v_row));
END;$function$;

CREATE OR REPLACE FUNCTION public.rpc_upsert_leave_policy(
 p_tenant_id uuid,p_leave_type_id uuid,p_policy_name text,p_source_tier text,p_source_reference text,
 p_effective_from date,p_effective_to date DEFAULT NULL,p_min_tenure_months integer DEFAULT 0,
 p_max_consecutive_days integer DEFAULT NULL,p_min_notice_days integer DEFAULT 0,
 p_include_weekends boolean DEFAULT false,p_include_public_holidays boolean DEFAULT false,
 p_allow_half_day boolean DEFAULT false,p_allow_negative_balance boolean DEFAULT false,p_reserve_on_submit boolean DEFAULT true,
 p_requires_attachment boolean DEFAULT false,p_requires_approval boolean DEFAULT true,p_allow_past_date_requests boolean DEFAULT false,
 p_max_past_days integer DEFAULT 0,p_entitlement_reference text DEFAULT NULL,p_accrual_reference text DEFAULT NULL,
 p_carry_over_reference text DEFAULT NULL,p_expiration_reference text DEFAULT NULL,
 p_legal_verification_status text DEFAULT 'NEEDS_LEGAL_CONFIGURATION'
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','pg_temp'
AS $function$
DECLARE v_uid uuid:=auth.uid(); v_next_ver integer; v_row record;
BEGIN
 IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
 IF NOT public.rpc_check_tenant_wide_permission(p_tenant_id,'leave.policy.manage') THEN
   RAISE EXCEPTION 'Tidak memiliki izin tenant-wide mengelola kebijakan cuti.';
 END IF;
 IF p_effective_to IS NOT NULL AND p_effective_to<p_effective_from THEN RAISE EXCEPTION 'Tanggal akhir tidak boleh sebelum tanggal efektif.'; END IF;
 PERFORM 1 FROM public.leave_types WHERE id=p_leave_type_id AND tenant_id=p_tenant_id;
 IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.'; END IF;
 SELECT COALESCE(MAX(version),0)+1 INTO v_next_ver FROM public.leave_policies
 WHERE tenant_id=p_tenant_id AND leave_type_id=p_leave_type_id;
 INSERT INTO public.leave_policies(tenant_id,leave_type_id,version,policy_name,source_tier,source_reference,
  effective_from,effective_to,min_tenure_months,max_consecutive_days,min_notice_days,include_weekends,
  include_public_holidays,allow_half_day,allow_negative_balance,reserve_on_submit,requires_attachment,
  requires_approval,allow_past_date_requests,max_past_days,entitlement_reference,accrual_reference,
  carry_over_reference,expiration_reference,legal_verification_status,updated_by_user_id)
 VALUES(p_tenant_id,p_leave_type_id,v_next_ver,COALESCE(NULLIF(trim(p_policy_name),''),'Kebijakan Cuti'),
  p_source_tier,p_source_reference,p_effective_from,p_effective_to,GREATEST(0,p_min_tenure_months),
  p_max_consecutive_days,GREATEST(0,p_min_notice_days),p_include_weekends,p_include_public_holidays,
  p_allow_half_day,p_allow_negative_balance,p_reserve_on_submit,p_requires_attachment,p_requires_approval,
  p_allow_past_date_requests,GREATEST(0,p_max_past_days),p_entitlement_reference,p_accrual_reference,
  p_carry_over_reference,p_expiration_reference,
  CASE WHEN p_legal_verification_status='VERIFIED' THEN 'VERIFIED' ELSE 'NEEDS_LEGAL_CONFIGURATION' END,v_uid)
 RETURNING * INTO v_row;
 INSERT INTO public.leave_audit_logs(tenant_id,entity_type,entity_id,action,actor_user_id,actor_role,summary)
 VALUES(p_tenant_id,'LEAVE_POLICY',v_row.id,'LEAVE_POLICY_VERSION_CREATED',v_uid,'HR_ADMIN',
  'Versi '||v_next_ver||' dibuat ('||v_row.legal_verification_status||')');
 RETURN jsonb_build_object('leave_policy',to_jsonb(v_row));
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

DROP POLICY IF EXISTS selfie_audit_admin_read ON public.attendance_selfie_audit_logs;
CREATE POLICY selfie_audit_admin_read ON public.attendance_selfie_audit_logs FOR SELECT TO authenticated
USING (public.rpc_check_tenant_wide_permission(tenant_id,'attendance.selfie.review')
 OR public.rpc_check_tenant_wide_permission(tenant_id,'attendance.selfie.policy.manage')
 OR public.rpc_check_tenant_wide_permission(tenant_id,'tenant.manage'));
DROP POLICY IF EXISTS geofence_audit_logs_admin_read ON public.geofence_audit_logs;
CREATE POLICY geofence_audit_logs_admin_read ON public.geofence_audit_logs FOR SELECT TO authenticated
USING (public.rpc_check_tenant_wide_permission(tenant_id,'attendance.location.manage')
 OR public.rpc_check_tenant_wide_permission(tenant_id,'tenant.manage'));
DROP POLICY IF EXISTS leave_audit_select_hr ON public.leave_audit_logs;
CREATE POLICY leave_audit_select_hr ON public.leave_audit_logs FOR SELECT TO authenticated
USING (public.rpc_check_tenant_wide_permission(tenant_id,'leave.audit.view')
 OR public.rpc_check_tenant_wide_permission(tenant_id,'leave.types.manage'));
DROP POLICY IF EXISTS leave_types_select_tenant ON public.leave_types;
CREATE POLICY leave_types_select_tenant ON public.leave_types FOR SELECT TO authenticated
USING (EXISTS(SELECT 1 FROM public.memberships m WHERE m.user_id=auth.uid() AND m.tenant_id=leave_types.tenant_id
 AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE'
 AND (m.expires_at IS NULL OR m.expires_at>now()))
 AND (is_active=true OR public.rpc_check_tenant_wide_permission(tenant_id,'leave.types.manage')));
DROP POLICY IF EXISTS ot_budgets_select_mgr ON public.overtime_budgets;
CREATE POLICY ot_budgets_select_mgr ON public.overtime_budgets FOR SELECT TO authenticated
USING (public.rpc_check_tenant_permission_v2(tenant_id,'overtime.budget.manage',branch_id,department_id,NULL)
 OR public.rpc_check_tenant_permission_v2(tenant_id,'overtime.view.team',branch_id,department_id,NULL));
