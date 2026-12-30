-- Phase 09A: trusted web-only platform legal reviewer authorization.
-- Never trust a client-supplied top-level JWT claim for privileged surface selection.
CREATE OR REPLACE FUNCTION public.is_platform_super_admin()
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
  SELECT auth.uid() IS NOT NULL
     AND coalesce(auth.jwt() -> 'app_metadata' ->> 'client_surface', '') = 'WEB_SUPER_ADMIN'
     AND coalesce(auth.jwt() ->> 'aal', '') = 'aal2'
     AND EXISTS (
       SELECT 1
       FROM public.platform_super_admins p
       WHERE p.user_id = auth.uid()
         AND p.platform_role = 'PLATFORM_SUPER_ADMIN'
         AND p.is_active = true
         AND p.revoked_at IS NULL
         AND p.web_only_enforced = true
         AND p.mfa_required = true
         AND p.mfa_enrolled = true
         AND p.allowed_surfaces @> ARRAY['WEB_SUPER_ADMIN']::text[]
     );
$function$;

CREATE OR REPLACE FUNCTION public.rpc_verify_regulatory_obligation(
  p_obligation_id uuid,
  p_evidence_checksum_sha256 text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path TO 'pg_catalog', 'public', 'auth', 'extensions', 'pg_temp'
AS $function$
DECLARE
  v_obligation public.regulatory_obligations%ROWTYPE;
BEGIN
  IF auth.uid() IS NULL OR NOT public.is_platform_super_admin() THEN
    RAISE EXCEPTION 'Only an MFA-verified, authorized web platform legal reviewer may verify national legal obligations.';
  END IF;

  IF p_evidence_checksum_sha256 IS NULL
    OR p_evidence_checksum_sha256 !~ '^[a-f0-9]{64}$' THEN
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
$function$;
