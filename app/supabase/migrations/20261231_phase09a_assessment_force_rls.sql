-- Phase 09A: enforce RLS for compliance assessments, including table-owner sessions.
ALTER TABLE public.tenant_compliance_assessments FORCE ROW LEVEL SECURITY;

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_class
    WHERE oid = 'public.tenant_compliance_assessments'::regclass
      AND relrowsecurity = true
      AND relforcerowsecurity = true
  ) THEN
    RAISE EXCEPTION 'tenant_compliance_assessments FORCE RLS verification failed';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'postgres' AND rolbypassrls)
     OR NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'service_role' AND rolbypassrls) THEN
    RAISE EXCEPTION 'Expected privileged database roles to retain BYPASSRLS';
  END IF;
END;
$$;
