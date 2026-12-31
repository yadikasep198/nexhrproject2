-- Phase 09A: global regulatory references still require an authorized tenant role.
DROP POLICY IF EXISTS regulatory_refs_select_registry_access ON public.regulatory_references;
CREATE POLICY regulatory_refs_select_registry_access
ON public.regulatory_references
FOR SELECT TO authenticated
USING (
  public.has_current_tenant_regulatory_permission('regulatory.registry.view')
  AND (
    tenant_id IS NULL
    OR tenant_id::text = auth.jwt() ->> 'tenant_id'
  )
);
