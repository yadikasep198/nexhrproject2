-- Phase 09A-R21: bind attendance, overtime and review RPC authorization to persisted target rows.
DO $migration$
DECLARE v_oid oid; v_def text; v_new text;
BEGIN
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_get_attendance_detail' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', (SELECT e.branch_id FROM public.employees e WHERE e.id=v_rec.employee_id AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=v_rec.employee_id AND e.tenant_id=p_tenant_id), v_rec.employee_id)');
 IF v_new=v_def THEN RAISE EXCEPTION 'attendance detail'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_get_attendance_summary' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', (SELECT e.branch_id FROM public.employees e WHERE e.id=v_target_emp AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=v_target_emp AND e.tenant_id=p_tenant_id), v_target_emp)');
 IF v_new=v_def THEN RAISE EXCEPTION 'attendance summary'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_get_employee_attendance' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', (SELECT e.branch_id FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=p_employee_id AND e.tenant_id=p_tenant_id), p_employee_id)');
 IF v_new=v_def THEN RAISE EXCEPTION 'employee attendance'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_export_overtime_to_payroll' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''overtime.payroll.export'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''overtime.payroll.export'')');
 IF v_new=v_def THEN RAISE EXCEPTION 'overtime export'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_get_team_attendance' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.read.team'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.read.team'')');
 IF v_new=v_def THEN RAISE EXCEPTION 'team attendance'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_list_geofence_fraud_events' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.location.manage'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.location.manage'')');
 v_new:=replace(v_new,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.location.view_sensitive'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.location.view_sensitive'')');
 IF v_new=v_def THEN RAISE EXCEPTION 'geofence fraud list'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_mark_selfie_deleted' ORDER BY p.oid LIMIT 1;
 v_new:=regexp_replace(v_def,'BEGIN[[:space:]]+IF NOT \(','BEGIN
 SELECT * INTO v_ev FROM public.attendance_selfie_evidence WHERE id=p_evidence_id AND tenant_id=p_tenant_id FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION ''Bukti selfie tidak ditemukan.''; END IF;
 IF NOT (');
 v_new:=replace(v_new,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.selfie.delete'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.selfie.delete'', (SELECT e.branch_id FROM public.employees e WHERE e.id=v_ev.employee_id AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=v_ev.employee_id AND e.tenant_id=p_tenant_id), v_ev.employee_id)');
 v_new:=regexp_replace(v_new,'[[:space:]]+SELECT \* INTO v_ev[[:space:]]+FROM public\.attendance_selfie_evidence[[:space:]]+WHERE id = p_evidence_id AND tenant_id = p_tenant_id[[:space:]]+FOR UPDATE;[[:space:]]+IF NOT FOUND THEN[[:space:]]+RAISE EXCEPTION ''Bukti selfie tidak ditemukan\.'';[[:space:]]+END IF;','', 'i');
 IF v_new=v_def THEN RAISE EXCEPTION 'selfie delete'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_review_geofence_fraud_event' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.location.manage'', NULL, NULL, NULL) THEN',
 'SELECT * INTO v_row FROM public.geofence_fraud_events WHERE id=p_fraud_event_id AND tenant_id=p_tenant_id FOR UPDATE; IF NOT FOUND THEN RAISE EXCEPTION ''Peristiwa risiko tidak ditemukan pada tenant ini.''; END IF; IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.location.manage'', (SELECT e.branch_id FROM public.employees e WHERE e.id=v_row.employee_id AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=v_row.employee_id AND e.tenant_id=p_tenant_id), v_row.employee_id) THEN');
 IF v_new=v_def THEN RAISE EXCEPTION 'fraud review'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_review_location_event' ORDER BY p.oid LIMIT 1;
 v_new:=regexp_replace(v_def,'IF NOT \([[:space:]]*public\.rpc_check_tenant_permission_v2\(p_tenant_id, ''attendance\.location\.manage'', NULL, NULL, NULL\)[[:space:]]*OR public\.rpc_check_tenant_wide_permission\(p_tenant_id, ''tenant\.manage''\)[[:space:]]*\) THEN',
 'SELECT * INTO v_row FROM public.attendance_location_events WHERE id=p_event_id AND tenant_id=p_tenant_id AND review_status=''PENDING_REVIEW'' FOR UPDATE;
 IF NOT FOUND THEN RAISE EXCEPTION ''Peristiwa lokasi tidak ditemukan dalam status PENDING_REVIEW pada tenant ini.''; END IF;
 IF NOT (public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.location.manage'', (SELECT e.branch_id FROM public.employees e WHERE e.id=v_row.employee_id AND e.tenant_id=p_tenant_id), (SELECT e.department_id FROM public.employees e WHERE e.id=v_row.employee_id AND e.tenant_id=p_tenant_id), v_row.employee_id) OR public.rpc_check_tenant_wide_permission(p_tenant_id, ''tenant.manage'')) THEN');
 IF v_new=v_def THEN RAISE EXCEPTION 'location review'; END IF; EXECUTE v_new;
 SELECT p.oid,pg_get_functiondef(p.oid) INTO v_oid,v_def FROM pg_proc p JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public' AND p.proname='rpc_list_schedule_history' ORDER BY p.oid LIMIT 1;
 v_new:=replace(v_def,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.schedule.assign'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.schedule.assign'')');
 v_new:=replace(v_new,'public.rpc_check_tenant_permission_v2(p_tenant_id, ''attendance.schedule.view_team'', NULL, NULL, NULL)',
 'public.rpc_check_tenant_wide_permission(p_tenant_id, ''attendance.schedule.view_team'')');
 IF v_new=v_def THEN RAISE EXCEPTION 'schedule history'; END IF; EXECUTE v_new;
END$migration$;
