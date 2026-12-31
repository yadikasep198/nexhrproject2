-- Phase 09A-R61: tenant-wide scope is required for tenant administration RPCs.
-- has_tenant_permission validates entitlement but intentionally does not validate membership scope.
-- These operations mutate tenant-wide identity, membership, invitation, security, or localization state.
DO $migration$
DECLARE
  r record;
  v_new text;
  v_count integer := 0;
  v_targets text[] := ARRAY[
    'rpc_assign_reporting_line',
    'rpc_create_tenant_invitation',
    'rpc_manage_employee_account_link',
    'rpc_manage_tenant_membership_status',
    'rpc_revoke_membership_access',
    'rpc_decide_privileged_operation',
    'rpc_upsert_tenant_localization'
  ];
BEGIN
  FOR r IN
    SELECT p.oid, p.proname, pg_get_functiondef(p.oid) AS definition
    FROM pg_proc p
    JOIN pg_namespace n ON n.oid = p.pronamespace
    WHERE n.nspname = 'public'
      AND p.proname = ANY(v_targets)
      AND p.prosecdef = true
  LOOP
    v_new := replace(
      r.definition,
      'public.has_tenant_permission(',
      'public.rpc_check_tenant_wide_permission('
    );
    IF v_new = r.definition THEN
      RAISE EXCEPTION 'Expected legacy permission guard not found in %', r.proname;
    END IF;
    EXECUTE v_new;
    v_count := v_count + 1;
  END LOOP;

  IF v_count <> cardinality(v_targets) THEN
    RAISE EXCEPTION 'Expected to harden % RPCs, but hardened %',
      cardinality(v_targets), v_count;
  END IF;
END
$migration$;

COMMENT ON FUNCTION public.rpc_assign_reporting_line(uuid, uuid, uuid, date) IS
'Reporting-line mutation requires active tenant-wide permission; scoped membership cannot modify arbitrary employee hierarchy.';
COMMENT ON FUNCTION public.rpc_create_tenant_invitation(uuid, text, text, text, text, text, uuid, uuid, integer) IS
'Tenant invitation creation requires active tenant-wide permission; branch-specific invite delegation is not exposed by this RPC.';
COMMENT ON FUNCTION public.rpc_manage_employee_account_link(uuid, uuid, text, uuid, text) IS
'Employee account linkage is a tenant-wide identity administration operation.';
COMMENT ON FUNCTION public.rpc_manage_tenant_membership_status(uuid, uuid, text, text) IS
'Membership lifecycle mutation requires active tenant-wide permission.';
COMMENT ON FUNCTION public.rpc_revoke_membership_access(uuid, uuid, text, text) IS
'Membership access revocation requires active tenant-wide permission.';
COMMENT ON FUNCTION public.rpc_decide_privileged_operation(uuid, uuid, text, integer, text) IS
'Privileged-operation approvals require active tenant-wide security management permission.';
COMMENT ON FUNCTION public.rpc_upsert_tenant_localization(uuid, text, text, text, text, jsonb) IS
'Tenant localization changes require active tenant-wide company management permission.';
