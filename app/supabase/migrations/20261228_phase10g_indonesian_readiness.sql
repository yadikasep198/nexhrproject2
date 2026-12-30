-- =============================================================================
-- NexHR Migration: Phase 10G — Indonesian Business Readiness & Localization
-- Date: 2026-12-28
-- Strictly additive, idempotent extension of UI-01E (holiday_calendars),
--   UI-04 (employees/contracts), UI-05 (bpjs_rule_versions/thr_records),
--   09A (regulatory_sources), 09B (payroll_rule_references), and 10C–10F.
-- Note: Draft SQL — does NOT hardcode unverified future holiday dates or
--   mark templates/tax rates as legally verified without authoritative review.
-- =============================================================================

-- 1. Multi-Tenant Localization Settings (Precedence: PLATFORM < TENANT < BRANCH < USER_PREF)
CREATE TABLE IF NOT EXISTS public.tenant_localization_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE RESTRICT,
  primary_language text NOT NULL DEFAULT 'id-ID' CHECK (primary_language IN ('id-ID', 'en-US')),
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta' CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura', 'UTC')),
  currency_code text NOT NULL DEFAULT 'IDR',
  date_format_pattern text NOT NULL DEFAULT 'dd MMM yyyy',
  number_locale text NOT NULL DEFAULT 'id-ID',
  cuti_bersama_policy text NOT NULL DEFAULT 'TENANT_OPTIONAL' CHECK (cuti_bersama_policy IN ('TENANT_OPTIONAL', 'DEDUCT_ANNUAL_LEAVE', 'PAID_COMPANY_LEAVE')),
  weekly_working_days jsonb NOT NULL DEFAULT '[1,2,3,4,5]'::jsonb,
  revision_number integer NOT NULL DEFAULT 1,
  updated_by_user_id uuid NULL,
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Branch-Specific Localization & Calendar Overrides (never affects other tenants/branches)
CREATE TABLE IF NOT EXISTS public.branch_localization_overrides (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NOT NULL,
  timezone_id text NULL CHECK (timezone_id IS NULL OR timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura', 'UTC')),
  holiday_calendar_id uuid NULL REFERENCES public.holiday_calendars(id) ON DELETE SET NULL,
  weekly_working_days jsonb NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, branch_id)
);

-- 3. Versioned Indonesian Public Holiday & Cuti Bersama Entries (source + verification required)
CREATE TABLE IF NOT EXISTS public.indonesian_public_holiday_entries (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL,
  calendar_year integer NOT NULL CHECK (calendar_year BETWEEN 2020 AND 2100),
  holiday_date date NOT NULL,
  name text NOT NULL,
  entry_type text NOT NULL CHECK (entry_type IN ('NATIONAL_HOLIDAY', 'CUTI_BERSAMA', 'TENANT_HOLIDAY', 'BRANCH_HOLIDAY')),
  source_reference text NOT NULL,
  verification_status text NOT NULL DEFAULT 'PENDING_VERIFICATION' CHECK (verification_status IN ('PENDING_VERIFICATION', 'MANUALLY_REVIEWED', 'VERIFIED', 'NEEDS_REVERIFICATION')),
  is_mandatory_default boolean NOT NULL DEFAULT false,
  version_number integer NOT NULL DEFAULT 1,
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_id_holiday_scope_date
  ON public.indonesian_public_holiday_entries (
    COALESCE(tenant_id, '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
    holiday_date,
    entry_type
  );

-- 4. Configurable Indonesian Employment Document Templates (12 HR doc categories; NOT legally approved by default)
CREATE TABLE IF NOT EXISTS public.employment_document_templates (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  doc_type text NOT NULL CHECK (doc_type IN (
    'EMPLOYMENT_AGREEMENT', 'CONTRACT_EXTENSION', 'STATUS_CHANGE',
    'JOB_ASSIGNMENT', 'EMPLOYEE_TRANSFER', 'WARNING_LETTER',
    'LEAVE_APPROVAL', 'ATTENDANCE_CORRECTION', 'OVERTIME_APPROVAL',
    'RESIGNATION_RECORD', 'TERMINATION_RECORD', 'EMPLOYMENT_CERTIFICATE'
  )),
  title text NOT NULL,
  version_number integer NOT NULL DEFAULT 1 CHECK (version_number >= 1),
  template_body text NOT NULL,
  number_format_pattern text NOT NULL DEFAULT '{SEQ}/{CODE}/{MM}/{YYYY}',
  is_legally_approved boolean NOT NULL DEFAULT false,
  legal_review_note text NOT NULL DEFAULT 'Template perusahaan — wajib ditinjau konsultan hukum sebelum digunakan.',
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')),
  created_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, doc_type, version_number)
);

-- 5. Generated Employment Documents (immutable finalized records + private storage path)
CREATE TABLE IF NOT EXISTS public.generated_employment_documents (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  template_id uuid NOT NULL REFERENCES public.employment_document_templates(id) ON DELETE RESTRICT,
  template_version integer NOT NULL,
  employee_id uuid NOT NULL,
  document_number text NOT NULL,
  effective_date date NOT NULL,
  signatory_name text NOT NULL,
  approval_instance_id uuid NULL REFERENCES public.approval_instances(id) ON DELETE SET NULL,
  private_storage_path text NOT NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ISSUED', 'SUPERSEDED', 'ARCHIVED')),
  created_by_user_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, document_number)
);

CREATE OR REPLACE FUNCTION public.tg_protect_issued_employment_docs()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  IF TG_OP = 'DELETE' AND OLD.status IN ('ISSUED', 'SUPERSEDED') THEN
    RAISE EXCEPTION 'Issued employment documents cannot be deleted';
  END IF;
  IF TG_OP = 'UPDATE' AND OLD.status = 'ISSUED' THEN
    IF NEW.document_number IS DISTINCT FROM OLD.document_number
       OR NEW.effective_date IS DISTINCT FROM OLD.effective_date
       OR NEW.private_storage_path IS DISTINCT FROM OLD.private_storage_path THEN
      RAISE EXCEPTION 'Issued employment document payload is immutable';
    END IF;
  END IF;
  RETURN COALESCE(NEW, OLD);
END;
$$;

DROP TRIGGER IF EXISTS trg_protect_issued_employment_docs ON public.generated_employment_documents;
CREATE TRIGGER trg_protect_issued_employment_docs
  BEFORE UPDATE OR DELETE ON public.generated_employment_documents
  FOR EACH ROW EXECUTE FUNCTION public.tg_protect_issued_employment_docs();

-- 6. Strict RLS on all Phase 10G tables
DO $$
DECLARE tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'tenant_localization_settings',
    'branch_localization_overrides',
    'indonesian_public_holiday_entries',
    'employment_document_templates',
    'generated_employment_documents'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY;', tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS t_loc_settings_select_own ON public.tenant_localization_settings;
CREATE POLICY t_loc_settings_select_own ON public.tenant_localization_settings
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS b_loc_overrides_select_own ON public.branch_localization_overrides;
CREATE POLICY b_loc_overrides_select_own ON public.branch_localization_overrides
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS id_holidays_select_scoped ON public.indonesian_public_holiday_entries;
CREATE POLICY id_holidays_select_scoped ON public.indonesian_public_holiday_entries
  FOR SELECT TO authenticated USING (
    tenant_id IS NULL
    OR (
      tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
      AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    )
  );

DROP POLICY IF EXISTS emp_doc_tpl_select_own ON public.employment_document_templates;
CREATE POLICY emp_doc_tpl_select_own ON public.employment_document_templates
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      status = 'PUBLISHED'
      OR public.has_tenant_permission(tenant_id, 'tenant.company.view')
    )
  );

DROP POLICY IF EXISTS gen_emp_docs_select_own ON public.generated_employment_documents;
CREATE POLICY gen_emp_docs_select_own ON public.generated_employment_documents
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      public.has_tenant_permission(tenant_id, 'tenant.company.view')
      OR employee_id IN (SELECT e.id FROM public.employees e WHERE e.auth_user_id = auth.uid() AND e.tenant_id = (auth.jwt() ->> 'tenant_id')::uuid)
    )
  );

-- 7. Hardened SECURITY DEFINER RPC for updating tenant localization
CREATE OR REPLACE FUNCTION public.rpc_upsert_tenant_localization(
  p_tenant_id uuid,
  p_primary_language text,
  p_timezone_id text,
  p_currency_code text,
  p_cuti_bersama_policy text,
  p_weekly_working_days jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_rev integer;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text
     OR coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') = 'PLATFORM_SUPER_ADMIN'
     OR NOT public.has_tenant_permission(p_tenant_id, 'tenant.company.manage') THEN
    RAISE EXCEPTION 'Unauthorized tenant localization update';
  END IF;

  INSERT INTO public.tenant_localization_settings (
    tenant_id, primary_language, timezone_id, currency_code,
    cuti_bersama_policy, weekly_working_days, updated_by_user_id, updated_at
  ) VALUES (
    p_tenant_id, p_primary_language, p_timezone_id, upper(trim(p_currency_code)),
    p_cuti_bersama_policy, p_weekly_working_days, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    primary_language = EXCLUDED.primary_language,
    timezone_id = EXCLUDED.timezone_id,
    currency_code = EXCLUDED.currency_code,
    cuti_bersama_policy = EXCLUDED.cuti_bersama_policy,
    weekly_working_days = EXCLUDED.weekly_working_days,
    revision_number = public.tenant_localization_settings.revision_number + 1,
    updated_by_user_id = auth.uid(),
    updated_at = now()
  RETURNING revision_number INTO v_rev;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, outcome, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'TENANT_LOCALIZATION_UPDATED', 'tenant_localization_settings', p_tenant_id,
    'SUCCESS', jsonb_build_object('language', p_primary_language, 'timezone', p_timezone_id, 'currency', upper(trim(p_currency_code)), 'revision', v_rev)
  );

  RETURN jsonb_build_object('tenant_id', p_tenant_id, 'revision_number', v_rev);
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_upsert_tenant_localization(uuid, text, text, text, text, jsonb) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_tenant_localization(uuid, text, text, text, text, jsonb) TO authenticated, service_role;

-- =============================================================================
-- MANUAL ROLLBACK NOTES:
-- DROP FUNCTION IF EXISTS public.rpc_upsert_tenant_localization(uuid, text, text, text, text, jsonb);
-- DROP TRIGGER IF EXISTS trg_protect_issued_employment_docs ON public.generated_employment_documents;
-- DROP TABLE IF EXISTS public.generated_employment_documents, public.employment_document_templates,
--   public.indonesian_public_holiday_entries, public.branch_localization_overrides,
--   public.tenant_localization_settings CASCADE;
-- =============================================================================
