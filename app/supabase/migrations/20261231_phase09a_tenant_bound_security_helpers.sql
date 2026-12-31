-- Phase 09A: tenant-bound scope and entitlement helper hardening.
-- These helpers are callable by authenticated users; never allow arbitrary tenant probes.

CREATE OR REPLACE FUNCTION public.has_department_scope(p_tenant_id uuid, p_department_id uuid)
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
        AND ms.scope_type = 'DEPARTMENT'
        AND ms.scope_ref_id = p_department_id
    );
$function$;

CREATE OR REPLACE FUNCTION public.has_hr_scope(p_tenant_id uuid, p_branch_id uuid, p_department_id uuid)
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
      LEFT JOIN public.membership_scopes ms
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
        AND (
          ms.scope_type = 'TENANT'
          OR ms.scope_type = 'COMPANY'
          OR (ms.scope_type = 'BRANCH' AND ms.scope_ref_id = p_branch_id)
          OR (ms.scope_type = 'DEPARTMENT' AND ms.scope_ref_id = p_department_id)
        )
    );
$function$;

CREATE OR REPLACE FUNCTION public.has_module_entitlement(p_tenant_id uuid, p_module_code text)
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
      JOIN public.subscriptions s ON s.tenant_id = m.tenant_id
      JOIN public.subscription_entitlements e ON e.subscription_id = s.id
      WHERE m.tenant_id = p_tenant_id
        AND m.user_id = auth.uid()
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')
        AND r.is_active = true
        AND r.code <> 'PLATFORM_SUPER_ADMIN'
        AND s.status IN ('TRIAL', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'PAYMENT_RETRY', 'GRACE_PERIOD', 'CANCEL_AT_PERIOD_END')
        AND e.module_code = p_module_code
        AND e.is_entitled = true
    );
$function$;
