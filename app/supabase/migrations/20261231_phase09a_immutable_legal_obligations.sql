-- Phase 09A-R3: immutable verified legal obligations, independent legal verification,
-- and server-authored compliance audit actors.
ALTER TABLE public.regulatory_obligations
  ADD COLUMN IF NOT EXISTS created_by_user_id uuid NULL;

CREATE TABLE IF NOT EXISTS public.regulatory_obligation_verification_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  obligation_id uuid NOT NULL REFERENCES public.regulatory_obligations(id) ON DELETE RESTRICT,
  event_type text NOT NULL CHECK (event_type IN ('CREATED','VERIFIED','SUSPENDED','REQUIRES_REVIEW','CONTENT_CHANGE_REJECTED')),
  actor_user_id uuid NULL,
  previous_status text NULL,
  new_status text NOT NULL,
  evidence_checksum_sha256 text NULL,
  occurred_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE public.regulatory_obligation_verification_events ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.regulatory_obligation_verification_events FROM PUBLIC, anon, authenticated;

CREATE OR REPLACE FUNCTION public.guard_regulatory_obligation_lifecycle()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_source public.regulatory_sources%ROWTYPE;
  v_version public.regulatory_versions%ROWTYPE;
  v_document public.regulatory_documents%ROWTYPE;
BEGIN
  IF TG_OP = 'INSERT' THEN
    IF NEW.created_by_user_id IS NULL THEN
      NEW.created_by_user_id := auth.uid();
    END IF;
    IF NEW.verification_status = 'VERIFIED' THEN
      RAISE EXCEPTION 'New legal obligations must be independently reviewed before verification.';
    END IF;
    RETURN NEW;
  END IF;

  IF OLD.verification_status = 'VERIFIED' THEN
    IF ROW(
      NEW.source_id, NEW.version_id, NEW.article_code, NEW.obligation_code,
      NEW.title, NEW.plain_language_summary, NEW.category, NEW.affected_modules,
      NEW.applicability_spec, NEW.rule_spec, NEW.severity, NEW.effective_date,
      NEW.expiration_date, NEW.evidence_checksum_sha256
    ) IS DISTINCT FROM ROW(
      OLD.source_id, OLD.version_id, OLD.article_code, OLD.obligation_code,
      OLD.title, OLD.plain_language_summary, OLD.category, OLD.affected_modules,
      OLD.applicability_spec, OLD.rule_spec, OLD.severity, OLD.effective_date,
      OLD.expiration_date, OLD.evidence_checksum_sha256
    ) THEN
      RAISE EXCEPTION 'Verified legal obligations are immutable. Create a new obligation/version and verify it independently.';
    END IF;
    IF NEW.verification_status NOT IN ('VERIFIED','SUSPENDED','REQUIRES_REVIEW') THEN
      RAISE EXCEPTION 'A verified legal obligation cannot be reverted to a pending state.';
    END IF;
    IF NEW.verification_status IS DISTINCT FROM OLD.verification_status
      AND (auth.uid() IS NULL OR NOT public.is_platform_super_admin()) THEN
      RAISE EXCEPTION 'Only the authorized platform legal reviewer may suspend or reopen a verified legal obligation.';
    END IF;
    NEW.updated_at := now();
    RETURN NEW;
  END IF;

  IF NEW.verification_status = 'VERIFIED' THEN
    IF auth.uid() IS NULL OR NOT public.is_platform_super_admin() THEN
      RAISE EXCEPTION 'Legal obligation verification is restricted to the authorized platform legal reviewer.';
    END IF;
    IF NEW.verified_by_user_id IS DISTINCT FROM auth.uid() THEN
      RAISE EXCEPTION 'Verified actor must match the authenticated legal reviewer.';
    END IF;
    IF NEW.created_by_user_id IS NOT NULL AND NEW.created_by_user_id = auth.uid() THEN
      RAISE EXCEPTION 'The obligation creator cannot verify their own legal obligation.';
    END IF;
    SELECT * INTO v_source FROM public.regulatory_sources WHERE id = NEW.source_id;
    IF NOT FOUND OR v_source.verification_status <> 'VERIFIED'
      OR v_source.official_source_url IS NULL
      OR v_source.current_status NOT IN ('ACTIVE','AMENDED') THEN
      RAISE EXCEPTION 'Obligation cannot be verified: official source is not verified and active.';
    END IF;
    SELECT * INTO v_version FROM public.regulatory_versions
    WHERE id = NEW.version_id AND source_id = NEW.source_id;
    IF NOT FOUND OR v_version.status NOT IN ('ACTIVE','AMENDED') OR v_version.is_current IS NOT TRUE
      OR v_version.document_id IS NULL THEN
      RAISE EXCEPTION 'Obligation cannot be verified: exact current regulatory version/document is missing.';
    END IF;
    SELECT * INTO v_document FROM public.regulatory_documents
    WHERE id = v_version.document_id AND source_id = NEW.source_id;
    IF NOT FOUND OR v_document.checksum_sha256 IS NULL
      OR v_document.checksum_sha256 !~ '^[a-f0-9]{64}$' THEN
      RAISE EXCEPTION 'Obligation cannot be verified: source document checksum is missing.';
    END IF;
    IF NEW.evidence_checksum_sha256 IS DISTINCT FROM v_document.checksum_sha256 THEN
      RAISE EXCEPTION 'Obligation evidence checksum must match the verified source document.';
    END IF;
    NEW.verified_by_user_id := auth.uid();
    NEW.verified_at := now();
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_regulatory_obligation_lifecycle() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_regulatory_obligation_verification ON public.regulatory_obligations;
DROP TRIGGER IF EXISTS trg_guard_regulatory_obligation_lifecycle ON public.regulatory_obligations;
CREATE TRIGGER trg_guard_regulatory_obligation_lifecycle
BEFORE INSERT OR UPDATE ON public.regulatory_obligations
FOR EACH ROW EXECUTE FUNCTION public.guard_regulatory_obligation_lifecycle();

CREATE OR REPLACE FUNCTION public.audit_regulatory_obligation_lifecycle()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_event text;
BEGIN
  IF TG_OP = 'INSERT' THEN
    v_event := 'CREATED';
    INSERT INTO public.regulatory_obligation_verification_events
      (obligation_id,event_type,actor_user_id,previous_status,new_status,evidence_checksum_sha256)
    VALUES (NEW.id,v_event,auth.uid(),NULL,NEW.verification_status,NEW.evidence_checksum_sha256);
    RETURN NEW;
  END IF;
  IF NEW.verification_status IS DISTINCT FROM OLD.verification_status THEN
    v_event := CASE NEW.verification_status
      WHEN 'VERIFIED' THEN 'VERIFIED'
      WHEN 'SUSPENDED' THEN 'SUSPENDED'
      ELSE 'REQUIRES_REVIEW'
    END;
    INSERT INTO public.regulatory_obligation_verification_events
      (obligation_id,event_type,actor_user_id,previous_status,new_status,evidence_checksum_sha256)
    VALUES (NEW.id,v_event,auth.uid(),OLD.verification_status,NEW.verification_status,NEW.evidence_checksum_sha256);
  END IF;
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.audit_regulatory_obligation_lifecycle() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_audit_regulatory_obligation_lifecycle ON public.regulatory_obligations;
CREATE TRIGGER trg_audit_regulatory_obligation_lifecycle
AFTER INSERT OR UPDATE ON public.regulatory_obligations
FOR EACH ROW EXECUTE FUNCTION public.audit_regulatory_obligation_lifecycle();

CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_profile_audit()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
BEGIN
  IF TG_OP = 'UPDATE' AND NEW.tenant_id IS DISTINCT FROM OLD.tenant_id THEN
    RAISE EXCEPTION 'Compliance profile tenant ownership is immutable.';
  END IF;
  NEW.updated_by_user_id := auth.uid();
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_tenant_compliance_profile_audit() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_profile_audit ON public.tenant_compliance_profiles;
CREATE TRIGGER trg_guard_tenant_compliance_profile_audit
BEFORE INSERT OR UPDATE ON public.tenant_compliance_profiles
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_profile_audit();

CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_assessment_audit()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
BEGIN
  IF TG_OP = 'UPDATE' AND (
    NEW.tenant_id IS DISTINCT FROM OLD.tenant_id
    OR NEW.assessed_by_user_id IS DISTINCT FROM OLD.assessed_by_user_id
  ) THEN
    RAISE EXCEPTION 'Compliance assessment tenant and original assessor are immutable.';
  END IF;
  IF TG_OP = 'INSERT' THEN
    NEW.assessed_by_user_id := auth.uid();
    NEW.assessed_at := now();
  END IF;
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_tenant_compliance_assessment_audit() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_assessment_audit ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_guard_tenant_compliance_assessment_audit
BEFORE INSERT OR UPDATE ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_assessment_audit();
