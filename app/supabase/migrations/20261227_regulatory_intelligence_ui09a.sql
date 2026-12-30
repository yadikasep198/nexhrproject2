-- =============================================================================
-- NexHR Migration: PHASE 09A — Regulatory Intelligence Indonesia
-- Date: 2026-12-27
-- Reuses existing tables:
--   tenants, employees, audit_logs, notifications, regulatory_references
-- Separates:
--   A. Global Regulatory Knowledge (NO tenant_id duplication per tenant)
--   B. Private Tenant Impact Assessments & Review Actions (tenant_id NOT NULL)
-- Do NOT invent official URLs or mark unverified sources as verified.
-- =============================================================================

-- 1. Seed Phase 09A PBAC permissions idempotently
INSERT INTO public.permissions (code, description, module)
VALUES
  ('regulatory.registry.view', 'Lihat registri sumber regulasi global', 'regulatory'),
  ('regulatory.registry.manage', 'Kelola pendaftaran sumber regulasi', 'regulatory'),
  ('regulatory.source.verify', 'Tandai sumber regulasi telah diverifikasi', 'regulatory'),
  ('regulatory.change.register', 'Catat perubahan regulasi manual', 'regulatory'),
  ('regulatory.analysis.view', 'Lihat catatan analisis awal AI dengan provenance', 'regulatory'),
  ('regulatory.analysis.request', 'Ajukan analisis AI server-side', 'regulatory'),
  ('regulatory.impact.view_all', 'Lihat seluruh penilaian dampak perusahaan', 'regulatory'),
  ('regulatory.impact.view_payroll', 'Lihat dampak regulasi terkait payroll', 'regulatory'),
  ('regulatory.impact.view_dept', 'Lihat dampak regulasi operasional departemen', 'regulatory'),
  ('regulatory.impact.view_operational', 'Lihat pembaruan operasional jam kerja/lembur', 'regulatory'),
  ('regulatory.impact.manage', 'Kelola penilaian dampak regulasi perusahaan', 'regulatory'),
  ('regulatory.action.view', 'Lihat Action Center review regulasi', 'regulatory'),
  ('regulatory.action.manage', 'Kelola tugas, checklist, dan komentar review', 'regulatory'),
  ('regulatory.review.approve', 'Berikan persetujuan internal review regulasi', 'regulatory'),
  ('regulatory.policy_announcement.view', 'Lihat pengumuman kebijakan resmi karyawan', 'regulatory'),
  ('regulatory.audit.view', 'Lihat jejak audit regulasi', 'regulatory')
ON CONFLICT (code) DO NOTHING;

-- 2. GLOBAL REGULATORY KNOWLEDGE (Shared read-only across tenants; NO duplication)
CREATE TABLE IF NOT EXISTS public.regulatory_sources (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  regulation_number text NOT NULL UNIQUE,
  title text NOT NULL,
  issuing_institution text NOT NULL,
  category text NOT NULL,
  official_source_url text NULL CHECK (official_source_url IS NULL OR official_source_url LIKE 'https://%'),
  publication_date date NULL,
  effective_date date NOT NULL,
  expiration_date date NULL,
  current_status text NOT NULL DEFAULT 'ACTIVE'
    CHECK (current_status IN ('ACTIVE', 'AMENDED', 'REPLACED', 'REVOKED', 'DRAFT')),
  version_label text NOT NULL,
  verification_status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (verification_status IN ('PENDING_VERIFICATION', 'MANUALLY_REVIEWED', 'VERIFIED', 'NEEDS_REVERIFICATION')),
  monitoring_mode text NOT NULL DEFAULT 'MANUAL_ONLY'
    CHECK (monitoring_mode IN ('MANUAL_ONLY', 'AUTO_BACKEND_NOT_CONFIGURED')),
  last_verified_at timestamptz NULL,
  reviewer_name text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_documents (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  storage_bucket text NOT NULL DEFAULT 'regulatory-docs-private',
  storage_path text NOT NULL,
  mime_type text NOT NULL,
  checksum_sha256 text NULL,
  uploaded_by_user_id uuid NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  version_label text NOT NULL,
  summary_of_change text NOT NULL,
  effective_date date NOT NULL,
  expiration_or_replacement_date date NULL,
  status text NOT NULL CHECK (status IN ('ACTIVE', 'AMENDED', 'REPLACED', 'REVOKED', 'DRAFT')),
  document_id uuid NULL REFERENCES public.regulatory_documents(id) ON DELETE SET NULL,
  is_current boolean NOT NULL DEFAULT false,
  recorded_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (source_id, version_label)
);

CREATE TABLE IF NOT EXISTS public.regulatory_relationships (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  related_source_id uuid NULL REFERENCES public.regulatory_sources(id) ON DELETE SET NULL,
  related_regulation_number text NOT NULL,
  relation_type text NOT NULL
    CHECK (relation_type IN ('ORIGINAL', 'AMENDS', 'AMENDED_BY', 'REPLACES', 'REPLACED_BY', 'REVOKES', 'REVOKED_BY', 'IMPLEMENTS')),
  note text NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_articles (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  version_id uuid NOT NULL REFERENCES public.regulatory_versions(id) ON DELETE CASCADE,
  article_code text NOT NULL,
  heading text NULL,
  excerpt_text text NOT NULL,
  UNIQUE (version_id, article_code)
);

CREATE TABLE IF NOT EXISTS public.regulatory_change_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  change_summary text NOT NULL,
  detection_source text NOT NULL,
  is_auto_detected boolean NOT NULL DEFAULT false,
  requires_review boolean NOT NULL DEFAULT true,
  detected_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_analysis (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  version_id uuid NULL REFERENCES public.regulatory_versions(id) ON DELETE SET NULL,
  article_reference text NOT NULL,
  summary_plain_language text NOT NULL,
  key_provisions jsonb NOT NULL DEFAULT '[]'::jsonb,
  potential_changes jsonb NOT NULL DEFAULT '[]'::jsonb,
  affected_modules jsonb NOT NULL DEFAULT '[]'::jsonb,
  legal_questions jsonb NOT NULL DEFAULT '[]'::jsonb,
  confidence_label text NOT NULL,
  limitations text NOT NULL,
  human_verification_status text NOT NULL DEFAULT 'PRELIMINARY_UNVERIFIED'
    CHECK (human_verification_status IN ('PRELIMINARY_UNVERIFIED', 'REVIEWED_WITH_NOTES', 'REJECTED')),
  is_preliminary_only boolean NOT NULL DEFAULT true CHECK (is_preliminary_only = true),
  analyzed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_verification_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  previous_status text NOT NULL,
  new_status text NOT NULL,
  verified_by_user_id uuid NOT NULL,
  note text NULL,
  verified_at timestamptz NOT NULL DEFAULT now()
);

-- 3. TENANT-SCOPED PRIVATE ASSESSMENTS, REVIEWS, ACTIONS & COMMENTS
CREATE TABLE IF NOT EXISTS public.regulatory_impact_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  affected_business_process text NOT NULL,
  target_module text NOT NULL,
  current_company_policy_ref text NULL,
  potential_discrepancy text NULL,
  required_review_note text NULL,
  recommended_action text NULL,
  responsible_role text NOT NULL,
  has_sufficient_evidence boolean NOT NULL DEFAULT false,
  due_date date NULL,
  status text NOT NULL DEFAULT 'BELUM_DINILAI'
    CHECK (status IN ('BELUM_DINILAI', 'PERLU_DITINJAU', 'PERLU_TINDAKAN', 'DALAM_PROSES', 'SELESAI_DIVERIFIKASI', 'TIDAK_RELEVAN')),
  updated_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.company_regulatory_reviews (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  reviewer_user_id uuid NOT NULL,
  review_summary text NOT NULL,
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_action_items (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  source_id uuid NOT NULL REFERENCES public.regulatory_sources(id) ON DELETE RESTRICT,
  title text NOT NULL,
  stage_label text NOT NULL,
  assigned_reviewer_user_id uuid NULL,
  priority text NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  due_date date NOT NULL,
  checklist jsonb NOT NULL DEFAULT '[]'::jsonb,
  supporting_doc_path text NULL,
  is_approved boolean NOT NULL DEFAULT false,
  updated_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.regulatory_review_comments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  action_item_id uuid NOT NULL REFERENCES public.regulatory_action_items(id) ON DELETE CASCADE,
  author_user_id uuid NOT NULL,
  body text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- Ensure helper functions from Phase 07 exist idempotently
CREATE OR REPLACE FUNCTION public.has_permission(
  p_tenant_id uuid,
  p_permission text
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
     AND public.has_tenant_permission(p_tenant_id, p_permission);
$$;

CREATE OR REPLACE FUNCTION public.prevent_audit_log_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  RAISE EXCEPTION 'Audit logs are immutable append-only records';
END;
$$;

-- 4. Enable Strict RLS on all 12 Phase 09A tables
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'regulatory_sources','regulatory_documents','regulatory_versions',
    'regulatory_relationships','regulatory_articles','regulatory_change_events',
    'regulatory_analysis','regulatory_verification_records',
    'regulatory_impact_assessments','company_regulatory_reviews',
    'regulatory_action_items','regulatory_review_comments'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

-- Global read-only policies (no client writes to global verified registry)
DROP POLICY IF EXISTS reg_sources_select_auth ON public.regulatory_sources;
CREATE POLICY reg_sources_select_auth ON public.regulatory_sources
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_docs_select_auth ON public.regulatory_documents;
CREATE POLICY reg_docs_select_auth ON public.regulatory_documents
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_versions_select_auth ON public.regulatory_versions;
CREATE POLICY reg_versions_select_auth ON public.regulatory_versions
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_rels_select_auth ON public.regulatory_relationships;
CREATE POLICY reg_rels_select_auth ON public.regulatory_relationships
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_articles_select_auth ON public.regulatory_articles;
CREATE POLICY reg_articles_select_auth ON public.regulatory_articles
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_changes_select_auth ON public.regulatory_change_events;
CREATE POLICY reg_changes_select_auth ON public.regulatory_change_events
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_analysis_select_auth ON public.regulatory_analysis;
CREATE POLICY reg_analysis_select_auth ON public.regulatory_analysis
  FOR SELECT TO authenticated USING (true);
DROP POLICY IF EXISTS reg_verif_select_auth ON public.regulatory_verification_records;
CREATE POLICY reg_verif_select_auth ON public.regulatory_verification_records
  FOR SELECT TO authenticated USING (true);

-- Tenant-scoped private policies (ordinary Employee blocked!)
DROP POLICY IF EXISTS reg_impacts_select_scoped ON public.regulatory_impact_assessments;
CREATE POLICY reg_impacts_select_scoped ON public.regulatory_impact_assessments
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'regulatory.impact.view_all')
      OR (target_module = 'PAYROLL' AND public.has_permission(tenant_id, 'regulatory.impact.view_payroll'))
      OR (target_module IN ('MANAGER', 'ATTENDANCE', 'SUPERVISOR', 'HR') AND public.has_permission(tenant_id, 'regulatory.impact.view_dept'))
      OR (target_module IN ('SUPERVISOR', 'ATTENDANCE') AND public.has_permission(tenant_id, 'regulatory.impact.view_operational'))
    )
  );
DROP POLICY IF EXISTS reg_impacts_write_managed ON public.regulatory_impact_assessments;
CREATE POLICY reg_impacts_write_managed ON public.regulatory_impact_assessments
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.impact.manage')
  );
DROP POLICY IF EXISTS reg_impacts_update_managed ON public.regulatory_impact_assessments;
CREATE POLICY reg_impacts_update_managed ON public.regulatory_impact_assessments
  FOR UPDATE TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.impact.manage')
  )
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.impact.manage')
  );

DROP POLICY IF EXISTS reg_reviews_select_scoped ON public.company_regulatory_reviews;
CREATE POLICY reg_reviews_select_scoped ON public.company_regulatory_reviews
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.action.view')
  );

DROP POLICY IF EXISTS reg_actions_select_scoped ON public.regulatory_action_items;
CREATE POLICY reg_actions_select_scoped ON public.regulatory_action_items
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.action.view')
  );
DROP POLICY IF EXISTS reg_actions_write_managed ON public.regulatory_action_items;
CREATE POLICY reg_actions_write_managed ON public.regulatory_action_items
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.action.manage')
  );

DROP POLICY IF EXISTS reg_comments_select_scoped ON public.regulatory_review_comments;
CREATE POLICY reg_comments_select_scoped ON public.regulatory_review_comments
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'regulatory.action.view')
  );

-- Immutable verification history & historical versions
DROP TRIGGER IF EXISTS trg_reg_verif_immutable ON public.regulatory_verification_records;
CREATE TRIGGER trg_reg_verif_immutable
  BEFORE UPDATE OR DELETE ON public.regulatory_verification_records
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

-- Composite Indexes
CREATE INDEX IF NOT EXISTS idx_reg_sources_cat_status ON public.regulatory_sources (category, verification_status);
CREATE INDEX IF NOT EXISTS idx_reg_versions_source_eff ON public.regulatory_versions (source_id, effective_date DESC);
CREATE INDEX IF NOT EXISTS idx_reg_impacts_tenant_status ON public.regulatory_impact_assessments (tenant_id, status, target_module);
CREATE INDEX IF NOT EXISTS idx_reg_actions_tenant_due ON public.regulatory_action_items (tenant_id, is_approved, due_date);

-- =============================================================================
-- ROLLBACK SQL (manual emergency rollback reference)
-- DROP TRIGGER IF EXISTS trg_reg_verif_immutable ON public.regulatory_verification_records;
-- DROP TABLE IF EXISTS public.regulatory_review_comments, public.regulatory_action_items,
--   public.company_regulatory_reviews, public.regulatory_impact_assessments,
--   public.regulatory_verification_records, public.regulatory_analysis,
--   public.regulatory_change_events, public.regulatory_articles,
--   public.regulatory_relationships, public.regulatory_versions,
--   public.regulatory_documents, public.regulatory_sources CASCADE;
-- =============================================================================
