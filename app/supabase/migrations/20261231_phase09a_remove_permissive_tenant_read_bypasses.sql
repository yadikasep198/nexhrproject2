-- Phase 09A security follow-up: remove permissive tenant-wide SELECT policies that bypass
-- feature permissions and row scopes on sensitive AI telemetry and organization records.

DROP POLICY IF EXISTS ai_safety_tenant_select ON public.ai_safety_events;
DROP POLICY IF EXISTS ai_tool_logs_tenant_select ON public.ai_tool_execution_logs;
DROP POLICY IF EXISTS ai_usage_tenant_select ON public.ai_usage_logs;
DROP POLICY IF EXISTS tenant_read_departments ON public.departments;
DROP POLICY IF EXISTS tenant_read_positions ON public.positions;

-- Keep AI telemetry tenant-bound and require the relevant tenant-wide permission.
-- Actors may still inspect their own tool/usage events within the active JWT tenant.
DROP POLICY IF EXISTS ai_safety_scoped_select ON public.ai_safety_events;
CREATE POLICY ai_safety_scoped_select
ON public.ai_safety_events
FOR SELECT
TO authenticated
USING (
  tenant_id = ((SELECT auth.jwt()) ->> 'tenant_id')::uuid
  AND public.rpc_check_tenant_wide_permission(tenant_id, 'copilot.safety.view')
);

DROP POLICY IF EXISTS ai_tool_logs_scoped_select ON public.ai_tool_execution_logs;
CREATE POLICY ai_tool_logs_scoped_select
ON public.ai_tool_execution_logs
FOR SELECT
TO authenticated
USING (
  tenant_id = ((SELECT auth.jwt()) ->> 'tenant_id')::uuid
  AND (
    actor_user_id = (SELECT auth.uid())
    OR public.rpc_check_tenant_wide_permission(tenant_id, 'copilot.governance.view')
  )
);

DROP POLICY IF EXISTS ai_usage_scoped_select ON public.ai_usage_logs;
CREATE POLICY ai_usage_scoped_select
ON public.ai_usage_logs
FOR SELECT
TO authenticated
USING (
  tenant_id = ((SELECT auth.jwt()) ->> 'tenant_id')::uuid
  AND (
    actor_user_id = (SELECT auth.uid())
    OR public.rpc_check_tenant_wide_permission(tenant_id, 'copilot.usage.view')
  )
);

COMMENT ON POLICY ai_safety_scoped_select ON public.ai_safety_events IS
  'Tenant-bound AI safety telemetry requires tenant-wide copilot.safety.view.';
COMMENT ON POLICY ai_tool_logs_scoped_select ON public.ai_tool_execution_logs IS
  'Tenant-bound tool logs are visible to their actor or tenant-wide governance viewers.';
COMMENT ON POLICY ai_usage_scoped_select ON public.ai_usage_logs IS
  'Tenant-bound usage logs are visible to their actor or tenant-wide usage viewers.';
COMMENT ON POLICY departments_select_scoped ON public.departments IS
  'Department rows require department.view and a matching membership scope.';
COMMENT ON POLICY positions_select_scoped ON public.positions IS
  'Position rows require department.structure.view and a matching department scope.';
