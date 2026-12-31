-- Phase 09A: complete active-membership and tenant-bound authorization checks.
CREATE OR REPLACE FUNCTION public.has_tenant_permission(p_tenant_id uuid, p_permission text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
  SELECT auth.uid() IS NOT NULL
    AND (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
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
        AND t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')
        AND r.is_active = true
        AND r.code <> 'PLATFORM_SUPER_ADMIN'
        AND rp.permission_code = p_permission
    );
$function$;

CREATE OR REPLACE FUNCTION public.has_permission(p_tenant_id uuid, p_permission text)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
  SELECT auth.uid() IS NOT NULL
    AND (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(p_tenant_id, p_permission);
$function$;

CREATE OR REPLACE FUNCTION public.has_team_scope(p_tenant_id uuid, p_team_id uuid)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
  SELECT auth.uid() IS NOT NULL
    AND (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND EXISTS (
      SELECT 1
      FROM public.memberships m
      JOIN public.tenants t ON t.id = m.tenant_id
      JOIN public.roles r ON r.id = m.role_id
      JOIN public.membership_scopes ms
        ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
      WHERE m.tenant_id = p_tenant_id
        AND m.user_id = auth.uid()
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')
        AND r.is_active = true
        AND r.code <> 'PLATFORM_SUPER_ADMIN'
        AND ms.scope_type IN ('DIRECT_TEAM', 'REPORTING_LINE', 'COMPANY')
        AND (ms.scope_type = 'COMPANY' OR ms.scope_ref_id = p_team_id)
    );
$function$;
