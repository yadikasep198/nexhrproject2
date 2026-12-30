-- Phase 09A-R2: enforce tenant-wide scope for compliance profile and assessments.
-- Branch/department managers must not administer tenant-wide legal applicability.
CREATE OR REPLACE FUNCTION public.rpc_check_tenant_wide_permission(
  p_tenant_id uuid,
  p_permission_code text
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
  SELECT auth.uid() IS NOT NULL
    AND (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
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
        AND m.scope_type = 'TENANT'
        AND t.status NOT IN ('SUSPENDED','CLOSED','ARCHIVED')
        AND r.is_active = true
        AND r.code <> 'PLATFORM_SUPER_ADMIN'
        AND rp.permission_code = p_permission_code
    );
$$;
REVOKE ALL ON FUNCTION public.rpc_check_tenant_wide_permission(uuid,text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_tenant_wide_permission(uuid,text) TO authenticated;

DROP POLICY IF EXISTS tenant_compliance_profiles_select_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_select_scoped ON public.tenant_compliance_profiles
FOR SELECT TO authenticated USING (
  public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.view_all')
  OR public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage')
);
DROP POLICY IF EXISTS tenant_compliance_profiles_insert_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_insert_scoped ON public.tenant_compliance_profiles
FOR INSERT TO authenticated WITH CHECK (
  public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage')
);
DROP POLICY IF EXISTS tenant_compliance_profiles_update_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_update_scoped ON public.tenant_compliance_profiles
FOR UPDATE TO authenticated
USING (public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage'))
WITH CHECK (public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage'));

ALTER TABLE public.tenant_compliance_assessments
ADD COLUMN IF NOT EXISTS as_of_date date NOT NULL DEFAULT CURRENT_DATE;

CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_assessment()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_obligation public.regulatory_obligations%ROWTYPE;
BEGIN
  SELECT * INTO v_obligation
  FROM public.regulatory_obligations WHERE id = NEW.obligation_id;
  IF NOT FOUND OR v_obligation.verification_status <> 'VERIFIED' THEN
    RAISE EXCEPTION 'Compliance assessment blocked: legal obligation is not verified.';
  END IF;
  IF NEW.applicability_status = 'BLOCKED_UNVERIFIED' THEN
    RAISE EXCEPTION 'Unverified obligations cannot be persisted as a compliance assessment.';
  END IF;
  IF NEW.as_of_date < v_obligation.effective_date
    OR (v_obligation.expiration_date IS NOT NULL AND NEW.as_of_date >= v_obligation.expiration_date) THEN
    RAISE EXCEPTION 'Compliance assessment date is outside the legal obligation effective period.';
  END IF;
  RETURN NEW;
END;
$$;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_assessment ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_guard_tenant_compliance_assessment
BEFORE INSERT OR UPDATE OF obligation_id, applicability_status, as_of_date
ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_assessment();

DROP POLICY IF EXISTS tenant_compliance_assessments_select_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_select_scoped ON public.tenant_compliance_assessments
FOR SELECT TO authenticated USING (
  public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.view_all')
  OR public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage')
);
DROP POLICY IF EXISTS tenant_compliance_assessments_insert_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_insert_scoped ON public.tenant_compliance_assessments
FOR INSERT TO authenticated WITH CHECK (
  public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage')
);
DROP POLICY IF EXISTS tenant_compliance_assessments_update_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_update_scoped ON public.tenant_compliance_assessments
FOR UPDATE TO authenticated
USING (public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage'))
WITH CHECK (public.rpc_check_tenant_wide_permission(tenant_id,'regulatory.impact.manage'));
