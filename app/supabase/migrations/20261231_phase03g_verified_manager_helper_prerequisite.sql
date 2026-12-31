-- Phase 03G prerequisite used by performance assessment and manager visibility RPCs.
-- Keep this helper tenant-bound and fail closed when either employee identity is absent.
CREATE OR REPLACE FUNCTION public.fn_perf_is_verified_manager(
  p_tenant_id uuid,
  p_manager_emp_id uuid,
  p_target_emp_id uuid
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $function$
  SELECT p_manager_emp_id IS NOT NULL
    AND p_target_emp_id IS NOT NULL
    AND p_manager_emp_id <> p_target_emp_id
    AND (
      EXISTS (
        SELECT 1 FROM public.reporting_lines rl
        WHERE rl.tenant_id = p_tenant_id AND rl.employee_id = p_target_emp_id
          AND rl.manager_employee_id = p_manager_emp_id AND rl.is_active = true
      )
      OR EXISTS (
        SELECT 1 FROM public.employees e
        WHERE e.tenant_id = p_tenant_id AND e.id = p_target_emp_id
          AND e.manager_employee_id = p_manager_emp_id
      )
      OR EXISTS (
        SELECT 1 FROM public.employee_org_assignments oa
        WHERE oa.tenant_id = p_tenant_id AND oa.employee_id = p_target_emp_id
          AND oa.is_current = true AND oa.manager_employee_id = p_manager_emp_id
      )
      OR EXISTS (
        SELECT 1 FROM public.employees emp
        JOIN public.departments d ON d.id = emp.department_id AND d.tenant_id = emp.tenant_id
        WHERE emp.tenant_id = p_tenant_id AND emp.id = p_target_emp_id
          AND d.head_employee_id = p_manager_emp_id
      )
    );
$function$;

REVOKE ALL ON FUNCTION public.fn_perf_is_verified_manager(uuid, uuid, uuid)
  FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.fn_perf_is_verified_manager(uuid, uuid, uuid)
  TO authenticated, service_role;
