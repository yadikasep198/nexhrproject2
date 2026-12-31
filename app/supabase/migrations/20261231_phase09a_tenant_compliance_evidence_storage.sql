-- Phase 09A-R6: tenant-owned compliance evidence with server-computed checksums.
-- Uploads are performed only by the authenticated Edge Function; clients receive SELECT only.
-- Storage bucket is private. No client-side Storage write policy is created.

INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'tenant-compliance-evidence',
  'tenant-compliance-evidence',
  false,
  10485760,
  ARRAY['application/pdf','image/jpeg','image/png','image/webp']
)
ON CONFLICT (id) DO UPDATE
SET public = false,
    file_size_limit = 10485760,
    allowed_mime_types = ARRAY['application/pdf','image/jpeg','image/png','image/webp'];

CREATE TABLE IF NOT EXISTS public.tenant_compliance_evidence (
  id uuid PRIMARY KEY,
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  storage_bucket text NOT NULL DEFAULT 'tenant-compliance-evidence'
    CHECK (storage_bucket = 'tenant-compliance-evidence'),
  storage_path text NOT NULL,
  checksum_sha256 text NOT NULL CHECK (checksum_sha256 ~ '^[a-f0-9]{64}$'),
  mime_type text NOT NULL CHECK (mime_type IN ('application/pdf','image/jpeg','image/png','image/webp')),
  size_bytes bigint NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 10485760),
  uploaded_by_user_id uuid NOT NULL,
  uploaded_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT tenant_compliance_evidence_storage_path_unique UNIQUE (storage_bucket, storage_path),
  CONSTRAINT tenant_compliance_evidence_tenant_id_id_unique UNIQUE (tenant_id, id),
  CONSTRAINT tenant_compliance_evidence_path_tenant_prefix CHECK (
    split_part(storage_path, '/', 1) = tenant_id::text
    AND split_part(storage_path, '/', 2) = id::text
    AND storage_path !~ '(^/|\.\.|//)'
  )
);

CREATE INDEX IF NOT EXISTS idx_tenant_compliance_evidence_tenant_uploaded
ON public.tenant_compliance_evidence (tenant_id, uploaded_at DESC);

ALTER TABLE public.tenant_compliance_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tenant_compliance_evidence FORCE ROW LEVEL SECURITY;

REVOKE ALL ON TABLE public.tenant_compliance_evidence FROM anon, authenticated;
GRANT SELECT ON TABLE public.tenant_compliance_evidence TO authenticated;

DROP POLICY IF EXISTS tenant_compliance_evidence_select_scoped
ON public.tenant_compliance_evidence;
CREATE POLICY tenant_compliance_evidence_select_scoped
ON public.tenant_compliance_evidence
FOR SELECT TO authenticated
USING (
  public.rpc_check_tenant_permission_v2(
    tenant_id, 'regulatory.impact.view_all', NULL, NULL, NULL
  )
  OR public.rpc_check_tenant_permission_v2(
    tenant_id, 'regulatory.impact.manage', NULL, NULL, NULL
  )
);

-- Evidence metadata is append-only. Registration uses the service role from the
-- Edge Function only after JWT and tenant permission validation.
CREATE OR REPLACE FUNCTION public.prevent_tenant_compliance_evidence_mutation()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Compliance evidence metadata is immutable.';
END;
$$;
REVOKE ALL ON FUNCTION public.prevent_tenant_compliance_evidence_mutation()
FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_prevent_tenant_compliance_evidence_mutation
ON public.tenant_compliance_evidence;
CREATE TRIGGER trg_prevent_tenant_compliance_evidence_mutation
BEFORE UPDATE OR DELETE ON public.tenant_compliance_evidence
FOR EACH ROW EXECUTE FUNCTION public.prevent_tenant_compliance_evidence_mutation();

-- Each reference must be an object containing an evidence UUID and the exact
-- server-computed SHA-256. Tenant, bucket, path and live Storage object are checked.
CREATE OR REPLACE FUNCTION public.guard_tenant_compliance_evidence_references()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, storage, auth, pg_temp
AS $$
DECLARE
  v_reference jsonb;
  v_evidence_id uuid;
  v_checksum text;
  v_evidence public.tenant_compliance_evidence%ROWTYPE;
BEGIN
  IF NEW.evidence_references IS NULL OR NEW.evidence_references = '[]'::jsonb THEN
    RETURN NEW;
  END IF;

  IF jsonb_typeof(NEW.evidence_references) <> 'array' THEN
    RAISE EXCEPTION 'Evidence references must be a JSON array of evidence objects.';
  END IF;

  FOR v_reference IN SELECT value FROM jsonb_array_elements(NEW.evidence_references)
  LOOP
    IF jsonb_typeof(v_reference) <> 'object'
       OR NOT (v_reference ? 'evidence_id')
       OR NOT (v_reference ? 'checksum_sha256') THEN
      RAISE EXCEPTION 'Each evidence reference must contain evidence_id and checksum_sha256.';
    END IF;

    BEGIN
      v_evidence_id := (v_reference ->> 'evidence_id')::uuid;
    EXCEPTION WHEN invalid_text_representation THEN
      RAISE EXCEPTION 'Evidence reference contains an invalid evidence_id.';
    END;

    v_checksum := lower(coalesce(v_reference ->> 'checksum_sha256', ''));
    IF v_checksum !~ '^[a-f0-9]{64}$' THEN
      RAISE EXCEPTION 'Evidence reference checksum must be a SHA-256 hex digest.';
    END IF;

    SELECT * INTO v_evidence
    FROM public.tenant_compliance_evidence e
    WHERE e.id = v_evidence_id
      AND e.tenant_id = NEW.tenant_id
      AND e.storage_bucket = 'tenant-compliance-evidence';

    IF NOT FOUND THEN
      RAISE EXCEPTION 'Evidence is missing or does not belong to this tenant.';
    END IF;

    IF v_evidence.checksum_sha256 <> v_checksum THEN
      RAISE EXCEPTION 'Evidence checksum does not match the server-verified record.';
    END IF;

    IF NOT EXISTS (
      SELECT 1 FROM storage.objects o
      WHERE o.bucket_id = v_evidence.storage_bucket
        AND o.name = v_evidence.storage_path
    ) THEN
      RAISE EXCEPTION 'Referenced evidence object is missing from private storage.';
    END IF;
  END LOOP;

  RETURN NEW;
END;
$$;
REVOKE ALL ON FUNCTION public.guard_tenant_compliance_evidence_references()
FROM PUBLIC, anon, authenticated, service_role;
DROP TRIGGER IF EXISTS trg_guard_tenant_compliance_evidence_references
ON public.tenant_compliance_assessments;
CREATE TRIGGER trg_guard_tenant_compliance_evidence_references
BEFORE INSERT OR UPDATE OF tenant_id, evidence_references
ON public.tenant_compliance_assessments
FOR EACH ROW EXECUTE FUNCTION public.guard_tenant_compliance_evidence_references();
