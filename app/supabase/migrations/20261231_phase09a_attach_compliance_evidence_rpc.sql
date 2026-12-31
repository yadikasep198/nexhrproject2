-- Phase 09A-R9: atomically attach an existing tenant-owned evidence record to an assessment.
-- SECURITY INVOKER preserves the caller's RLS context; no service-role path is used.
CREATE OR REPLACE FUNCTION public.rpc_attach_tenant_compliance_evidence(
  p_tenant_id uuid,
  p_assessment_id uuid,
  p_evidence_id uuid
)
RETURNS boolean
LANGUAGE plpgsql
SECURITY INVOKER
SET search_path = pg_catalog, public, auth, pg_temp
AS $$
DECLARE
  v_evidence public.tenant_compliance_evidence%ROWTYPE;
  v_existing jsonb;
  v_reference jsonb;
  v_updated integer;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required.' USING ERRCODE = '42501';
  END IF;

  IF NOT public.rpc_check_tenant_wide_permission(p_tenant_id, 'regulatory.impact.manage') THEN
    RAISE EXCEPTION 'Assessment management permission required.' USING ERRCODE = '42501';
  END IF;

  SELECT * INTO v_evidence
  FROM public.tenant_compliance_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Evidence not found in the active tenant.' USING ERRCODE = 'P0002';
  END IF;

  IF NOT EXISTS (
    SELECT 1 FROM storage.objects o
    WHERE o.bucket_id = v_evidence.storage_bucket
      AND o.name = v_evidence.storage_path
  ) THEN
    RAISE EXCEPTION 'Evidence object is missing from private storage.' USING ERRCODE = 'P0002';
  END IF;

  v_reference := jsonb_build_object(
    'evidence_id', v_evidence.id,
    'checksum_sha256', v_evidence.checksum_sha256
  );

  UPDATE public.tenant_compliance_assessments a
  SET evidence_references =
        CASE
          WHEN a.evidence_references IS NULL THEN jsonb_build_array(v_reference)
          WHEN jsonb_typeof(a.evidence_references) = 'array'
            THEN CASE
              WHEN a.evidence_references @> jsonb_build_array(v_reference)
                THEN a.evidence_references
              ELSE a.evidence_references || jsonb_build_array(v_reference)
            END
          ELSE NULL
        END,
      updated_at = now()
  WHERE a.id = p_assessment_id
    AND a.tenant_id = p_tenant_id
    AND (a.evidence_references IS NULL OR jsonb_typeof(a.evidence_references) = 'array');

  GET DIAGNOSTICS v_updated = ROW_COUNT;

  IF v_updated = 0 THEN
    IF EXISTS (
      SELECT 1 FROM public.tenant_compliance_assessments
      WHERE id = p_assessment_id AND tenant_id = p_tenant_id
        AND evidence_references @> jsonb_build_array(v_reference)
    ) THEN
      RETURN true;
    END IF;
    RAISE EXCEPTION 'Assessment not found, inaccessible, or has an invalid evidence reference format.'
      USING ERRCODE = 'P0002';
  END IF;

  RETURN true;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_attach_tenant_compliance_evidence(uuid, uuid, uuid)
FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_attach_tenant_compliance_evidence(uuid, uuid, uuid)
TO authenticated;