-- Phase 09A: create private evidence storage and restrict all object access
-- to an MFA-verified web Platform Super Admin legal reviewer.
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'regulatory-docs-private',
  'regulatory-docs-private',
  false,
  26214400,
  ARRAY['application/pdf']::text[]
)
ON CONFLICT (id) DO UPDATE
SET public = false,
    file_size_limit = 26214400,
    allowed_mime_types = ARRAY['application/pdf']::text[];

DROP POLICY IF EXISTS regulatory_docs_storage_select ON storage.objects;
DROP POLICY IF EXISTS regulatory_docs_storage_insert ON storage.objects;
DROP POLICY IF EXISTS regulatory_docs_storage_update ON storage.objects;
DROP POLICY IF EXISTS regulatory_docs_storage_delete ON storage.objects;

CREATE POLICY regulatory_docs_storage_select
ON storage.objects FOR SELECT TO authenticated
USING (
  bucket_id = 'regulatory-docs-private'
  AND public.is_platform_super_admin()
);

CREATE POLICY regulatory_docs_storage_insert
ON storage.objects FOR INSERT TO authenticated
WITH CHECK (
  bucket_id = 'regulatory-docs-private'
  AND public.is_platform_super_admin()
);

CREATE POLICY regulatory_docs_storage_update
ON storage.objects FOR UPDATE TO authenticated
USING (
  bucket_id = 'regulatory-docs-private'
  AND public.is_platform_super_admin()
)
WITH CHECK (
  bucket_id = 'regulatory-docs-private'
  AND public.is_platform_super_admin()
);

CREATE POLICY regulatory_docs_storage_delete
ON storage.objects FOR DELETE TO authenticated
USING (
  bucket_id = 'regulatory-docs-private'
  AND public.is_platform_super_admin()
);
