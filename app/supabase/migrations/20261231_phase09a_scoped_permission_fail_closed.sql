-- Phase 09A-R15 / IAM: fail closed when scoped authorization is called without its target.
-- The previous NULL-target branches allowed BRANCH, DEPARTMENT, OWN_RECORDS and TEAM
-- memberships to pass authorization checks for tenant-wide operations.

CREATE OR REPLACE FUNCTION public.rpc_check_tenant_permission_v2(
  p_tenant_id uuid,
  p_permission_code text,
  p_target_branch_id uuid DEFAULT NULL::uuid,
  p_target_department_id uuid DEFAULT NULL::uuid,
  p_target_employee_id uuid DEFAULT NULL::uuid
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'pg_temp'
AS $function$
  SELECT auth.uid() IS NOT NULL
     AND (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'client_surface', 'ANDROID') <> 'WEB_SUPER_ADMIN'
     AND NOT public.is_platform_super_admin()
     AND EXISTS (
       SELECT 1
       FROM public.memberships m
       JOIN public.tenants t ON t.id = m.tenant_id
       JOIN public.roles r ON r.id = m.role_id
       JOIN public.role_permissions rp
         ON rp.role_id = m.role_id AND rp.tenant_id = m.tenant_id
       WHERE m.tenant_id = p_tenant_id
         AND m.user_id = auth.uid()
         AND m.is_active = true
         AND m.lifecycle_state = 'ACTIVE'
         AND m.status = 'ACTIVE'
         AND (m.expires_at IS NULL OR m.expires_at > now())
         AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
         AND r.is_active = true
         AND r.code <> 'PLATFORM_SUPER_ADMIN'
         AND rp.permission_code = p_permission_code
         AND (
           m.scope_type IN ('TENANT', 'PLATFORM')
           OR (
             m.scope_type = 'OWN_RECORDS'
             AND p_target_employee_id IS NOT NULL
             AND p_target_employee_id = m.employee_id
           )
           OR (
             m.scope_type = 'BRANCH'
             AND p_target_branch_id IS NOT NULL
             AND EXISTS (
               SELECT 1 FROM public.membership_scopes ms
               WHERE ms.membership_id = m.id
                 AND ms.scope_type = 'BRANCH'
                 AND ms.scope_ref_id = p_target_branch_id
             )
           )
           OR (
             m.scope_type = 'DEPARTMENT'
             AND p_target_department_id IS NOT NULL
             AND EXISTS (
               SELECT 1 FROM public.membership_scopes ms
               WHERE ms.membership_id = m.id
                 AND ms.scope_type = 'DEPARTMENT'
                 AND ms.scope_ref_id = p_target_department_id
             )
           )
           OR (
             m.scope_type IN ('TEAM', 'ASSIGNED_EMPLOYEES')
             AND p_target_employee_id IS NOT NULL
             AND (
               p_target_employee_id = m.employee_id
               OR EXISTS (
                 SELECT 1 FROM public.membership_scopes ms
                 WHERE ms.membership_id = m.id
                   AND ms.scope_type IN ('DIRECT_TEAM', 'REPORTING_LINE')
                   AND ms.scope_ref_id = p_target_employee_id
               )
             )
           )
         )
     );
$function$;

COMMENT ON FUNCTION public.rpc_check_tenant_permission_v2(uuid,text,uuid,uuid,uuid) IS
'Fail-closed scoped authorization. Non-tenant scopes require an explicit matching target; NULL targets never grant scoped access.';
