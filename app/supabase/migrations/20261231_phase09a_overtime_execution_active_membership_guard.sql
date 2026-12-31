-- Phase 09A-R30: require a live membership for employee self-service overtime execution.
-- JWT tenant binding alone is insufficient after membership revocation or expiry.
DO $migration$
DECLARE
  v_oid oid;
  v_def text;
  v_new text;
BEGIN
  SELECT p.oid, pg_get_functiondef(p.oid)
    INTO v_oid, v_def
  FROM pg_proc p
  JOIN pg_namespace n ON n.oid = p.pronamespace
  WHERE n.nspname = 'public'
    AND p.proname = 'rpc_record_overtime_execution'
    AND pg_get_function_identity_arguments(p.oid) LIKE 'p_tenant_id uuid, p_request_id uuid%'
    AND p.prokind = 'f';

  IF v_oid IS NULL THEN RAISE EXCEPTION 'rpc_record_overtime_execution not found'; END IF;
  IF position('m.revoked_at IS NULL' IN v_def) > 0
     AND position('m.employee_id = v_req.employee_id' IN v_def) > 0 THEN RETURN; END IF;

  v_new := regexp_replace(
    v_def,
    'IF NOT \(FOUND AND v_emp\.auth_user_id = v_uid\) AND NOT public\.rpc_check_tenant_permission_v2\([[:space:]]*p_tenant_id, ''overtime\.verify'', v_req\.branch_id, v_req\.department_id, v_req\.employee_id[[:space:]]*\) THEN',
    E'IF NOT (\n    (FOUND AND v_emp.auth_user_id = v_uid AND EXISTS (\n      SELECT 1 FROM public.memberships m\n      JOIN public.tenants t ON t.id = m.tenant_id\n      JOIN public.roles r ON r.id = m.role_id\n      WHERE m.tenant_id = p_tenant_id AND m.user_id = v_uid\n        AND m.employee_id = v_req.employee_id\n        AND m.is_active = true AND m.lifecycle_state = ''ACTIVE'' AND m.status = ''ACTIVE''\n        AND m.revoked_at IS NULL AND (m.expires_at IS NULL OR m.expires_at > now())\n        AND t.status NOT IN (''SUSPENDED'', ''CLOSED'', ''ARCHIVED'') AND r.is_active = true\n    ))\n    OR public.rpc_check_tenant_permission_v2(\n      p_tenant_id, ''overtime.verify'', v_req.branch_id, v_req.department_id, v_req.employee_id\n    )\n  ) THEN',
    ''
  );

  IF v_new = v_def THEN RAISE EXCEPTION 'Could not replace overtime self-service authorization guard'; END IF;
  EXECUTE v_new;
  COMMENT ON FUNCTION public.rpc_record_overtime_execution(uuid, uuid, text, uuid, uuid, integer, integer)
    IS 'Requires active JWT tenant binding and an active, unexpired, non-revoked employee membership for self-service; reviewer path requires scoped overtime.verify permission.';
END
$migration$;
