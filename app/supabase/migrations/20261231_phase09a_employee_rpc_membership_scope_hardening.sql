-- Phase 09A-R62: enforce membership scope for employee-targeted RPCs.
-- Keep tenant-wide permission alternatives, but require scope on both sides of transfers.

CREATE OR REPLACE FUNCTION public.rpc_transfer_employee_assignment(
  p_tenant_id uuid, p_employee_id uuid, p_branch_id uuid, p_department_id uuid,
  p_division_id uuid, p_position_id uuid, p_job_level_id uuid, p_manager_employee_id uuid,
  p_work_schedule_code text, p_change_type text, p_effective_from date, p_reason text
)
RETURNS public.employee_org_assignments
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_row public.employee_org_assignments%ROWTYPE;
  v_employee public.employees%ROWTYPE;
BEGIN
  IF auth.uid() IS NULL OR (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Authenticated tenant context required';
  END IF;

  SELECT * INTO v_employee
  FROM public.employees
  WHERE id = p_employee_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Employee not found in tenant';
  END IF;

  IF NOT (
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.update',
       v_employee.branch_id, v_employee.department_id, p_employee_id)
     AND public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.update',
       p_branch_id, p_department_id, p_employee_id))
    OR
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.org.manage',
       v_employee.branch_id, v_employee.department_id, p_employee_id)
     AND public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.org.manage',
       p_branch_id, p_department_id, p_employee_id))
    OR
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.process.approve',
       v_employee.branch_id, v_employee.department_id, p_employee_id)
     AND public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.process.approve',
       p_branch_id, p_department_id, p_employee_id))
  ) THEN
    RAISE EXCEPTION 'Insufficient permission or membership scope for employee transfer';
  END IF;

  IF char_length(trim(COALESCE(p_reason, ''))) < 3 THEN
    RAISE EXCEPTION 'Transfer reason is required';
  END IF;

  IF COALESCE(p_effective_from, CURRENT_DATE) <= CURRENT_DATE THEN
    UPDATE public.employee_org_assignments
    SET is_current = FALSE, effective_to = COALESCE(p_effective_from, CURRENT_DATE)
    WHERE tenant_id = p_tenant_id AND employee_id = p_employee_id AND is_current = TRUE;

    INSERT INTO public.employee_org_assignments (
      tenant_id, employee_id, branch_id, department_id, division_id, position_id,
      job_level_id, manager_employee_id, work_schedule_code, change_type,
      effective_from, is_current, reason, requested_by_user_id, approved_by_user_id, approved_at
    ) VALUES (
      p_tenant_id, p_employee_id, p_branch_id, p_department_id, p_division_id, p_position_id,
      p_job_level_id, p_manager_employee_id, p_work_schedule_code, p_change_type,
      COALESCE(p_effective_from, CURRENT_DATE), TRUE, trim(p_reason), auth.uid(), auth.uid(), now()
    ) RETURNING * INTO v_row;

    UPDATE public.employees
    SET branch_id = p_branch_id, department_id = p_department_id, division_id = p_division_id,
        position_id = p_position_id, job_level_id = p_job_level_id,
        manager_employee_id = p_manager_employee_id, work_schedule_code = p_work_schedule_code,
        updated_at = now()
    WHERE id = p_employee_id AND tenant_id = p_tenant_id;
  ELSE
    INSERT INTO public.employee_org_assignments (
      tenant_id, employee_id, branch_id, department_id, division_id, position_id,
      job_level_id, manager_employee_id, work_schedule_code, change_type,
      effective_from, is_current, reason, requested_by_user_id, approved_by_user_id, approved_at
    ) VALUES (
      p_tenant_id, p_employee_id, p_branch_id, p_department_id, p_division_id, p_position_id,
      p_job_level_id, p_manager_employee_id, p_work_schedule_code, p_change_type,
      p_effective_from, FALSE, trim(p_reason), auth.uid(), auth.uid(), now()
    ) RETURNING * INTO v_row;
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, auth.uid(), 'EMPLOYEE_TRANSFER_' || p_change_type, 'employees', p_employee_id,
    jsonb_build_object('effective_from', COALESCE(p_effective_from, CURRENT_DATE),
      'branch_id', p_branch_id, 'department_id', p_department_id, 'reason', trim(p_reason)));

  RETURN v_row;
END;
$function$;

CREATE OR REPLACE FUNCTION public.rpc_transition_employee_lifecycle(
  p_tenant_id uuid, p_employee_id uuid, p_next_state text, p_effective_date date, p_reason text
)
RETURNS public.employees
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_emp public.employees%ROWTYPE;
  v_prev_state text;
  v_allowed boolean := false;
BEGIN
  IF auth.uid() IS NULL OR (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Authenticated tenant context required';
  END IF;

  SELECT * INTO v_emp
  FROM public.employees
  WHERE id = p_employee_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Employee not found in tenant';
  END IF;

  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.update',
      v_emp.branch_id, v_emp.department_id, p_employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.process.approve',
      v_emp.branch_id, v_emp.department_id, p_employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.offboarding.approve',
      v_emp.branch_id, v_emp.department_id, p_employee_id)
  ) THEN
    RAISE EXCEPTION 'Insufficient permission or membership scope for lifecycle transition';
  END IF;

  IF char_length(trim(COALESCE(p_reason, ''))) < 3 THEN
    RAISE EXCEPTION 'Lifecycle transition reason is required (min 3 chars)';
  END IF;

  v_prev_state := v_emp.lifecycle_state;
  v_allowed := CASE v_prev_state
    WHEN 'DRAFT' THEN p_next_state IN ('PENDING_REVIEW', 'ARCHIVED')
    WHEN 'PENDING_REVIEW' THEN p_next_state IN ('APPROVED', 'DRAFT', 'ARCHIVED')
    WHEN 'APPROVED' THEN p_next_state IN ('ACTIVE', 'ARCHIVED')
    WHEN 'ACTIVE' THEN p_next_state IN ('ON_LEAVE', 'SUSPENDED', 'RESIGNATION_SUBMITTED', 'TERMINATED')
    WHEN 'ON_LEAVE' THEN p_next_state IN ('ACTIVE', 'RESIGNATION_SUBMITTED', 'TERMINATED')
    WHEN 'SUSPENDED' THEN p_next_state IN ('ACTIVE', 'TERMINATED')
    WHEN 'RESIGNATION_SUBMITTED' THEN p_next_state IN ('NOTICE_PERIOD', 'ACTIVE', 'RESIGNED')
    WHEN 'NOTICE_PERIOD' THEN p_next_state IN ('RESIGNED', 'ACTIVE')
    WHEN 'RESIGNED' THEN p_next_state IN ('ARCHIVED')
    WHEN 'TERMINATED' THEN p_next_state IN ('ARCHIVED')
    ELSE FALSE
  END;

  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Invalid lifecycle transition: % -> %', v_prev_state, p_next_state;
  END IF;

  UPDATE public.employees
  SET lifecycle_state = p_next_state,
      is_active = (p_next_state IN ('ACTIVE', 'ON_LEAVE', 'RESIGNATION_SUBMITTED', 'NOTICE_PERIOD')),
      resignation_date = CASE WHEN p_next_state = 'RESIGNED' THEN COALESCE(p_effective_date, CURRENT_DATE) ELSE resignation_date END,
      termination_date = CASE WHEN p_next_state = 'TERMINATED' THEN COALESCE(p_effective_date, CURRENT_DATE) ELSE termination_date END,
      archived_at = CASE WHEN p_next_state = 'ARCHIVED' THEN now() ELSE archived_at END,
      updated_at = now()
  WHERE id = v_emp.id AND tenant_id = p_tenant_id
  RETURNING * INTO v_emp;

  INSERT INTO public.employee_lifecycle_events (
    tenant_id, employee_id, from_state, to_state, effective_date, reason, actor_user_id
  ) VALUES (
    p_tenant_id, p_employee_id, v_prev_state, p_next_state,
    COALESCE(p_effective_date, CURRENT_DATE), trim(p_reason), auth.uid()
  );

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (p_tenant_id, auth.uid(), 'EMPLOYEE_LIFECYCLE_' || p_next_state, 'employees', p_employee_id,
    jsonb_build_object('effective_date', p_effective_date, 'reason', p_reason));

  RETURN v_emp;
END;
$function$;

CREATE OR REPLACE FUNCTION public.rpc_request_employee_document_access(
  p_tenant_id uuid, p_document_id uuid, p_access_action text
)
RETURNS text
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_doc public.employee_documents%ROWTYPE;
  v_owner public.employees%ROWTYPE;
  v_is_owner boolean := false;
  v_is_public_unowned boolean := false;
BEGIN
  IF auth.uid() IS NULL OR (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Authenticated tenant context required';
  END IF;

  SELECT * INTO v_doc
  FROM public.employee_documents
  WHERE id = p_document_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Document not found';
  END IF;

  IF v_doc.owner_employee_id IS NOT NULL THEN
    SELECT * INTO v_owner
    FROM public.employees
    WHERE id = v_doc.owner_employee_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Document owner is not valid in tenant';
    END IF;

    v_is_owner := v_owner.auth_user_id = auth.uid()
      OR EXISTS (
        SELECT 1 FROM public.memberships m
        WHERE m.tenant_id = p_tenant_id
          AND m.user_id = auth.uid()
          AND m.employee_id = v_doc.owner_employee_id
          AND m.is_active = true
          AND m.lifecycle_state = 'ACTIVE'
          AND m.status = 'ACTIVE'
          AND (m.expires_at IS NULL OR m.expires_at > now())
      );
  ELSE
    v_is_public_unowned := v_doc.is_private = false;
  END IF;

  IF NOT (
    v_is_owner
    OR v_is_public_unowned
    OR (
      v_doc.owner_employee_id IS NOT NULL
      AND public.rpc_check_tenant_permission_v2(
        p_tenant_id, 'hr.document.download',
        v_owner.branch_id, v_owner.department_id, v_doc.owner_employee_id
      )
    )
  ) THEN
    RAISE EXCEPTION 'Unauthorized private document access or membership scope';
  END IF;

  IF v_doc.storage_path LIKE 'http%' OR v_doc.storage_path LIKE '%/public/%' THEN
    RAISE EXCEPTION 'Public URL forbidden for employee documents';
  END IF;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    p_tenant_id, auth.uid(), 'EMPLOYEE_DOCUMENT_' || upper(COALESCE(p_access_action, 'DOWNLOAD')),
    'employee_documents', p_document_id,
    jsonb_build_object('storage_bucket', v_doc.storage_bucket, 'storage_path', v_doc.storage_path)
  );

  RETURN v_doc.storage_bucket || '/' || v_doc.storage_path;
END;
$function$;

COMMENT ON FUNCTION public.rpc_transfer_employee_assignment(uuid,uuid,uuid,uuid,uuid,uuid,uuid,uuid,text,text,date,text) IS
'Employee transfer requires an active permission and membership scope covering both the current and destination organization assignment.';
COMMENT ON FUNCTION public.rpc_transition_employee_lifecycle(uuid,uuid,text,date,text) IS
'Employee lifecycle changes require an active permission and scope over the target employee.';
COMMENT ON FUNCTION public.rpc_request_employee_document_access(uuid,uuid,text) IS
'Employee document access is limited to the owner, non-private unowned documents, or authorized members whose scope covers the document owner.';
