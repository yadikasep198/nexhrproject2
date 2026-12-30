-- Phase 09A-R1: Indonesia labor-law applicability foundation.
-- No legal rule is inserted or marked verified by this migration. Rules become enforceable
-- only after an official source, exact version, article, checksum and human verification exist.

CREATE TABLE IF NOT EXISTS public.regulatory_obligations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  version_id uuid NOT NULL REFERENCES public.regulatory_versions(id) ON DELETE RESTRICT,
  article_code text NOT NULL,
  obligation_code text NOT NULL UNIQUE,
  title text NOT NULL,
  plain_language_summary text NOT NULL,
  category text NOT NULL,
  affected_modules text[] NOT NULL DEFAULT '{}',
  applicability_spec jsonb NOT NULL DEFAULT '{}'::jsonb,
  rule_spec jsonb NOT NULL DEFAULT '{}'::jsonb,
  severity text NOT NULL DEFAULT 'HIGH'
    CHECK (severity IN ('LOW','MEDIUM','HIGH','CRITICAL')),
  effective_date date NOT NULL,
  expiration_date date NULL,
  verification_status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (verification_status IN ('PENDING_VERIFICATION','VERIFIED','SUSPENDED','REQUIRES_REVIEW')),
  evidence_checksum_sha256 text NULL,
  verified_by_user_id uuid NULL,
  verified_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (expiration_date IS NULL OR expiration_date > effective_date),
  CHECK (
    verification_status <> 'VERIFIED'
    OR (
      evidence_checksum_sha256 ~ '^[a-f0-9]{64}$'
      AND verified_by_user_id IS NOT NULL
      AND verified_at IS NOT NULL
    )
  )
);

CREATE TABLE IF NOT EXISTS public.tenant_compliance_profiles (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  registered_province_code text NULL,
  registered_regency_code text NULL,
  registered_city_code text NULL,
  worksite_locations jsonb NOT NULL DEFAULT '[]'::jsonb,
  kbli_codes text[] NOT NULL DEFAULT '{}',
  business_sector text NULL,
  business_scale text NULL CHECK (business_scale IS NULL OR business_scale IN ('MICRO','SMALL','MEDIUM','LARGE')),
  work_system text NULL CHECK (work_system IS NULL OR work_system IN ('FIVE_DAY','SIX_DAY','SHIFT','OTHER')),
  standard_weekly_hours numeric(5,2) NULL CHECK (standard_weekly_hours IS NULL OR standard_weekly_hours > 0),
  standard_work_days_per_week numeric(3,1) NULL CHECK (standard_work_days_per_week IS NULL OR standard_work_days_per_week > 0),
  has_company_regulation boolean NOT NULL DEFAULT false,
  has_collective_labor_agreement boolean NOT NULL DEFAULT false,
  has_labor_union boolean NOT NULL DEFAULT false,
  workforce_headcount integer NULL CHECK (workforce_headcount IS NULL OR workforce_headcount >= 0),
  special_workforce_facts jsonb NOT NULL DEFAULT '{}'::jsonb,
  profile_status text NOT NULL DEFAULT 'INCOMPLETE'
    CHECK (profile_status IN ('INCOMPLETE','READY_FOR_ASSESSMENT','REQUIRES_REVIEW')),
  last_assessed_at timestamptz NULL,
  updated_by_user_id uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.tenant_compliance_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  obligation_id uuid NOT NULL REFERENCES public.regulatory_obligations(id) ON DELETE RESTRICT,
  applicability_status text NOT NULL
    CHECK (applicability_status IN ('APPLICABLE','NOT_APPLICABLE','NEEDS_REVIEW','BLOCKED_UNVERIFIED')),
  compliance_status text NOT NULL
    CHECK (compliance_status IN ('COMPLIANT','NON_COMPLIANT','PARTIALLY_COMPLIANT','NEEDS_EVIDENCE','NOT_ASSESSED')),
  assessment_summary text NOT NULL DEFAULT '',
  evidence_references jsonb NOT NULL DEFAULT '[]'::jsonb,
  remediation_actions jsonb NOT NULL DEFAULT '[]'::jsonb,
  assessed_by_user_id uuid NULL,
  assessed_at timestamptz NOT NULL DEFAULT now(),
  next_review_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, obligation_id)
);

-- A rule cannot become verified unless the exact version is linked to a stored,
-- checksummed source document and that source/version has itself been verified.
CREATE OR REPLACE FUNCTION public.guard_regulatory_obligation_verification()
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
  IF NEW.verification_status = 'VERIFIED' THEN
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
    IF NEW.verified_by_user_id IS NULL OR NEW.verified_at IS NULL THEN
      RAISE EXCEPTION 'Obligation verification actor and timestamp are required.';
    END IF;
  END IF;
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_regulatory_obligation_verification() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_regulatory_obligation_verification ON public.regulatory_obligations;
CREATE TRIGGER trg_guard_regulatory_obligation_verification
BEFORE INSERT OR UPDATE OF verification_status, source_id, version_id, evidence_checksum_sha256
ON public.regulatory_obligations
FOR EACH ROW EXECUTE FUNCTION public.guard_regulatory_obligation_verification();

-- Assessments must always reference a verified rule; unknown/unverified law is never
-- represented as compliant or not applicable.
CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_assessment()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_status text;
BEGIN
  SELECT verification_status INTO v_status
  FROM public.regulatory_obligations WHERE id = NEW.obligation_id;
  IF v_status IS DISTINCT FROM 'VERIFIED' THEN
    RAISE EXCEPTION 'Compliance assessment blocked: legal obligation is not verified.';
  END IF;
  IF NEW.applicability_status = 'BLOCKED_UNVERIFIED' THEN
    RAISE EXCEPTION 'Unverified obligations cannot be persisted as a compliance assessment.';
  END IF;
  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_tenant_compliance_assessment() FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_assessment ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_guard_tenant_compliance_assessment
BEFORE INSERT OR UPDATE OF obligation_id, applicability_status
ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_assessment();

ALTER TABLE public.regulatory_obligations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenant_compliance_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenant_compliance_assessments ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS regulatory_obligations_select_verified ON public.regulatory_obligations;
CREATE POLICY regulatory_obligations_select_verified ON public.regulatory_obligations
FOR SELECT TO authenticated USING (verification_status = 'VERIFIED');

DROP POLICY IF EXISTS tenant_compliance_profiles_select_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_select_scoped ON public.tenant_compliance_profiles
FOR SELECT TO authenticated USING (
  public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.view_all',NULL,NULL,NULL)
  OR public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL)
);
DROP POLICY IF EXISTS tenant_compliance_profiles_insert_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_insert_scoped ON public.tenant_compliance_profiles
FOR INSERT TO authenticated WITH CHECK (
  public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL)
);
DROP POLICY IF EXISTS tenant_compliance_profiles_update_scoped ON public.tenant_compliance_profiles;
CREATE POLICY tenant_compliance_profiles_update_scoped ON public.tenant_compliance_profiles
FOR UPDATE TO authenticated
USING (public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL))
WITH CHECK (public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL));

DROP POLICY IF EXISTS tenant_compliance_assessments_select_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_select_scoped ON public.tenant_compliance_assessments
FOR SELECT TO authenticated USING (
  public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.view_all',NULL,NULL,NULL)
  OR public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL)
);
DROP POLICY IF EXISTS tenant_compliance_assessments_insert_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_insert_scoped ON public.tenant_compliance_assessments
FOR INSERT TO authenticated WITH CHECK (
  public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL)
);
DROP POLICY IF EXISTS tenant_compliance_assessments_update_scoped ON public.tenant_compliance_assessments;
CREATE POLICY tenant_compliance_assessments_update_scoped ON public.tenant_compliance_assessments
FOR UPDATE TO authenticated
USING (public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL))
WITH CHECK (public.rpc_check_tenant_permission_v2(tenant_id,'regulatory.impact.manage',NULL,NULL,NULL));

CREATE INDEX IF NOT EXISTS idx_regulatory_obligations_status_effective
ON public.regulatory_obligations(verification_status,effective_date,expiration_date);
CREATE INDEX IF NOT EXISTS idx_regulatory_obligations_module_gin
ON public.regulatory_obligations USING gin(affected_modules);
CREATE INDEX IF NOT EXISTS idx_tenant_compliance_assessments_tenant_status
ON public.tenant_compliance_assessments(tenant_id,compliance_status,applicability_status);
