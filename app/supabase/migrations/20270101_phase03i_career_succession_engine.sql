-- =============================================================================
-- NEXHR PHASE 03I — CAREER DEVELOPMENT & SUCCESSION PLANNING ENGINE
-- Migration #62 | Strictly Additive & Idempotent | Supabase-First SSOT
--
-- Reuses existing Phase 00–03H schema (strictly non-destructive):
--   tenants, branches, divisions, departments, job_levels, positions,
--   employees, employee_org_assignments, reporting_lines, memberships,
--   permissions, employee_movements,
--   optional defensive FKs to Phase 03G (performance_competencies, performance_final_ratings)
--   and Phase 03H (lnd_development_plans, lnd_training_catalog, lnd_certifications,
--   lnd_training_programs) with ON DELETE SET NULL.
--
-- Security, Confidentiality & Indonesian Employment Compliance:
--   - RLS enabled on ALL 43 Phase 03I tables; ZERO policies for `anon`.
--   - Direct client INSERT/UPDATE/DELETE blocked (`WITH CHECK (false)`); all writes via SECURITY DEFINER RPCs.
--   - Private storage bucket `career-documents` (tenant + owner/HR isolated).
--   - Strict confidentiality on talent_pool_*, critical_positions, succession_* (hidden from general employees).
--   - Internal mobility applications strictly isolated (owner + authorized HR/approver only; zero peer leak).
--   - NO auto-promotion, NO auto-position-change, NO auto High-Potential designation without approval.
--   - Historical readiness & career path versions remain immutable when tenant criteria change.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Granular Phase 03I Career & Succession Permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('career.self.view', 'career_succession', 'Lihat profil karier, jalur karier, progres, kesiapan promosi, dan lamaran internal pribadi', FALSE),
  ('career.self.apply', 'career_succession', 'Ajukan tujuan karier, milestone, dan lamaran mobilitas internal pribadi', FALSE),
  ('career.team.view', 'career_succession', 'Lihat progres karier dan kesiapan promosi tim/departemen sesuai jalur pelaporan', TRUE),
  ('career.path.manage', 'career_succession', 'Kelola jalur karier, tahapan, syarat kompetensi, dan versi jalur karier', TRUE),
  ('career.progression.approve', 'career_succession', 'Nilai dan setujui progres karier serta rekomendasi kesiapan promosi', TRUE),
  ('career.mobility.manage', 'career_succession', 'Kelola lowongan internal, screening kandidat, konflik kepentingan, dan keputusan mobilitas', TRUE),
  ('career.talent.view', 'career_succession', 'Lihat informasi talent pool sesuai otorisasi terbatas', TRUE),
  ('career.talent.manage', 'career_succession', 'Kelola talent pool, nominasi, evaluasi potensi, dan persetujuan anggota', TRUE),
  ('career.critical.manage', 'career_succession', 'Kelola pemetaan posisi kritis, risiko kekosongan, dan skor kritikalitas', TRUE),
  ('career.succession.view', 'career_succession', 'Lihat rencana suksesi dan tingkat kesiapan penerus jabatan kritis', TRUE),
  ('career.succession.manage', 'career_succession', 'Kelola rencana suksesi, nominasi kandidat penerus, asesmen, dan aksi pengembangan', TRUE),
  ('career.approval.delegate', 'career_succession', 'Delegasikan persetujuan karier dan suksesi sesuai kebijakan tenant', TRUE),
  ('career.analytics.view', 'career_succession', 'Lihat analitik jalur karier, mobilitas, talent pool, dan cakupan suksesi', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Tenant Configurable Policy & Readiness Settings
CREATE TABLE IF NOT EXISTS public.career_tenant_settings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  allow_employee_career_goal boolean NOT NULL DEFAULT true,
  allow_internal_mobility_apply boolean NOT NULL DEFAULT true,
  allow_self_approval boolean NOT NULL DEFAULT false CHECK (allow_self_approval = false),
  require_hr_approval_for_progression boolean NOT NULL DEFAULT true,
  require_hr_approval_for_talent_pool boolean NOT NULL DEFAULT true,
  max_concurrent_succession_nominations integer NOT NULL DEFAULT 2 CHECK (max_concurrent_succession_nominations BETWEEN 1 AND 10),
  readiness_formula_version text NOT NULL DEFAULT 'career-readiness-v1',
  promo_criteria_weights_json jsonb NOT NULL DEFAULT '{"performance":25,"competency":25,"experience":20,"training":15,"certification":15}'::jsonb,
  succession_criteria_weights_json jsonb NOT NULL DEFAULT '{"performance":20,"competency":20,"experience":15,"leadership":20,"development":15,"training_cert":10}'::jsonb,
  delegated_approver_user_id uuid NULL REFERENCES auth.users(id),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Career Path Management Tables (4.1)
CREATE TABLE IF NOT EXISTS public.career_paths (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  path_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL DEFAULT 'SPECIALIST'
    CHECK (category IN ('VERTICAL', 'HORIZONTAL', 'SPECIALIST', 'MANAGERIAL', 'LEADERSHIP', 'CROSS_FUNCTIONAL')),
  description text NOT NULL DEFAULT '',
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  current_version integer NOT NULL DEFAULT 1 CHECK (current_version >= 1),
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'ACTIVE', 'ARCHIVED')),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, path_code)
);

CREATE TABLE IF NOT EXISTS public.career_path_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  career_path_id uuid NOT NULL REFERENCES public.career_paths(id) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  title text NOT NULL,
  category text NOT NULL,
  description text NOT NULL DEFAULT '',
  snapshot_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  change_summary text NOT NULL DEFAULT '',
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (career_path_id, version_number)
);

CREATE TABLE IF NOT EXISTS public.career_path_stages (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  career_path_id uuid NOT NULL REFERENCES public.career_paths(id) ON DELETE RESTRICT,
  stage_order integer NOT NULL CHECK (stage_order >= 1),
  stage_title text NOT NULL,
  job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  min_tenure_months integer NOT NULL DEFAULT 12 CHECK (min_tenure_months >= 0),
  description text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (career_path_id, stage_order)
);

CREATE TABLE IF NOT EXISTS public.career_path_requirements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  career_path_id uuid NOT NULL REFERENCES public.career_paths(id) ON DELETE RESTRICT,
  stage_id uuid NULL REFERENCES public.career_path_stages(id) ON DELETE SET NULL,
  requirement_type text NOT NULL CHECK (requirement_type IN ('EXPERIENCE', 'COMPETENCY', 'CERTIFICATION', 'TRAINING', 'PERFORMANCE', 'PORTFOLIO')),
  title text NOT NULL,
  min_threshold numeric(8,2) NULL,
  lnd_catalog_id uuid NULL REFERENCES public.lnd_training_catalog(id) ON DELETE SET NULL,
  lnd_certification_id uuid NULL REFERENCES public.lnd_certifications(id) ON DELETE SET NULL,
  is_mandatory boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_path_position_mappings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  career_path_id uuid NOT NULL REFERENCES public.career_paths(id) ON DELETE RESTRICT,
  stage_id uuid NULL REFERENCES public.career_path_stages(id) ON DELETE SET NULL,
  source_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  target_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  source_job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  target_job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_path_competencies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  career_path_id uuid NOT NULL REFERENCES public.career_paths(id) ON DELETE RESTRICT,
  stage_id uuid NULL REFERENCES public.career_path_stages(id) ON DELETE SET NULL,
  competency_id uuid NULL REFERENCES public.performance_competencies(id) ON DELETE SET NULL,
  competency_code text NOT NULL DEFAULT '',
  competency_title text NOT NULL,
  required_level numeric(4,2) NOT NULL DEFAULT 3.00 CHECK (required_level > 0),
  weight_pct numeric(5,2) NOT NULL DEFAULT 25.00 CHECK (weight_pct > 0 AND weight_pct <= 100),
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Career Progression Tables (4.2)
CREATE TABLE IF NOT EXISTS public.career_progressions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  career_path_id uuid NULL REFERENCES public.career_paths(id) ON DELETE SET NULL,
  career_path_version_id uuid NULL REFERENCES public.career_path_versions(id) ON DELETE SET NULL,
  current_stage_id uuid NULL REFERENCES public.career_path_stages(id) ON DELETE SET NULL,
  current_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  target_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  career_goal text NOT NULL,
  progress_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (progress_pct BETWEEN 0 AND 100),
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'ACTIVE', 'PENDING_REVIEW', 'REVISION_REQUESTED', 'APPROVED', 'COMPLETED', 'ARCHIVED')),
  auto_position_change_blocked boolean NOT NULL DEFAULT true CHECK (auto_position_change_blocked = true),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_progression_milestones (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  progression_id uuid NOT NULL REFERENCES public.career_progressions(id) ON DELETE RESTRICT,
  title text NOT NULL,
  requirement_summary text NOT NULL DEFAULT '',
  linked_lnd_idp_id uuid NULL REFERENCES public.lnd_development_plans(id) ON DELETE SET NULL,
  target_date date NULL,
  completion_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (completion_pct BETWEEN 0 AND 100),
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'WAIVED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_progression_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  progression_id uuid NOT NULL REFERENCES public.career_progressions(id) ON DELETE RESTRICT,
  assessor_role text NOT NULL CHECK (assessor_role IN ('MANAGER', 'HR')),
  assessor_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  readiness_rating numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (readiness_rating BETWEEN 0 AND 100),
  summary text NOT NULL,
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_progression_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  progression_id uuid NOT NULL REFERENCES public.career_progressions(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  previous_progress_pct numeric(5,2) NULL,
  new_progress_pct numeric(5,2) NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_progression_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  progression_id uuid NOT NULL REFERENCES public.career_progressions(id) ON DELETE RESTRICT,
  reviewer_role text NOT NULL CHECK (reviewer_role IN ('MANAGER', 'DEPT_HEAD', 'HR', 'MANAGEMENT', 'DELEGATE')),
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'REVISION_REQUESTED')),
  reason text NOT NULL DEFAULT '',
  effective_date date NULL,
  delegated_from_user_id uuid NULL REFERENCES auth.users(id),
  reviewed_by uuid NOT NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Promotion Readiness Tables (4.3)
CREATE TABLE IF NOT EXISTS public.promotion_readiness_criteria (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  criterion_code text NOT NULL,
  title text NOT NULL,
  criterion_type text NOT NULL CHECK (criterion_type IN ('PERFORMANCE', 'COMPETENCY', 'EXPERIENCE', 'TRAINING', 'CERTIFICATION', 'JOB_LEVEL')),
  target_job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  weight_pct numeric(5,2) NOT NULL DEFAULT 20.00 CHECK (weight_pct > 0 AND weight_pct <= 100),
  min_required_score numeric(5,2) NOT NULL DEFAULT 70.00 CHECK (min_required_score BETWEEN 0 AND 100),
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, criterion_code)
);

CREATE TABLE IF NOT EXISTS public.promotion_readiness_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  target_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  target_job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  career_progression_id uuid NULL REFERENCES public.career_progressions(id) ON DELETE SET NULL,
  linked_performance_rating_id uuid NULL REFERENCES public.performance_final_ratings(id) ON DELETE SET NULL,
  formula_version text NOT NULL DEFAULT 'career-readiness-v1',
  criteria_snapshot_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  readiness_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (readiness_score BETWEEN 0 AND 100),
  readiness_band text NOT NULL DEFAULT 'DEVELOPMENT_REQUIRED'
    CHECK (readiness_band IN ('READY_NOW', 'READY_WITHIN_1_YEAR', 'READY_WITHIN_2_YEARS', 'DEVELOPMENT_REQUIRED', 'NOT_CURRENTLY_READY')),
  is_eligible boolean NOT NULL DEFAULT false,
  eligibility_notes text NOT NULL DEFAULT '',
  is_recommendation_only boolean NOT NULL DEFAULT true CHECK (is_recommendation_only = true),
  auto_promotion_blocked boolean NOT NULL DEFAULT true CHECK (auto_promotion_blocked = true),
  perf_03g_verified boolean NOT NULL DEFAULT false,
  lnd_03h_verified boolean NOT NULL DEFAULT false,
  dependency_notice text NOT NULL DEFAULT 'Hasil kesiapan promosi adalah rekomendasi pendukung keputusan (bukan keputusan promosi otomatis).',
  manager_recommendation text NOT NULL DEFAULT '',
  hr_review_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'SUBMITTED', 'MANAGER_RECOMMENDED', 'HR_REVIEWED', 'APPROVED', 'REVISION_REQUESTED', 'REJECTED')),
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  reviewed_by uuid NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.promotion_readiness_results (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.promotion_readiness_assessments(id) ON DELETE RESTRICT,
  criterion_type text NOT NULL,
  criterion_title text NOT NULL,
  raw_score numeric(5,2) NOT NULL CHECK (raw_score BETWEEN 0 AND 100),
  weight_pct numeric(5,2) NOT NULL CHECK (weight_pct BETWEEN 0 AND 100),
  weighted_score numeric(6,2) NOT NULL,
  data_source text NOT NULL DEFAULT 'MANUAL_VERIFIED'
    CHECK (data_source IN ('ACTUAL_03G', 'ACTUAL_03H', 'ACTUAL_CORE_HR', 'MANUAL_VERIFIED', 'DEPENDENCY_UNAVAILABLE')),
  explanation text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.promotion_readiness_evidence (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.promotion_readiness_assessments(id) ON DELETE RESTRICT,
  evidence_type text NOT NULL CHECK (evidence_type IN ('PERFORMANCE', 'COMPETENCY', 'TRAINING', 'CERTIFICATION', 'EXPERIENCE', 'DOCUMENT')),
  title text NOT NULL,
  document_storage_path text NULL,
  verified_flag boolean NOT NULL DEFAULT false,
  submitted_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.promotion_readiness_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.promotion_readiness_assessments(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  score_snapshot numeric(5,2) NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 6. Internal Mobility Tables (4.4)
CREATE TABLE IF NOT EXISTS public.internal_mobility_opportunities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  opportunity_code text NOT NULL,
  title text NOT NULL,
  mobility_type text NOT NULL CHECK (mobility_type IN ('DEPARTMENT_TRANSFER', 'POSITION_TRANSFER', 'CROSS_FUNCTIONAL', 'STRETCH_ROLE', 'PROMOTION_OPENING')),
  position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  min_tenure_months integer NOT NULL DEFAULT 6 CHECK (min_tenure_months >= 0),
  description text NOT NULL DEFAULT '',
  requirements_summary text NOT NULL DEFAULT '',
  closing_date date NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED', 'CANCELLED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, opportunity_code)
);

CREATE TABLE IF NOT EXISTS public.internal_mobility_requests (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  mobility_type text NOT NULL CHECK (mobility_type IN ('DEPARTMENT_TRANSFER', 'POSITION_TRANSFER', 'CROSS_FUNCTIONAL', 'STRETCH_ROLE')),
  target_department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  target_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  motivation text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('DRAFT', 'SUBMITTED', 'UNDER_REVIEW', 'APPROVED', 'REJECTED', 'CANCELLED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.internal_mobility_applications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  opportunity_id uuid NULL REFERENCES public.internal_mobility_opportunities(id) ON DELETE SET NULL,
  request_id uuid NULL REFERENCES public.internal_mobility_requests(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  is_eligible boolean NOT NULL DEFAULT true,
  eligibility_note text NOT NULL DEFAULT '',
  has_conflict_of_interest boolean NOT NULL DEFAULT false,
  conflict_note text NOT NULL DEFAULT '',
  cover_note text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'SUBMITTED'
    CHECK (status IN ('DRAFT', 'SUBMITTED', 'ELIGIBLE_SCREENED', 'ASSESSMENT_IN_PROGRESS', 'MANAGER_APPROVED', 'HR_APPROVED', 'SELECTED', 'REJECTED', 'WITHDRAWN', 'CANCELLED')),
  effective_date date NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.internal_mobility_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  application_id uuid NOT NULL REFERENCES public.internal_mobility_applications(id) ON DELETE RESTRICT,
  screening_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (screening_score BETWEEN 0 AND 100),
  conflict_verified_clear boolean NOT NULL DEFAULT true,
  assessor_notes text NOT NULL DEFAULT '',
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.internal_mobility_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  application_id uuid NOT NULL REFERENCES public.internal_mobility_applications(id) ON DELETE RESTRICT,
  approver_stage text NOT NULL CHECK (approver_stage IN ('CURRENT_MANAGER', 'RECEIVING_MANAGER', 'HR', 'MANAGEMENT', 'DELEGATE')),
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'REVISION_REQUESTED')),
  reason text NOT NULL DEFAULT '',
  effective_date date NULL,
  approved_by uuid NOT NULL REFERENCES auth.users(id),
  approved_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.internal_mobility_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  application_id uuid NOT NULL REFERENCES public.internal_mobility_applications(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Talent Pool Tables (4.5) — Strictly Confidential Access
CREATE TABLE IF NOT EXISTS public.talent_pools (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  pool_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL CHECK (category IN ('EMERGING_TALENT', 'HIGH_POTENTIAL', 'LEADERSHIP_PIPELINE', 'SPECIALIST_PIPELINE', 'CRITICAL_SKILL_PIPELINE')),
  description text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, pool_code)
);

CREATE TABLE IF NOT EXISTS public.talent_pool_criteria (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  talent_pool_id uuid NOT NULL REFERENCES public.talent_pools(id) ON DELETE RESTRICT,
  criterion_title text NOT NULL,
  min_performance_score numeric(5,2) NULL,
  min_readiness_score numeric(5,2) NULL,
  requires_explicit_approval boolean NOT NULL DEFAULT true CHECK (requires_explicit_approval = true),
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.talent_pool_members (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  talent_pool_id uuid NOT NULL REFERENCES public.talent_pools(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  nomination_reason text NOT NULL DEFAULT '',
  potential_label text NOT NULL DEFAULT 'PENDING_ASSESSMENT',
  development_focus text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'NOMINATED'
    CHECK (status IN ('NOMINATED', 'ASSESSED', 'PENDING_APPROVAL', 'APPROVED', 'DEFERRED', 'EXITED', 'REJECTED')),
  nominated_by uuid NOT NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, talent_pool_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.talent_pool_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  member_id uuid NOT NULL REFERENCES public.talent_pool_members(id) ON DELETE RESTRICT,
  potential_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (potential_score BETWEEN 0 AND 100),
  readiness_notes text NOT NULL DEFAULT '',
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.talent_pool_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  member_id uuid NOT NULL REFERENCES public.talent_pool_members(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Critical Position Mapping Tables (4.6)
CREATE TABLE IF NOT EXISTS public.critical_position_criteria (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  criteria_code text NOT NULL,
  title text NOT NULL,
  business_impact_weight numeric(5,2) NOT NULL DEFAULT 30.00 CHECK (business_impact_weight BETWEEN 0 AND 100),
  dependency_weight numeric(5,2) NOT NULL DEFAULT 25.00 CHECK (dependency_weight BETWEEN 0 AND 100),
  skill_scarcity_weight numeric(5,2) NOT NULL DEFAULT 25.00 CHECK (skill_scarcity_weight BETWEEN 0 AND 100),
  vacancy_risk_weight numeric(5,2) NOT NULL DEFAULT 20.00 CHECK (vacancy_risk_weight BETWEEN 0 AND 100),
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, criteria_code)
);

CREATE TABLE IF NOT EXISTS public.critical_positions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  position_id uuid NOT NULL REFERENCES public.positions(id) ON DELETE RESTRICT,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  criteria_id uuid NULL REFERENCES public.critical_position_criteria(id) ON DELETE SET NULL,
  business_impact_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (business_impact_score BETWEEN 0 AND 100),
  dependency_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (dependency_score BETWEEN 0 AND 100),
  skill_scarcity_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (skill_scarcity_score BETWEEN 0 AND 100),
  vacancy_risk_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (vacancy_risk_score BETWEEN 0 AND 100),
  criticality_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (criticality_score BETWEEN 0 AND 100),
  criticality_tier text NOT NULL DEFAULT 'CRITICAL_MEDIUM'
    CHECK (criticality_tier IN ('CRITICAL_HIGH', 'CRITICAL_MEDIUM', 'KEY_OPERATIONAL', 'STANDARD')),
  is_level_independent boolean NOT NULL DEFAULT true CHECK (is_level_independent = true),
  rationale text NOT NULL DEFAULT '',
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'ARCHIVED')),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, position_id)
);

CREATE TABLE IF NOT EXISTS public.critical_position_risk_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  critical_position_id uuid NOT NULL REFERENCES public.critical_positions(id) ON DELETE RESTRICT,
  incumbent_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  vacancy_risk_level text NOT NULL DEFAULT 'MEDIUM' CHECK (vacancy_risk_level IN ('LOW', 'MEDIUM', 'HIGH', 'IMMEDIATE')),
  mitigation_plan text NOT NULL DEFAULT '',
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.critical_position_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  critical_position_id uuid NOT NULL REFERENCES public.critical_positions(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  criticality_score numeric(5,2) NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 9. Succession Planning Tables (4.7) — Strictly Restricted Access & Non-Overwriting Assessments
CREATE TABLE IF NOT EXISTS public.succession_readiness_levels (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  level_code text NOT NULL CHECK (level_code IN ('READY_NOW', 'READY_WITHIN_1_YEAR', 'READY_WITHIN_2_YEARS', 'DEVELOPMENT_REQUIRED', 'NOT_CURRENTLY_READY')),
  display_label text NOT NULL,
  rank_order integer NOT NULL CHECK (rank_order >= 1),
  description text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  UNIQUE (tenant_id, level_code)
);

CREATE TABLE IF NOT EXISTS public.succession_plans (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_code text NOT NULL,
  title text NOT NULL,
  horizon_label text NOT NULL DEFAULT '2026-2028',
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'IN_REVIEW', 'APPROVED', 'ARCHIVED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, plan_code)
);

CREATE TABLE IF NOT EXISTS public.succession_plan_positions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  succession_plan_id uuid NOT NULL REFERENCES public.succession_plans(id) ON DELETE RESTRICT,
  critical_position_id uuid NULL REFERENCES public.critical_positions(id) ON DELETE SET NULL,
  position_id uuid NOT NULL REFERENCES public.positions(id) ON DELETE RESTRICT,
  incumbent_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  target_successor_count integer NOT NULL DEFAULT 2 CHECK (target_successor_count BETWEEN 1 AND 10),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (succession_plan_id, position_id)
);

CREATE TABLE IF NOT EXISTS public.succession_candidates (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  plan_position_id uuid NOT NULL REFERENCES public.succession_plan_positions(id) ON DELETE RESTRICT,
  candidate_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  readiness_level_code text NOT NULL DEFAULT 'DEVELOPMENT_REQUIRED'
    CHECK (readiness_level_code IN ('READY_NOW', 'READY_WITHIN_1_YEAR', 'READY_WITHIN_2_YEARS', 'DEVELOPMENT_REQUIRED', 'NOT_CURRENTLY_READY')),
  readiness_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (readiness_score BETWEEN 0 AND 100),
  multi_position_conflict_count integer NOT NULL DEFAULT 0,
  conflict_warning text NOT NULL DEFAULT '',
  is_nomination_only boolean NOT NULL DEFAULT true CHECK (is_nomination_only = true),
  nomination_status text NOT NULL DEFAULT 'NOMINATED'
    CHECK (nomination_status IN ('NOMINATED', 'ASSESSED', 'PENDING_APPROVAL', 'APPROVED', 'DEFERRED', 'REJECTED', 'REMOVED')),
  nominated_by uuid NOT NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (plan_position_id, candidate_employee_id)
);

CREATE TABLE IF NOT EXISTS public.succession_candidate_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  candidate_id uuid NOT NULL REFERENCES public.succession_candidates(id) ON DELETE RESTRICT,
  formula_version text NOT NULL DEFAULT 'career-readiness-v1',
  criteria_snapshot_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  performance_score numeric(5,2) NOT NULL DEFAULT 0.00,
  competency_score numeric(5,2) NOT NULL DEFAULT 0.00,
  experience_score numeric(5,2) NOT NULL DEFAULT 0.00,
  leadership_score numeric(5,2) NOT NULL DEFAULT 0.00,
  development_score numeric(5,2) NOT NULL DEFAULT 0.00,
  training_cert_score numeric(5,2) NOT NULL DEFAULT 0.00,
  overall_readiness_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (overall_readiness_score BETWEEN 0 AND 100),
  readiness_level_code text NOT NULL
    CHECK (readiness_level_code IN ('READY_NOW', 'READY_WITHIN_1_YEAR', 'READY_WITHIN_2_YEARS', 'DEVELOPMENT_REQUIRED', 'NOT_CURRENTLY_READY')),
  evidence_notes text NOT NULL DEFAULT '',
  dependency_notice text NOT NULL DEFAULT '',
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.succession_development_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  candidate_id uuid NOT NULL REFERENCES public.succession_candidates(id) ON DELETE RESTRICT,
  action_type text NOT NULL CHECK (action_type IN ('COMPETENCY_DEVELOPMENT', 'LEADERSHIP_DEVELOPMENT', 'MENTORING', 'COACHING', 'TRAINING', 'JOB_ROTATION', 'STRETCH_ASSIGNMENT')),
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  mentor_or_coach_name text NULL,
  linked_lnd_idp_id uuid NULL REFERENCES public.lnd_development_plans(id) ON DELETE SET NULL,
  linked_lnd_program_id uuid NULL REFERENCES public.lnd_training_programs(id) ON DELETE SET NULL,
  lnd_integration_status text NOT NULL DEFAULT 'PLANNED' CHECK (lnd_integration_status IN ('LINKED_03H', 'DEPENDENCY_UNAVAILABLE', 'PLANNED')),
  due_date date NULL,
  completion_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (completion_pct BETWEEN 0 AND 100),
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.succession_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  succession_plan_id uuid NULL REFERENCES public.succession_plans(id) ON DELETE SET NULL,
  candidate_id uuid NULL REFERENCES public.succession_candidates(id) ON DELETE SET NULL,
  reviewer_role text NOT NULL CHECK (reviewer_role IN ('MANAGER', 'DEPT_HEAD', 'HR', 'MANAGEMENT', 'DELEGATE')),
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'REVISION_REQUESTED')),
  reason text NOT NULL DEFAULT '',
  effective_date date NULL,
  delegated_from_user_id uuid NULL REFERENCES auth.users(id),
  reviewed_by uuid NOT NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.succession_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NOT NULL,
  previous_status text NULL,
  new_status text NOT NULL,
  reason text NOT NULL DEFAULT '',
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 10. Career Analytics Snapshots & Immutable Audit Logs (4.8)
CREATE TABLE IF NOT EXISTS public.career_analytics_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  snapshot_period text NOT NULL,
  snapshot_kind text NOT NULL DEFAULT 'HISTORICAL_SNAPSHOT' CHECK (snapshot_kind IN ('ACTUAL_LIVE', 'HISTORICAL_SNAPSHOT', 'FORECAST')),
  metrics_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  generated_by uuid NOT NULL REFERENCES auth.users(id),
  generated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NOT NULL,
  action_type text NOT NULL,
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  previous_data jsonb NULL,
  new_data jsonb NULL,
  reason text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.career_status_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NOT NULL,
  previous_status text NULL,
  new_status text NOT NULL,
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  reason text NOT NULL DEFAULT '',
  changed_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_career_paths_tenant ON public.career_paths(tenant_id, status, category);
CREATE INDEX IF NOT EXISTS idx_career_prog_emp ON public.career_progressions(tenant_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_promo_readiness_emp ON public.promotion_readiness_assessments(tenant_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_mobility_opps_tenant ON public.internal_mobility_opportunities(tenant_id, status, mobility_type);
CREATE INDEX IF NOT EXISTS idx_mobility_apps_emp ON public.internal_mobility_applications(tenant_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_talent_members_lookup ON public.talent_pool_members(tenant_id, talent_pool_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_critical_pos_tenant ON public.critical_positions(tenant_id, criticality_tier, status);
CREATE INDEX IF NOT EXISTS idx_succ_candidates_lookup ON public.succession_candidates(tenant_id, candidate_employee_id, readiness_level_code, nomination_status);
CREATE INDEX IF NOT EXISTS idx_career_audit_tenant ON public.career_audit_logs(tenant_id, created_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_career_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Log audit dan riwayat status karier/suksesi bersifat immutable dan tidak dapat diubah/dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_career_audit_logs ON public.career_audit_logs;
CREATE TRIGGER trg_block_career_audit_logs
  BEFORE UPDATE OR DELETE ON public.career_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_career_audit_mutation();

DROP TRIGGER IF EXISTS trg_block_career_status_history ON public.career_status_history;
CREATE TRIGGER trg_block_career_status_history
  BEFORE UPDATE OR DELETE ON public.career_status_history
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_career_audit_mutation();

-- 11. Security Context & Verified Manager Helpers
CREATE OR REPLACE FUNCTION public.fn_career_is_verified_manager(
  p_tenant_id uuid,
  p_manager_emp_id uuid,
  p_target_emp_id uuid
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
  SELECT p_manager_emp_id IS NOT NULL
    AND p_target_emp_id IS NOT NULL
    AND p_manager_emp_id <> p_target_emp_id
    AND (
      EXISTS (
        SELECT 1 FROM public.reporting_lines rl
        WHERE rl.tenant_id = p_tenant_id AND rl.employee_id = p_target_emp_id
          AND rl.manager_employee_id = p_manager_emp_id AND rl.is_active = true
      )
      OR EXISTS (
        SELECT 1 FROM public.employees e
        WHERE e.tenant_id = p_tenant_id AND e.id = p_target_emp_id
          AND e.manager_employee_id = p_manager_emp_id
      )
      OR EXISTS (
        SELECT 1 FROM public.employee_org_assignments oa
        WHERE oa.tenant_id = p_tenant_id AND oa.employee_id = p_target_emp_id
          AND oa.is_current = true AND oa.manager_employee_id = p_manager_emp_id
      )
      OR EXISTS (
        SELECT 1 FROM public.employees emp
        JOIN public.departments d ON d.id = emp.department_id AND d.tenant_id = emp.tenant_id
        WHERE emp.tenant_id = p_tenant_id AND emp.id = p_target_emp_id
          AND d.head_employee_id = p_manager_emp_id
      )
    );
$$;

CREATE OR REPLACE FUNCTION public.fn_career_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  employee_id uuid,
  branch_id uuid,
  department_id uuid,
  can_view_team boolean,
  can_manage_path boolean,
  can_approve_progression boolean,
  can_manage_mobility boolean,
  can_view_talent boolean,
  can_manage_talent boolean,
  can_manage_critical boolean,
  can_view_succession boolean,
  can_manage_succession boolean,
  can_view_analytics boolean,
  is_delegate boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_branch_id uuid;
  v_dept_id uuid;
  v_delegate boolean := false;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Sesi autentikasi tidak ditemukan.';
  END IF;
  SELECT m.employee_id INTO v_emp_id
  FROM public.memberships m
  WHERE m.user_id = auth.uid()
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;
  IF v_emp_id IS NOT NULL THEN
    SELECT e.branch_id, e.department_id INTO v_branch_id, v_dept_id
    FROM public.employees e WHERE e.tenant_id = p_tenant_id AND e.id = v_emp_id;
  END IF;

  SELECT EXISTS (
    SELECT 1 FROM public.career_tenant_settings s
    WHERE s.tenant_id = p_tenant_id AND s.delegated_approver_user_id = auth.uid()
  ) INTO v_delegate;

  RETURN QUERY SELECT
    v_emp_id,
    v_branch_id,
    v_dept_id,
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.team.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.path.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (v_delegate
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.progression.approve', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.talent.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.talent.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.talent.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.critical.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.succession.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.succession.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (v_delegate
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.succession.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'career.analytics.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    v_delegate;
END;
$$;

-- 12. Zero-Trust RLS Policies Across ALL 43 Phase 03I Tables (ZERO anon access)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'career_tenant_settings', 'career_paths', 'career_path_versions', 'career_path_stages',
    'career_path_requirements', 'career_path_position_mappings', 'career_path_competencies',
    'career_progressions', 'career_progression_milestones', 'career_progression_assessments',
    'career_progression_history', 'career_progression_approvals',
    'promotion_readiness_criteria', 'promotion_readiness_assessments', 'promotion_readiness_results',
    'promotion_readiness_evidence', 'promotion_readiness_history',
    'internal_mobility_opportunities', 'internal_mobility_requests', 'internal_mobility_applications',
    'internal_mobility_assessments', 'internal_mobility_approvals', 'internal_mobility_history',
    'talent_pools', 'talent_pool_criteria', 'talent_pool_members', 'talent_pool_assessments', 'talent_pool_history',
    'critical_position_criteria', 'critical_positions', 'critical_position_risk_assessments', 'critical_position_history',
    'succession_readiness_levels', 'succession_plans', 'succession_plan_positions', 'succession_candidates',
    'succession_candidate_assessments', 'succession_development_actions', 'succession_approvals', 'succession_history',
    'career_analytics_snapshots', 'career_audit_logs', 'career_status_history'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', tbl, tbl);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated
      USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid()
            AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (m.expires_at IS NULL OR m.expires_at > now())
        )
      )
    $p$, tbl, tbl, tbl);

    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_insert ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_insert ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_update ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_update ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_delete ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_delete ON public.%I FOR DELETE TO authenticated USING (false)', tbl, tbl);
  END LOOP;
END $$;

-- Tight Row-Level Confidentiality on Sensitive Tables
-- Career Paths (active readable by tenant; draft only to managers/path admins)
DROP POLICY IF EXISTS career_paths_tenant_read ON public.career_paths;
CREATE POLICY career_paths_tenant_read ON public.career_paths
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_paths.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        career_paths.status = 'ACTIVE'
        OR public.rpc_check_tenant_permission_v2(career_paths.tenant_id, 'career.path.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(career_paths.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DO $$
DECLARE
  cp_child text;
BEGIN
  FOREACH cp_child IN ARRAY ARRAY[
    'career_path_versions', 'career_path_stages', 'career_path_requirements',
    'career_path_position_mappings', 'career_path_competencies'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', cp_child, cp_child);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          JOIN public.career_paths cp ON cp.id = %I.career_path_id
          WHERE m.user_id = auth.uid() AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (
              cp.status = 'ACTIVE'
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.path.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, cp_child, cp_child, cp_child, cp_child, cp_child, cp_child);
  END LOOP;
END $$;

-- Career Progressions & Child Tables (owner, verified manager, HR/approver)
DROP POLICY IF EXISTS career_progressions_tenant_read ON public.career_progressions;
CREATE POLICY career_progressions_tenant_read ON public.career_progressions
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_progressions.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = career_progressions.employee_id
        OR public.fn_career_is_verified_manager(career_progressions.tenant_id, m.employee_id, career_progressions.employee_id)
        OR public.rpc_check_tenant_permission_v2(career_progressions.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(career_progressions.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS career_progression_milestones_tenant_read ON public.career_progression_milestones;
CREATE POLICY career_progression_milestones_tenant_read ON public.career_progression_milestones
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.career_progressions cp ON cp.id = career_progression_milestones.progression_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_progression_milestones.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = cp.employee_id
        OR public.fn_career_is_verified_manager(cp.tenant_id, m.employee_id, cp.employee_id)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS career_progression_assessments_tenant_read ON public.career_progression_assessments;
CREATE POLICY career_progression_assessments_tenant_read ON public.career_progression_assessments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.career_progressions cp ON cp.id = career_progression_assessments.progression_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_progression_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = cp.employee_id
        OR public.fn_career_is_verified_manager(cp.tenant_id, m.employee_id, cp.employee_id)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS career_progression_approvals_tenant_read ON public.career_progression_approvals;
CREATE POLICY career_progression_approvals_tenant_read ON public.career_progression_approvals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.career_progressions cp ON cp.id = career_progression_approvals.progression_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_progression_approvals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = cp.employee_id
        OR public.fn_career_is_verified_manager(cp.tenant_id, m.employee_id, cp.employee_id)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS career_progression_history_tenant_read ON public.career_progression_history;
CREATE POLICY career_progression_history_tenant_read ON public.career_progression_history
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.career_progressions cp ON cp.id = career_progression_history.progression_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = career_progression_history.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = cp.employee_id
        OR public.fn_career_is_verified_manager(cp.tenant_id, m.employee_id, cp.employee_id)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(cp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- Promotion Readiness (owner, verified manager, HR/approver)
DROP POLICY IF EXISTS promotion_readiness_assessments_tenant_read ON public.promotion_readiness_assessments;
CREATE POLICY promotion_readiness_assessments_tenant_read ON public.promotion_readiness_assessments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = promotion_readiness_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = promotion_readiness_assessments.employee_id
        OR public.fn_career_is_verified_manager(promotion_readiness_assessments.tenant_id, m.employee_id, promotion_readiness_assessments.employee_id)
        OR public.rpc_check_tenant_permission_v2(promotion_readiness_assessments.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(promotion_readiness_assessments.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS promotion_readiness_results_tenant_read ON public.promotion_readiness_results;
CREATE POLICY promotion_readiness_results_tenant_read ON public.promotion_readiness_results
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.promotion_readiness_assessments a ON a.id = promotion_readiness_results.assessment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = promotion_readiness_results.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = a.employee_id
        OR public.fn_career_is_verified_manager(a.tenant_id, m.employee_id, a.employee_id)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS promotion_readiness_evidence_tenant_read ON public.promotion_readiness_evidence;
CREATE POLICY promotion_readiness_evidence_tenant_read ON public.promotion_readiness_evidence
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.promotion_readiness_assessments a ON a.id = promotion_readiness_evidence.assessment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = promotion_readiness_evidence.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = a.employee_id
        OR public.fn_career_is_verified_manager(a.tenant_id, m.employee_id, a.employee_id)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS promotion_readiness_history_tenant_read ON public.promotion_readiness_history;
CREATE POLICY promotion_readiness_history_tenant_read ON public.promotion_readiness_history
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.promotion_readiness_assessments a ON a.id = promotion_readiness_history.assessment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = promotion_readiness_history.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = a.employee_id
        OR public.fn_career_is_verified_manager(a.tenant_id, m.employee_id, a.employee_id)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(a.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- Internal Mobility Confidentiality (OPEN opportunities readable by tenant; applications/assessments/approvals NEVER leaked to peers)
DROP POLICY IF EXISTS internal_mobility_opportunities_tenant_read ON public.internal_mobility_opportunities;
CREATE POLICY internal_mobility_opportunities_tenant_read ON public.internal_mobility_opportunities
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_opportunities.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        internal_mobility_opportunities.status = 'OPEN'
        OR public.rpc_check_tenant_permission_v2(internal_mobility_opportunities.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(internal_mobility_opportunities.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS internal_mobility_requests_tenant_read ON public.internal_mobility_requests;
CREATE POLICY internal_mobility_requests_tenant_read ON public.internal_mobility_requests
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_requests.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = internal_mobility_requests.employee_id
        OR public.fn_career_is_verified_manager(internal_mobility_requests.tenant_id, m.employee_id, internal_mobility_requests.employee_id)
        OR public.rpc_check_tenant_permission_v2(internal_mobility_requests.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(internal_mobility_requests.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS internal_mobility_applications_tenant_read ON public.internal_mobility_applications;
CREATE POLICY internal_mobility_applications_tenant_read ON public.internal_mobility_applications
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_applications.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = internal_mobility_applications.employee_id
        OR public.fn_career_is_verified_manager(internal_mobility_applications.tenant_id, m.employee_id, internal_mobility_applications.employee_id)
        OR public.rpc_check_tenant_permission_v2(internal_mobility_applications.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(internal_mobility_applications.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS internal_mobility_assessments_tenant_read ON public.internal_mobility_assessments;
CREATE POLICY internal_mobility_assessments_tenant_read ON public.internal_mobility_assessments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.internal_mobility_applications app ON app.id = internal_mobility_assessments.application_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.fn_career_is_verified_manager(app.tenant_id, m.employee_id, app.employee_id)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS internal_mobility_approvals_tenant_read ON public.internal_mobility_approvals;
CREATE POLICY internal_mobility_approvals_tenant_read ON public.internal_mobility_approvals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.internal_mobility_applications app ON app.id = internal_mobility_approvals.application_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_approvals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = app.employee_id
        OR public.fn_career_is_verified_manager(app.tenant_id, m.employee_id, app.employee_id)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS internal_mobility_history_tenant_read ON public.internal_mobility_history;
CREATE POLICY internal_mobility_history_tenant_read ON public.internal_mobility_history
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.internal_mobility_applications app ON app.id = internal_mobility_history.application_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = internal_mobility_history.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = app.employee_id
        OR public.fn_career_is_verified_manager(app.tenant_id, m.employee_id, app.employee_id)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(app.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- Talent Pool, Critical Positions, Succession Plans & Audit (STRICTLY CONFIDENTIAL — Hidden from General Employees)
DO $$
DECLARE
  restricted_tbl text;
BEGIN
  FOREACH restricted_tbl IN ARRAY ARRAY[
    'talent_pools', 'talent_pool_criteria', 'talent_pool_members', 'talent_pool_assessments', 'talent_pool_history'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', restricted_tbl, restricted_tbl);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid() AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.talent.view', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.talent.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl);
  END LOOP;

  FOREACH restricted_tbl IN ARRAY ARRAY[
    'critical_position_criteria', 'critical_positions', 'critical_position_risk_assessments', 'critical_position_history'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', restricted_tbl, restricted_tbl);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid() AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.critical.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.succession.view', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.succession.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl);
  END LOOP;

  FOREACH restricted_tbl IN ARRAY ARRAY[
    'succession_plans', 'succession_plan_positions', 'succession_candidates', 'succession_candidate_assessments',
    'succession_development_actions', 'succession_approvals', 'succession_history'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', restricted_tbl, restricted_tbl);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid() AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.succession.view', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.succession.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl);
  END LOOP;

  FOREACH restricted_tbl IN ARRAY ARRAY[
    'career_analytics_snapshots', 'career_audit_logs', 'career_status_history'
  ] LOOP
    EXECUTE format('DROP POLICY IF EXISTS %I_tenant_read ON public.%I', restricted_tbl, restricted_tbl);
    EXECUTE format($p$
      CREATE POLICY %I_tenant_read ON public.%I
      FOR SELECT TO authenticated USING (
        EXISTS (
          SELECT 1 FROM public.memberships m
          WHERE m.user_id = auth.uid() AND m.tenant_id = %I.tenant_id
            AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
            AND (
              public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.analytics.view', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'career.succession.manage', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'analytics.view.company', NULL, NULL, NULL)
              OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
            )
        )
      )
    $p$, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl, restricted_tbl);
  END LOOP;
END $$;

-- 13. Private Storage Bucket for Career Evidence Documents (`career-documents`)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES ('career-documents', 'career-documents', false, 10485760, ARRAY['application/pdf', 'image/png', 'image/jpeg'])
ON CONFLICT (id) DO NOTHING;

DROP POLICY IF EXISTS "career_docs_storage_select" ON storage.objects;
CREATE POLICY "career_docs_storage_select" ON storage.objects
FOR SELECT TO authenticated USING (
  bucket_id = 'career-documents'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND (
        split_part(name, '/', 2) = m.employee_id::text
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'career.mobility.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS "career_docs_storage_insert" ON storage.objects;
CREATE POLICY "career_docs_storage_insert" ON storage.objects
FOR INSERT TO authenticated WITH CHECK (
  bucket_id = 'career-documents'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND (
        split_part(name, '/', 2) = m.employee_id::text
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'career.progression.approve', NULL, NULL, NULL)
      )
  )
);

-- 14. RPC 1: Upsert Career Tenant Policy Settings & Readiness Levels
CREATE OR REPLACE FUNCTION public.rpc_career_upsert_settings_v1(
  p_tenant_id uuid,
  p_allow_goal boolean DEFAULT true,
  p_allow_mobility_apply boolean DEFAULT true,
  p_require_hr_progression boolean DEFAULT true,
  p_require_hr_talent boolean DEFAULT true,
  p_max_nominations integer DEFAULT 2,
  p_delegated_approver_user_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.career_tenant_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_path AND NOT v_ctx.can_manage_succession THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola kebijakan karier/suksesi diperlukan.';
  END IF;
  IF p_delegated_approver_user_id IS NOT NULL AND p_delegated_approver_user_id = auth.uid() THEN
    RAISE EXCEPTION 'Delegasi persetujuan tidak dapat diarahkan ke akun sendiri.';
  END IF;

  INSERT INTO public.career_tenant_settings (
    tenant_id, allow_employee_career_goal, allow_internal_mobility_apply,
    require_hr_approval_for_progression, require_hr_approval_for_talent_pool,
    max_concurrent_succession_nominations, delegated_approver_user_id, updated_by, updated_at
  ) VALUES (
    p_tenant_id, p_allow_goal, p_allow_mobility_apply,
    p_require_hr_progression, p_require_hr_talent,
    LEAST(10, GREATEST(1, p_max_nominations)), p_delegated_approver_user_id, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    allow_employee_career_goal = EXCLUDED.allow_employee_career_goal,
    allow_internal_mobility_apply = EXCLUDED.allow_internal_mobility_apply,
    require_hr_approval_for_progression = EXCLUDED.require_hr_approval_for_progression,
    require_hr_approval_for_talent_pool = EXCLUDED.require_hr_approval_for_talent_pool,
    max_concurrent_succession_nominations = EXCLUDED.max_concurrent_succession_nominations,
    delegated_approver_user_id = EXCLUDED.delegated_approver_user_id,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  -- Seed configurable readiness levels cleanly if missing for this tenant
  INSERT INTO public.succession_readiness_levels(tenant_id, level_code, display_label, rank_order, description)
  VALUES
    (p_tenant_id, 'READY_NOW', 'Siap Sekarang (Ready Now)', 1, 'Memenuhi kompetensi & kesiapan jabatan saat ini'),
    (p_tenant_id, 'READY_WITHIN_1_YEAR', 'Siap <= 1 Tahun', 2, 'Membutuhkan pengembangan terarah <= 12 bulan'),
    (p_tenant_id, 'READY_WITHIN_2_YEARS', 'Siap <= 2 Tahun', 3, 'Membutuhkan pengembangan bertahap 12-24 bulan'),
    (p_tenant_id, 'DEVELOPMENT_REQUIRED', 'Perlu Pengembangan', 4, 'Memerlukan pemenuhan gap kompetensi signifikan'),
    (p_tenant_id, 'NOT_CURRENTLY_READY', 'Belum Siap Saat Ini', 5, 'Belum memenuhi prasyarat dasar posisi target')
  ON CONFLICT (tenant_id, level_code) DO NOTHING;

  INSERT INTO public.career_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'SETTINGS', v_row.id, 'UPSERT_CAREER_SETTINGS', auth.uid(), to_jsonb(v_row), 'Kebijakan karier & suksesi diperbarui');
  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 15. RPC 2: Manage Career Path, Stages, Versioning & Activation
CREATE OR REPLACE FUNCTION public.rpc_career_manage_path_v1(
  p_tenant_id uuid,
  p_operation text,
  p_path_id uuid DEFAULT NULL,
  p_path_code text DEFAULT NULL,
  p_title text DEFAULT '',
  p_category text DEFAULT 'SPECIALIST',
  p_description text DEFAULT '',
  p_department_id uuid DEFAULT NULL,
  p_stage_title text DEFAULT '',
  p_job_level_id uuid DEFAULT NULL,
  p_min_tenure_months integer DEFAULT 12,
  p_requirement_title text DEFAULT '',
  p_requirement_type text DEFAULT 'COMPETENCY',
  p_source_position_id uuid DEFAULT NULL,
  p_target_position_id uuid DEFAULT NULL,
  p_change_summary text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_path public.career_paths%ROWTYPE;
  v_ver public.career_path_versions%ROWTYPE;
  v_stage public.career_path_stages%ROWTYPE;
  v_next_order integer := 1;
  v_code text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_path THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola jalur karier diperlukan.';
  END IF;

  IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Departemen tidak valid untuk tenant aktif.';
  END IF;
  IF p_job_level_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.job_levels WHERE id = p_job_level_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Job level tidak valid untuk tenant aktif.';
  END IF;
  IF p_source_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_source_position_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Posisi asal tidak valid untuk tenant aktif.';
  END IF;
  IF p_target_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_target_position_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Posisi target tidak valid untuk tenant aktif.';
  END IF;

  IF v_op = 'UPSERT_PATH' THEN
    IF trim(COALESCE(p_title, '')) = '' THEN
      RAISE EXCEPTION 'Judul jalur karier wajib diisi.';
    END IF;
    v_code := COALESCE(NULLIF(upper(trim(p_path_code)), ''), 'CP-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6));
    SELECT * INTO v_path FROM public.career_paths WHERE tenant_id = p_tenant_id AND path_code = v_code FOR UPDATE;
    IF FOUND THEN
      UPDATE public.career_paths SET
        title = trim(p_title), category = upper(trim(p_category)), description = COALESCE(p_description, ''),
        department_id = p_department_id, current_version = current_version + 1, updated_at = now()
      WHERE id = v_path.id RETURNING * INTO v_path;
    ELSE
      INSERT INTO public.career_paths(
        tenant_id, path_code, title, category, description, department_id, status, created_by
      ) VALUES (
        p_tenant_id, v_code, trim(p_title), upper(trim(p_category)), COALESCE(p_description, ''), p_department_id, 'DRAFT', auth.uid()
      ) RETURNING * INTO v_path;
    END IF;

    INSERT INTO public.career_path_versions(
      tenant_id, career_path_id, version_number, title, category, description, snapshot_json, change_summary, created_by
    ) VALUES (
      p_tenant_id, v_path.id, v_path.current_version, v_path.title, v_path.category, v_path.description,
      to_jsonb(v_path), COALESCE(NULLIF(trim(p_change_summary), ''), 'Versi jalur karier v' || v_path.current_version), auth.uid()
    ) RETURNING * INTO v_ver;

    IF trim(COALESCE(p_stage_title, '')) <> '' THEN
      SELECT COALESCE(MAX(stage_order), 0) + 1 INTO v_next_order FROM public.career_path_stages WHERE career_path_id = v_path.id;
      INSERT INTO public.career_path_stages(tenant_id, career_path_id, stage_order, stage_title, job_level_id, min_tenure_months)
      VALUES (p_tenant_id, v_path.id, v_next_order, trim(p_stage_title), p_job_level_id, GREATEST(0, p_min_tenure_months))
      RETURNING * INTO v_stage;
    END IF;

    IF trim(COALESCE(p_requirement_title, '')) <> '' THEN
      INSERT INTO public.career_path_requirements(tenant_id, career_path_id, stage_id, requirement_type, title)
      VALUES (p_tenant_id, v_path.id, v_stage.id, upper(trim(p_requirement_type)), trim(p_requirement_title));
      IF upper(trim(p_requirement_type)) = 'COMPETENCY' THEN
        INSERT INTO public.career_path_competencies(tenant_id, career_path_id, stage_id, competency_title)
        VALUES (p_tenant_id, v_path.id, v_stage.id, trim(p_requirement_title));
      END IF;
    END IF;

    IF p_source_position_id IS NOT NULL OR p_target_position_id IS NOT NULL THEN
      INSERT INTO public.career_path_position_mappings(
        tenant_id, career_path_id, stage_id, source_position_id, target_position_id, department_id
      ) VALUES (p_tenant_id, v_path.id, v_stage.id, p_source_position_id, p_target_position_id, p_department_id);
    END IF;

    INSERT INTO public.career_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
    VALUES (p_tenant_id, 'CAREER_PATH', v_path.id, 'UPSERT_PATH_V' || v_path.current_version, auth.uid(), to_jsonb(v_path), v_ver.change_summary);
    RETURN jsonb_build_object('career_path', to_jsonb(v_path), 'version', to_jsonb(v_ver));
  END IF;

  SELECT * INTO v_path FROM public.career_paths WHERE id = p_path_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Jalur karier tidak ditemukan.';
  END IF;

  IF v_op IN ('ACTIVATE', 'ARCHIVE') THEN
    UPDATE public.career_paths SET
      status = CASE WHEN v_op = 'ACTIVATE' THEN 'ACTIVE' ELSE 'ARCHIVED' END,
      approved_by = CASE WHEN v_op = 'ACTIVATE' THEN auth.uid() ELSE approved_by END,
      approved_at = CASE WHEN v_op = 'ACTIVATE' THEN now() ELSE approved_at END,
      updated_at = now()
    WHERE id = v_path.id RETURNING * INTO v_path;
    INSERT INTO public.career_status_history(tenant_id, entity_type, entity_id, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'CAREER_PATH', v_path.id, v_path.status, auth.uid(), COALESCE(p_change_summary, v_op));
    RETURN jsonb_build_object('career_path', to_jsonb(v_path));
  ELSIF v_op = 'ADD_STAGE' THEN
    SELECT COALESCE(MAX(stage_order), 0) + 1 INTO v_next_order FROM public.career_path_stages WHERE career_path_id = v_path.id;
    INSERT INTO public.career_path_stages(tenant_id, career_path_id, stage_order, stage_title, job_level_id, min_tenure_months)
    VALUES (p_tenant_id, v_path.id, v_next_order, COALESCE(NULLIF(trim(p_stage_title), ''), 'Tahap ' || v_next_order), p_job_level_id, GREATEST(0, p_min_tenure_months))
    RETURNING * INTO v_stage;
    RETURN jsonb_build_object('stage', to_jsonb(v_stage));
  END IF;

  RAISE EXCEPTION 'Operasi jalur karier % tidak didukung.', v_op;
END;
$$;

-- 16. RPC 3: Manage Career Progression, Milestones, Assessments & Anti-Self-Approval Workflow
CREATE OR REPLACE FUNCTION public.rpc_career_manage_progression_v1(
  p_tenant_id uuid,
  p_operation text,
  p_progression_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_career_path_id uuid DEFAULT NULL,
  p_target_position_id uuid DEFAULT NULL,
  p_career_goal text DEFAULT '',
  p_milestone_title text DEFAULT '',
  p_progress_pct numeric DEFAULT 0.00,
  p_assessor_rating numeric DEFAULT 0.00,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_prog public.career_progressions%ROWTYPE;
  v_target_emp uuid;
  v_ver_id uuid;
  v_cur_pos uuid;
  v_prev_status text;
  v_prev_pct numeric;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  IF v_op = 'CREATE' THEN
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp IS NULL THEN
      RAISE EXCEPTION 'Identitas karyawan wajib tersedia.';
    END IF;
    IF v_target_emp <> v_ctx.employee_id AND NOT v_ctx.can_approve_progression
       AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_target_emp) THEN
      RAISE EXCEPTION 'Akses ditolak membuat rencana karier untuk karyawan lain.';
    END IF;
    IF trim(COALESCE(p_career_goal, '')) = '' THEN
      RAISE EXCEPTION 'Tujuan karier wajib diisi.';
    END IF;
    SELECT position_id INTO v_cur_pos FROM public.employees WHERE id = v_target_emp AND tenant_id = p_tenant_id;
    IF p_career_path_id IS NOT NULL THEN
      SELECT v.id INTO v_ver_id FROM public.career_path_versions v
      JOIN public.career_paths cp ON cp.id = v.career_path_id
      WHERE cp.id = p_career_path_id AND cp.tenant_id = p_tenant_id AND v.version_number = cp.current_version
      LIMIT 1;
      IF NOT EXISTS (SELECT 1 FROM public.career_paths WHERE id = p_career_path_id AND tenant_id = p_tenant_id) THEN
        RAISE EXCEPTION 'Jalur karier tidak ditemukan pada tenant aktif.';
      END IF;
    END IF;
    IF p_target_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_target_position_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Posisi target tidak ditemukan pada tenant aktif.';
    END IF;

    INSERT INTO public.career_progressions(
      tenant_id, employee_id, career_path_id, career_path_version_id, current_position_id, target_position_id,
      career_goal, status, created_by
    ) VALUES (
      p_tenant_id, v_target_emp, p_career_path_id, v_ver_id, v_cur_pos, p_target_position_id,
      trim(p_career_goal), 'ACTIVE', auth.uid()
    ) RETURNING * INTO v_prog;

    IF trim(COALESCE(p_milestone_title, '')) <> '' THEN
      INSERT INTO public.career_progression_milestones(tenant_id, progression_id, title)
      VALUES (p_tenant_id, v_prog.id, trim(p_milestone_title));
    END IF;

    INSERT INTO public.career_progression_history(tenant_id, progression_id, new_status, new_progress_pct, reason, changed_by)
    VALUES (p_tenant_id, v_prog.id, v_prog.status, 0.00, 'Rencana progres karier dibuat (tanpa ubah jabatan otomatis)', auth.uid());
    RETURN jsonb_build_object('progression', to_jsonb(v_prog));
  END IF;

  SELECT * INTO v_prog FROM public.career_progressions WHERE id = p_progression_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Progres karier tidak ditemukan.';
  END IF;
  v_prev_status := v_prog.status;
  v_prev_pct := v_prog.progress_pct;

  IF v_op = 'UPDATE_PROGRESS' THEN
    IF v_prog.employee_id <> v_ctx.employee_id AND NOT v_ctx.can_approve_progression
       AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_prog.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak memperbarui progres karier.';
    END IF;
    UPDATE public.career_progressions SET
      progress_pct = LEAST(100, GREATEST(0, p_progress_pct)),
      status = CASE WHEN p_progress_pct >= 100 THEN 'PENDING_REVIEW' ELSE 'ACTIVE' END,
      updated_at = now()
    WHERE id = v_prog.id RETURNING * INTO v_prog;
    INSERT INTO public.career_progression_history(
      tenant_id, progression_id, previous_status, new_status, previous_progress_pct, new_progress_pct, reason, changed_by
    ) VALUES (
      p_tenant_id, v_prog.id, v_prev_status, v_prog.status, v_prev_pct, v_prog.progress_pct, COALESCE(NULLIF(trim(p_reason), ''), 'Pembaruan progres karier'), auth.uid()
    );
    RETURN jsonb_build_object('progression', to_jsonb(v_prog));
  ELSIF v_op = 'SUBMIT_REVIEW' THEN
    IF v_prog.employee_id <> v_ctx.employee_id AND NOT v_ctx.can_approve_progression THEN
      RAISE EXCEPTION 'Akses ditolak mengajukan review progres karier.';
    END IF;
    UPDATE public.career_progressions SET status = 'PENDING_REVIEW', updated_at = now()
    WHERE id = v_prog.id RETURNING * INTO v_prog;
    RETURN jsonb_build_object('progression', to_jsonb(v_prog));
  ELSIF v_op IN ('APPROVE', 'REJECT', 'REQUEST_REVISION') THEN
    -- Strict Anti-Self-Approval Enforcement
    IF v_prog.employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Anti-self-approval: karyawan tidak dapat menyetujui progres kariernya sendiri.';
    END IF;
    IF NOT v_ctx.can_approve_progression AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_prog.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak untuk menyetujui progres karier.';
    END IF;
    INSERT INTO public.career_progression_assessments(
      tenant_id, progression_id, assessor_role, assessor_employee_id, assessed_by, readiness_rating, summary
    ) VALUES (
      p_tenant_id, v_prog.id, CASE WHEN v_ctx.can_approve_progression THEN 'HR' ELSE 'MANAGER' END,
      v_ctx.employee_id, auth.uid(), LEAST(100, GREATEST(0, p_assessor_rating)), COALESCE(NULLIF(trim(p_reason), ''), v_op)
    );
    UPDATE public.career_progressions SET
      status = CASE v_op WHEN 'APPROVE' THEN 'APPROVED' WHEN 'REJECT' THEN 'ARCHIVED' ELSE 'REVISION_REQUESTED' END,
      updated_at = now()
    WHERE id = v_prog.id RETURNING * INTO v_prog;
    INSERT INTO public.career_progression_approvals(
      tenant_id, progression_id, reviewer_role, decision, reason, reviewed_by
    ) VALUES (
      p_tenant_id, v_prog.id,
      CASE WHEN v_ctx.is_delegate THEN 'DELEGATE' WHEN v_ctx.can_approve_progression THEN 'HR' ELSE 'MANAGER' END,
      CASE v_op WHEN 'APPROVE' THEN 'APPROVED' WHEN 'REJECT' THEN 'REJECTED' ELSE 'REVISION_REQUESTED' END,
      COALESCE(p_reason, ''), auth.uid()
    );
    INSERT INTO public.career_progression_history(tenant_id, progression_id, previous_status, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_prog.id, v_prev_status, v_prog.status, COALESCE(p_reason, v_op), auth.uid());
    RETURN jsonb_build_object('progression', to_jsonb(v_prog));
  END IF;

  RAISE EXCEPTION 'Operasi progres karier % tidak didukung.', v_op;
END;
$$;

-- 17. RPC 4: Evaluate & Review Promotion Readiness (Uses actual Phase 03G/03H if available, recommendation-only!)
CREATE OR REPLACE FUNCTION public.rpc_career_evaluate_promotion_readiness_v1(
  p_tenant_id uuid,
  p_operation text,
  p_assessment_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_target_position_id uuid DEFAULT NULL,
  p_experience_score numeric DEFAULT 75.00,
  p_manager_note text DEFAULT '',
  p_hr_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_ass public.promotion_readiness_assessments%ROWTYPE;
  v_target_emp uuid;
  v_perf_rating public.performance_final_ratings%ROWTYPE;
  v_perf_03g boolean := false;
  v_lnd_03h boolean := false;
  v_perf_score numeric := 0;
  v_comp_score numeric := 0;
  v_exp_score numeric := 0;
  v_train_score numeric := 0;
  v_cert_score numeric := 0;
  v_total_score numeric := 0;
  v_band text;
  v_join_date date;
  v_tenure_months integer := 0;
  v_weights jsonb;
  v_w_perf numeric := 25;
  v_w_comp numeric := 25;
  v_w_exp numeric := 20;
  v_w_train numeric := 15;
  v_w_cert numeric := 15;
  v_notice text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  IF v_op = 'EVALUATE' THEN
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp IS NULL THEN RAISE EXCEPTION 'Identitas karyawan wajib diisi.'; END IF;
    IF v_target_emp <> v_ctx.employee_id AND NOT v_ctx.can_approve_progression
       AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_target_emp) THEN
      RAISE EXCEPTION 'Akses ditolak mengevaluasi kesiapan promosi karyawan lain.';
    END IF;
    IF p_target_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_target_position_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Posisi target tidak ditemukan pada tenant aktif.';
    END IF;

    SELECT COALESCE(promo_criteria_weights_json, '{"performance":25,"competency":25,"experience":20,"training":15,"certification":15}'::jsonb)
    INTO v_weights FROM public.career_tenant_settings WHERE tenant_id = p_tenant_id;
    IF v_weights IS NULL THEN
      v_weights := '{"performance":25,"competency":25,"experience":20,"training":15,"certification":15}'::jsonb;
    END IF;
    v_w_perf := COALESCE((v_weights->>'performance')::numeric, 25);
    v_w_comp := COALESCE((v_weights->>'competency')::numeric, 25);
    v_w_exp := COALESCE((v_weights->>'experience')::numeric, 20);
    v_w_train := COALESCE((v_weights->>'training')::numeric, 15);
    v_w_cert := COALESCE((v_weights->>'certification')::numeric, 15);

    -- Actual Phase 03G data (defensive — zero fallback fake score!)
    SELECT * INTO v_perf_rating FROM public.performance_final_ratings
    WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp AND approval_status IN ('APPROVED', 'ACKNOWLEDGED')
    ORDER BY updated_at DESC LIMIT 1;
    IF FOUND THEN
      v_perf_03g := true;
      v_perf_score := LEAST(100, GREATEST(0, v_perf_rating.final_score));
    END IF;

    SELECT ROUND(COALESCE(AVG(LEAST(100, GREATEST(0, (COALESCE(ca.manager_rating, ca.self_rating, 0) / 5.0) * 100.0))), 0), 2)
    INTO v_comp_score
    FROM public.performance_competency_assessments ca
    WHERE ca.tenant_id = p_tenant_id AND ca.employee_id = v_target_emp;
    IF v_comp_score > 0 THEN v_perf_03g := true; END IF;

    -- Actual Phase 03H data (defensive — zero synthetic courses)
    SELECT ROUND(COALESCE((COUNT(*) FILTER (WHERE participant_status = 'COMPLETED')::numeric / NULLIF(COUNT(*), 0)) * 100.0, 0), 2)
    INTO v_train_score
    FROM public.lnd_training_participants WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp;
    IF EXISTS (SELECT 1 FROM public.lnd_training_participants WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp) THEN
      v_lnd_03h := true;
    END IF;

    SELECT CASE WHEN COUNT(*) FILTER (WHERE verification_status = 'VERIFIED' AND (expiration_date IS NULL OR expiration_date >= CURRENT_DATE)) > 0 THEN 100.00 ELSE 0.00 END
    INTO v_cert_score
    FROM public.lnd_employee_certifications WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp;
    IF EXISTS (SELECT 1 FROM public.lnd_employee_certifications WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp) THEN
      v_lnd_03h := true;
    END IF;

    -- Actual tenure from employees.join_date blended with explicit experience review
    SELECT join_date INTO v_join_date FROM public.employees WHERE id = v_target_emp AND tenant_id = p_tenant_id;
    v_tenure_months := COALESCE(((CURRENT_DATE - v_join_date) / 30), 0);
    v_exp_score := LEAST(100, GREATEST(0, COALESCE(p_experience_score, LEAST(100, v_tenure_months * 4.0))));

    v_total_score := ROUND(
      ((v_perf_score * v_w_perf) + (v_comp_score * v_w_comp) + (v_exp_score * v_w_exp) + (v_train_score * v_w_train) + (v_cert_score * v_w_cert))
      / NULLIF(v_w_perf + v_w_comp + v_w_exp + v_w_train + v_w_cert, 0),
      2
    );

    v_band := CASE
      WHEN v_total_score >= 85 AND v_perf_03g AND v_lnd_03h THEN 'READY_NOW'
      WHEN v_total_score >= 70 THEN 'READY_WITHIN_1_YEAR'
      WHEN v_total_score >= 55 THEN 'READY_WITHIN_2_YEARS'
      WHEN v_total_score >= 35 THEN 'DEVELOPMENT_REQUIRED'
      ELSE 'NOT_CURRENTLY_READY'
    END;

    v_notice := 'Rekomendasi kesiapan promosi bersifat pendukung keputusan (bukan keputusan promosi otomatis). '
      || CASE WHEN NOT v_perf_03g THEN '[Dependensi Phase 03G kinerja belum terisi/tervalidasi] ' ELSE '[Phase 03G terverifikasi] ' END
      || CASE WHEN NOT v_lnd_03h THEN '[Dependensi Phase 03H pelatihan/sertifikat belum tersedia]' ELSE '[Phase 03H terverifikasi]' END;

    INSERT INTO public.promotion_readiness_assessments(
      tenant_id, employee_id, target_position_id, linked_performance_rating_id,
      criteria_snapshot_json, readiness_score, readiness_band, is_eligible, eligibility_notes,
      perf_03g_verified, lnd_03h_verified, dependency_notice, manager_recommendation, status, assessed_by
    ) VALUES (
      p_tenant_id, v_target_emp, p_target_position_id, v_perf_rating.id,
      v_weights, v_total_score, v_band, (v_total_score >= 70),
      'Masa kerja ' || v_tenure_months || ' bulan',
      v_perf_03g, v_lnd_03h, v_notice, COALESCE(p_manager_note, ''), 'SUBMITTED', auth.uid()
    ) RETURNING * INTO v_ass;

    INSERT INTO public.promotion_readiness_results(tenant_id, assessment_id, criterion_type, criterion_title, raw_score, weight_pct, weighted_score, data_source, explanation)
    VALUES
      (p_tenant_id, v_ass.id, 'PERFORMANCE', 'Evaluasi Kinerja (03G)', v_perf_score, v_w_perf, ROUND(v_perf_score * v_w_perf / 100.0, 2),
       CASE WHEN v_perf_03g THEN 'ACTUAL_03G' ELSE 'DEPENDENCY_UNAVAILABLE' END, 'Rating akhir kinerja tervalidasi'),
      (p_tenant_id, v_ass.id, 'COMPETENCY', 'Kesiapan Kompetensi (03G)', v_comp_score, v_w_comp, ROUND(v_comp_score * v_w_comp / 100.0, 2),
       CASE WHEN v_comp_score > 0 THEN 'ACTUAL_03G' ELSE 'DEPENDENCY_UNAVAILABLE' END, 'Rata-rata asesmen kompetensi'),
      (p_tenant_id, v_ass.id, 'EXPERIENCE', 'Pengalaman & Masa Kerja', v_exp_score, v_w_exp, ROUND(v_exp_score * v_w_exp / 100.0, 2),
       'ACTUAL_CORE_HR', 'Masa kerja aktual ' || v_tenure_months || ' bulan'),
      (p_tenant_id, v_ass.id, 'TRAINING', 'Penyelesaian Pelatihan (03H)', v_train_score, v_w_train, ROUND(v_train_score * v_w_train / 100.0, 2),
       CASE WHEN v_lnd_03h THEN 'ACTUAL_03H' ELSE 'DEPENDENCY_UNAVAILABLE' END, 'Tingkat penyelesaian program L&D'),
      (p_tenant_id, v_ass.id, 'CERTIFICATION', 'Sertifikasi Terverifikasi (03H)', v_cert_score, v_w_cert, ROUND(v_cert_score * v_w_cert / 100.0, 2),
       CASE WHEN v_lnd_03h THEN 'ACTUAL_03H' ELSE 'DEPENDENCY_UNAVAILABLE' END, 'Status verifikasi sertifikasi aktif');

    INSERT INTO public.promotion_readiness_history(tenant_id, assessment_id, new_status, score_snapshot, reason, changed_by)
    VALUES (p_tenant_id, v_ass.id, v_ass.status, v_ass.readiness_score, v_notice, auth.uid());
    RETURN jsonb_build_object('assessment', to_jsonb(v_ass));
  END IF;

  SELECT * INTO v_ass FROM public.promotion_readiness_assessments WHERE id = p_assessment_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Asesmen kesiapan promosi tidak ditemukan.'; END IF;
  IF v_ass.employee_id = v_ctx.employee_id THEN
    RAISE EXCEPTION 'Anti-self-approval: karyawan tidak dapat menyetujui kesiapan promosinya sendiri.';
  END IF;
  IF NOT v_ctx.can_approve_progression AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_ass.employee_id) THEN
    RAISE EXCEPTION 'Akses ditolak untuk meninjau kesiapan promosi.';
  END IF;

  UPDATE public.promotion_readiness_assessments SET
    status = CASE v_op WHEN 'APPROVE' THEN 'APPROVED' WHEN 'REJECT' THEN 'REJECTED' WHEN 'RECOMMEND' THEN 'MANAGER_RECOMMENDED' ELSE 'REVISION_REQUESTED' END,
    manager_recommendation = COALESCE(NULLIF(trim(p_manager_note), ''), manager_recommendation),
    hr_review_note = COALESCE(NULLIF(trim(p_hr_note), ''), hr_review_note),
    reviewed_by = auth.uid(), reviewed_at = now(), updated_at = now()
  WHERE id = v_ass.id RETURNING * INTO v_ass;
  INSERT INTO public.promotion_readiness_history(tenant_id, assessment_id, new_status, score_snapshot, reason, changed_by)
  VALUES (p_tenant_id, v_ass.id, v_ass.status, v_ass.readiness_score, COALESCE(NULLIF(trim(p_hr_note), ''), p_manager_note), auth.uid());
  RETURN jsonb_build_object('assessment', to_jsonb(v_ass));
END;
$$;

-- 18. RPC 5: Manage Internal Mobility Opportunities, Applications, Conflict Checks & Approvals
CREATE OR REPLACE FUNCTION public.rpc_career_manage_mobility_v1(
  p_tenant_id uuid,
  p_operation text,
  p_opportunity_id uuid DEFAULT NULL,
  p_application_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_mobility_type text DEFAULT 'DEPARTMENT_TRANSFER',
  p_department_id uuid DEFAULT NULL,
  p_position_id uuid DEFAULT NULL,
  p_min_tenure_months integer DEFAULT 6,
  p_cover_note text DEFAULT '',
  p_effective_date date DEFAULT NULL,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_opp public.internal_mobility_opportunities%ROWTYPE;
  v_app public.internal_mobility_applications%ROWTYPE;
  v_code text;
  v_join date;
  v_tenure integer := 0;
  v_eligible boolean := true;
  v_prev text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  IF v_op = 'CREATE_OPPORTUNITY' THEN
    IF NOT v_ctx.can_manage_mobility THEN RAISE EXCEPTION 'Akses ditolak membuat peluang mobilitas internal.'; END IF;
    IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Departemen peluang mobilitas tidak valid.';
    END IF;
    IF p_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Posisi peluang mobilitas tidak valid.';
    END IF;
    v_code := 'MOB-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.internal_mobility_opportunities(
      tenant_id, opportunity_code, title, mobility_type, position_id, department_id, min_tenure_months, status, created_by
    ) VALUES (
      p_tenant_id, v_code, trim(p_title), upper(trim(p_mobility_type)), p_position_id, p_department_id, GREATEST(0, p_min_tenure_months), 'OPEN', auth.uid()
    ) RETURNING * INTO v_opp;
    RETURN jsonb_build_object('opportunity', to_jsonb(v_opp));
  ELSIF v_op = 'APPLY' THEN
    IF v_ctx.employee_id IS NULL THEN RAISE EXCEPTION 'Identitas karyawan diperlukan untuk melamar mobilitas internal.'; END IF;
    SELECT * INTO v_opp FROM public.internal_mobility_opportunities WHERE id = p_opportunity_id AND tenant_id = p_tenant_id AND status = 'OPEN';
    IF NOT FOUND THEN RAISE EXCEPTION 'Peluang mobilitas internal tidak ditemukan atau sudah ditutup.'; END IF;
    SELECT join_date INTO v_join FROM public.employees WHERE id = v_ctx.employee_id AND tenant_id = p_tenant_id;
    v_tenure := COALESCE(((CURRENT_DATE - v_join) / 30), 0);
    v_eligible := (v_tenure >= v_opp.min_tenure_months);

    INSERT INTO public.internal_mobility_applications(
      tenant_id, opportunity_id, employee_id, is_eligible, eligibility_note, cover_note, status, created_by
    ) VALUES (
      p_tenant_id, v_opp.id, v_ctx.employee_id, v_eligible,
      CASE WHEN v_eligible THEN 'Memenuhi masa kerja minimal (' || v_tenure || ' bulan)' ELSE 'Masa kerja ' || v_tenure || ' bln < syarat ' || v_opp.min_tenure_months || ' bln' END,
      COALESCE(p_cover_note, ''), 'SUBMITTED', auth.uid()
    ) RETURNING * INTO v_app;
    INSERT INTO public.internal_mobility_history(tenant_id, application_id, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_app.id, v_app.status, 'Lamaran mobilitas internal dikirim', auth.uid());
    RETURN jsonb_build_object('application', to_jsonb(v_app));
  ELSIF v_op = 'CREATE_REQUEST' THEN
    IF v_ctx.employee_id IS NULL THEN RAISE EXCEPTION 'Identitas karyawan diperlukan untuk mengajukan permintaan mobilitas.'; END IF;
    IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Departemen tujuan permintaan mobilitas tidak valid.';
    END IF;
    IF p_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Posisi tujuan permintaan mobilitas tidak valid.';
    END IF;
    INSERT INTO public.internal_mobility_requests(
      tenant_id, employee_id, mobility_type, target_department_id, target_position_id, motivation, status, created_by
    ) VALUES (
      p_tenant_id, v_ctx.employee_id, upper(trim(p_mobility_type)), p_department_id, p_position_id, COALESCE(p_cover_note, ''), 'SUBMITTED', auth.uid()
    );
    INSERT INTO public.internal_mobility_applications(
      tenant_id, request_id, employee_id, is_eligible, eligibility_note, cover_note, status, created_by
    ) VALUES (
      p_tenant_id, (SELECT id FROM public.internal_mobility_requests WHERE tenant_id = p_tenant_id AND employee_id = v_ctx.employee_id ORDER BY created_at DESC LIMIT 1),
      v_ctx.employee_id, true, 'Permintaan mobilitas diajukan karyawan', COALESCE(p_cover_note, ''), 'SUBMITTED', auth.uid()
    ) RETURNING * INTO v_app;
    INSERT INTO public.internal_mobility_history(tenant_id, application_id, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_app.id, v_app.status, 'Permintaan mobilitas internal diajukan', auth.uid());
    RETURN jsonb_build_object('application', to_jsonb(v_app));
  END IF;

  SELECT * INTO v_app FROM public.internal_mobility_applications WHERE id = p_application_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Aplikasi mobilitas internal tidak ditemukan.'; END IF;
  v_prev := v_app.status;

  IF v_op = 'WITHDRAW' THEN
    IF v_app.employee_id <> v_ctx.employee_id THEN RAISE EXCEPTION 'Hanya pelamar yang dapat menarik lamarannya.'; END IF;
    UPDATE public.internal_mobility_applications SET status = 'WITHDRAWN', updated_at = now() WHERE id = v_app.id RETURNING * INTO v_app;
    RETURN jsonb_build_object('application', to_jsonb(v_app));
  ELSIF v_op IN ('SCREEN', 'APPROVE_MANAGER', 'APPROVE_HR', 'REJECT') THEN
    IF v_app.employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Anti-self-approval: karyawan tidak dapat memproses lamaran mobilitasnya sendiri.';
    END IF;
    IF NOT v_ctx.can_manage_mobility AND NOT public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_app.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak memproses aplikasi mobilitas internal.';
    END IF;
    UPDATE public.internal_mobility_applications SET
      status = CASE v_op
        WHEN 'SCREEN' THEN 'ELIGIBLE_SCREENED'
        WHEN 'APPROVE_MANAGER' THEN 'MANAGER_APPROVED'
        WHEN 'APPROVE_HR' THEN 'HR_APPROVED'
        ELSE 'REJECTED' END,
      effective_date = COALESCE(p_effective_date, effective_date),
      updated_at = now()
    WHERE id = v_app.id RETURNING * INTO v_app;
    INSERT INTO public.internal_mobility_approvals(tenant_id, application_id, approver_stage, decision, reason, effective_date, approved_by)
    VALUES (
      p_tenant_id, v_app.id, CASE WHEN v_ctx.can_manage_mobility THEN 'HR' ELSE 'CURRENT_MANAGER' END,
      CASE WHEN v_op = 'REJECT' THEN 'REJECTED' ELSE 'APPROVED' END, COALESCE(p_reason, v_op), p_effective_date, auth.uid()
    );
    INSERT INTO public.internal_mobility_history(tenant_id, application_id, previous_status, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_app.id, v_prev, v_app.status, COALESCE(p_reason, v_op), auth.uid());
    RETURN jsonb_build_object('application', to_jsonb(v_app));
  END IF;

  RAISE EXCEPTION 'Operasi mobilitas % tidak valid.', v_op;
END;
$$;

-- 19. RPC 6: Manage Talent Pool (Explicit Nomination + Assessment + Approval Only — NEVER auto HiPo)
CREATE OR REPLACE FUNCTION public.rpc_career_manage_talent_pool_v1(
  p_tenant_id uuid,
  p_operation text,
  p_pool_id uuid DEFAULT NULL,
  p_member_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_category text DEFAULT 'HIGH_POTENTIAL',
  p_description text DEFAULT '',
  p_potential_score numeric DEFAULT 0.00,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_pool public.talent_pools%ROWTYPE;
  v_mem public.talent_pool_members%ROWTYPE;
  v_code text;
  v_prev text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_talent THEN
    RAISE EXCEPTION 'Akses ditolak: manajemen talent pool dibatasi hanya untuk pengelola berwenang.';
  END IF;

  IF v_op = 'CREATE_POOL' THEN
    v_code := 'TP-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.talent_pools(tenant_id, pool_code, title, category, description, created_by)
    VALUES (p_tenant_id, v_code, trim(p_title), upper(trim(p_category)), COALESCE(p_description, ''), auth.uid())
    RETURNING * INTO v_pool;
    INSERT INTO public.talent_pool_criteria(tenant_id, talent_pool_id, criterion_title)
    VALUES (p_tenant_id, v_pool.id, 'Wajib nominasi terstruktur dan persetujuan HR/Manajemen');
    RETURN jsonb_build_object('talent_pool', to_jsonb(v_pool));
  ELSIF v_op = 'NOMINATE_MEMBER' THEN
    SELECT * INTO v_pool FROM public.talent_pools WHERE id = p_pool_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Talent pool tidak ditemukan.'; END IF;
    IF NOT EXISTS (SELECT 1 FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id AND is_active = true) THEN
      RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant aktif.';
    END IF;
    -- Always starts NOMINATED (never auto APPROVED/HIGH_POTENTIAL!)
    INSERT INTO public.talent_pool_members(
      tenant_id, talent_pool_id, employee_id, nomination_reason, potential_label, status, nominated_by
    ) VALUES (
      p_tenant_id, v_pool.id, p_employee_id, COALESCE(p_reason, ''), 'PENDING_ASSESSMENT', 'NOMINATED', auth.uid()
    )
    ON CONFLICT (tenant_pool_id, employee_id, tenant_id) DO UPDATE SET
      nomination_reason = EXCLUDED.nomination_reason, status = 'NOMINATED', updated_at = now()
    RETURNING * INTO v_mem;
    INSERT INTO public.talent_pool_history(tenant_id, member_id, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_mem.id, v_mem.status, 'Nominasi anggota talent pool (menunggu evaluasi & persetujuan)', auth.uid());
    RETURN jsonb_build_object('member', to_jsonb(v_mem));
  END IF;

  SELECT * INTO v_mem FROM public.talent_pool_members WHERE id = p_member_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Anggota talent pool tidak ditemukan.'; END IF;
  v_prev := v_mem.status;

  IF v_op = 'ASSESS_MEMBER' THEN
    INSERT INTO public.talent_pool_assessments(tenant_id, member_id, potential_score, readiness_notes, assessed_by)
    VALUES (p_tenant_id, v_mem.id, LEAST(100, GREATEST(0, p_potential_score)), COALESCE(p_reason, ''), auth.uid());
    UPDATE public.talent_pool_members SET status = 'PENDING_APPROVAL', updated_at = now() WHERE id = v_mem.id RETURNING * INTO v_mem;
    RETURN jsonb_build_object('member', to_jsonb(v_mem));
  ELSIF v_op IN ('APPROVE_MEMBER', 'REJECT_MEMBER') THEN
    IF v_mem.employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Anti-self-approval: kandidat tidak dapat menyetujui status talent pool dirinya sendiri.';
    END IF;
    UPDATE public.talent_pool_members SET
      status = CASE WHEN v_op = 'APPROVE_MEMBER' THEN 'APPROVED' ELSE 'REJECTED' END,
      potential_label = CASE WHEN v_op = 'APPROVE_MEMBER' THEN 'VERIFIED_' || (SELECT category FROM public.talent_pools WHERE id = v_mem.talent_pool_id) ELSE 'NOT_SELECTED' END,
      approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE id = v_mem.id RETURNING * INTO v_mem;
    INSERT INTO public.talent_pool_history(tenant_id, member_id, previous_status, new_status, reason, changed_by)
    VALUES (p_tenant_id, v_mem.id, v_prev, v_mem.status, COALESCE(p_reason, v_op), auth.uid());
    RETURN jsonb_build_object('member', to_jsonb(v_mem));
  END IF;

  RAISE EXCEPTION 'Operasi talent pool % tidak didukung.', v_op;
END;
$$;

-- 20. RPC 7: Critical Position Mapping & Weighted Criticality Scoring (Independent of Job Level)
CREATE OR REPLACE FUNCTION public.rpc_career_manage_critical_position_v1(
  p_tenant_id uuid,
  p_operation text,
  p_critical_position_id uuid DEFAULT NULL,
  p_position_id uuid DEFAULT NULL,
  p_impact_score numeric DEFAULT 80.0,
  p_dependency_score numeric DEFAULT 75.0,
  p_scarcity_score numeric DEFAULT 70.0,
  p_vacancy_risk_score numeric DEFAULT 65.0,
  p_rationale text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_pos public.positions%ROWTYPE;
  v_cp public.critical_positions%ROWTYPE;
  v_score numeric;
  v_tier text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_critical THEN
    RAISE EXCEPTION 'Akses ditolak: izin pemetaan posisi kritis diperlukan.';
  END IF;

  IF v_op = 'UPSERT' THEN
    SELECT * INTO v_pos FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Posisi tidak ditemukan pada tenant aktif.'; END IF;
    v_score := ROUND((LEAST(100, GREATEST(0, p_impact_score)) * 0.30)
      + (LEAST(100, GREATEST(0, p_dependency_score)) * 0.25)
      + (LEAST(100, GREATEST(0, p_scarcity_score)) * 0.25)
      + (LEAST(100, GREATEST(0, p_vacancy_risk_score)) * 0.20), 2);
    v_tier := CASE WHEN v_score >= 80 THEN 'CRITICAL_HIGH' WHEN v_score >= 60 THEN 'CRITICAL_MEDIUM' WHEN v_score >= 40 THEN 'KEY_OPERATIONAL' ELSE 'STANDARD' END;

    INSERT INTO public.critical_positions(
      tenant_id, position_id, department_id, job_level_id,
      business_impact_score, dependency_score, skill_scarcity_score, vacancy_risk_score,
      criticality_score, criticality_tier, rationale, status, created_by
    ) VALUES (
      p_tenant_id, v_pos.id, v_pos.department_id, v_pos.job_level_id,
      p_impact_score, p_dependency_score, p_scarcity_score, p_vacancy_risk_score,
      v_score, v_tier, COALESCE(p_rationale, ''), 'PENDING_APPROVAL', auth.uid()
    )
    ON CONFLICT (tenant_id, position_id) DO UPDATE SET
      business_impact_score = EXCLUDED.business_impact_score,
      dependency_score = EXCLUDED.dependency_score,
      skill_scarcity_score = EXCLUDED.skill_scarcity_score,
      vacancy_risk_score = EXCLUDED.vacancy_risk_score,
      criticality_score = EXCLUDED.criticality_score,
      criticality_tier = EXCLUDED.criticality_tier,
      rationale = EXCLUDED.rationale,
      updated_at = now()
    RETURNING * INTO v_cp;
    INSERT INTO public.critical_position_history(tenant_id, critical_position_id, new_status, criticality_score, reason, changed_by)
    VALUES (p_tenant_id, v_cp.id, v_cp.status, v_cp.criticality_score, COALESCE(p_rationale, 'Pemetaan posisi kritis'), auth.uid());
    RETURN jsonb_build_object('critical_position', to_jsonb(v_cp));
  END IF;

  SELECT * INTO v_cp FROM public.critical_positions WHERE id = p_critical_position_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Posisi kritis tidak ditemukan.'; END IF;
  IF v_op = 'APPROVE' THEN
    UPDATE public.critical_positions SET status = 'APPROVED', approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE id = v_cp.id RETURNING * INTO v_cp;
    INSERT INTO public.critical_position_history(tenant_id, critical_position_id, new_status, criticality_score, reason, changed_by)
    VALUES (p_tenant_id, v_cp.id, 'APPROVED', v_cp.criticality_score, 'Posisi kritis disetujui', auth.uid());
    RETURN jsonb_build_object('critical_position', to_jsonb(v_cp));
  END IF;

  RAISE EXCEPTION 'Operasi posisi kritis % tidak didukung.', v_op;
END;
$$;

-- 21. RPC 8: Succession Planning, Successor Nomination, Multi-Position Conflict Check, Readiness Assessment & Dev Action
CREATE OR REPLACE FUNCTION public.rpc_career_manage_succession_v1(
  p_tenant_id uuid,
  p_operation text,
  p_plan_id uuid DEFAULT NULL,
  p_position_id uuid DEFAULT NULL,
  p_candidate_id uuid DEFAULT NULL,
  p_candidate_employee_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_horizon_label text DEFAULT '2026-2028',
  p_readiness_level_code text DEFAULT 'DEVELOPMENT_REQUIRED',
  p_perf_score numeric DEFAULT 75.0,
  p_comp_score numeric DEFAULT 75.0,
  p_exp_score numeric DEFAULT 75.0,
  p_leadership_score numeric DEFAULT 75.0,
  p_action_type text DEFAULT 'COMPETENCY_DEVELOPMENT',
  p_action_title text DEFAULT '',
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_plan public.succession_plans%ROWTYPE;
  v_pp public.succession_plan_positions%ROWTYPE;
  v_cand public.succession_candidates%ROWTYPE;
  v_act public.succession_development_actions%ROWTYPE;
  v_code text;
  v_max_nom integer := 2;
  v_existing_nom_cnt integer := 0;
  v_crit_id uuid;
  v_incumbent uuid;
  v_weights jsonb;
  v_overall numeric;
  v_lnd_idp_id uuid;
  v_lnd_prog_id uuid;
  v_lnd_status text := 'DEPENDENCY_UNAVAILABLE';
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_succession THEN
    RAISE EXCEPTION 'Akses ditolak: izin manajemen succession planning diperlukan.';
  END IF;

  IF v_op = 'CREATE_PLAN' THEN
    v_code := 'SUC-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.succession_plans(tenant_id, plan_code, title, horizon_label, status, created_by)
    VALUES (p_tenant_id, v_code, trim(p_title), COALESCE(NULLIF(trim(p_horizon_label), ''), '2026-2028'), 'IN_REVIEW', auth.uid())
    RETURNING * INTO v_plan;
    IF p_position_id IS NOT NULL THEN
      IF NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id) THEN
        RAISE EXCEPTION 'Posisi target suksesi tidak valid.';
      END IF;
      SELECT id INTO v_crit_id FROM public.critical_positions WHERE tenant_id = p_tenant_id AND position_id = p_position_id LIMIT 1;
      SELECT id INTO v_incumbent FROM public.employees WHERE tenant_id = p_tenant_id AND position_id = p_position_id AND is_active = true LIMIT 1;
      INSERT INTO public.succession_plan_positions(tenant_id, succession_plan_id, critical_position_id, position_id, incumbent_employee_id)
      VALUES (p_tenant_id, v_plan.id, v_crit_id, p_position_id, v_incumbent)
      ON CONFLICT (succession_plan_id, position_id) DO NOTHING;
    END IF;
    RETURN jsonb_build_object('plan', to_jsonb(v_plan));
  ELSIF v_op = 'NOMINATE_CANDIDATE' THEN
    SELECT * INTO v_plan FROM public.succession_plans WHERE id = p_plan_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN RAISE EXCEPTION 'Rencana suksesi tidak ditemukan.'; END IF;
    IF NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Posisi suksesi tidak valid untuk tenant aktif.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.employees WHERE id = p_candidate_employee_id AND tenant_id = p_tenant_id AND is_active = true) THEN
      RAISE EXCEPTION 'Kandidat penerus tidak ditemukan/tidak aktif.';
    END IF;
    SELECT id INTO v_crit_id FROM public.critical_positions WHERE tenant_id = p_tenant_id AND position_id = p_position_id LIMIT 1;
    SELECT id INTO v_incumbent FROM public.employees WHERE tenant_id = p_tenant_id AND position_id = p_position_id AND is_active = true LIMIT 1;
    IF v_incumbent = p_candidate_employee_id THEN
      RAISE EXCEPTION 'Pemegang jabatan aktif tidak dapat dinominasikan sebagai penerus bagi jabatannya sendiri.';
    END IF;

    INSERT INTO public.succession_plan_positions(tenant_id, succession_plan_id, critical_position_id, position_id, incumbent_employee_id)
    VALUES (p_tenant_id, v_plan.id, v_crit_id, p_position_id, v_incumbent)
    ON CONFLICT (succession_plan_id, position_id) DO UPDATE SET critical_position_id = COALESCE(EXCLUDED.critical_position_id, public.succession_plan_positions.critical_position_id)
    RETURNING * INTO v_pp;

    SELECT COALESCE(max_concurrent_succession_nominations, 2) INTO v_max_nom FROM public.career_tenant_settings WHERE tenant_id = p_tenant_id;
    SELECT COUNT(*) INTO v_existing_nom_cnt FROM public.succession_candidates sc
    WHERE sc.tenant_id = p_tenant_id AND sc.candidate_employee_id = p_candidate_employee_id
      AND sc.nomination_status IN ('NOMINATED', 'ASSESSED', 'PENDING_APPROVAL', 'APPROVED');

    INSERT INTO public.succession_candidates(
      tenant_id, plan_position_id, candidate_employee_id, readiness_level_code,
      multi_position_conflict_count, conflict_warning, nomination_status, nominated_by
    ) VALUES (
      p_tenant_id, v_pp.id, p_candidate_employee_id, upper(trim(p_readiness_level_code)),
      v_existing_nom_cnt,
      CASE WHEN v_existing_nom_cnt >= COALESCE(v_max_nom, 2)
        THEN 'Peringatan ketergantungan berlebih: kandidat sudah terdaftar pada ' || v_existing_nom_cnt || ' posisi suksesi lain.'
        ELSE '' END,
      'NOMINATED', auth.uid()
    )
    ON CONFLICT (plan_position_id, candidate_employee_id) DO UPDATE SET
      readiness_level_code = EXCLUDED.readiness_level_code, updated_at = now()
    RETURNING * INTO v_cand;

    INSERT INTO public.succession_history(tenant_id, entity_type, entity_id, new_status, reason, changed_by)
    VALUES (p_tenant_id, 'SUCCESSION_CANDIDATE', v_cand.id, v_cand.nomination_status, 'Nominasi calon penerus (bukan penunjukan jabatan)', auth.uid());
    RETURN jsonb_build_object('candidate', to_jsonb(v_cand));
  END IF;

  SELECT * INTO v_cand FROM public.succession_candidates WHERE id = p_candidate_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Kandidat suksesi tidak ditemukan.'; END IF;

  IF v_op = 'ASSESS_READINESS' THEN
    SELECT COALESCE(succession_criteria_weights_json, '{"performance":20,"competency":20,"experience":15,"leadership":20,"development":15,"training_cert":10}'::jsonb)
    INTO v_weights FROM public.career_tenant_settings WHERE tenant_id = p_tenant_id;
    IF v_weights IS NULL THEN
      v_weights := '{"performance":20,"competency":20,"experience":15,"leadership":20,"development":15,"training_cert":10}'::jsonb;
    END IF;
    v_overall := ROUND(
      (LEAST(100, GREATEST(0, p_perf_score)) * 0.25)
      + (LEAST(100, GREATEST(0, p_comp_score)) * 0.25)
      + (LEAST(100, GREATEST(0, p_exp_score)) * 0.20)
      + (LEAST(100, GREATEST(0, p_leadership_score)) * 0.30),
      2
    );
    INSERT INTO public.succession_candidate_assessments(
      tenant_id, candidate_id, criteria_snapshot_json,
      performance_score, competency_score, experience_score, leadership_score, overall_readiness_score,
      readiness_level_code, evidence_notes, assessed_by
    ) VALUES (
      p_tenant_id, v_cand.id, v_weights,
      p_perf_score, p_comp_score, p_exp_score, p_leadership_score, v_overall,
      upper(trim(p_readiness_level_code)), COALESCE(p_reason, ''), auth.uid()
    );
    UPDATE public.succession_candidates SET
      readiness_score = v_overall, readiness_level_code = upper(trim(p_readiness_level_code)),
      nomination_status = 'PENDING_APPROVAL', updated_at = now()
    WHERE id = v_cand.id RETURNING * INTO v_cand;
    RETURN jsonb_build_object('candidate', to_jsonb(v_cand));
  ELSIF v_op IN ('APPROVE_CANDIDATE', 'REJECT_CANDIDATE') THEN
    IF v_cand.candidate_employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Anti-self-approval: kandidat tidak dapat menyetujui nominasi suksesi dirinya sendiri.';
    END IF;
    UPDATE public.succession_candidates SET
      nomination_status = CASE WHEN v_op = 'APPROVE_CANDIDATE' THEN 'APPROVED' ELSE 'REJECTED' END,
      approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE id = v_cand.id RETURNING * INTO v_cand;
    INSERT INTO public.succession_approvals(tenant_id, candidate_id, reviewer_role, decision, reason, reviewed_by)
    VALUES (
      p_tenant_id, v_cand.id, CASE WHEN v_ctx.is_delegate THEN 'DELEGATE' ELSE 'HR' END,
      CASE WHEN v_op = 'APPROVE_CANDIDATE' THEN 'APPROVED' ELSE 'REJECTED' END, COALESCE(p_reason, v_op), auth.uid()
    );
    INSERT INTO public.succession_history(tenant_id, entity_type, entity_id, new_status, reason, changed_by)
    VALUES (p_tenant_id, 'SUCCESSION_CANDIDATE', v_cand.id, v_cand.nomination_status, COALESCE(p_reason, v_op), auth.uid());
    RETURN jsonb_build_object('candidate', to_jsonb(v_cand));
  ELSIF v_op = 'ADD_DEV_ACTION' THEN
    SELECT id INTO v_lnd_idp_id FROM public.lnd_development_plans
    WHERE tenant_id = p_tenant_id AND employee_id = v_cand.candidate_employee_id ORDER BY updated_at DESC LIMIT 1;
    SELECT id INTO v_lnd_prog_id FROM public.lnd_training_programs
    WHERE tenant_id = p_tenant_id AND status IN ('PUBLISHED', 'IN_PROGRESS') ORDER BY created_at DESC LIMIT 1;
    IF v_lnd_idp_id IS NOT NULL OR v_lnd_prog_id IS NOT NULL THEN
      v_lnd_status := 'LINKED_03H';
    END IF;
    INSERT INTO public.succession_development_actions(
      tenant_id, candidate_id, action_type, title, description, linked_lnd_idp_id, linked_lnd_program_id, lnd_integration_status, created_by
    ) VALUES (
      p_tenant_id, v_cand.id, upper(trim(p_action_type)), COALESCE(NULLIF(trim(p_action_title), ''), 'Aksi Pengembangan Suksesi'),
      COALESCE(p_reason, ''), v_lnd_idp_id, v_lnd_prog_id, v_lnd_status, auth.uid()
    ) RETURNING * INTO v_act;
    RETURN jsonb_build_object('development_action', to_jsonb(v_act));
  END IF;

  RAISE EXCEPTION 'Operasi suksesi % tidak didukung.', v_op;
END;
$$;

-- 22. RPC 9: Full Hub Bootstrap (`rpc_career_bootstrap_v1`) — Strictly Scoped by Caller Authorization
CREATE OR REPLACE FUNCTION public.rpc_career_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_paths jsonb;
  v_progressions jsonb;
  v_readiness jsonb;
  v_opportunities jsonb;
  v_applications jsonb;
  v_talent_pools jsonb;
  v_talent_members jsonb;
  v_critical_positions jsonb;
  v_succession_plans jsonb;
  v_succession_candidates jsonb;
  v_dev_actions jsonb;
  v_positions jsonb;
  v_employees jsonb;
  v_audit_logs jsonb;
  v_analytics jsonb;
  v_crit_total integer := 0;
  v_crit_covered integer := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*) INTO v_settings FROM public.career_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_settings := jsonb_build_object(
      'allow_employee_career_goal', true,
      'allow_internal_mobility_apply', true,
      'allow_self_approval', false,
      'require_hr_approval_for_progression', true,
      'require_hr_approval_for_talent_pool', true,
      'max_concurrent_succession_nominations', 2,
      'readiness_formula_version', 'career-readiness-v1'
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', cp.id, 'path_code', cp.path_code, 'title', cp.title, 'category', cp.category,
    'description', cp.description, 'current_version', cp.current_version, 'status', cp.status,
    'stages_count', (SELECT COUNT(*) FROM public.career_path_stages st WHERE st.career_path_id = cp.id AND st.is_active = true)
  ) ORDER BY cp.updated_at DESC), '[]'::jsonb) INTO v_paths
  FROM public.career_paths cp
  WHERE cp.tenant_id = p_tenant_id AND (cp.status = 'ACTIVE' OR v_ctx.can_manage_path);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', pr.id, 'employee_id', pr.employee_id, 'employee_name', emp.full_name,
    'career_path_id', pr.career_path_id, 'path_title', COALESCE(cp.title, '-'),
    'target_position_title', COALESCE(pos.title, pos.name, '-'),
    'career_goal', pr.career_goal, 'progress_pct', pr.progress_pct, 'status', pr.status
  ) ORDER BY pr.updated_at DESC), '[]'::jsonb) INTO v_progressions
  FROM public.career_progressions pr
  JOIN public.employees emp ON emp.id = pr.employee_id
  LEFT JOIN public.career_paths cp ON cp.id = pr.career_path_id
  LEFT JOIN public.positions pos ON pos.id = pr.target_position_id
  WHERE pr.tenant_id = p_tenant_id
    AND (pr.employee_id = v_ctx.employee_id OR v_ctx.can_approve_progression
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, pr.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', a.id, 'employee_id', a.employee_id, 'employee_name', emp.full_name,
    'target_position_title', COALESCE(pos.title, pos.name, '-'),
    'readiness_score', a.readiness_score, 'readiness_band', a.readiness_band,
    'is_eligible', a.is_eligible, 'perf_03g_verified', a.perf_03g_verified,
    'lnd_03h_verified', a.lnd_03h_verified, 'dependency_notice', a.dependency_notice,
    'status', a.status, 'manager_recommendation', a.manager_recommendation
  ) ORDER BY a.updated_at DESC), '[]'::jsonb) INTO v_readiness
  FROM public.promotion_readiness_assessments a
  JOIN public.employees emp ON emp.id = a.employee_id
  LEFT JOIN public.positions pos ON pos.id = a.target_position_id
  WHERE a.tenant_id = p_tenant_id
    AND (a.employee_id = v_ctx.employee_id OR v_ctx.can_approve_progression
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, a.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', op.id, 'opportunity_code', op.opportunity_code, 'title', op.title,
    'mobility_type', op.mobility_type, 'department_name', COALESCE(d.name, '-'),
    'position_title', COALESCE(pos.title, pos.name, '-'), 'min_tenure_months', op.min_tenure_months, 'status', op.status
  ) ORDER BY op.updated_at DESC), '[]'::jsonb) INTO v_opportunities
  FROM public.internal_mobility_opportunities op
  LEFT JOIN public.departments d ON d.id = op.department_id
  LEFT JOIN public.positions pos ON pos.id = op.position_id
  WHERE op.tenant_id = p_tenant_id AND (op.status = 'OPEN' OR v_ctx.can_manage_mobility);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', app.id, 'opportunity_id', app.opportunity_id, 'opportunity_title', COALESCE(op.title, '-'),
    'employee_id', app.employee_id, 'employee_name', emp.full_name,
    'is_eligible', app.is_eligible, 'eligibility_note', app.eligibility_note,
    'status', app.status, 'cover_note', app.cover_note
  ) ORDER BY app.updated_at DESC), '[]'::jsonb) INTO v_applications
  FROM public.internal_mobility_applications app
  JOIN public.employees emp ON emp.id = app.employee_id
  LEFT JOIN public.internal_mobility_opportunities op ON op.id = app.opportunity_id
  WHERE app.tenant_id = p_tenant_id
    AND (app.employee_id = v_ctx.employee_id OR v_ctx.can_manage_mobility
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id));

  IF v_ctx.can_view_talent THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(tp.*) ORDER BY tp.updated_at DESC), '[]'::jsonb) INTO v_talent_pools
    FROM public.talent_pools tp WHERE tp.tenant_id = p_tenant_id AND tp.is_active = true;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', tm.id, 'talent_pool_id', tm.talent_pool_id, 'pool_title', tp.title, 'pool_category', tp.category,
      'employee_id', tm.employee_id, 'employee_name', emp.full_name,
      'potential_label', tm.potential_label, 'status', tm.status, 'nomination_reason', tm.nomination_reason
    ) ORDER BY tm.updated_at DESC), '[]'::jsonb) INTO v_talent_members
    FROM public.talent_pool_members tm
    JOIN public.talent_pools tp ON tp.id = tm.talent_pool_id
    JOIN public.employees emp ON emp.id = tm.employee_id
    WHERE tm.tenant_id = p_tenant_id;
  ELSE
    v_talent_pools := '[]'::jsonb;
    v_talent_members := '[]'::jsonb;
  END IF;

  IF v_ctx.can_manage_critical OR v_ctx.can_view_succession THEN
    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', cp.id, 'position_id', cp.position_id, 'position_title', COALESCE(pos.title, pos.name, '-'),
      'department_name', COALESCE(d.name, '-'), 'criticality_score', cp.criticality_score,
      'criticality_tier', cp.criticality_tier, 'vacancy_risk_score', cp.vacancy_risk_score,
      'status', cp.status, 'rationale', cp.rationale
    ) ORDER BY cp.criticality_score DESC), '[]'::jsonb) INTO v_critical_positions
    FROM public.critical_positions cp
    JOIN public.positions pos ON pos.id = cp.position_id
    LEFT JOIN public.departments d ON d.id = cp.department_id
    WHERE cp.tenant_id = p_tenant_id;
  ELSE
    v_critical_positions := '[]'::jsonb;
  END IF;

  IF v_ctx.can_view_succession THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(sp.*) ORDER BY sp.updated_at DESC), '[]'::jsonb) INTO v_succession_plans
    FROM public.succession_plans sp WHERE sp.tenant_id = p_tenant_id;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', sc.id, 'plan_position_id', sc.plan_position_id, 'plan_id', pp.succession_plan_id,
      'position_id', pp.position_id, 'position_title', COALESCE(pos.title, pos.name, '-'),
      'candidate_employee_id', sc.candidate_employee_id, 'candidate_name', emp.full_name,
      'readiness_level_code', sc.readiness_level_code, 'readiness_score', sc.readiness_score,
      'multi_position_conflict_count', sc.multi_position_conflict_count,
      'conflict_warning', sc.conflict_warning, 'nomination_status', sc.nomination_status
    ) ORDER BY sc.readiness_score DESC), '[]'::jsonb) INTO v_succession_candidates
    FROM public.succession_candidates sc
    JOIN public.succession_plan_positions pp ON pp.id = sc.plan_position_id
    JOIN public.positions pos ON pos.id = pp.position_id
    JOIN public.employees emp ON emp.id = sc.candidate_employee_id
    WHERE sc.tenant_id = p_tenant_id;

    SELECT COALESCE(jsonb_agg(jsonb_build_object(
      'id', da.id, 'candidate_id', da.candidate_id, 'action_type', da.action_type,
      'title', da.title, 'lnd_integration_status', da.lnd_integration_status,
      'completion_pct', da.completion_pct, 'status', da.status
    ) ORDER BY da.updated_at DESC), '[]'::jsonb) INTO v_dev_actions
    FROM public.succession_development_actions da WHERE da.tenant_id = p_tenant_id;
  ELSE
    v_succession_plans := '[]'::jsonb;
    v_succession_candidates := '[]'::jsonb;
    v_dev_actions := '[]'::jsonb;
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', p.id, 'title', COALESCE(p.title, p.name, '-')) ORDER BY COALESCE(p.title, p.name)), '[]'::jsonb)
  INTO v_positions FROM public.positions p WHERE p.tenant_id = p_tenant_id AND COALESCE(p.is_archived, false) = false;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'full_name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
  INTO v_employees FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (v_ctx.can_manage_talent OR v_ctx.can_manage_succession OR v_ctx.can_approve_progression
         OR v_ctx.can_manage_mobility OR v_ctx.can_view_team
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, e.id));

  SELECT COALESCE(jsonb_agg(to_jsonb(al.*) ORDER BY al.created_at DESC), '[]'::jsonb) INTO v_audit_logs
  FROM (SELECT * FROM public.career_audit_logs WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 20) al
  WHERE v_ctx.can_view_analytics OR v_ctx.can_manage_succession;

  IF v_ctx.can_view_analytics OR v_ctx.can_view_succession THEN
    SELECT COUNT(*) INTO v_crit_total FROM public.critical_positions cp WHERE cp.tenant_id = p_tenant_id AND cp.status = 'APPROVED';
    SELECT COUNT(DISTINCT cp.id) INTO v_crit_covered
    FROM public.critical_positions cp
    JOIN public.succession_plan_positions pp ON pp.position_id = cp.position_id AND pp.tenant_id = p_tenant_id
    JOIN public.succession_candidates sc ON sc.plan_position_id = pp.id AND sc.nomination_status IN ('APPROVED', 'PENDING_APPROVAL', 'NOMINATED')
    WHERE cp.tenant_id = p_tenant_id AND cp.status = 'APPROVED';
  END IF;

  v_analytics := jsonb_build_object(
    'data_kind', 'ACTUAL_LIVE',
    'active_career_paths', jsonb_array_length(v_paths),
    'active_progressions', jsonb_array_length(v_progressions),
    'open_opportunities', jsonb_array_length(v_opportunities),
    'critical_positions_total', v_crit_total,
    'critical_positions_covered', v_crit_covered,
    'succession_coverage_pct', CASE WHEN v_crit_total > 0 THEN ROUND((v_crit_covered::numeric / v_crit_total) * 100.0, 2) ELSE 0 END,
    'perf_03g_linked_count', (SELECT COUNT(*) FROM public.promotion_readiness_assessments pra WHERE pra.tenant_id = p_tenant_id AND pra.perf_03g_verified = true AND (v_ctx.can_view_analytics OR pra.employee_id = v_ctx.employee_id)),
    'lnd_03h_linked_count', (SELECT COUNT(*) FROM public.succession_development_actions sda WHERE sda.tenant_id = p_tenant_id AND sda.lnd_integration_status = 'LINKED_03H' AND v_ctx.can_view_succession),
    'advisory_notice', 'Kesiapan promosi, nominasi talent pool, dan calon penerus bersifat pendukung keputusan dan tidak otomatis mengubah jabatan.'
  );

  RETURN jsonb_build_object(
    'synced_at', now(),
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'can_view_team', v_ctx.can_view_team,
      'can_manage_path', v_ctx.can_manage_path,
      'can_approve_progression', v_ctx.can_approve_progression,
      'can_manage_mobility', v_ctx.can_manage_mobility,
      'can_view_talent', v_ctx.can_view_talent,
      'can_manage_talent', v_ctx.can_manage_talent,
      'can_manage_critical', v_ctx.can_manage_critical,
      'can_view_succession', v_ctx.can_view_succession,
      'can_manage_succession', v_ctx.can_manage_succession,
      'can_view_analytics', v_ctx.can_view_analytics
    ),
    'career_paths', v_paths,
    'progressions', v_progressions,
    'readiness_assessments', v_readiness,
    'opportunities', v_opportunities,
    'applications', v_applications,
    'talent_pools', v_talent_pools,
    'talent_members', v_talent_members,
    'critical_positions', v_critical_positions,
    'succession_plans', v_succession_plans,
    'succession_candidates', v_succession_candidates,
    'succession_dev_actions', v_dev_actions,
    'positions', v_positions,
    'team_employees', v_employees,
    'audit_logs', COALESCE(v_audit_logs, '[]'::jsonb),
    'analytics', v_analytics
  );
END;
$$;

-- 23. REVOKE PUBLIC / anon EXECUTE & GRANT ONLY to authenticated
REVOKE EXECUTE ON FUNCTION public.fn_career_is_verified_manager(uuid, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_career_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_upsert_settings_v1(uuid, boolean, boolean, boolean, boolean, integer, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_path_v1(uuid, text, uuid, text, text, text, text, uuid, text, uuid, integer, text, text, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_progression_v1(uuid, text, uuid, uuid, uuid, uuid, text, text, numeric, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_evaluate_promotion_readiness_v1(uuid, text, uuid, uuid, uuid, numeric, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_mobility_v1(uuid, text, uuid, uuid, text, text, uuid, uuid, integer, text, date, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_talent_pool_v1(uuid, text, uuid, uuid, uuid, text, text, text, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_critical_position_v1(uuid, text, uuid, uuid, numeric, numeric, numeric, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_succession_v1(uuid, text, uuid, uuid, uuid, uuid, text, text, text, numeric, numeric, numeric, numeric, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_career_upsert_settings_v1(uuid, boolean, boolean, boolean, boolean, integer, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_path_v1(uuid, text, uuid, text, text, text, text, uuid, text, uuid, integer, text, text, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_progression_v1(uuid, text, uuid, uuid, uuid, uuid, text, text, numeric, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_evaluate_promotion_readiness_v1(uuid, text, uuid, uuid, uuid, numeric, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_mobility_v1(uuid, text, uuid, uuid, text, text, uuid, uuid, integer, text, date, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_talent_pool_v1(uuid, text, uuid, uuid, uuid, text, text, text, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_critical_position_v1(uuid, text, uuid, uuid, numeric, numeric, numeric, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_manage_succession_v1(uuid, text, uuid, uuid, uuid, uuid, text, text, text, numeric, numeric, numeric, numeric, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_bootstrap_v1(uuid) TO authenticated;

-- 24. Realtime Publication Enrollment (idempotent)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'career_paths',
    'career_progressions',
    'promotion_readiness_assessments',
    'internal_mobility_opportunities',
    'internal_mobility_applications',
    'talent_pools',
    'talent_pool_members',
    'critical_positions',
    'succession_plans',
    'succession_candidates',
    'succession_development_actions',
    'succession_approvals'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', tbl);
    BEGIN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
    EXCEPTION WHEN duplicate_object THEN NULL;
    END;
  END LOOP;
END $$;
