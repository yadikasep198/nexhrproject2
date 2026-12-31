-- Phase 09A: resolve only fully active, non-expired memberships and active roles.
-- Forward-only hardening; keep the existing RPC contract and authenticated-only grant.
CREATE OR REPLACE FUNCTION public.rpc_resolve_unified_auth_context(
  p_requested_tenant_id uuid DEFAULT NULL,
  p_client_surface text DEFAULT 'ANDROID'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_is_super_admin boolean := false;
  v_memberships jsonb;
  v_active_tenant uuid;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;

  SELECT EXISTS (
    SELECT 1 FROM public.platform_super_admins p
    WHERE p.user_id = v_actor AND p.is_active = true AND p.revoked_at IS NULL
  ) INTO v_is_super_admin;

  IF v_is_super_admin AND p_client_surface <> 'WEB_SUPER_ADMIN' THEN
    INSERT INTO public.auth_security_audit_logs (
      tenant_id, actor_user_id, client_surface, event_type, outcome, summary
    )
    VALUES (
      NULL, v_actor, p_client_surface, 'PLATFORM_ADMIN_BOUNDARY_BLOCKED', 'DENIED',
      'Platform Super Admin ditolak pada client surface non-web'
    );
    RAISE EXCEPTION 'Platform Super Admin access is restricted strictly to the web portal';
  END IF;

  IF v_is_super_admin THEN
    RETURN jsonb_build_object(
      'user_id', v_actor,
      'identity_kind', 'PLATFORM_SUPER_ADMIN',
      'client_surface', p_client_surface,
      'active_tenant_id', NULL,
      'memberships', '[]'::jsonb
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'membership_id', m.id,
    'tenant_id', m.tenant_id,
    'tenant_name', t.display_name,
    'tenant_status', t.status,
    'role_code', r.code,
    'scope_type', m.scope_type,
    'employee_id', m.employee_id,
    'lifecycle_state', m.lifecycle_state,
    'permission_epoch', m.permission_epoch,
    'permission_codes', COALESCE((
      SELECT jsonb_agg(rp.permission_code ORDER BY rp.permission_code)
      FROM public.role_permissions rp
      WHERE rp.tenant_id = m.tenant_id
        AND rp.role_id = m.role_id
    ), '[]'::jsonb)
  ) ORDER BY m.created_at), '[]'::jsonb)
  INTO v_memberships
  FROM public.memberships m
  JOIN public.tenants t ON t.id = m.tenant_id
  JOIN public.roles r ON r.id = m.role_id
  WHERE m.user_id = v_actor
    AND m.is_active = true
    AND m.status = 'ACTIVE'
    AND m.lifecycle_state = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
    AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
    AND r.is_active = true
    AND r.code <> 'PLATFORM_SUPER_ADMIN';

  IF p_requested_tenant_id IS NOT NULL THEN
    IF NOT EXISTS (
      SELECT 1 FROM public.memberships m
      JOIN public.tenants t ON t.id = m.tenant_id
      JOIN public.roles r ON r.id = m.role_id
      WHERE m.user_id = v_actor
        AND m.tenant_id = p_requested_tenant_id
        AND m.is_active = true
        AND m.status = 'ACTIVE'
        AND m.lifecycle_state = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
        AND r.is_active = true
        AND r.code <> 'PLATFORM_SUPER_ADMIN'
    ) THEN
      RAISE EXCEPTION 'Requested tenant membership is missing, suspended, expired, or revoked';
    END IF;
    v_active_tenant := p_requested_tenant_id;
  ELSE
    SELECT m.tenant_id INTO v_active_tenant
    FROM public.memberships m
    JOIN public.tenants t ON t.id = m.tenant_id
    JOIN public.roles r ON r.id = m.role_id
    WHERE m.user_id = v_actor
      AND m.is_active = true
      AND m.status = 'ACTIVE'
      AND m.lifecycle_state = 'ACTIVE'
      AND (m.expires_at IS NULL OR m.expires_at > now())
      AND t.status NOT IN ('SUSPENDED', 'CLOSED', 'ARCHIVED')
      AND r.is_active = true
      AND r.code <> 'PLATFORM_SUPER_ADMIN'
    ORDER BY m.created_at
    LIMIT 1;
  END IF;

  RETURN jsonb_build_object(
    'user_id', v_actor,
    'identity_kind', 'TENANT_USER',
    'client_surface', p_client_surface,
    'active_tenant_id', v_active_tenant,
    'memberships', v_memberships
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_resolve_unified_auth_context(uuid, text) TO authenticated;
