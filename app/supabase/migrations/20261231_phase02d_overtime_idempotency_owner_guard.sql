CREATE OR REPLACE FUNCTION public.rpc_submit_overtime_request(
 p_tenant_id uuid,p_work_date date,p_planned_start_at timestamptz,p_planned_end_at timestamptz,
 p_overtime_type text,p_workday_type text DEFAULT 'WORKDAY',p_work_system text DEFAULT 'FIVE_DAY',
 p_reason text DEFAULT '',p_project_code text DEFAULT NULL,p_shift_id uuid DEFAULT NULL,p_idempotency_key text DEFAULT NULL
) RETURNS jsonb LANGUAGE plpgsql SECURITY DEFINER
SET search_path TO 'pg_catalog','public','auth','extensions','pg_temp'
AS $function$
DECLARE
 v_uid uuid := auth.uid(); v_membership record; v_emp record; v_existing record;
 v_est_min integer; v_levels jsonb := '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb; v_req record;
BEGIN
 IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
 IF p_idempotency_key IS NULL OR trim(p_idempotency_key) = '' THEN RAISE EXCEPTION 'idempotency_key wajib diisi.'; END IF;
 IF p_planned_end_at <= p_planned_start_at THEN RAISE EXCEPTION 'Waktu selesai lembur harus setelah waktu mulai.'; END IF;
 IF trim(COALESCE(p_reason,'')) = '' THEN RAISE EXCEPTION 'Alasan lembur wajib diisi.'; END IF;
 SELECT m.* INTO v_membership FROM public.memberships m WHERE m.user_id=v_uid AND m.tenant_id=p_tenant_id
 AND m.is_active=true AND m.lifecycle_state='ACTIVE' AND m.status='ACTIVE' AND (m.expires_at IS NULL OR m.expires_at>now()) LIMIT 1;
 IF NOT FOUND OR v_membership.employee_id IS NULL THEN RAISE EXCEPTION 'Keanggotaan tenant atau profil karyawan tidak valid.'; END IF;
 SELECT e.* INTO v_emp FROM public.employees e WHERE e.id=v_membership.employee_id AND e.tenant_id=p_tenant_id LIMIT 1;
 IF NOT FOUND THEN RAISE EXCEPTION 'Data karyawan tidak ditemukan.'; END IF;
 SELECT r.* INTO v_existing FROM public.overtime_requests r WHERE r.tenant_id=p_tenant_id AND r.idempotency_key=p_idempotency_key LIMIT 1;
 IF FOUND THEN
  IF v_existing.created_by_user_id IS DISTINCT FROM v_uid OR v_existing.employee_id IS DISTINCT FROM v_emp.id THEN RAISE EXCEPTION 'Idempotency key sudah digunakan oleh identitas lain.'; END IF;
  IF v_existing.work_date IS DISTINCT FROM p_work_date OR v_existing.planned_start_at IS DISTINCT FROM p_planned_start_at
   OR v_existing.planned_end_at IS DISTINCT FROM p_planned_end_at OR v_existing.overtime_type IS DISTINCT FROM p_overtime_type
   OR v_existing.workday_type IS DISTINCT FROM p_workday_type OR v_existing.work_system IS DISTINCT FROM p_work_system
   OR v_existing.reason IS DISTINCT FROM trim(p_reason)
   OR v_existing.project_code IS DISTINCT FROM NULLIF(trim(COALESCE(p_project_code,'')),'')
   OR v_existing.shift_id IS DISTINCT FROM p_shift_id THEN
   RAISE EXCEPTION 'Idempotency key telah digunakan untuk payload pengajuan yang berbeda.';
  END IF;
  RETURN jsonb_build_object('request',to_jsonb(v_existing),'idempotent_replay',true);
 END IF;
 v_est_min := GREATEST(1,FLOOR(EXTRACT(EPOCH FROM (p_planned_end_at-p_planned_start_at))/60)::integer);
 SELECT c.approval_levels INTO v_levels FROM public.overtime_approval_configs c WHERE c.tenant_id=p_tenant_id AND c.is_active=true
 AND (c.department_id IS NULL OR c.department_id=v_emp.department_id) AND (c.branch_id IS NULL OR c.branch_id=v_emp.branch_id)
 AND v_est_min>=c.min_minutes_threshold ORDER BY (c.department_id IS NOT NULL) DESC,(c.branch_id IS NOT NULL) DESC,c.priority DESC,c.min_minutes_threshold DESC LIMIT 1;
 IF v_levels IS NULL OR jsonb_array_length(v_levels)=0 THEN v_levels := '["SUPERVISOR","DEPARTMENT_MANAGER","HR_ADMIN"]'::jsonb; END IF;
 INSERT INTO public.overtime_requests(tenant_id,team_id,employee_id,branch_id,department_id,shift_id,work_date,duration_minutes,
 planned_start_at,planned_end_at,estimated_minutes,overtime_type,workday_type,work_system,reason,project_code,status,
 current_approval_level,required_approval_levels,idempotency_key,created_by_user_id)
 VALUES(p_tenant_id,COALESCE(v_emp.department_id,v_emp.branch_id,p_tenant_id),v_emp.id,v_emp.branch_id,v_emp.department_id,p_shift_id,
 p_work_date,v_est_min,p_planned_start_at,p_planned_end_at,v_est_min,p_overtime_type,p_workday_type,p_work_system,trim(p_reason),
 NULLIF(trim(COALESCE(p_project_code,'')),''),'PENDING_APPROVAL',1,v_levels,p_idempotency_key,v_uid)
 ON CONFLICT (tenant_id,idempotency_key) WHERE idempotency_key IS NOT NULL DO NOTHING RETURNING * INTO v_req;
 IF NOT FOUND THEN
  SELECT r.* INTO v_existing FROM public.overtime_requests r WHERE r.tenant_id=p_tenant_id AND r.idempotency_key=p_idempotency_key LIMIT 1;
  IF NOT FOUND OR v_existing.created_by_user_id IS DISTINCT FROM v_uid OR v_existing.employee_id IS DISTINCT FROM v_emp.id THEN RAISE EXCEPTION 'Idempotency key sudah digunakan oleh identitas lain.'; END IF;
  IF v_existing.work_date IS DISTINCT FROM p_work_date OR v_existing.planned_start_at IS DISTINCT FROM p_planned_start_at
   OR v_existing.planned_end_at IS DISTINCT FROM p_planned_end_at OR v_existing.overtime_type IS DISTINCT FROM p_overtime_type
   OR v_existing.workday_type IS DISTINCT FROM p_workday_type OR v_existing.work_system IS DISTINCT FROM p_work_system
   OR v_existing.reason IS DISTINCT FROM trim(p_reason)
   OR v_existing.project_code IS DISTINCT FROM NULLIF(trim(COALESCE(p_project_code,'')),'')
   OR v_existing.shift_id IS DISTINCT FROM p_shift_id THEN RAISE EXCEPTION 'Idempotency key telah digunakan untuk payload pengajuan yang berbeda.'; END IF;
  RETURN jsonb_build_object('request',to_jsonb(v_existing),'idempotent_replay',true);
 END IF;
 INSERT INTO public.overtime_approval_history(tenant_id,overtime_request_id,level_no,approver_user_id,approver_role,decision,previous_status,new_status,comment)
 VALUES(p_tenant_id,v_req.id,1,v_uid,'EMPLOYEE','SUBMITTED','DRAFT','PENDING_APPROVAL',trim(p_reason));
 INSERT INTO public.overtime_audit_logs(tenant_id,overtime_request_id,action,actor_user_id,actor_role,summary)
 VALUES(p_tenant_id,v_req.id,'OVERTIME_SUBMITTED',v_uid,'EMPLOYEE','Pengajuan lembur diajukan untuk '||p_work_date::text||' ('||v_est_min||' menit).');
 INSERT INTO public.notifications(tenant_id,recipient_employee_id,category,title,body,target_type,target_ref_id)
 VALUES(p_tenant_id,v_emp.id,'ATTENDANCE','Pengajuan Lembur Terkirim','Pengajuan lembur pada '||p_work_date::text||' menunggu persetujuan level 1.','ATTENDANCE_OVERVIEW',v_req.id::text);
 RETURN jsonb_build_object('request',to_jsonb(v_req),'idempotent_replay',false);
END;
$function$;
REVOKE ALL ON FUNCTION public.rpc_submit_overtime_request(uuid,date,timestamptz,timestamptz,text,text,text,text,text,uuid,text) FROM PUBLIC,anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_overtime_request(uuid,date,timestamptz,timestamptz,text,text,text,text,text,uuid,text) TO authenticated;