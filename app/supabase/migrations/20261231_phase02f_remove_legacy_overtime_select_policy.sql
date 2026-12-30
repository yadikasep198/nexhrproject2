-- Remove legacy permissive SELECT policy that OR-combined with the stricter tenant/role/scope policy.
-- The surviving ot_requests_select_scoped policy validates active membership, expiry, tenant state,
-- and target branch/department/employee scope through rpc_check_tenant_permission_v2.
DROP POLICY IF EXISTS overtime_select_supervisor ON public.overtime_requests;
