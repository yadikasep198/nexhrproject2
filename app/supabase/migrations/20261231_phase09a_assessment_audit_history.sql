-- Phase 09A-R7: immutable, tenant-scoped assessment change history.
-- Audit rows are created only by a database trigger; clients have SELECT only.
CREATE TABLE IF NOT EXISTS public.tenant_compliance_assessment_audit (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL,
  operation text NOT NULL CHECK (operation IN ('INSERT', 'UPDATE')),
  actor_user_id uuid,
  changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
  transaction_id bigint NOT NULL DEFAULT txid_current(),
  before_state jsonb,
  after_state jsonb NOT NULL,
  CONSTRAINT tenant_compliance_assessment_audit_assessment_fk
    FOREIGN KEY (assessment_id) REFERENCES public.tenant_compliance_assessments(id) ON DELETE RESTRICT,
  CONSTRAINT tenant_compliance_assessment_audit_state_check CHECK (
    (operation = 'INSERT' AND before_state IS NULL)
    OR (operation = 'UPDATE' AND before_state IS NOT NULL)
  )
);

CREATE INDEX IF NOT EXISTS idx_tenant_compliance_assessment_audit_tenant_time
ON public.tenant_compliance_assessment_audit (tenant_id, changed_at DESC, id DESC);
CREATE INDEX IF NOT EXISTS idx_tenant_compliance_assessment_audit_assessment_time
ON public.tenant_compliance_assessment_audit (assessment_id, changed_at DESC, id DESC);

ALTER TABLE public.tenant_compliance_assessment_audit ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenant_compliance_assessment_audit FORCE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.tenant_compliance_assessment_audit FROM anon, authenticated;
GRANT SELECT ON TABLE public.tenant_compliance_assessment_audit TO authenticated;

DROP POLICY IF EXISTS tenant_compliance_assessment_audit_select_scoped
ON public.tenant_compliance_assessment_audit;
CREATE POLICY tenant_compliance_assessment_audit_select_scoped
ON public.tenant_compliance_assessment_audit
FOR SELECT TO authenticated
USING (
  public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.audit.view')
  OR public.rpc_check_tenant_wide_permission(tenant_id, 'regulatory.impact.manage')
);

CREATE OR REPLACE FUNCTION public.prevent_tenant_compliance_assessment_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Compliance assessment audit history is immutable.';
END;
$$;
REVOKE ALL ON FUNCTION public.prevent_tenant_compliance_assessment_audit_mutation()
FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_prevent_tenant_compliance_assessment_audit_mutation
ON public.tenant_compliance_assessment_audit;
CREATE TRIGGER trg_prevent_tenant_compliance_assessment_audit_mutation
BEFORE UPDATE OR DELETE ON public.tenant_compliance_assessment_audit
FOR EACH ROW EXECUTE FUNCTION public.prevent_tenant_compliance_assessment_audit_mutation();

CREATE OR REPLACE FUNCTION public.write_tenant_compliance_assessment_audit()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, pg_temp
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    INSERT INTO public.tenant_compliance_assessment_audit (
      tenant_id, assessment_id, operation, actor_user_id, before_state, after_state
    ) VALUES (
      NEW.tenant_id, NEW.id, 'INSERT', auth.uid(), NULL, to_jsonb(NEW)
    );
    RETURN NEW;
  ELSIF TG_OP = 'UPDATE' THEN
    INSERT INTO public.tenant_compliance_assessment_audit (
      tenant_id, assessment_id, operation, actor_user_id, before_state, after_state
    ) VALUES (
      NEW.tenant_id, NEW.id, 'UPDATE', auth.uid(), to_jsonb(OLD), to_jsonb(NEW)
    );
    RETURN NEW;
  END IF;
  RETURN NULL;
END;
$$;
REVOKE ALL ON FUNCTION public.write_tenant_compliance_assessment_audit()
FROM PUBLIC, anon, authenticated, service_role;

DROP TRIGGER IF EXISTS trg_write_tenant_compliance_assessment_audit
ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_write_tenant_compliance_assessment_audit
AFTER INSERT OR UPDATE ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.write_tenant_compliance_assessment_audit();
