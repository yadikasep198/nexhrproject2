-- =============================================================================
-- NEXHR PHASE 03G — EMPLOYEE PERFORMANCE & KPI MANAGEMENT ENGINE
-- Migration #60 | Strictly Additive & Idempotent | Supabase-First SSOT
--
-- Reuses existing Phase 00–03F schema:
--   tenants, branches, departments, divisions, positions, job_levels,
--   employees, reporting_lines, employee_org_assignments, memberships,
--   permissions, performance_reviews (UI-03 extended additively).
--
-- Security, Privacy & Indonesian Labor Compliance:
--   - RLS enabled on ALL Phase 03G tables; ZERO policies for `anon`.
--   - Direct client INSERT/UPDATE/DELETE blocked (`WITH CHECK (false)`); all writes via SECURITY DEFINER RPCs.
--   - Immutable audit tables (`performance_audit_logs`, `performance_status_history`).
--   - Manager-subordinate relationship authoritatively verified from Supabase org/reporting tables.
--   - Calibration preserves original scores & records actor + reason + timestamp.
--   - PIP enforces `auto_termination_blocked = true` (no automated termination).
--   - Private storage bucket `performance-evidence` with tenant-scoped object RLS.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Granular Phase 03G Performance & KPI Permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('perf.self.view', 'performance', 'Lihat KPI, goal, evaluasi, dan feedback milik sendiri', FALSE),
  ('perf.self.submit', 'performance', 'Simpan draf dan kirim self-assessment serta update progres pribadi', FALSE),
  ('perf.team.view', 'performance', 'Lihat kinerja anggota dalam cakupan langsung/departemen', TRUE),
  ('perf.team.assess', 'performance', 'Berikan penilaian manajer terhadap bawahan langsung yang terverifikasi', TRUE),
  ('perf.kpi.manage', 'performance', 'Kelola template KPI, versi, assignment, target, dan siklus kinerja', TRUE),
  ('perf.goal.approve', 'performance', 'Setujui goal tim/departemen/individu dalam cakupan', TRUE),
  ('perf.cycle.manage', 'performance', 'Buat, aktifkan, tutup, atau buka kembali siklus kinerja', TRUE),
  ('perf.calibration.manage', 'performance', 'Kelola sesi kalibrasi penilaian kinerja', TRUE),
  ('perf.final_rating.approve', 'performance', 'Setujui dan publikasikan nilai akhir kinerja karyawan', TRUE),
  ('perf.pip.view', 'performance', 'Lihat data Performance Improvement Plan sesuai otorisasi', TRUE),
  ('perf.pip.manage', 'performance', 'Buat, tinjau, perpanjang, dan selesaikan PIP', TRUE),
  ('perf.feedback.peer', 'performance', 'Berikan peer feedback bila diaktifkan kebijakan tenant', FALSE),
  ('perf.analytics.view', 'performance', 'Lihat analitik kinerja perusahaan/departemen', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Tenant Configurable Performance Policy Settings
CREATE TABLE IF NOT EXISTS public.performance_tenant_settings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  enforce_kpi_weight_100 boolean NOT NULL DEFAULT true,
  scoring_scale_max numeric(5,2) NOT NULL DEFAULT 5.00 CHECK (scoring_scale_max IN (4.00, 5.00, 10.00, 100.00)),
  peer_feedback_enabled boolean NOT NULL DEFAULT false,
  require_self_before_manager boolean NOT NULL DEFAULT true,
  allow_cycle_reopen_roles text[] NOT NULL DEFAULT ARRAY['HR_MANAGER', 'TENANT_OWNER', 'TENANT_ADMIN']::text[],
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. KPI Management Tables
CREATE TABLE IF NOT EXISTS public.performance_kpi_templates (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  template_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL CHECK (category IN ('DELIVERY', 'QUALITY', 'EFFICIENCY', 'GROWTH', 'COMPLIANCE', 'CUSTOMER', 'LEADERSHIP', 'OPERATIONAL')),
  description text NOT NULL DEFAULT '',
  measurement_unit text NOT NULL DEFAULT '%',
  measurement_method text NOT NULL CHECK (measurement_method IN (
    'HIGHER_IS_BETTER', 'LOWER_IS_BETTER', 'TARGET_ACHIEVEMENT', 'BINARY', 'MILESTONE', 'CUSTOM_FORMULA'
  )),
  formula_expression text NOT NULL DEFAULT 'ACTUAL_DIV_TARGET'
    CHECK (formula_expression IN ('ACTUAL_DIV_TARGET', 'TARGET_MINUS_ACTUAL_DIV_TARGET', 'CAPPED_120_PCT', 'STEP_TIER_80_100_120')),
  default_weight_pct numeric(5,2) NOT NULL DEFAULT 20.00 CHECK (default_weight_pct > 0 AND default_weight_pct <= 100),
  default_target_value numeric(14,4) NOT NULL DEFAULT 100.0000 CHECK (default_target_value >= 0),
  current_version integer NOT NULL DEFAULT 1 CHECK (current_version >= 1),
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, template_code)
);

CREATE TABLE IF NOT EXISTS public.performance_kpi_template_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  template_id uuid NOT NULL REFERENCES public.performance_kpi_templates(id) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  title text NOT NULL,
  category text NOT NULL,
  measurement_unit text NOT NULL,
  measurement_method text NOT NULL,
  formula_expression text NOT NULL,
  default_weight_pct numeric(5,2) NOT NULL,
  default_target_value numeric(14,4) NOT NULL,
  is_locked_in_cycle boolean NOT NULL DEFAULT false,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (template_id, version_number)
);

-- 4. Performance Cycle Tables (created before KPIs/Goals referencing cycles)
CREATE TABLE IF NOT EXISTS public.performance_cycles (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_code text NOT NULL,
  title text NOT NULL,
  cycle_type text NOT NULL CHECK (cycle_type IN ('MONTHLY', 'QUARTERLY', 'SEMI_ANNUAL', 'ANNUAL', 'PROBATION', 'SPECIAL')),
  period_start date NOT NULL,
  period_end date NOT NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'ACTIVE', 'REVIEW', 'CALIBRATION', 'CLOSED', 'REOPENED')),
  scoring_scale_max numeric(5,2) NOT NULL DEFAULT 5.00 CHECK (scoring_scale_max IN (4.00, 5.00, 10.00, 100.00)),
  enforce_kpi_weight_100 boolean NOT NULL DEFAULT true,
  reopened_count integer NOT NULL DEFAULT 0 CHECK (reopened_count >= 0),
  reopen_reason text NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  activated_at timestamptz NULL,
  closed_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_code),
  CHECK (period_end >= period_start)
);

CREATE TABLE IF NOT EXISTS public.performance_cycle_stages (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  stage_code text NOT NULL CHECK (stage_code IN ('GOAL_SETTING', 'SELF_ASSESSMENT', 'MANAGER_REVIEW', 'CALIBRATION', 'FINALIZATION')),
  stage_name text NOT NULL,
  sequence_order integer NOT NULL CHECK (sequence_order >= 1),
  deadline_date date NOT NULL,
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'OPEN', 'COMPLETED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (cycle_id, stage_code)
);

CREATE TABLE IF NOT EXISTS public.performance_cycle_participants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  manager_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  participant_status text NOT NULL DEFAULT 'ELIGIBLE' CHECK (participant_status IN ('ELIGIBLE', 'IN_PROGRESS', 'SUBMITTED', 'REVIEWED', 'CALIBRATED', 'FINALIZED', 'EXEMPT')),
  assigned_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.performance_cycle_assignments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  participant_id uuid NOT NULL REFERENCES public.performance_cycle_participants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  reviewer_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  hr_reviewer_user_id uuid NULL REFERENCES auth.users(id),
  scope_key text NOT NULL DEFAULT 'ANNUAL_STANDARD',
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id, scope_key)
);

-- 5. Active KPIs, Assignments, Targets, and Immutable-Versioned Measurements
CREATE TABLE IF NOT EXISTS public.performance_kpis (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  template_id uuid NULL REFERENCES public.performance_kpi_templates(id) ON DELETE SET NULL,
  template_version_id uuid NULL REFERENCES public.performance_kpi_template_versions(id) ON DELETE SET NULL,
  cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  kpi_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL,
  description text NOT NULL DEFAULT '',
  measurement_unit text NOT NULL DEFAULT '%',
  measurement_method text NOT NULL CHECK (measurement_method IN (
    'HIGHER_IS_BETTER', 'LOWER_IS_BETTER', 'TARGET_ACHIEVEMENT', 'BINARY', 'MILESTONE', 'CUSTOM_FORMULA'
  )),
  formula_expression text NOT NULL DEFAULT 'ACTUAL_DIV_TARGET'
    CHECK (formula_expression IN ('ACTUAL_DIV_TARGET', 'TARGET_MINUS_ACTUAL_DIV_TARGET', 'CAPPED_120_PCT', 'STEP_TIER_80_100_120')),
  weight_pct numeric(5,2) NOT NULL CHECK (weight_pct > 0 AND weight_pct <= 100),
  owner_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, kpi_code)
);

CREATE TABLE IF NOT EXISTS public.performance_kpi_assignments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  kpi_id uuid NOT NULL REFERENCES public.performance_kpis(id) ON DELETE RESTRICT,
  cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  owner_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  weight_pct numeric(5,2) NOT NULL CHECK (weight_pct > 0 AND weight_pct <= 100),
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
  assigned_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, kpi_id, cycle_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.performance_kpi_targets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  kpi_assignment_id uuid NOT NULL REFERENCES public.performance_kpi_assignments(id) ON DELETE RESTRICT,
  target_value numeric(14,4) NOT NULL CHECK (target_value >= 0),
  threshold_min_value numeric(14,4) NULL,
  stretch_value numeric(14,4) NULL,
  effective_from date NOT NULL DEFAULT CURRENT_DATE,
  effective_to date NULL,
  approved_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_kpi_measurements (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  kpi_assignment_id uuid NOT NULL REFERENCES public.performance_kpi_assignments(id) ON DELETE RESTRICT,
  target_id uuid NULL REFERENCES public.performance_kpi_targets(id) ON DELETE SET NULL,
  actual_value numeric(14,4) NOT NULL,
  target_value_snapshot numeric(14,4) NOT NULL,
  weight_pct_snapshot numeric(5,2) NOT NULL,
  measurement_method_snapshot text NOT NULL,
  formula_version text NOT NULL DEFAULT 'perf-calc-v1',
  raw_achievement_pct numeric(7,2) NOT NULL,
  normalized_score numeric(6,2) NOT NULL,
  weighted_score numeric(6,2) NOT NULL,
  scoring_scale_max numeric(5,2) NOT NULL DEFAULT 5.00,
  calculation_source text NOT NULL DEFAULT 'SERVER_RPC_VERIFIED',
  evidence_storage_path text NULL,
  measured_by uuid NOT NULL REFERENCES auth.users(id),
  calculated_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 6. Goal Management Tables
CREATE TABLE IF NOT EXISTS public.performance_goals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  parent_goal_id uuid NULL REFERENCES public.performance_goals(id) ON DELETE SET NULL,
  goal_level text NOT NULL CHECK (goal_level IN ('INDIVIDUAL', 'TEAM', 'DEPARTMENT', 'ORGANIZATIONAL')),
  title text NOT NULL,
  specific_desc text NOT NULL DEFAULT '',
  measurable_metric text NOT NULL DEFAULT '',
  achievable_plan text NOT NULL DEFAULT '',
  relevant_alignment text NOT NULL DEFAULT '',
  time_bound_deadline date NOT NULL,
  weight_pct numeric(5,2) NOT NULL DEFAULT 25.00 CHECK (weight_pct > 0 AND weight_pct <= 100),
  target_value numeric(14,4) NOT NULL DEFAULT 100.0000 CHECK (target_value > 0),
  current_value numeric(14,4) NOT NULL DEFAULT 0.0000 CHECK (current_value >= 0),
  progress_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (progress_pct BETWEEN 0 AND 100),
  owner_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'IN_PROGRESS', 'COMPLETED', 'REJECTED', 'ARCHIVED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_goal_milestones (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  goal_id uuid NOT NULL REFERENCES public.performance_goals(id) ON DELETE RESTRICT,
  title text NOT NULL,
  due_date date NOT NULL,
  weight_pct numeric(5,2) NOT NULL DEFAULT 50.00 CHECK (weight_pct > 0 AND weight_pct <= 100),
  is_completed boolean NOT NULL DEFAULT false,
  completed_at timestamptz NULL,
  completed_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_goal_updates (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  goal_id uuid NOT NULL REFERENCES public.performance_goals(id) ON DELETE RESTRICT,
  previous_value numeric(14,4) NOT NULL,
  new_value numeric(14,4) NOT NULL,
  previous_progress_pct numeric(5,2) NOT NULL,
  new_progress_pct numeric(5,2) NOT NULL,
  update_note text NOT NULL,
  evidence_storage_path text NULL,
  updated_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_goal_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  goal_id uuid NOT NULL REFERENCES public.performance_goals(id) ON DELETE RESTRICT,
  action text NOT NULL CHECK (action IN ('SUBMITTED', 'APPROVED', 'REJECTED', 'TARGET_CHANGE_APPROVED')),
  reason text NOT NULL DEFAULT '',
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Competency Library & Mapping Tables (Tenant-Configurable)
CREATE TABLE IF NOT EXISTS public.performance_competencies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  competency_code text NOT NULL,
  title text NOT NULL,
  category text NOT NULL CHECK (category IN ('CORE', 'LEADERSHIP', 'FUNCTIONAL', 'BEHAVIORAL')),
  definition text NOT NULL,
  rating_scale_max integer NOT NULL DEFAULT 5 CHECK (rating_scale_max IN (4, 5, 10)),
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, competency_code)
);

CREATE TABLE IF NOT EXISTS public.performance_competency_mappings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  competency_id uuid NOT NULL REFERENCES public.performance_competencies(id) ON DELETE RESTRICT,
  job_level_id uuid NULL REFERENCES public.job_levels(id) ON DELETE SET NULL,
  position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  expected_level numeric(4,2) NOT NULL DEFAULT 3.00 CHECK (expected_level > 0),
  weight_pct numeric(5,2) NOT NULL DEFAULT 25.00 CHECK (weight_pct > 0 AND weight_pct <= 100),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Assessment & Existing Review Extension Tables
CREATE TABLE IF NOT EXISTS public.performance_self_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SUBMITTED', 'REVISION_REQUESTED', 'LOCKED')),
  kpi_summary_score numeric(6,2) NULL,
  goal_achievement_pct numeric(5,2) NULL,
  competency_self_avg numeric(6,2) NULL,
  comments text NOT NULL DEFAULT '',
  evidence_storage_paths text[] NOT NULL DEFAULT ARRAY[]::text[],
  revision_reason text NULL,
  submitted_at timestamptz NULL,
  submitted_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.performance_manager_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  verified_manager_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SUBMITTED', 'LOCKED')),
  kpi_score numeric(6,2) NULL,
  goal_score numeric(6,2) NULL,
  competency_score numeric(6,2) NULL,
  overall_score numeric(6,2) NULL,
  manager_comments text NOT NULL DEFAULT '',
  evidence_storage_paths text[] NOT NULL DEFAULT ARRAY[]::text[],
  submitted_at timestamptz NULL,
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.performance_competency_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  competency_id uuid NOT NULL REFERENCES public.performance_competencies(id) ON DELETE RESTRICT,
  expected_level numeric(4,2) NOT NULL DEFAULT 3.00,
  self_rating numeric(4,2) NULL CHECK (self_rating IS NULL OR self_rating >= 0),
  manager_rating numeric(4,2) NULL CHECK (manager_rating IS NULL OR manager_rating >= 0),
  gap_score numeric(5,2) GENERATED ALWAYS AS (COALESCE(manager_rating, self_rating, 0) - expected_level) STORED,
  comments text NOT NULL DEFAULT '',
  assessed_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id, competency_id)
);

CREATE TABLE IF NOT EXISTS public.performance_assessment_scores (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  assessor_type text NOT NULL CHECK (assessor_type IN ('SELF', 'MANAGER')),
  kpi_assignment_id uuid NULL REFERENCES public.performance_kpi_assignments(id) ON DELETE SET NULL,
  goal_id uuid NULL REFERENCES public.performance_goals(id) ON DELETE SET NULL,
  raw_input_value numeric(14,4) NULL,
  score_value numeric(6,2) NOT NULL CHECK (score_value >= 0),
  weight_pct numeric(5,2) NOT NULL DEFAULT 0 CHECK (weight_pct BETWEEN 0 AND 100),
  weighted_contribution numeric(6,2) NOT NULL DEFAULT 0,
  formula_version text NOT NULL DEFAULT 'perf-calc-v1',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_assessment_comments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  author_user_id uuid NOT NULL REFERENCES auth.users(id),
  author_role text NOT NULL,
  visibility text NOT NULL DEFAULT 'SHARED' CHECK (visibility IN ('PRIVATE_HR', 'MANAGER_AND_HR', 'SHARED')),
  comment_body text NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- Extend existing UI-03 `performance_reviews` additively (NO duplicate table!)
ALTER TABLE IF EXISTS public.performance_reviews
  ADD COLUMN IF NOT EXISTS cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS manager_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS kpi_score numeric(6,2) NULL,
  ADD COLUMN IF NOT EXISTS competency_score numeric(6,2) NULL,
  ADD COLUMN IF NOT EXISTS weighted_total_score numeric(6,2) NULL,
  ADD COLUMN IF NOT EXISTS hr_reviewer_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS hr_review_note text NULL,
  ADD COLUMN IF NOT EXISTS acknowledged_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS acknowledged_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS created_at timestamptz NOT NULL DEFAULT now();

-- 9. Calibration & Final Ratings Tables
CREATE TABLE IF NOT EXISTS public.performance_calibration_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  title text NOT NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  participant_user_ids uuid[] NOT NULL DEFAULT ARRAY[]::uuid[],
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_REVIEW', 'LOCKED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_calibration_records (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.performance_calibration_sessions(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  original_score numeric(6,2) NOT NULL,
  calibrated_score numeric(6,2) NOT NULL CHECK (calibrated_score >= 0),
  original_rating_label text NOT NULL,
  calibrated_rating_label text NOT NULL,
  adjustment_reason text NOT NULL CHECK (char_length(trim(adjustment_reason)) >= 5),
  adjusted_by uuid NOT NULL REFERENCES auth.users(id),
  adjusted_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_final_ratings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NOT NULL REFERENCES public.performance_cycles(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  original_manager_score numeric(6,2) NULL,
  final_score numeric(6,2) NOT NULL CHECK (final_score >= 0),
  final_rating_band text NOT NULL,
  calibration_record_id uuid NULL REFERENCES public.performance_calibration_records(id) ON DELETE SET NULL,
  approval_status text NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (approval_status IN ('PENDING_APPROVAL', 'APPROVED', 'ACKNOWLEDGED')),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  acknowledged_by uuid NULL REFERENCES auth.users(id),
  acknowledged_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cycle_id, employee_id)
);

-- 10. Performance Improvement Plan (PIP) Tables (No auto-termination!)
CREATE TABLE IF NOT EXISTS public.performance_improvement_plans (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  manager_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  reason text NOT NULL CHECK (char_length(trim(reason)) >= 10),
  start_date date NOT NULL,
  end_date date NOT NULL,
  review_cadence_days integer NOT NULL DEFAULT 14 CHECK (review_cadence_days BETWEEN 7 AND 60),
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('DRAFT', 'ACTIVE', 'EXTENDED', 'COMPLETED_SUCCESS', 'ESCALATED_FOR_HR_PROCEDURE', 'CANCELLED')),
  auto_termination_blocked boolean NOT NULL DEFAULT true CHECK (auto_termination_blocked = true),
  hr_procedure_note text NULL,
  extension_count integer NOT NULL DEFAULT 0 CHECK (extension_count >= 0),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (end_date >= start_date)
);

CREATE TABLE IF NOT EXISTS public.performance_improvement_objectives (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  pip_id uuid NOT NULL REFERENCES public.performance_improvement_plans(id) ON DELETE RESTRICT,
  title text NOT NULL,
  success_criteria text NOT NULL,
  progress_pct numeric(5,2) NOT NULL DEFAULT 0 CHECK (progress_pct BETWEEN 0 AND 100),
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'IN_PROGRESS', 'MET', 'NOT_MET')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_improvement_actions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  pip_id uuid NOT NULL REFERENCES public.performance_improvement_plans(id) ON DELETE RESTRICT,
  objective_id uuid NULL REFERENCES public.performance_improvement_objectives(id) ON DELETE SET NULL,
  action_title text NOT NULL,
  milestone_label text NOT NULL DEFAULT '',
  responsible_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  due_date date NOT NULL,
  status text NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'IN_PROGRESS', 'DONE')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_improvement_reviews (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  pip_id uuid NOT NULL REFERENCES public.performance_improvement_plans(id) ON DELETE RESTRICT,
  reviewer_role text NOT NULL CHECK (reviewer_role IN ('MANAGER', 'HR')),
  review_date date NOT NULL DEFAULT CURRENT_DATE,
  progress_assessment text NOT NULL,
  recommendation text NOT NULL CHECK (recommendation IN ('CONTINUE', 'EXTEND', 'COMPLETE_IMPROVED', 'REFER_TO_HR_PROCEDURE')),
  reviewed_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 11. Performance Feedback & Acknowledgments
CREATE TABLE IF NOT EXISTS public.performance_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cycle_id uuid NULL REFERENCES public.performance_cycles(id) ON DELETE SET NULL,
  recipient_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  sender_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  sender_user_id uuid NOT NULL REFERENCES auth.users(id),
  feedback_type text NOT NULL CHECK (feedback_type IN ('MANAGER', 'EMPLOYEE', 'PEER')),
  category text NOT NULL CHECK (category IN ('PRAISE', 'CONSTRUCTIVE', 'COACHING', 'GOAL_CHECKIN')),
  visibility text NOT NULL DEFAULT 'RECIPIENT_AND_MANAGER' CHECK (visibility IN ('RECIPIENT_ONLY', 'RECIPIENT_AND_MANAGER', 'HR_AND_MANAGER')),
  message text NOT NULL CHECK (char_length(trim(message)) >= 3),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_feedback_acknowledgments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  feedback_id uuid NOT NULL REFERENCES public.performance_feedback(id) ON DELETE RESTRICT,
  acknowledged_by_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  acknowledged_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  acknowledgment_note text NOT NULL DEFAULT '',
  acknowledged_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (feedback_id, acknowledged_by_employee_id)
);

-- 12. Immutable Audit Logs & Status History
CREATE TABLE IF NOT EXISTS public.performance_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  action_type text NOT NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  previous_data jsonb NULL,
  new_data jsonb NULL,
  reason text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_status_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NOT NULL,
  previous_status text NULL,
  new_status text NOT NULL,
  changed_by uuid NULL REFERENCES auth.users(id),
  reason text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_perf_kpi_assign_emp ON public.performance_kpi_assignments(tenant_id, cycle_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_perf_goals_owner ON public.performance_goals(tenant_id, cycle_id, owner_employee_id);
CREATE INDEX IF NOT EXISTS idx_perf_pip_emp ON public.performance_improvement_plans(tenant_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_perf_feedback_rec ON public.performance_feedback(tenant_id, recipient_employee_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_perf_audit_tenant ON public.performance_audit_logs(tenant_id, created_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_performance_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Log audit & status history kinerja bersifat immutable dan tidak dapat diubah/dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_perf_audit_logs ON public.performance_audit_logs;
CREATE TRIGGER trg_block_perf_audit_logs
  BEFORE UPDATE OR DELETE ON public.performance_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_performance_audit_mutation();

DROP TRIGGER IF EXISTS trg_block_perf_status_history ON public.performance_status_history;
CREATE TRIGGER trg_block_perf_status_history
  BEFORE UPDATE OR DELETE ON public.performance_status_history
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_performance_audit_mutation();

-- 13. Zero-Trust RLS Policies Across ALL Phase 03G Tables (ZERO anon access, direct writes blocked)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'performance_tenant_settings',
    'performance_kpi_templates',
    'performance_kpi_template_versions',
    'performance_cycles',
    'performance_cycle_stages',
    'performance_cycle_participants',
    'performance_cycle_assignments',
    'performance_kpis',
    'performance_kpi_assignments',
    'performance_kpi_targets',
    'performance_kpi_measurements',
    'performance_goals',
    'performance_goal_milestones',
    'performance_goal_updates',
    'performance_goal_approvals',
    'performance_competencies',
    'performance_competency_mappings',
    'performance_self_assessments',
    'performance_manager_assessments',
    'performance_competency_assessments',
    'performance_assessment_scores',
    'performance_assessment_comments',
    'performance_calibration_sessions',
    'performance_calibration_records',
    'performance_final_ratings',
    'performance_improvement_plans',
    'performance_improvement_objectives',
    'performance_improvement_actions',
    'performance_improvement_reviews',
    'performance_feedback',
    'performance_feedback_acknowledgments',
    'performance_audit_logs',
    'performance_status_history'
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
            AND m.is_active = true
            AND m.lifecycle_state = 'ACTIVE'
            AND m.status = 'ACTIVE'
            AND (m.expires_at IS NULL OR m.expires_at > now())
        )
        AND (
          public.rpc_check_tenant_permission_v2(%I.tenant_id, 'perf.analytics.view', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'perf.kpi.manage', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'perf.team.view', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(%I.tenant_id, 'tenant.manage', NULL, NULL, NULL)
          OR %I.tenant_id = (SELECT e.tenant_id FROM public.employees e WHERE e.auth_user_id = auth.uid() AND e.tenant_id = %I.tenant_id LIMIT 1)
        )
      )
    $p$, tbl, tbl, tbl, tbl, tbl, tbl, tbl, tbl, tbl);

    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_insert ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_insert ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_update ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_update ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_delete ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_delete ON public.%I FOR DELETE TO authenticated USING (false)', tbl, tbl);
  END LOOP;
END $$;

-- Strict row-level privacy tightening on sensitive tables (Self-Assessment, Manager Assessment, Final Rating, PIP, Feedback)
DROP POLICY IF EXISTS performance_self_assessments_tenant_read ON public.performance_self_assessments;
CREATE POLICY performance_self_assessments_tenant_read ON public.performance_self_assessments
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_self_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_self_assessments.employee_id
        OR public.rpc_check_tenant_permission_v2(performance_self_assessments.tenant_id, 'perf.team.assess', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_self_assessments.tenant_id, 'perf.kpi.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_self_assessments.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_improvement_plans_tenant_read ON public.performance_improvement_plans;
CREATE POLICY performance_improvement_plans_tenant_read ON public.performance_improvement_plans
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_improvement_plans.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_improvement_plans.employee_id
        OR m.employee_id = performance_improvement_plans.manager_employee_id
        OR public.rpc_check_tenant_permission_v2(performance_improvement_plans.tenant_id, 'perf.pip.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_improvement_plans.tenant_id, 'perf.pip.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_improvement_plans.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_feedback_tenant_read ON public.performance_feedback;
CREATE POLICY performance_feedback_tenant_read ON public.performance_feedback
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_feedback.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_feedback.recipient_employee_id
        OR performance_feedback.sender_user_id = auth.uid()
        OR public.rpc_check_tenant_permission_v2(performance_feedback.tenant_id, 'perf.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_feedback.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_manager_assessments_tenant_read ON public.performance_manager_assessments;
CREATE POLICY performance_manager_assessments_tenant_read ON public.performance_manager_assessments
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_manager_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_manager_assessments.employee_id
        OR m.employee_id = performance_manager_assessments.verified_manager_employee_id
        OR public.rpc_check_tenant_permission_v2(performance_manager_assessments.tenant_id, 'perf.final_rating.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_manager_assessments.tenant_id, 'perf.calibration.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_manager_assessments.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_competency_assessments_tenant_read ON public.performance_competency_assessments;
CREATE POLICY performance_competency_assessments_tenant_read ON public.performance_competency_assessments
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_competency_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_competency_assessments.employee_id
        OR public.fn_perf_is_verified_manager(performance_competency_assessments.tenant_id, m.employee_id, performance_competency_assessments.employee_id)
        OR public.rpc_check_tenant_permission_v2(performance_competency_assessments.tenant_id, 'perf.final_rating.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_competency_assessments.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_calibration_records_tenant_read ON public.performance_calibration_records;
CREATE POLICY performance_calibration_records_tenant_read ON public.performance_calibration_records
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_calibration_records.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(performance_calibration_records.tenant_id, 'perf.calibration.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_calibration_records.tenant_id, 'perf.final_rating.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_calibration_records.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS performance_final_ratings_tenant_read ON public.performance_final_ratings;
CREATE POLICY performance_final_ratings_tenant_read ON public.performance_final_ratings
FOR SELECT TO authenticated
USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = performance_final_ratings.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = performance_final_ratings.employee_id
        OR public.fn_perf_is_verified_manager(performance_final_ratings.tenant_id, m.employee_id, performance_final_ratings.employee_id)
        OR public.rpc_check_tenant_permission_v2(performance_final_ratings.tenant_id, 'perf.calibration.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_final_ratings.tenant_id, 'perf.final_rating.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(performance_final_ratings.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- 14. Private Supabase Storage Bucket for Evidence Attachments (`performance-evidence`)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'performance-evidence',
  'performance-evidence',
  false,
  10485760,
  ARRAY['application/pdf', 'image/png', 'image/jpeg', 'text/csv']
)
ON CONFLICT (id) DO NOTHING;

DROP POLICY IF EXISTS "perf_evidence_storage_select" ON storage.objects;
CREATE POLICY "perf_evidence_storage_select" ON storage.objects
FOR SELECT TO authenticated
USING (
  bucket_id = 'performance-evidence'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid()
      AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
  )
);

DROP POLICY IF EXISTS "perf_evidence_storage_insert" ON storage.objects;
CREATE POLICY "perf_evidence_storage_insert" ON storage.objects
FOR INSERT TO authenticated
WITH CHECK (
  bucket_id = 'performance-evidence'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid()
      AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND (
        split_part(name, '/', 2) = m.employee_id::text
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'perf.team.assess', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'perf.kpi.manage', NULL, NULL, NULL)
      )
  )
);

-- 15. Security Helpers: Membership + Authoritative Manager-Subordinate Verification
CREATE OR REPLACE FUNCTION public.fn_perf_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  employee_id uuid,
  branch_id uuid,
  department_id uuid,
  can_manage_kpi boolean,
  can_manage_cycle boolean,
  can_assess_team boolean,
  can_view_team boolean,
  can_calibrate boolean,
  can_approve_final boolean,
  can_manage_pip boolean,
  can_view_pip boolean,
  can_view_analytics boolean,
  can_peer_feedback boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_branch_id uuid;
  v_dept_id uuid;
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

  RETURN QUERY SELECT
    v_emp_id,
    v_branch_id,
    v_dept_id,
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.kpi.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'performance.goal.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.cycle.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.team.assess', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'performance.review.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.team.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'performance.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.calibration.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.final_rating.approve', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.pip.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.pip.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.pip.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.analytics.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'perf.feedback.peer', NULL, NULL, NULL));
END;
$$;

-- Never trust client manager_id: verify via reporting_lines, employees, org_assignments, or department headship
CREATE OR REPLACE FUNCTION public.fn_perf_is_verified_manager(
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

-- 16. Pure Server-Side KPI Calculation Engine (Zero Div-by-Zero / Zero Overflow)
CREATE OR REPLACE FUNCTION public.fn_perf_compute_kpi_score(
  p_method text,
  p_formula text,
  p_actual numeric,
  p_target numeric,
  p_weight_pct numeric,
  p_scale_max numeric DEFAULT 5.00
)
RETURNS TABLE (
  raw_achievement_pct numeric,
  normalized_score numeric,
  weighted_score numeric
)
LANGUAGE plpgsql
IMMUTABLE
SET search_path = pg_catalog, public, pg_temp
AS $$
DECLARE
  v_ach numeric := 0;
  v_norm numeric := 0;
  v_scale numeric := GREATEST(1, LEAST(COALESCE(p_scale_max, 5.00), 100.00));
  v_weight numeric := GREATEST(0, LEAST(COALESCE(p_weight_pct, 0), 100.00));
BEGIN
  IF p_actual IS NULL OR p_target IS NULL THEN
    RAISE EXCEPTION 'Nilai aktual dan target KPI tidak boleh kosong.';
  END IF;

  IF p_method = 'BINARY' THEN
    v_ach := CASE WHEN p_actual >= p_target AND p_target > 0 THEN 100.00 WHEN p_actual >= 1 AND p_target = 0 THEN 100.00 ELSE 0.00 END;
  ELSIF p_method = 'LOWER_IS_BETTER' THEN
    IF p_target = 0 THEN
      v_ach := CASE WHEN p_actual <= 0 THEN 100.00 ELSE 0.00 END;
    ELSE
      v_ach := CASE
        WHEN p_actual <= 0 THEN 120.00
        ELSE LEAST(150.00, GREATEST(0.00, (p_target / NULLIF(p_actual, 0)) * 100.00))
      END;
    END IF;
  ELSIF p_method = 'MILESTONE' THEN
    IF p_target <= 0 THEN
      RAISE EXCEPTION 'Target milestone harus lebih besar dari 0.';
    END IF;
    v_ach := LEAST(100.00, GREATEST(0.00, (p_actual / p_target) * 100.00));
  ELSIF p_method = 'TARGET_ACHIEVEMENT' THEN
    IF p_target <= 0 THEN
      RAISE EXCEPTION 'Target KPI harus lebih besar dari 0.';
    END IF;
    v_ach := LEAST(120.00, GREATEST(0.00, (1.0 - (ABS(p_actual - p_target) / p_target)) * 100.00));
  ELSIF p_method = 'CUSTOM_FORMULA' THEN
    IF p_target <= 0 THEN
      RAISE EXCEPTION 'Target formula custom harus lebih besar dari 0.';
    END IF;
    v_ach := CASE p_formula
      WHEN 'TARGET_MINUS_ACTUAL_DIV_TARGET' THEN LEAST(150.00, GREATEST(0.00, ((2 * p_target - p_actual) / p_target) * 100.00))
      WHEN 'CAPPED_120_PCT' THEN LEAST(120.00, GREATEST(0.00, (p_actual / p_target) * 100.00))
      WHEN 'STEP_TIER_80_100_120' THEN
        CASE WHEN (p_actual / p_target) * 100.00 >= 120 THEN 120.00
             WHEN (p_actual / p_target) * 100.00 >= 100 THEN 100.00
             WHEN (p_actual / p_target) * 100.00 >= 80 THEN 80.00
             ELSE 40.00 END
      ELSE LEAST(150.00, GREATEST(0.00, (p_actual / p_target) * 100.00))
    END;
  ELSE -- HIGHER_IS_BETTER
    IF p_target <= 0 THEN
      RAISE EXCEPTION 'Target KPI harus lebih besar dari 0.';
    END IF;
    v_ach := LEAST(150.00, GREATEST(0.00, (p_actual / p_target) * 100.00));
  END IF;

  v_norm := ROUND(LEAST(v_scale, (v_ach / 100.00) * v_scale), 2);
  raw_achievement_pct := ROUND(v_ach, 2);
  normalized_score := v_norm;
  weighted_score := ROUND(v_norm * (v_weight / 100.00), 2);
  RETURN NEXT;
END;
$$;

-- 17. RPC: Upsert Tenant Performance Settings
CREATE OR REPLACE FUNCTION public.rpc_upsert_performance_settings_v1(
  p_tenant_id uuid,
  p_enforce_kpi_weight_100 boolean DEFAULT true,
  p_scoring_scale_max numeric DEFAULT 5.00,
  p_peer_feedback_enabled boolean DEFAULT false,
  p_require_self_before_manager boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.performance_tenant_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_cycle AND NOT v_ctx.can_manage_kpi THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola kebijakan kinerja diperlukan.';
  END IF;
  INSERT INTO public.performance_tenant_settings (
    tenant_id, enforce_kpi_weight_100, scoring_scale_max, peer_feedback_enabled, require_self_before_manager, updated_by, updated_at
  ) VALUES (
    p_tenant_id, p_enforce_kpi_weight_100, p_scoring_scale_max, p_peer_feedback_enabled, p_require_self_before_manager, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    enforce_kpi_weight_100 = EXCLUDED.enforce_kpi_weight_100,
    scoring_scale_max = EXCLUDED.scoring_scale_max,
    peer_feedback_enabled = EXCLUDED.peer_feedback_enabled,
    require_self_before_manager = EXCLUDED.require_self_before_manager,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'SETTINGS', v_row.id, 'UPSERT_SETTINGS', auth.uid(), to_jsonb(v_row), 'Konfigurasi kebijakan kinerja diperbarui.');
  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 18. RPC: Create / Update / Version / Archive KPI & Assign + Validate 100% Weight
CREATE OR REPLACE FUNCTION public.rpc_upsert_kpi_v1(
  p_tenant_id uuid,
  p_kpi_code text,
  p_title text,
  p_category text,
  p_description text DEFAULT '',
  p_measurement_unit text DEFAULT '%',
  p_measurement_method text DEFAULT 'HIGHER_IS_BETTER',
  p_formula_expression text DEFAULT 'ACTUAL_DIV_TARGET',
  p_weight_pct numeric DEFAULT 20.00,
  p_target_value numeric DEFAULT 100.00,
  p_cycle_id uuid DEFAULT NULL,
  p_assign_employee_id uuid DEFAULT NULL,
  p_archive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_tpl public.performance_kpi_templates%ROWTYPE;
  v_ver public.performance_kpi_template_versions%ROWTYPE;
  v_kpi public.performance_kpis%ROWTYPE;
  v_assign public.performance_kpi_assignments%ROWTYPE;
  v_total_weight numeric := 0;
  v_enforce boolean := true;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_kpi THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin perf.kpi.manage.';
  END IF;
  IF trim(COALESCE(p_kpi_code, '')) = '' OR trim(COALESCE(p_title, '')) = '' THEN
    RAISE EXCEPTION 'Kode dan judul KPI wajib diisi.';
  END IF;

  INSERT INTO public.performance_kpi_templates (
    tenant_id, template_code, title, category, description, measurement_unit, measurement_method,
    formula_expression, default_weight_pct, default_target_value, status, created_by
  ) VALUES (
    p_tenant_id, upper(trim(p_kpi_code)), trim(p_title), upper(trim(p_category)), COALESCE(p_description, ''),
    COALESCE(NULLIF(trim(p_measurement_unit), ''), '%'), upper(trim(p_measurement_method)), upper(trim(p_formula_expression)),
    p_weight_pct, p_target_value, CASE WHEN p_archive THEN 'ARCHIVED' ELSE 'ACTIVE' END, auth.uid()
  )
  ON CONFLICT (tenant_id, template_code) DO UPDATE SET
    title = EXCLUDED.title,
    category = EXCLUDED.category,
    description = EXCLUDED.description,
    measurement_unit = EXCLUDED.measurement_unit,
    measurement_method = EXCLUDED.measurement_method,
    formula_expression = EXCLUDED.formula_expression,
    default_weight_pct = EXCLUDED.default_weight_pct,
    default_target_value = EXCLUDED.default_target_value,
    current_version = public.performance_kpi_templates.current_version + 1,
    status = CASE WHEN p_archive THEN 'ARCHIVED' ELSE 'ACTIVE' END,
    updated_at = now()
  RETURNING * INTO v_tpl;

  INSERT INTO public.performance_kpi_template_versions (
    tenant_id, template_id, version_number, title, category, measurement_unit, measurement_method,
    formula_expression, default_weight_pct, default_target_value, is_locked_in_cycle, created_by
  ) VALUES (
    p_tenant_id, v_tpl.id, v_tpl.current_version, v_tpl.title, v_tpl.category, v_tpl.measurement_unit,
    v_tpl.measurement_method, v_tpl.formula_expression, v_tpl.default_weight_pct, v_tpl.default_target_value,
    (p_cycle_id IS NOT NULL), auth.uid()
  )
  ON CONFLICT (template_id, version_number) DO UPDATE SET updated_at = now()
  RETURNING * INTO v_ver;

  INSERT INTO public.performance_kpis (
    tenant_id, template_id, template_version_id, cycle_id, kpi_code, title, category, description,
    measurement_unit, measurement_method, formula_expression, weight_pct, owner_employee_id, department_id, status, created_by
  ) VALUES (
    p_tenant_id, v_tpl.id, v_ver.id, p_cycle_id, upper(trim(p_kpi_code)), v_tpl.title, v_tpl.category, v_tpl.description,
    v_tpl.measurement_unit, v_tpl.measurement_method, v_tpl.formula_expression, p_weight_pct,
    COALESCE(p_assign_employee_id, v_ctx.employee_id), v_ctx.department_id, v_tpl.status, auth.uid()
  )
  ON CONFLICT (tenant_id, kpi_code) DO UPDATE SET
    template_version_id = v_ver.id,
    title = EXCLUDED.title,
    category = EXCLUDED.category,
    description = EXCLUDED.description,
    measurement_unit = EXCLUDED.measurement_unit,
    measurement_method = EXCLUDED.measurement_method,
    formula_expression = EXCLUDED.formula_expression,
    weight_pct = EXCLUDED.weight_pct,
    cycle_id = COALESCE(p_cycle_id, public.performance_kpis.cycle_id),
    status = EXCLUDED.status,
    updated_at = now()
  RETURNING * INTO v_kpi;

  IF p_assign_employee_id IS NOT NULL AND NOT p_archive THEN
    INSERT INTO public.performance_kpi_assignments (
      tenant_id, kpi_id, cycle_id, employee_id, owner_employee_id, weight_pct, status, assigned_by
    ) VALUES (
      p_tenant_id, v_kpi.id, p_cycle_id, p_assign_employee_id, p_assign_employee_id, p_weight_pct, 'ACTIVE', auth.uid()
    )
    ON CONFLICT (tenant_id, kpi_id, cycle_id, employee_id) DO UPDATE SET
      weight_pct = EXCLUDED.weight_pct,
      status = 'ACTIVE',
      updated_at = now()
    RETURNING * INTO v_assign;

    INSERT INTO public.performance_kpi_targets (
      tenant_id, kpi_assignment_id, target_value, approved_by
    ) VALUES (
      p_tenant_id, v_assign.id, p_target_value, auth.uid()
    );

    SELECT COALESCE(SUM(weight_pct), 0) INTO v_total_weight
    FROM public.performance_kpi_assignments a
    WHERE a.tenant_id = p_tenant_id AND a.employee_id = p_assign_employee_id
      AND a.status = 'ACTIVE' AND (p_cycle_id IS NULL OR a.cycle_id = p_cycle_id);
  END IF;

  SELECT COALESCE(s.enforce_kpi_weight_100, true) INTO v_enforce
  FROM public.performance_tenant_settings s WHERE s.tenant_id = p_tenant_id;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'KPI', v_kpi.id, CASE WHEN p_archive THEN 'ARCHIVE_KPI' ELSE 'UPSERT_KPI' END, auth.uid(), to_jsonb(v_kpi), 'KPI versi v' || v_tpl.current_version);

  RETURN jsonb_build_object(
    'kpi', to_jsonb(v_kpi),
    'template_version', v_tpl.current_version,
    'assigned_total_weight_pct', v_total_weight,
    'weight_balanced_100', (v_total_weight = 100 OR NOT v_enforce OR p_assign_employee_id IS NULL)
  );
END;
$$;

-- 19. RPC: Record & Calculate KPI Measurement on Backend
CREATE OR REPLACE FUNCTION public.rpc_record_kpi_measurement_v1(
  p_tenant_id uuid,
  p_kpi_assignment_id uuid,
  p_actual_value numeric,
  p_evidence_storage_path text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_assign public.performance_kpi_assignments%ROWTYPE;
  v_kpi public.performance_kpis%ROWTYPE;
  v_target public.performance_kpi_targets%ROWTYPE;
  v_scale numeric := 5.00;
  v_calc record;
  v_meas public.performance_kpi_measurements%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  SELECT * INTO v_assign FROM public.performance_kpi_assignments WHERE id = p_kpi_assignment_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Penugasan KPI tidak ditemukan pada tenant ini.';
  END IF;

  IF v_assign.employee_id <> v_ctx.employee_id
     AND NOT v_ctx.can_manage_kpi
     AND NOT public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_assign.employee_id) THEN
    RAISE EXCEPTION 'Akses ditolak: Anda bukan pemilik KPI maupun atasan terverifikasi.';
  END IF;
  IF p_evidence_storage_path IS NOT NULL AND trim(p_evidence_storage_path) <> '' THEN
    IF position('..' IN p_evidence_storage_path) > 0 OR left(trim(p_evidence_storage_path), length(p_tenant_id::text) + 1) <> (p_tenant_id::text || '/') THEN
      RAISE EXCEPTION 'Path bukti storage harus berada dalam folder tenant yang sah.';
    END IF;
  END IF;

  SELECT * INTO v_kpi FROM public.performance_kpis WHERE id = v_assign.kpi_id AND tenant_id = p_tenant_id;
  SELECT * INTO v_target FROM public.performance_kpi_targets
  WHERE kpi_assignment_id = v_assign.id AND tenant_id = p_tenant_id
  ORDER BY created_at DESC LIMIT 1;

  IF v_target.id IS NULL THEN
    RAISE EXCEPTION 'Target KPI belum ditetapkan.';
  END IF;

  SELECT COALESCE(c.scoring_scale_max, s.scoring_scale_max, 5.00) INTO v_scale
  FROM public.employees e
  LEFT JOIN public.performance_cycles c ON c.id = v_assign.cycle_id AND c.tenant_id = p_tenant_id
  LEFT JOIN public.performance_tenant_settings s ON s.tenant_id = p_tenant_id
  WHERE e.id = v_assign.employee_id;

  SELECT * INTO v_calc FROM public.fn_perf_compute_kpi_score(
    v_kpi.measurement_method, v_kpi.formula_expression, p_actual_value, v_target.target_value, v_assign.weight_pct, v_scale
  );

  INSERT INTO public.performance_kpi_measurements (
    tenant_id, kpi_assignment_id, target_id, actual_value, target_value_snapshot, weight_pct_snapshot,
    measurement_method_snapshot, formula_version, raw_achievement_pct, normalized_score, weighted_score,
    scoring_scale_max, calculation_source, evidence_storage_path, measured_by
  ) VALUES (
    p_tenant_id, v_assign.id, v_target.id, p_actual_value, v_target.target_value, v_assign.weight_pct,
    v_kpi.measurement_method, 'perf-calc-v1', v_calc.raw_achievement_pct, v_calc.normalized_score, v_calc.weighted_score,
    v_scale, 'SERVER_RPC_VERIFIED', p_evidence_storage_path, auth.uid()
  ) RETURNING * INTO v_meas;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'KPI_MEASUREMENT', v_meas.id, 'CALCULATE_KPI_SCORE', auth.uid(), to_jsonb(v_meas), 'Perhitungan KPI server-side');

  RETURN jsonb_build_object('measurement', to_jsonb(v_meas));
END;
$$;

-- 20. RPC: Manage SMART Goals, Milestones, Progress Updates & Approvals
CREATE OR REPLACE FUNCTION public.rpc_upsert_goal_v1(
  p_tenant_id uuid,
  p_cycle_id uuid DEFAULT NULL,
  p_goal_level text DEFAULT 'INDIVIDUAL',
  p_title text DEFAULT '',
  p_specific_desc text DEFAULT '',
  p_measurable_metric text DEFAULT '',
  p_achievable_plan text DEFAULT '',
  p_relevant_alignment text DEFAULT '',
  p_time_bound_deadline date DEFAULT (CURRENT_DATE + 30),
  p_weight_pct numeric DEFAULT 25.00,
  p_target_value numeric DEFAULT 100.00,
  p_owner_employee_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_owner uuid;
  v_goal public.performance_goals%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  v_owner := COALESCE(p_owner_employee_id, v_ctx.employee_id);
  IF v_owner IS NULL THEN
    RAISE EXCEPTION 'Pemilik goal tidak valid.';
  END IF;
  IF trim(COALESCE(p_title, '')) = '' THEN
    RAISE EXCEPTION 'Judul goal wajib diisi.';
  END IF;
  IF p_goal_level IN ('DEPARTMENT', 'ORGANIZATIONAL', 'TEAM') AND NOT v_ctx.can_manage_kpi AND NOT v_ctx.can_assess_team THEN
    RAISE EXCEPTION 'Akses ditolak untuk membuat goal level %. ', p_goal_level;
  END IF;
  IF v_owner <> v_ctx.employee_id AND NOT v_ctx.can_manage_kpi AND NOT public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_owner) THEN
    RAISE EXCEPTION 'Akses ditolak: bukan pemilik maupun atasan langsung.';
  END IF;

  INSERT INTO public.performance_goals (
    tenant_id, cycle_id, goal_level, title, specific_desc, measurable_metric, achievable_plan,
    relevant_alignment, time_bound_deadline, weight_pct, target_value, owner_employee_id, department_id, branch_id, status, created_by
  ) VALUES (
    p_tenant_id, p_cycle_id, upper(trim(p_goal_level)), trim(p_title), COALESCE(p_specific_desc, ''), COALESCE(p_measurable_metric, ''),
    COALESCE(p_achievable_plan, ''), COALESCE(p_relevant_alignment, ''), p_time_bound_deadline, p_weight_pct,
    GREATEST(1, p_target_value), v_owner, v_ctx.department_id, v_ctx.branch_id,
    CASE WHEN v_ctx.can_manage_kpi OR v_ctx.can_assess_team THEN 'APPROVED' ELSE 'PENDING_APPROVAL' END, auth.uid()
  ) RETURNING * INTO v_goal;

  INSERT INTO public.performance_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
  VALUES (p_tenant_id, 'GOAL', v_goal.id, NULL, v_goal.status, auth.uid(), 'Pembuatan goal SMART');

  RETURN jsonb_build_object('goal', to_jsonb(v_goal));
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_update_goal_progress_v1(
  p_tenant_id uuid,
  p_goal_id uuid,
  p_new_value numeric,
  p_note text,
  p_approve_status text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_goal public.performance_goals%ROWTYPE;
  v_clamped numeric;
  v_pct numeric;
  v_next_status text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  SELECT * INTO v_goal FROM public.performance_goals WHERE id = p_goal_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Goal tidak ditemukan.';
  END IF;

  IF p_approve_status IS NOT NULL THEN
    IF NOT v_ctx.can_manage_kpi AND NOT public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_goal.owner_employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak untuk approval goal.';
    END IF;
    v_next_status := upper(trim(p_approve_status));
    UPDATE public.performance_goals SET status = v_next_status, updated_at = now() WHERE id = v_goal.id;
    INSERT INTO public.performance_goal_approvals(tenant_id, goal_id, action, reason, actor_user_id)
    VALUES (p_tenant_id, v_goal.id, CASE WHEN v_next_status = 'APPROVED' THEN 'APPROVED' ELSE 'REJECTED' END, COALESCE(p_note, ''), auth.uid());
    INSERT INTO public.performance_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'GOAL', v_goal.id, v_goal.status, v_next_status, auth.uid(), COALESCE(p_note, ''));
    RETURN jsonb_build_object('goal_id', v_goal.id, 'status', v_next_status);
  END IF;

  IF v_goal.owner_employee_id <> v_ctx.employee_id
     AND NOT v_ctx.can_manage_kpi
     AND NOT public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_goal.owner_employee_id) THEN
    RAISE EXCEPTION 'Akses ditolak untuk update progres goal.';
  END IF;
  IF trim(COALESCE(p_note, '')) = '' THEN
    RAISE EXCEPTION 'Catatan audit progres wajib diisi.';
  END IF;

  v_clamped := GREATEST(0, LEAST(p_new_value, v_goal.target_value));
  v_pct := ROUND((v_clamped / NULLIF(v_goal.target_value, 0)) * 100.00, 2);
  v_next_status := CASE WHEN v_pct >= 100 THEN 'COMPLETED' ELSE 'IN_PROGRESS' END;

  INSERT INTO public.performance_goal_updates (
    tenant_id, goal_id, previous_value, new_value, previous_progress_pct, new_progress_pct, update_note, updated_by
  ) VALUES (
    p_tenant_id, v_goal.id, v_goal.current_value, v_clamped, v_goal.progress_pct, v_pct, trim(p_note), auth.uid()
  );

  UPDATE public.performance_goals
  SET current_value = v_clamped, progress_pct = v_pct, status = v_next_status, updated_at = now()
  WHERE id = v_goal.id RETURNING * INTO v_goal;

  RETURN jsonb_build_object('goal', to_jsonb(v_goal));
END;
$$;

-- 21. RPC: Performance Cycle Lifecycle (Create, Stage Config, Activate, Close, Authorized Reopen)
CREATE OR REPLACE FUNCTION public.rpc_manage_performance_cycle_v1(
  p_tenant_id uuid,
  p_operation text, -- CREATE | ACTIVATE | CLOSE | REOPEN | ASSIGN_PARTICIPANTS
  p_cycle_id uuid DEFAULT NULL,
  p_cycle_code text DEFAULT NULL,
  p_title text DEFAULT NULL,
  p_cycle_type text DEFAULT 'ANNUAL',
  p_period_start date DEFAULT CURRENT_DATE,
  p_period_end date DEFAULT (CURRENT_DATE + 90),
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_cycle public.performance_cycles%ROWTYPE;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_prev_status text;
  v_count integer := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_cycle AND NOT v_ctx.can_manage_kpi THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin perf.cycle.manage.';
  END IF;

  IF v_op = 'CREATE' THEN
    INSERT INTO public.performance_cycles (
      tenant_id, cycle_code, title, cycle_type, period_start, period_end, status, created_by
    ) VALUES (
      p_tenant_id, upper(trim(p_cycle_code)), trim(p_title), upper(trim(p_cycle_type)), p_period_start, p_period_end, 'DRAFT', auth.uid()
    )
    ON CONFLICT (tenant_id, cycle_code) DO UPDATE SET
      title = EXCLUDED.title, period_start = EXCLUDED.period_start, period_end = EXCLUDED.period_end, updated_at = now()
    RETURNING * INTO v_cycle;

    INSERT INTO public.performance_cycle_stages (tenant_id, cycle_id, stage_code, stage_name, sequence_order, deadline_date, status)
    VALUES
      (p_tenant_id, v_cycle.id, 'GOAL_SETTING', 'Penetapan KPI & Goal', 1, p_period_start + 14, 'OPEN'),
      (p_tenant_id, v_cycle.id, 'SELF_ASSESSMENT', 'Penilaian Mandiri Karyawan', 2, p_period_end - 14, 'PENDING'),
      (p_tenant_id, v_cycle.id, 'MANAGER_REVIEW', 'Evaluasi Atasan Langsung', 3, p_period_end - 7, 'PENDING'),
      (p_tenant_id, v_cycle.id, 'CALIBRATION', 'Kalibrasi HR & Manajemen', 4, p_period_end - 2, 'PENDING'),
      (p_tenant_id, v_cycle.id, 'FINALIZATION', 'Penetapan Nilai Akhir', 5, p_period_end, 'PENDING')
    ON CONFLICT (cycle_id, stage_code) DO NOTHING;

    RETURN jsonb_build_object('cycle', to_jsonb(v_cycle));
  END IF;

  SELECT * INTO v_cycle FROM public.performance_cycles WHERE id = p_cycle_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Siklus kinerja tidak ditemukan.'; END IF;
  v_prev_status := v_cycle.status;

  IF v_op = 'ACTIVATE' THEN
    UPDATE public.performance_cycles SET status = 'ACTIVE', activated_at = COALESCE(activated_at, now()), updated_at = now() WHERE id = v_cycle.id RETURNING * INTO v_cycle;
  ELSIF v_op = 'CLOSE' THEN
    UPDATE public.performance_cycles SET status = 'CLOSED', closed_at = now(), updated_at = now() WHERE id = v_cycle.id RETURNING * INTO v_cycle;
  ELSIF v_op = 'REOPEN' THEN
    IF NOT v_ctx.can_approve_final THEN
      RAISE EXCEPTION 'Otorisasi khusus diperlukan untuk membuka kembali siklus tertutup.';
    END IF;
    IF char_length(trim(COALESCE(p_reason, ''))) < 5 THEN
      RAISE EXCEPTION 'Alasan pembukaan kembali siklus wajib minimal 5 karakter.';
    END IF;
    UPDATE public.performance_cycles SET status = 'REOPENED', reopened_count = reopened_count + 1, reopen_reason = trim(p_reason), updated_at = now() WHERE id = v_cycle.id RETURNING * INTO v_cycle;
  ELSIF v_op = 'ASSIGN_PARTICIPANTS' THEN
    INSERT INTO public.performance_cycle_participants (
      tenant_id, cycle_id, employee_id, branch_id, department_id, manager_employee_id, assigned_by
    )
    SELECT p_tenant_id, v_cycle.id, e.id, e.branch_id, e.department_id, e.manager_employee_id, auth.uid()
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id AND e.is_active = true AND e.lifecycle_state IN ('ACTIVE', 'ON_LEAVE', 'NOTICE_PERIOD')
    ON CONFLICT (tenant_id, cycle_id, employee_id) DO NOTHING;
    GET DIAGNOSTICS v_count = ROW_COUNT;

    INSERT INTO public.performance_cycle_assignments (tenant_id, cycle_id, participant_id, employee_id, reviewer_employee_id, scope_key)
    SELECT p_tenant_id, v_cycle.id, p.id, p.employee_id, p.manager_employee_id, 'CYCLE_STANDARD'
    FROM public.performance_cycle_participants p
    WHERE p.tenant_id = p_tenant_id AND p.cycle_id = v_cycle.id
    ON CONFLICT (tenant_id, cycle_id, employee_id, scope_key) DO NOTHING;
  ELSE
    RAISE EXCEPTION 'Operasi siklus tidak valid: %', p_operation;
  END IF;

  INSERT INTO public.performance_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
  VALUES (p_tenant_id, 'CYCLE', v_cycle.id, v_prev_status, v_cycle.status, auth.uid(), COALESCE(p_reason, v_op));

  RETURN jsonb_build_object('cycle', to_jsonb(v_cycle), 'assigned_count', v_count);
END;
$$;

-- 22. RPC: Employee Self-Assessment (Draft, Submit, Revision Request)
CREATE OR REPLACE FUNCTION public.rpc_submit_self_assessment_v1(
  p_tenant_id uuid,
  p_cycle_id uuid,
  p_comments text,
  p_submit boolean DEFAULT false,
  p_evidence_paths text[] DEFAULT ARRAY[]::text[],
  p_competency_ratings jsonb DEFAULT '[]'::jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_cycle public.performance_cycles%ROWTYPE;
  v_self public.performance_self_assessments%ROWTYPE;
  v_kpi_avg numeric := 0;
  v_goal_avg numeric := 0;
  v_comp_avg numeric := 0;
  v_item jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF v_ctx.employee_id IS NULL THEN
    RAISE EXCEPTION 'Akun Anda belum terhubung dengan data karyawan.';
  END IF;
  SELECT * INTO v_cycle FROM public.performance_cycles WHERE id = p_cycle_id AND tenant_id = p_tenant_id;
  IF NOT FOUND OR v_cycle.status = 'CLOSED' THEN
    RAISE EXCEPTION 'Siklus kinerja tidak aktif atau sudah ditutup.';
  END IF;

  -- Upsert competency self-ratings into performance_competency_assessments
  FOR v_item IN SELECT * FROM jsonb_array_elements(COALESCE(p_competency_ratings, '[]'::jsonb)) LOOP
    INSERT INTO public.performance_competency_assessments (
      tenant_id, cycle_id, employee_id, competency_id, self_rating, comments, assessed_by
    ) VALUES (
      p_tenant_id, p_cycle_id, v_ctx.employee_id, (v_item ->> 'competency_id')::uuid,
      LEAST(5.00, GREATEST(0.00, (v_item ->> 'rating')::numeric)),
      COALESCE(v_item ->> 'comment', ''), auth.uid()
    )
    ON CONFLICT (tenant_id, cycle_id, employee_id, competency_id) DO UPDATE SET
      self_rating = EXCLUDED.self_rating, updated_at = now();
  END LOOP;

  SELECT COALESCE(SUM(m.weighted_score), 0) INTO v_kpi_avg
  FROM (
    SELECT DISTINCT ON (a.id) ms.weighted_score
    FROM public.performance_kpi_assignments a
    JOIN public.performance_kpi_measurements ms ON ms.kpi_assignment_id = a.id
    WHERE a.tenant_id = p_tenant_id AND a.employee_id = v_ctx.employee_id
      AND (a.cycle_id = p_cycle_id OR a.cycle_id IS NULL)
    ORDER BY a.id, ms.calculated_at DESC
  ) m;

  SELECT COALESCE(AVG(g.progress_pct), 0) INTO v_goal_avg
  FROM public.performance_goals g
  WHERE g.tenant_id = p_tenant_id AND g.owner_employee_id = v_ctx.employee_id AND (g.cycle_id = p_cycle_id OR g.cycle_id IS NULL);

  SELECT COALESCE(AVG(ca.self_rating), 0) INTO v_comp_avg
  FROM public.performance_competency_assessments ca
  WHERE ca.tenant_id = p_tenant_id AND ca.cycle_id = p_cycle_id AND ca.employee_id = v_ctx.employee_id;

  INSERT INTO public.performance_self_assessments (
    tenant_id, cycle_id, employee_id, status, kpi_summary_score, goal_achievement_pct, competency_self_avg,
    comments, evidence_storage_paths, submitted_at, submitted_by
  ) VALUES (
    p_tenant_id, p_cycle_id, v_ctx.employee_id, CASE WHEN p_submit THEN 'SUBMITTED' ELSE 'DRAFT' END,
    ROUND(v_kpi_avg, 2), ROUND(v_goal_avg, 2), ROUND(v_comp_avg, 2), COALESCE(p_comments, ''),
    COALESCE(p_evidence_paths, ARRAY[]::text[]), CASE WHEN p_submit THEN now() ELSE NULL END,
    CASE WHEN p_submit THEN auth.uid() ELSE NULL END
  )
  ON CONFLICT (tenant_id, cycle_id, employee_id) DO UPDATE SET
    status = CASE WHEN public.performance_self_assessments.status = 'LOCKED' THEN 'LOCKED' WHEN p_submit THEN 'SUBMITTED' ELSE 'DRAFT' END,
    kpi_summary_score = ROUND(v_kpi_avg, 2),
    goal_achievement_pct = ROUND(v_goal_avg, 2),
    competency_self_avg = ROUND(v_comp_avg, 2),
    comments = EXCLUDED.comments,
    evidence_storage_paths = EXCLUDED.evidence_storage_paths,
    submitted_at = CASE WHEN p_submit THEN now() ELSE public.performance_self_assessments.submitted_at END,
    updated_at = now()
  RETURNING * INTO v_self;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'SELF_ASSESSMENT', v_self.id, v_self.status, auth.uid(), to_jsonb(v_self), 'Self-assessment karyawan');

  RETURN jsonb_build_object('self_assessment', to_jsonb(v_self));
END;
$$;

-- 23. RPC: Manager Assessment (Strictly Verifies Subordinate Reporting Line Server-Side)
CREATE OR REPLACE FUNCTION public.rpc_submit_manager_assessment_v1(
  p_tenant_id uuid,
  p_cycle_id uuid,
  p_employee_id uuid,
  p_manager_comments text,
  p_competency_ratings jsonb DEFAULT '[]'::jsonb,
  p_submit boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_emp public.employees%ROWTYPE;
  v_kpi_score numeric := 0;
  v_goal_pct numeric := 0;
  v_comp_avg numeric := 0;
  v_overall numeric := 0;
  v_mgr public.performance_manager_assessments%ROWTYPE;
  v_item jsonb;
  v_self_status text;
  v_req_self boolean := true;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  SELECT * INTO v_emp FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  IF NOT v_ctx.can_assess_team THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin perf.team.assess.';
  END IF;
  -- Authoritative server-side manager-subordinate check unless HR/Tenant Admin
  IF NOT v_ctx.can_approve_final AND NOT public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, p_employee_id) THEN
    RAISE EXCEPTION 'Akses ditolak: karyawan bukan bawahan terverifikasi sesuai struktur organisasi Supabase.';
  END IF;
  IF v_ctx.employee_id = p_employee_id THEN
    RAISE EXCEPTION 'Manajer tidak dapat menilai dirinya sendiri sebagai atasan.';
  END IF;

  SELECT COALESCE(s.require_self_before_manager, true) INTO v_req_self FROM public.performance_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  SELECT sa.status INTO v_self_status FROM public.performance_self_assessments sa WHERE sa.tenant_id = p_tenant_id AND sa.cycle_id = p_cycle_id AND sa.employee_id = p_employee_id;
  IF p_submit AND v_req_self AND COALESCE(v_self_status, 'NONE') NOT IN ('SUBMITTED', 'LOCKED') THEN
    RAISE EXCEPTION 'Self-assessment karyawan harus disubmit terlebih dahulu sesuai kebijakan perusahaan.';
  END IF;

  FOR v_item IN SELECT * FROM jsonb_array_elements(COALESCE(p_competency_ratings, '[]'::jsonb)) LOOP
    INSERT INTO public.performance_competency_assessments (
      tenant_id, cycle_id, employee_id, competency_id, manager_rating, comments, assessed_by
    ) VALUES (
      p_tenant_id, p_cycle_id, p_employee_id, (v_item ->> 'competency_id')::uuid,
      LEAST(5.00, GREATEST(0.00, (v_item ->> 'rating')::numeric)),
      COALESCE(v_item ->> 'comment', ''), auth.uid()
    )
    ON CONFLICT (tenant_id, cycle_id, employee_id, competency_id) DO UPDATE SET
      manager_rating = EXCLUDED.manager_rating, assessed_by = auth.uid(), updated_at = now();
  END LOOP;

  SELECT COALESCE(SUM(m.weighted_score), 0) INTO v_kpi_score
  FROM (
    SELECT DISTINCT ON (a.id) ms.weighted_score
    FROM public.performance_kpi_assignments a
    JOIN public.performance_kpi_measurements ms ON ms.kpi_assignment_id = a.id
    WHERE a.tenant_id = p_tenant_id AND a.employee_id = p_employee_id
      AND (a.cycle_id = p_cycle_id OR a.cycle_id IS NULL)
    ORDER BY a.id, ms.calculated_at DESC
  ) m;

  SELECT COALESCE(AVG(g.progress_pct), 0) INTO v_goal_pct
  FROM public.performance_goals g WHERE g.tenant_id = p_tenant_id AND g.owner_employee_id = p_employee_id;

  SELECT COALESCE(AVG(ca.manager_rating), 0) INTO v_comp_avg
  FROM public.performance_competency_assessments ca WHERE ca.tenant_id = p_tenant_id AND ca.cycle_id = p_cycle_id AND ca.employee_id = p_employee_id;

  v_overall := ROUND((COALESCE(v_kpi_score, 0) * 0.60) + (((v_goal_pct / 100.0) * 5.0) * 0.20) + (COALESCE(v_comp_avg, 0) * 0.20), 2);

  INSERT INTO public.performance_manager_assessments (
    tenant_id, cycle_id, employee_id, verified_manager_employee_id, status, kpi_score, goal_score,
    competency_score, overall_score, manager_comments, submitted_at, assessed_by
  ) VALUES (
    p_tenant_id, p_cycle_id, p_employee_id, COALESCE(v_ctx.employee_id, p_employee_id),
    CASE WHEN p_submit THEN 'SUBMITTED' ELSE 'DRAFT' END,
    ROUND(v_kpi_score, 2), ROUND((v_goal_pct / 100.0) * 5.0, 2), ROUND(v_comp_avg, 2), v_overall,
    COALESCE(p_manager_comments, ''), CASE WHEN p_submit THEN now() ELSE NULL END, auth.uid()
  )
  ON CONFLICT (tenant_id, cycle_id, employee_id) DO UPDATE SET
    verified_manager_employee_id = EXCLUDED.verified_manager_employee_id,
    status = EXCLUDED.status,
    kpi_score = EXCLUDED.kpi_score,
    goal_score = EXCLUDED.goal_score,
    competency_score = EXCLUDED.competency_score,
    overall_score = EXCLUDED.overall_score,
    manager_comments = EXCLUDED.manager_comments,
    submitted_at = COALESCE(EXCLUDED.submitted_at, public.performance_manager_assessments.submitted_at),
    updated_at = now()
  RETURNING * INTO v_mgr;

  -- Upsert/Sync summary into performance_final_ratings (keeping original_manager_score intact)
  INSERT INTO public.performance_final_ratings (
    tenant_id, cycle_id, employee_id, original_manager_score, final_score, final_rating_band, approval_status
  ) VALUES (
    p_tenant_id, p_cycle_id, p_employee_id, v_overall, v_overall,
    CASE WHEN v_overall >= 4.50 THEN 'OUTSTANDING' WHEN v_overall >= 3.75 THEN 'EXCEEDS' WHEN v_overall >= 2.75 THEN 'MEETS' WHEN v_overall >= 2.00 THEN 'NEEDS_IMPROVEMENT' ELSE 'UNSATISFACTORY' END,
    'PENDING_APPROVAL'
  )
  ON CONFLICT (tenant_id, cycle_id, employee_id) DO UPDATE SET
    original_manager_score = COALESCE(public.performance_final_ratings.original_manager_score, EXCLUDED.original_manager_score),
    updated_at = now();

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'MANAGER_ASSESSMENT', v_mgr.id, v_mgr.status, auth.uid(), to_jsonb(v_mgr), 'Penilaian atasan terverifikasi');

  RETURN jsonb_build_object('manager_assessment', to_jsonb(v_mgr));
END;
$$;

-- 24. RPC: Calibration Adjustment & Final Approval (Never Overwrites Original Manager Score)
CREATE OR REPLACE FUNCTION public.rpc_calibrate_and_finalize_v1(
  p_tenant_id uuid,
  p_cycle_id uuid,
  p_employee_id uuid,
  p_calibrated_score numeric,
  p_reason text,
  p_approve_final boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_sess public.performance_calibration_sessions%ROWTYPE;
  v_final public.performance_final_ratings%ROWTYPE;
  v_cal public.performance_calibration_records%ROWTYPE;
  v_orig numeric := 0;
  v_band text;
  v_orig_band text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_calibrate AND NOT v_ctx.can_approve_final THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin kalibrasi atau approval nilai akhir.';
  END IF;
  IF char_length(trim(COALESCE(p_reason, ''))) < 5 THEN
    RAISE EXCEPTION 'Alasan perubahan nilai kalibrasi wajib minimal 5 karakter.';
  END IF;

  SELECT * INTO v_final FROM public.performance_final_ratings WHERE tenant_id = p_tenant_id AND cycle_id = p_cycle_id AND employee_id = p_employee_id FOR UPDATE;
  SELECT COALESCE(v_final.original_manager_score, ma.overall_score, 0) INTO v_orig
  FROM public.performance_manager_assessments ma WHERE ma.tenant_id = p_tenant_id AND ma.cycle_id = p_cycle_id AND ma.employee_id = p_employee_id;

  v_orig := COALESCE(v_orig, 0);
  v_orig_band := CASE WHEN v_orig >= 4.50 THEN 'OUTSTANDING' WHEN v_orig >= 3.75 THEN 'EXCEEDS' WHEN v_orig >= 2.75 THEN 'MEETS' WHEN v_orig >= 2.00 THEN 'NEEDS_IMPROVEMENT' ELSE 'UNSATISFACTORY' END;
  v_band := CASE WHEN p_calibrated_score >= 4.50 THEN 'OUTSTANDING' WHEN p_calibrated_score >= 3.75 THEN 'EXCEEDS' WHEN p_calibrated_score >= 2.75 THEN 'MEETS' WHEN p_calibrated_score >= 2.00 THEN 'NEEDS_IMPROVEMENT' ELSE 'UNSATISFACTORY' END;

  SELECT * INTO v_sess FROM public.performance_calibration_sessions WHERE tenant_id = p_tenant_id AND cycle_id = p_cycle_id ORDER BY created_at DESC LIMIT 1;
  IF v_sess.id IS NULL THEN
    INSERT INTO public.performance_calibration_sessions (tenant_id, cycle_id, title, status, created_by)
    VALUES (p_tenant_id, p_cycle_id, 'Sesi Kalibrasi Siklus', 'IN_REVIEW', auth.uid()) RETURNING * INTO v_sess;
  END IF;

  INSERT INTO public.performance_calibration_records (
    tenant_id, session_id, cycle_id, employee_id, original_score, calibrated_score,
    original_rating_label, calibrated_rating_label, adjustment_reason, adjusted_by
  ) VALUES (
    p_tenant_id, v_sess.id, p_cycle_id, p_employee_id, v_orig, p_calibrated_score,
    v_orig_band, v_band, trim(p_reason), auth.uid()
  ) RETURNING * INTO v_cal;

  INSERT INTO public.performance_final_ratings (
    tenant_id, cycle_id, employee_id, original_manager_score, final_score, final_rating_band,
    calibration_record_id, approval_status, approved_by, approved_at
  ) VALUES (
    p_tenant_id, p_cycle_id, p_employee_id, v_orig, p_calibrated_score, v_band,
    v_cal.id, CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN 'APPROVED' ELSE 'PENDING_APPROVAL' END,
    CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN auth.uid() ELSE NULL END,
    CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN now() ELSE NULL END
  )
  ON CONFLICT (tenant_id, cycle_id, employee_id) DO UPDATE SET
    original_manager_score = COALESCE(public.performance_final_ratings.original_manager_score, v_orig),
    final_score = p_calibrated_score,
    final_rating_band = v_band,
    calibration_record_id = v_cal.id,
    approval_status = CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN 'APPROVED' ELSE public.performance_final_ratings.approval_status END,
    approved_by = CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN auth.uid() ELSE public.performance_final_ratings.approved_by END,
    approved_at = CASE WHEN p_approve_final AND v_ctx.can_approve_final THEN now() ELSE public.performance_final_ratings.approved_at END,
    updated_at = now()
  RETURNING * INTO v_final;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, previous_data, new_data, reason)
  VALUES (p_tenant_id, 'CALIBRATION', v_cal.id, 'CALIBRATE_RATING', auth.uid(), jsonb_build_object('original_score', v_orig), to_jsonb(v_cal), trim(p_reason));

  RETURN jsonb_build_object('calibration_record', to_jsonb(v_cal), 'final_rating', to_jsonb(v_final));
END;
$$;

-- 25. RPC: Performance Improvement Plan (PIP) & Feedback
CREATE OR REPLACE FUNCTION public.rpc_manage_pip_v1(
  p_tenant_id uuid,
  p_operation text, -- CREATE | REVIEW | EXTEND | COMPLETE
  p_employee_id uuid DEFAULT NULL,
  p_pip_id uuid DEFAULT NULL,
  p_reason text DEFAULT '',
  p_start_date date DEFAULT CURRENT_DATE,
  p_end_date date DEFAULT (CURRENT_DATE + 60),
  p_objective_title text DEFAULT '',
  p_action_title text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_pip public.performance_improvement_plans%ROWTYPE;
  v_obj public.performance_improvement_objectives%ROWTYPE;
  v_op text := upper(trim(COALESCE(p_operation, '')));
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_pip THEN
    RAISE EXCEPTION 'Akses ditolak: memerlukan izin perf.pip.manage.';
  END IF;

  IF v_op = 'CREATE' THEN
    IF char_length(trim(COALESCE(p_reason, ''))) < 10 THEN
      RAISE EXCEPTION 'Alasan PIP wajib diisi minimal 10 karakter.';
    END IF;
    INSERT INTO public.performance_improvement_plans (
      tenant_id, employee_id, manager_employee_id, reason, start_date, end_date, status, auto_termination_blocked, created_by
    ) VALUES (
      p_tenant_id, p_employee_id, COALESCE(v_ctx.employee_id, p_employee_id), trim(p_reason), p_start_date, p_end_date, 'ACTIVE', true, auth.uid()
    ) RETURNING * INTO v_pip;

    IF trim(COALESCE(p_objective_title, '')) <> '' THEN
      INSERT INTO public.performance_improvement_objectives (tenant_id, pip_id, title, success_criteria, status)
      VALUES (p_tenant_id, v_pip.id, trim(p_objective_title), trim(p_reason), 'IN_PROGRESS') RETURNING * INTO v_obj;
    END IF;
    IF trim(COALESCE(p_action_title, '')) <> '' THEN
      INSERT INTO public.performance_improvement_actions (tenant_id, pip_id, objective_id, action_title, responsible_employee_id, due_date, status)
      VALUES (p_tenant_id, v_pip.id, v_obj.id, trim(p_action_title), p_employee_id, p_end_date, 'IN_PROGRESS');
    END IF;

    INSERT INTO public.performance_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'PIP', v_pip.id, NULL, 'ACTIVE', auth.uid(), trim(p_reason));
    RETURN jsonb_build_object('pip', to_jsonb(v_pip));
  END IF;

  SELECT * INTO v_pip FROM public.performance_improvement_plans WHERE id = p_pip_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'PIP tidak ditemukan.'; END IF;

  IF v_op = 'EXTEND' THEN
    UPDATE public.performance_improvement_plans
    SET end_date = p_end_date, status = 'EXTENDED', extension_count = extension_count + 1, updated_at = now()
    WHERE id = v_pip.id RETURNING * INTO v_pip;
  ELSIF v_op = 'COMPLETE' THEN
    UPDATE public.performance_improvement_plans
    SET status = 'COMPLETED_SUCCESS', updated_at = now()
    WHERE id = v_pip.id RETURNING * INTO v_pip;
  ELSIF v_op = 'REVIEW' THEN
    INSERT INTO public.performance_improvement_reviews (tenant_id, pip_id, reviewer_role, progress_assessment, recommendation, reviewed_by)
    VALUES (p_tenant_id, v_pip.id, CASE WHEN v_ctx.can_approve_final THEN 'HR' ELSE 'MANAGER' END, COALESCE(p_reason, 'Tinjauan berkala PIP'), 'CONTINUE', auth.uid());
  ELSE
    RAISE EXCEPTION 'Operasi PIP tidak valid: %', p_operation;
  END IF;

  INSERT INTO public.performance_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'PIP', v_pip.id, v_op, auth.uid(), to_jsonb(v_pip), COALESCE(p_reason, v_op));

  RETURN jsonb_build_object('pip', to_jsonb(v_pip));
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_send_or_ack_feedback_v1(
  p_tenant_id uuid,
  p_operation text, -- SEND | ACKNOWLEDGE
  p_recipient_employee_id uuid DEFAULT NULL,
  p_feedback_type text DEFAULT 'MANAGER',
  p_category text DEFAULT 'COACHING',
  p_message text DEFAULT '',
  p_feedback_id uuid DEFAULT NULL,
  p_ack_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_peer_enabled boolean := false;
  v_fb public.performance_feedback%ROWTYPE;
  v_ack public.performance_feedback_acknowledgments%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF upper(trim(p_operation)) = 'ACKNOWLEDGE' THEN
    SELECT * INTO v_fb FROM public.performance_feedback WHERE id = p_feedback_id AND tenant_id = p_tenant_id;
    IF NOT FOUND OR v_fb.recipient_employee_id <> v_ctx.employee_id THEN
      RAISE EXCEPTION 'Hanya penerima feedback yang dapat melakukan konfirmasi baca.';
    END IF;
    INSERT INTO public.performance_feedback_acknowledgments (
      tenant_id, feedback_id, acknowledged_by_employee_id, acknowledged_by_user_id, acknowledgment_note
    ) VALUES (
      p_tenant_id, v_fb.id, v_ctx.employee_id, auth.uid(), COALESCE(p_ack_note, '')
    )
    ON CONFLICT (feedback_id, acknowledged_by_employee_id) DO UPDATE SET acknowledged_at = now(), updated_at = now()
    RETURNING * INTO v_ack;
    RETURN jsonb_build_object('acknowledgment', to_jsonb(v_ack));
  END IF;

  IF upper(trim(p_feedback_type)) = 'PEER' THEN
    SELECT COALESCE(s.peer_feedback_enabled, false) INTO v_peer_enabled FROM public.performance_tenant_settings s WHERE s.tenant_id = p_tenant_id;
    IF NOT v_peer_enabled AND NOT v_ctx.can_peer_feedback THEN
      RAISE EXCEPTION 'Peer feedback dinonaktifkan oleh kebijakan perusahaan.';
    END IF;
  ELSIF upper(trim(p_feedback_type)) = 'MANAGER' AND NOT v_ctx.can_assess_team AND NOT v_ctx.can_manage_kpi THEN
    RAISE EXCEPTION 'Akses ditolak untuk mengirim manager feedback.';
  END IF;

  INSERT INTO public.performance_feedback (
    tenant_id, recipient_employee_id, sender_employee_id, sender_user_id, feedback_type, category, message
  ) VALUES (
    p_tenant_id, p_recipient_employee_id, v_ctx.employee_id, auth.uid(), upper(trim(p_feedback_type)), upper(trim(p_category)), trim(p_message)
  ) RETURNING * INTO v_fb;
  RETURN jsonb_build_object('feedback', to_jsonb(v_fb));
END;
$$;

-- 26. RPC: Performance Competency Library Upsert & Hub Bootstrap (Real Supabase Data Only)
CREATE OR REPLACE FUNCTION public.rpc_upsert_competency_v1(
  p_tenant_id uuid,
  p_competency_code text,
  p_title text,
  p_category text,
  p_definition text,
  p_rating_scale_max integer DEFAULT 5
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_comp public.performance_competencies%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_kpi AND NOT v_ctx.can_calibrate THEN
    RAISE EXCEPTION 'Akses ditolak untuk mengelola library kompetensi.';
  END IF;
  INSERT INTO public.performance_competencies (
    tenant_id, competency_code, title, category, definition, rating_scale_max, created_by
  ) VALUES (
    p_tenant_id, upper(trim(p_competency_code)), trim(p_title), upper(trim(p_category)), trim(p_definition), p_rating_scale_max, auth.uid()
  )
  ON CONFLICT (tenant_id, competency_code) DO UPDATE SET
    title = EXCLUDED.title, category = EXCLUDED.category, definition = EXCLUDED.definition, updated_at = now()
  RETURNING * INTO v_comp;
  RETURN jsonb_build_object('competency', to_jsonb(v_comp));
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_get_performance_bootstrap_v1(
  p_tenant_id uuid,
  p_cycle_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_active_cycle_id uuid;
  v_cycles jsonb;
  v_kpis jsonb;
  v_assignments jsonb;
  v_goals jsonb;
  v_competencies jsonb;
  v_self_assessments jsonb;
  v_manager_assessments jsonb;
  v_final_ratings jsonb;
  v_pips jsonb;
  v_feedbacks jsonb;
  v_audit_logs jsonb;
  v_team_employees jsonb;
  v_analytics jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_perf_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*) INTO v_settings FROM public.performance_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_settings := jsonb_build_object('enforce_kpi_weight_100', true, 'scoring_scale_max', 5.0, 'peer_feedback_enabled', false, 'require_self_before_manager', true);
  END IF;

  v_active_cycle_id := COALESCE(
    p_cycle_id,
    (SELECT c.id FROM public.performance_cycles c WHERE c.tenant_id = p_tenant_id AND c.status IN ('ACTIVE', 'REVIEW', 'CALIBRATION', 'REOPENED') ORDER BY c.period_start DESC LIMIT 1),
    (SELECT c.id FROM public.performance_cycles c WHERE c.tenant_id = p_tenant_id ORDER BY c.period_start DESC LIMIT 1)
  );

  SELECT COALESCE(jsonb_agg(to_jsonb(c.*) ORDER BY c.period_start DESC), '[]'::jsonb) INTO v_cycles
  FROM public.performance_cycles c WHERE c.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(to_jsonb(k.*) ORDER BY k.created_at DESC), '[]'::jsonb) INTO v_kpis
  FROM public.performance_kpis k WHERE k.tenant_id = p_tenant_id AND (v_ctx.can_manage_kpi OR k.owner_employee_id = v_ctx.employee_id OR EXISTS (
    SELECT 1 FROM public.performance_kpi_assignments a WHERE a.kpi_id = k.id AND a.employee_id = v_ctx.employee_id
  ));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', a.id, 'kpi_id', a.kpi_id, 'kpi_code', k.kpi_code, 'kpi_title', k.title, 'category', k.category,
    'measurement_unit', k.measurement_unit, 'measurement_method', k.measurement_method, 'weight_pct', a.weight_pct,
    'employee_id', a.employee_id, 'employee_name', e.full_name, 'cycle_id', a.cycle_id,
    'target_value', (SELECT t.target_value FROM public.performance_kpi_targets t WHERE t.kpi_assignment_id = a.id ORDER BY t.created_at DESC LIMIT 1),
    'latest_actual', (SELECT m.actual_value FROM public.performance_kpi_measurements m WHERE m.kpi_assignment_id = a.id ORDER BY m.calculated_at DESC LIMIT 1),
    'latest_score', (SELECT m.normalized_score FROM public.performance_kpi_measurements m WHERE m.kpi_assignment_id = a.id ORDER BY m.calculated_at DESC LIMIT 1),
    'latest_weighted_score', (SELECT m.weighted_score FROM public.performance_kpi_measurements m WHERE m.kpi_assignment_id = a.id ORDER BY m.calculated_at DESC LIMIT 1),
    'raw_achievement_pct', (SELECT m.raw_achievement_pct FROM public.performance_kpi_measurements m WHERE m.kpi_assignment_id = a.id ORDER BY m.calculated_at DESC LIMIT 1)
  ) ORDER BY a.created_at DESC), '[]'::jsonb) INTO v_assignments
  FROM public.performance_kpi_assignments a
  JOIN public.performance_kpis k ON k.id = a.kpi_id
  JOIN public.employees e ON e.id = a.employee_id
  WHERE a.tenant_id = p_tenant_id
    AND (v_active_cycle_id IS NULL OR a.cycle_id IS NULL OR a.cycle_id = v_active_cycle_id)
    AND (a.employee_id = v_ctx.employee_id OR v_ctx.can_manage_kpi OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, a.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', g.id, 'cycle_id', g.cycle_id, 'goal_level', g.goal_level, 'title', g.title, 'specific_desc', g.specific_desc,
    'measurable_metric', g.measurable_metric, 'time_bound_deadline', g.time_bound_deadline, 'weight_pct', g.weight_pct,
    'target_value', g.target_value, 'current_value', g.current_value, 'progress_pct', g.progress_pct,
    'owner_employee_id', g.owner_employee_id, 'owner_name', e.full_name, 'status', g.status
  ) ORDER BY g.updated_at DESC), '[]'::jsonb) INTO v_goals
  FROM public.performance_goals g
  JOIN public.employees e ON e.id = g.owner_employee_id
  WHERE g.tenant_id = p_tenant_id
    AND (g.owner_employee_id = v_ctx.employee_id OR v_ctx.can_manage_kpi OR g.goal_level IN ('ORGANIZATIONAL', 'DEPARTMENT')
         OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, g.owner_employee_id));

  SELECT COALESCE(jsonb_agg(to_jsonb(cp.*) ORDER BY cp.title), '[]'::jsonb) INTO v_competencies
  FROM public.performance_competencies cp WHERE cp.tenant_id = p_tenant_id AND cp.is_active = true;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', sa.id, 'cycle_id', sa.cycle_id, 'employee_id', sa.employee_id, 'employee_name', e.full_name,
    'status', sa.status, 'kpi_summary_score', sa.kpi_summary_score, 'goal_achievement_pct', sa.goal_achievement_pct,
    'competency_self_avg', sa.competency_self_avg, 'comments', sa.comments, 'submitted_at', sa.submitted_at
  ) ORDER BY sa.updated_at DESC), '[]'::jsonb) INTO v_self_assessments
  FROM public.performance_self_assessments sa
  JOIN public.employees e ON e.id = sa.employee_id
  WHERE sa.tenant_id = p_tenant_id
    AND (sa.employee_id = v_ctx.employee_id OR v_ctx.can_approve_final OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, sa.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ma.id, 'cycle_id', ma.cycle_id, 'employee_id', ma.employee_id, 'employee_name', e.full_name,
    'verified_manager_employee_id', ma.verified_manager_employee_id, 'status', ma.status,
    'kpi_score', ma.kpi_score, 'goal_score', ma.goal_score, 'competency_score', ma.competency_score,
    'overall_score', ma.overall_score, 'manager_comments', ma.manager_comments, 'submitted_at', ma.submitted_at
  ) ORDER BY ma.updated_at DESC), '[]'::jsonb) INTO v_manager_assessments
  FROM public.performance_manager_assessments ma
  JOIN public.employees e ON e.id = ma.employee_id
  WHERE ma.tenant_id = p_tenant_id
    AND (ma.employee_id = v_ctx.employee_id OR v_ctx.can_approve_final OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, ma.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', fr.id, 'cycle_id', fr.cycle_id, 'employee_id', fr.employee_id, 'employee_name', e.full_name,
    'original_manager_score', fr.original_manager_score, 'final_score', fr.final_score,
    'final_rating_band', fr.final_rating_band, 'approval_status', fr.approval_status, 'approved_at', fr.approved_at
  ) ORDER BY fr.updated_at DESC), '[]'::jsonb) INTO v_final_ratings
  FROM public.performance_final_ratings fr
  JOIN public.employees e ON e.id = fr.employee_id
  WHERE fr.tenant_id = p_tenant_id
    AND (fr.employee_id = v_ctx.employee_id OR v_ctx.can_calibrate OR v_ctx.can_approve_final OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, fr.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', p.id, 'employee_id', p.employee_id, 'employee_name', e.full_name, 'reason', p.reason,
    'start_date', p.start_date, 'end_date', p.end_date, 'status', p.status, 'extension_count', p.extension_count,
    'auto_termination_blocked', p.auto_termination_blocked
  ) ORDER BY p.created_at DESC), '[]'::jsonb) INTO v_pips
  FROM public.performance_improvement_plans p
  JOIN public.employees e ON e.id = p.employee_id
  WHERE p.tenant_id = p_tenant_id
    AND (p.employee_id = v_ctx.employee_id OR p.manager_employee_id = v_ctx.employee_id OR v_ctx.can_view_pip);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', fb.id, 'recipient_employee_id', fb.recipient_employee_id, 'recipient_name', rec.full_name,
    'feedback_type', fb.feedback_type, 'category', fb.category, 'message', fb.message, 'created_at', fb.created_at,
    'acknowledged', EXISTS (SELECT 1 FROM public.performance_feedback_acknowledgments ack WHERE ack.feedback_id = fb.id)
  ) ORDER BY fb.created_at DESC), '[]'::jsonb) INTO v_feedbacks
  FROM public.performance_feedback fb
  JOIN public.employees rec ON rec.id = fb.recipient_employee_id
  WHERE fb.tenant_id = p_tenant_id
    AND (fb.recipient_employee_id = v_ctx.employee_id OR fb.sender_user_id = auth.uid() OR v_ctx.can_view_analytics);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', e.id, 'full_name', e.full_name, 'department_id', e.department_id, 'branch_id', e.branch_id
  ) ORDER BY e.full_name), '[]'::jsonb) INTO v_team_employees
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (v_ctx.can_manage_kpi OR v_ctx.can_approve_final OR public.fn_perf_is_verified_manager(p_tenant_id, v_ctx.employee_id, e.id));

  SELECT COALESCE(jsonb_agg(to_jsonb(al.*) ORDER BY al.created_at DESC), '[]'::jsonb) INTO v_audit_logs
  FROM (SELECT * FROM public.performance_audit_logs WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 25) al
  WHERE v_ctx.can_manage_kpi OR v_ctx.can_view_analytics OR v_ctx.can_approve_final;

  v_analytics := jsonb_build_object(
    'total_kpis', jsonb_array_length(v_kpis),
    'total_goals', jsonb_array_length(v_goals),
    'completed_goals', (SELECT COUNT(*) FROM public.performance_goals g WHERE g.tenant_id = p_tenant_id AND g.status = 'COMPLETED' AND (v_ctx.can_view_analytics OR g.owner_employee_id = v_ctx.employee_id)),
    'self_submitted_count', (SELECT COUNT(*) FROM public.performance_self_assessments s WHERE s.tenant_id = p_tenant_id AND s.status IN ('SUBMITTED', 'LOCKED') AND (v_ctx.can_view_analytics OR s.employee_id = v_ctx.employee_id)),
    'manager_submitted_count', (SELECT COUNT(*) FROM public.performance_manager_assessments m WHERE m.tenant_id = p_tenant_id AND m.status IN ('SUBMITTED', 'LOCKED') AND (v_ctx.can_view_analytics OR m.employee_id = v_ctx.employee_id)),
    'active_pip_count', (SELECT COUNT(*) FROM public.performance_improvement_plans p WHERE p.tenant_id = p_tenant_id AND p.status IN ('ACTIVE', 'EXTENDED') AND (v_ctx.can_view_pip OR p.employee_id = v_ctx.employee_id)),
    'avg_final_score', (SELECT ROUND(AVG(f.final_score), 2) FROM public.performance_final_ratings f WHERE f.tenant_id = p_tenant_id AND (v_ctx.can_view_analytics OR f.employee_id = v_ctx.employee_id))
  );

  RETURN jsonb_build_object(
    'synced_at', now(),
    'active_cycle_id', v_active_cycle_id,
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'can_manage_kpi', v_ctx.can_manage_kpi,
      'can_manage_cycle', v_ctx.can_manage_cycle,
      'can_assess_team', v_ctx.can_assess_team,
      'can_calibrate', v_ctx.can_calibrate,
      'can_approve_final', v_ctx.can_approve_final,
      'can_manage_pip', v_ctx.can_manage_pip,
      'can_view_pip', v_ctx.can_view_pip,
      'can_view_analytics', v_ctx.can_view_analytics,
      'can_peer_feedback', v_ctx.can_peer_feedback
    ),
    'cycles', v_cycles,
    'kpis', v_kpis,
    'kpi_assignments', v_assignments,
    'goals', v_goals,
    'competencies', v_competencies,
    'self_assessments', v_self_assessments,
    'manager_assessments', v_manager_assessments,
    'final_ratings', v_final_ratings,
    'pips', v_pips,
    'feedbacks', v_feedbacks,
    'team_employees', v_team_employees,
    'audit_logs', COALESCE(v_audit_logs, '[]'::jsonb),
    'analytics', v_analytics
  );
END;
$$;

-- 27. REVOKE PUBLIC / anon EXECUTE & GRANT ONLY to authenticated
REVOKE EXECUTE ON FUNCTION public.fn_perf_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_perf_is_verified_manager(uuid, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_perf_compute_kpi_score(text, text, numeric, numeric, numeric, numeric) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_performance_settings_v1(uuid, boolean, numeric, boolean, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_kpi_v1(uuid, text, text, text, text, text, text, text, numeric, numeric, uuid, uuid, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_record_kpi_measurement_v1(uuid, uuid, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_goal_v1(uuid, uuid, text, text, text, text, text, text, date, numeric, numeric, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_update_goal_progress_v1(uuid, uuid, numeric, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_manage_performance_cycle_v1(uuid, text, uuid, text, text, text, date, date, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_submit_self_assessment_v1(uuid, uuid, text, boolean, text[], jsonb) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_submit_manager_assessment_v1(uuid, uuid, uuid, text, jsonb, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_calibrate_and_finalize_v1(uuid, uuid, uuid, numeric, text, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_manage_pip_v1(uuid, text, uuid, uuid, text, date, date, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_send_or_ack_feedback_v1(uuid, text, uuid, text, text, text, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_upsert_competency_v1(uuid, text, text, text, text, integer) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_get_performance_bootstrap_v1(uuid, uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_upsert_performance_settings_v1(uuid, boolean, numeric, boolean, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_kpi_v1(uuid, text, text, text, text, text, text, text, numeric, numeric, uuid, uuid, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_record_kpi_measurement_v1(uuid, uuid, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_goal_v1(uuid, uuid, text, text, text, text, text, text, date, numeric, numeric, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_update_goal_progress_v1(uuid, uuid, numeric, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_manage_performance_cycle_v1(uuid, text, uuid, text, text, text, date, date, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_submit_self_assessment_v1(uuid, uuid, text, boolean, text[], jsonb) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_submit_manager_assessment_v1(uuid, uuid, uuid, text, jsonb, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_calibrate_and_finalize_v1(uuid, uuid, uuid, numeric, text, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_manage_pip_v1(uuid, text, uuid, uuid, text, date, date, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_send_or_ack_feedback_v1(uuid, text, uuid, text, text, text, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_competency_v1(uuid, text, text, text, text, integer) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_get_performance_bootstrap_v1(uuid, uuid) TO authenticated;

-- 28. Realtime Publication Enrollment (idempotent)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'performance_kpi_assignments',
    'performance_kpi_measurements',
    'performance_goals',
    'performance_goal_updates',
    'performance_cycles',
    'performance_self_assessments',
    'performance_manager_assessments',
    'performance_reviews',
    'performance_final_ratings',
    'performance_improvement_plans',
    'performance_feedback',
    'performance_feedback_acknowledgments'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', tbl);
    BEGIN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
    EXCEPTION WHEN duplicate_object THEN NULL;
    END;
  END LOOP;
END $$;
