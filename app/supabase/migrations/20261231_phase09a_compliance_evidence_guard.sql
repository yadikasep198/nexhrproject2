-- Phase 09A-R5: prevent unsupported tenant compliance claims.
-- Compliance status is an auditable tenant assertion, not proof of legal compliance.
CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_assessment()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_obligation public.regulatory_obligations%ROWTYPE;
  v_evidence_count integer := 0;
  v_remediation_count integer := 0;
BEGIN
  SELECT * INTO v_obligation
  FROM public.regulatory_obligations
  WHERE id = NEW.obligation_id;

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

  IF jsonb_typeof(coalesce(NEW.evidence_references, '[]'::jsonb)) = 'array' THEN
    v_evidence_count := jsonb_array_length(coalesce(NEW.evidence_references, '[]'::jsonb));
  ELSIF jsonb_typeof(coalesce(NEW.evidence_references, '{}'::jsonb)) = 'object' THEN
    v_evidence_count := (SELECT count(*) FROM jsonb_object_keys(coalesce(NEW.evidence_references, '{}'::jsonb)));
  ELSE
    RAISE EXCEPTION 'Evidence references must be a JSON array or object.';
  END IF;

  IF jsonb_typeof(coalesce(NEW.remediation_actions, '[]'::jsonb)) = 'array' THEN
    v_remediation_count := jsonb_array_length(coalesce(NEW.remediation_actions, '[]'::jsonb));
  ELSIF jsonb_typeof(coalesce(NEW.remediation_actions, '{}'::jsonb)) = 'object' THEN
    v_remediation_count := (SELECT count(*) FROM jsonb_object_keys(coalesce(NEW.remediation_actions, '{}'::jsonb)));
  ELSE
    RAISE EXCEPTION 'Remediation actions must be a JSON array or object.';
  END IF;

  IF NEW.compliance_status IN ('COMPLIANT','PARTIALLY_COMPLIANT') THEN
    IF NEW.applicability_status <> 'APPLICABLE' THEN
      RAISE EXCEPTION 'A compliance claim requires an explicitly APPLICABLE obligation.';
    END IF;
    IF v_evidence_count = 0 OR nullif(btrim(coalesce(NEW.assessment_summary,'')), '') IS NULL THEN
      RAISE EXCEPTION 'Compliance claims require a non-empty assessment summary and evidence references.';
    END IF;
  ELSIF NEW.compliance_status = 'NON_COMPLIANT' THEN
    IF NEW.applicability_status <> 'APPLICABLE' THEN
      RAISE EXCEPTION 'NON_COMPLIANT status requires an APPLICABLE obligation.';
    END IF;
    IF v_remediation_count = 0 THEN
      RAISE EXCEPTION 'NON_COMPLIANT status requires documented remediation actions.';
    END IF;
  ELSIF NEW.compliance_status = 'NOT_ASSESSED' THEN
    IF NEW.applicability_status = 'APPLICABLE' THEN
      RAISE EXCEPTION 'An applicable obligation must use NEEDS_EVIDENCE until assessed.';
    END IF;
  ELSIF NEW.compliance_status = 'NEEDS_EVIDENCE' THEN
    IF NEW.applicability_status <> 'APPLICABLE' THEN
      RAISE EXCEPTION 'NEEDS_EVIDENCE status requires an APPLICABLE obligation.';
    END IF;
  END IF;

  IF NEW.applicability_status = 'NOT_APPLICABLE'
    AND nullif(btrim(coalesce(NEW.assessment_summary,'')), '') IS NULL THEN
    RAISE EXCEPTION 'NOT_APPLICABLE requires a documented rationale.';
  END IF;

  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_tenant_compliance_assessment() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_assessment ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_guard_tenant_compliance_assessment
BEFORE INSERT OR UPDATE OF obligation_id, applicability_status, compliance_status, as_of_date,
  assessment_summary, evidence_references, remediation_actions
ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_assessment();
