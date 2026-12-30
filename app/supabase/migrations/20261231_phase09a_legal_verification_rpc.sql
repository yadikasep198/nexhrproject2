-- Phase 09A-R4: authenticated, auditable platform legal-review RPC.
-- Legal catalog management remains web-only; Android tenant roles cannot verify law.
CREATE OR REPLACE FUNCTION public.rpc_verify_regulatory_obligation(
  p_obligation_id uuid,
  p_evidence_checksum_sha256 text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_obligation public.regulatory_obligations%ROWTYPE;
BEGIN
  IF auth.uid() IS NULL
    OR coalesce(auth.jwt() ->> 'client_surface','') <> 'WEB_SUPER_ADMIN'
    OR NOT public.is_platform_super_admin() THEN
    RAISE EXCEPTION 'Only the authorized web platform legal reviewer may verify national legal obligations.';
  END IF;
  IF p_evidence_checksum_sha256 !~ '^[a-f0-9]{64}$' THEN
    RAISE EXCEPTION 'A valid SHA-256 source evidence checksum is required.';
  END IF;
  SELECT * INTO v_obligation
  FROM public.regulatory_obligations
  WHERE id = p_obligation_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Regulatory obligation not found.';
  END IF;
  IF v_obligation.verification_status NOT IN ('PENDING_VERIFICATION','REQUIRES_REVIEW') THEN
    RAISE EXCEPTION 'Only pending or reopened obligations may be verified.';
  END IF;
  IF v_obligation.created_by_user_id IS NOT NULL
    AND v_obligation.created_by_user_id = auth.uid() THEN
    RAISE EXCEPTION 'The obligation creator cannot verify their own legal obligation.';
  END IF;
  UPDATE public.regulatory_obligations
  SET verification_status = 'VERIFIED',
      evidence_checksum_sha256 = p_evidence_checksum_sha256,
      verified_by_user_id = auth.uid(),
      verified_at = now(),
      updated_at = now()
  WHERE id = p_obligation_id
  RETURNING * INTO v_obligation;
  RETURN jsonb_build_object(
    'id',v_obligation.id,
    'obligation_code',v_obligation.obligation_code,
    'verification_status',v_obligation.verification_status,
    'verified_by_user_id',v_obligation.verified_by_user_id,
    'verified_at',v_obligation.verified_at,
    'evidence_checksum_sha256',v_obligation.evidence_checksum_sha256
  );
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_verify_regulatory_obligation(uuid,text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_verify_regulatory_obligation(uuid,text) TO authenticated;
