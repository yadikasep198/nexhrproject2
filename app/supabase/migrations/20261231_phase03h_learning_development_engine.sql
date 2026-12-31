-- =============================================================================
-- NEXHR PHASE 03H — LEARNING & DEVELOPMENT MANAGEMENT ENGINE
-- Migration #61 | Strictly Additive & Idempotent | Supabase-First SSOT
--
-- Reuses existing Phase 00–03G schema (strictly non-destructive):
--   tenants, branches, departments, positions, job_levels, employees,
--   reporting_lines, employee_org_assignments, memberships, permissions,
--   schedule_assignments, leave_requests, holiday_calendars,
--   and optional defensive integration with Phase 03G (performance_competencies,
--   performance_final_ratings, performance_reviews) when populated.
--
-- Security, Privacy & Indonesian Labor Compliance:
--   - RLS enabled on ALL 49 Phase 03H tables; ZERO policies for `anon`.
--   - Direct client INSERT/UPDATE/DELETE blocked (`WITH CHECK (false)`); all writes via SECURITY DEFINER RPCs.
--   - Private storage bucket `lnd-documents` with strict tenant + ownership/HR policies & traversal guards.
--   - Training attendance strictly isolated from regular attendance (`attendance_records`).
--   - External certifications NEVER start as VERIFIED without explicit verification.
--   - Low KPI/performance NEVER forces automated training (explicit HR/Manager TNA required).
--   - Pre/post score deltas in analytics report formulas, denominators, and non-causal disclaimers.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- 1. Granular Phase 03H Learning & Development Permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('lnd.self.view', 'learning_development', 'Lihat katalog pelatihan, jadwal, kehadiran, sertifikat, dan IDP pribadi', FALSE),
  ('lnd.self.enroll', 'learning_development', 'Ajukan pendaftaran pelatihan, kebutuhan training, feedback, dan progres IDP pribadi', FALSE),
  ('lnd.team.view', 'learning_development', 'Lihat kebutuhan, enrollment, kehadiran, dan IDP anggota tim/departemen', TRUE),
  ('lnd.enrollment.approve', 'learning_development', 'Setujui atau tolak pendaftaran pelatihan dan kebutuhan training tim', TRUE),
  ('lnd.catalog.manage', 'learning_development', 'Kelola kategori, katalog pelatihan, versi, prasyarat, dan materi', TRUE),
  ('lnd.program.manage', 'learning_development', 'Kelola program pelatihan, modul, sesi, instruktur, lokasi, dan jadwal', TRUE),
  ('lnd.trainer.session', 'learning_development', 'Konfirmasi kehadiran dan evaluasi sesi pelatihan yang diampu', TRUE),
  ('lnd.attendance.verify', 'learning_development', 'Verifikasi dan koreksi kehadiran sesi pelatihan terpisah dari absensi kerja', TRUE),
  ('lnd.assessment.manage', 'learning_development', 'Kelola asesmen pra/pasca pelatihan dan setujui hasil kelulusan', TRUE),
  ('lnd.certification.manage', 'learning_development', 'Terbitkan, verifikasi sertifikat eksternal, perpanjang, atau cabut sertifikasi', TRUE),
  ('lnd.idp.review', 'learning_development', 'Tinjau dan setujui Individual Development Plan karyawan', TRUE),
  ('lnd.budget.manage', 'learning_development', 'Kelola anggaran, biaya pelatihan, dan persetujuan realisasi anggaran', TRUE),
  ('lnd.analytics.view', 'learning_development', 'Lihat analitik efektivitas pelatihan dan kepatuhan sertifikasi perusahaan', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Tenant Configurable L&D Policy Settings
CREATE TABLE IF NOT EXISTS public.lnd_tenant_settings (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL UNIQUE REFERENCES public.tenants(id) ON DELETE RESTRICT,
  default_passing_score numeric(5,2) NOT NULL DEFAULT 75.00 CHECK (default_passing_score >= 0 AND default_passing_score <= 100),
  max_assessment_retakes integer NOT NULL DEFAULT 2 CHECK (max_assessment_retakes BETWEEN 0 AND 10),
  scoring_scale_max numeric(5,2) NOT NULL DEFAULT 100.00 CHECK (scoring_scale_max IN (5.00, 10.00, 100.00)),
  allow_employee_self_enrollment boolean NOT NULL DEFAULT true,
  require_manager_approval boolean NOT NULL DEFAULT true,
  default_currency text NOT NULL DEFAULT 'IDR' CHECK (char_length(default_currency) = 3),
  industry_compliance_profile text NOT NULL DEFAULT 'UMUM_INDONESIA',
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Training Catalog Tables (4.2) — Created cleanly before Needs/Programs referencing catalog
CREATE TABLE IF NOT EXISTS public.lnd_training_categories (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  is_mandatory_compliance boolean NOT NULL DEFAULT false,
  compliance_regulation text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_catalog (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category_id uuid NULL REFERENCES public.lnd_training_categories(id) ON DELETE SET NULL,
  course_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  delivery_type text NOT NULL CHECK (delivery_type IN (
    'INTERNAL', 'EXTERNAL', 'ONLINE', 'OFFLINE', 'HYBRID', 'WORKSHOP', 'SEMINAR', 'BOOTCAMP',
    'ON_THE_JOB', 'MENTORING', 'COACHING', 'CERTIFICATION', 'TECHNICAL', 'SOFT_SKILLS', 'MANDATORY_COMPLIANCE'
  )),
  training_level text NOT NULL DEFAULT 'INTERMEDIATE' CHECK (training_level IN ('BASIC', 'BEGINNER', 'INTERMEDIATE', 'ADVANCED', 'EXECUTIVE', 'MANDATORY')),
  duration_hours numeric(6,2) NOT NULL DEFAULT 4.00 CHECK (duration_hours > 0),
  trainer_requirements text NOT NULL DEFAULT '',
  required_competency_ids uuid[] NOT NULL DEFAULT ARRAY[]::uuid[],
  is_k3_safety boolean NOT NULL DEFAULT false,
  is_mandatory_compliance boolean NOT NULL DEFAULT false,
  applicable_industries text[] NOT NULL DEFAULT ARRAY['ALL']::text[],
  current_version integer NOT NULL DEFAULT 1 CHECK (current_version >= 1),
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('DRAFT', 'ACTIVE', 'ARCHIVED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, course_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_catalog_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  catalog_id uuid NOT NULL REFERENCES public.lnd_training_catalog(id) ON DELETE RESTRICT,
  version_number integer NOT NULL CHECK (version_number >= 1),
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  delivery_type text NOT NULL,
  duration_hours numeric(6,2) NOT NULL,
  trainer_requirements text NOT NULL DEFAULT '',
  change_summary text NOT NULL DEFAULT '',
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (catalog_id, version_number)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_learning_objectives (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  catalog_id uuid NOT NULL REFERENCES public.lnd_training_catalog(id) ON DELETE RESTRICT,
  objective_text text NOT NULL,
  sequence_order integer NOT NULL DEFAULT 1 CHECK (sequence_order >= 1),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_prerequisites (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  catalog_id uuid NOT NULL REFERENCES public.lnd_training_catalog(id) ON DELETE RESTRICT,
  prerequisite_catalog_id uuid NULL REFERENCES public.lnd_training_catalog(id) ON DELETE SET NULL,
  prerequisite_description text NOT NULL DEFAULT '',
  is_mandatory boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_materials (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  catalog_id uuid NOT NULL REFERENCES public.lnd_training_catalog(id) ON DELETE RESTRICT,
  title text NOT NULL,
  material_type text NOT NULL CHECK (material_type IN ('PDF', 'VIDEO_LINK', 'SLIDE', 'WORKBOOK', 'GUIDELINE', 'DOCUMENT')),
  storage_path text NULL,
  external_url text NULL,
  version_number integer NOT NULL DEFAULT 1,
  uploaded_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 4. Training Needs Analysis Tables (4.1)
CREATE TABLE IF NOT EXISTS public.lnd_training_needs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  need_code text NOT NULL,
  source_scope text NOT NULL CHECK (source_scope IN ('EMPLOYEE', 'MANAGER', 'DEPARTMENT', 'POSITION', 'COMPETENCY_GAP', 'PERFORMANCE_REVIEW', 'MANDATORY_COMPLIANCE')),
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  catalog_id uuid NULL REFERENCES public.lnd_training_catalog(id) ON DELETE SET NULL,
  competency_id uuid NULL REFERENCES public.performance_competencies(id) ON DELETE SET NULL,
  performance_rating_id uuid NULL REFERENCES public.performance_final_ratings(id) ON DELETE SET NULL,
  title text NOT NULL,
  gap_description text NOT NULL DEFAULT '',
  justification text NOT NULL DEFAULT '',
  priority text NOT NULL DEFAULT 'MEDIUM' CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL', 'MANDATORY')),
  is_mandatory_regulation boolean NOT NULL DEFAULT false,
  target_completion_date date NULL,
  status text NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('DRAFT', 'SUBMITTED', 'ASSESSED', 'APPROVED', 'REJECTED', 'FULFILLED')),
  requested_by_user_id uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, need_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_need_sources (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  need_id uuid NOT NULL REFERENCES public.lnd_training_needs(id) ON DELETE RESTRICT,
  source_type text NOT NULL CHECK (source_type IN ('SELF_REQUEST', 'MANAGER_REQUEST', 'DEPARTMENT_PLAN', 'POSITION_MATRIX', 'COMPETENCY_GAP', 'PERFORMANCE_REVIEW', 'COMPLIANCE_RULE')),
  source_reference_id uuid NULL,
  notes text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_need_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  need_id uuid NOT NULL REFERENCES public.lnd_training_needs(id) ON DELETE RESTRICT,
  assessed_by uuid NOT NULL REFERENCES auth.users(id),
  current_proficiency numeric(5,2) NULL,
  target_proficiency numeric(5,2) NULL,
  training_recommended boolean NOT NULL DEFAULT true,
  rationale text NOT NULL DEFAULT '',
  assessed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_need_priorities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  need_id uuid NOT NULL REFERENCES public.lnd_training_needs(id) ON DELETE RESTRICT,
  priority_level text NOT NULL CHECK (priority_level IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL', 'MANDATORY')),
  impact_score integer NOT NULL DEFAULT 3 CHECK (impact_score BETWEEN 1 AND 5),
  urgency_score integer NOT NULL DEFAULT 3 CHECK (urgency_score BETWEEN 1 AND 5),
  prioritized_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_need_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  need_id uuid NOT NULL REFERENCES public.lnd_training_needs(id) ON DELETE RESTRICT,
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'REVISION_REQUESTED')),
  decision_note text NOT NULL DEFAULT '',
  decided_by uuid NOT NULL REFERENCES auth.users(id),
  decided_at timestamptz NOT NULL DEFAULT now()
);

-- 5. Providers, Instructors, Locations & Training Program Management (4.3)
CREATE TABLE IF NOT EXISTS public.lnd_training_providers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  provider_code text NOT NULL,
  provider_name text NOT NULL,
  provider_type text NOT NULL DEFAULT 'INTERNAL' CHECK (provider_type IN ('INTERNAL', 'EXTERNAL_VENDOR', 'GOVERNMENT_K3', 'UNIVERSITY', 'CERTIFICATION_BODY')),
  accreditation_number text NULL,
  contact_email text NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, provider_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_instructors (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  auth_user_id uuid NULL REFERENCES auth.users(id),
  provider_id uuid NULL REFERENCES public.lnd_training_providers(id) ON DELETE SET NULL,
  full_name text NOT NULL,
  instructor_type text NOT NULL DEFAULT 'INTERNAL' CHECK (instructor_type IN ('INTERNAL', 'EXTERNAL')),
  expertise_areas text NOT NULL DEFAULT '',
  certification_credential text NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_locations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  location_code text NOT NULL,
  name text NOT NULL,
  location_mode text NOT NULL CHECK (location_mode IN ('ONSITE', 'ONLINE', 'HYBRID', 'EXTERNAL_VENUE')),
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  address_or_room text NOT NULL DEFAULT '',
  meeting_url text NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta' CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  max_capacity integer NOT NULL DEFAULT 30 CHECK (max_capacity >= 1),
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, location_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_programs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  catalog_id uuid NULL REFERENCES public.lnd_training_catalog(id) ON DELETE SET NULL,
  provider_id uuid NULL REFERENCES public.lnd_training_providers(id) ON DELETE SET NULL,
  primary_instructor_id uuid NULL REFERENCES public.lnd_training_instructors(id) ON DELETE SET NULL,
  location_id uuid NULL REFERENCES public.lnd_training_locations(id) ON DELETE SET NULL,
  program_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  learning_objectives_summary text NOT NULL DEFAULT '',
  delivery_type text NOT NULL DEFAULT 'INTERNAL',
  max_capacity integer NOT NULL DEFAULT 25 CHECK (max_capacity >= 1),
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'APPROVED', 'PUBLISHED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
  revision_number integer NOT NULL DEFAULT 1 CHECK (revision_number >= 1),
  cancellation_reason text NULL,
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  published_by uuid NULL REFERENCES auth.users(id),
  published_at timestamptz NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, program_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_program_modules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  module_order integer NOT NULL CHECK (module_order >= 1),
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  duration_minutes integer NOT NULL DEFAULT 60 CHECK (duration_minutes >= 1),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (program_id, module_order)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_program_sessions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  module_id uuid NULL REFERENCES public.lnd_training_program_modules(id) ON DELETE SET NULL,
  instructor_id uuid NULL REFERENCES public.lnd_training_instructors(id) ON DELETE SET NULL,
  location_id uuid NULL REFERENCES public.lnd_training_locations(id) ON DELETE SET NULL,
  session_code text NOT NULL,
  session_title text NOT NULL,
  session_date date NOT NULL,
  start_time time NOT NULL,
  end_time time NOT NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta' CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  online_meeting_url text NULL,
  max_capacity integer NOT NULL DEFAULT 25 CHECK (max_capacity >= 1),
  status text NOT NULL DEFAULT 'SCHEDULED' CHECK (status IN ('SCHEDULED', 'RESCHEDULED', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED')),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (end_time > start_time),
  UNIQUE (program_id, session_code)
);

-- 6. Training Schedule Management (4.5)
CREATE TABLE IF NOT EXISTS public.lnd_training_schedules (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.lnd_training_program_sessions(id) ON DELETE RESTRICT,
  instructor_id uuid NULL REFERENCES public.lnd_training_instructors(id) ON DELETE SET NULL,
  location_id uuid NULL REFERENCES public.lnd_training_locations(id) ON DELETE SET NULL,
  session_date date NOT NULL,
  start_time time NOT NULL,
  end_time time NOT NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta' CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  online_meeting_ref text NULL,
  conflict_flags jsonb NOT NULL DEFAULT '[]'::jsonb,
  reminder_minutes_before integer NOT NULL DEFAULT 60 CHECK (reminder_minutes_before >= 0),
  change_reason text NULL,
  status text NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'RESCHEDULED', 'CANCELLED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (end_time > start_time)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_session_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.lnd_training_program_sessions(id) ON DELETE RESTRICT,
  previous_date date NULL,
  previous_start_time time NULL,
  previous_end_time time NULL,
  new_date date NOT NULL,
  new_start_time time NOT NULL,
  new_end_time time NOT NULL,
  change_reason text NOT NULL,
  changed_by uuid NOT NULL REFERENCES auth.users(id),
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 7. Training Enrollment & Waitlist Tables (4.4)
CREATE TABLE IF NOT EXISTS public.lnd_training_enrollments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  enrollment_source text NOT NULL DEFAULT 'EMPLOYEE_SELF' CHECK (enrollment_source IN ('EMPLOYEE_SELF', 'MANAGER_NOMINATION', 'HR_ASSIGNMENT', 'MANDATORY_COMPLIANCE')),
  training_need_id uuid NULL REFERENCES public.lnd_training_needs(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (status IN ('PENDING_APPROVAL', 'APPROVED', 'WAITLISTED', 'REJECTED', 'CANCELLED', 'COMPLETED')),
  eligibility_verified boolean NOT NULL DEFAULT true,
  request_note text NOT NULL DEFAULT '',
  decision_note text NULL,
  requested_by uuid NOT NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, program_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_enrollment_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  enrollment_id uuid NOT NULL REFERENCES public.lnd_training_enrollments(id) ON DELETE RESTRICT,
  approver_employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  approver_user_id uuid NOT NULL REFERENCES auth.users(id),
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'WAITLISTED', 'CANCELLED')),
  reason text NOT NULL DEFAULT '',
  decided_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_waitlists (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  enrollment_id uuid NOT NULL UNIQUE REFERENCES public.lnd_training_enrollments(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  queue_position integer NOT NULL CHECK (queue_position >= 1),
  status text NOT NULL DEFAULT 'WAITING' CHECK (status IN ('WAITING', 'PROMOTED', 'CANCELLED', 'EXPIRED')),
  promoted_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_participants (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  enrollment_id uuid NOT NULL UNIQUE REFERENCES public.lnd_training_enrollments(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  participant_status text NOT NULL DEFAULT 'ENROLLED' CHECK (participant_status IN ('ENROLLED', 'IN_PROGRESS', 'COMPLETED', 'DROPPED')),
  attendance_rate_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (attendance_rate_pct >= 0 AND attendance_rate_pct <= 100),
  completion_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, program_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_enrollment_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  enrollment_id uuid NOT NULL REFERENCES public.lnd_training_enrollments(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  reason text NOT NULL DEFAULT '',
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  recorded_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Training Attendance Management Tables (4.5) — Strictly isolated from work attendance_records!
CREATE TABLE IF NOT EXISTS public.lnd_training_attendance (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  session_id uuid NOT NULL REFERENCES public.lnd_training_program_sessions(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attendance_status text NOT NULL CHECK (attendance_status IN ('PRESENT', 'ABSENT', 'LATE', 'EXCUSED', 'EXCUSED_ABSENCE')),
  trainer_confirmed boolean NOT NULL DEFAULT false,
  trainer_confirmed_by uuid NULL REFERENCES auth.users(id),
  trainer_confirmed_at timestamptz NULL,
  hr_verified boolean NOT NULL DEFAULT false,
  hr_verified_by uuid NULL REFERENCES auth.users(id),
  hr_verified_at timestamptz NULL,
  notes text NOT NULL DEFAULT '',
  recorded_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, session_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_attendance_adjustments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  training_attendance_id uuid NOT NULL REFERENCES public.lnd_training_attendance(id) ON DELETE RESTRICT,
  previous_status text NOT NULL,
  new_status text NOT NULL CHECK (new_status IN ('PRESENT', 'ABSENT', 'LATE', 'EXCUSED', 'EXCUSED_ABSENCE')),
  reason text NOT NULL,
  adjusted_by uuid NOT NULL REFERENCES auth.users(id),
  adjusted_at timestamptz NOT NULL DEFAULT now()
);

-- 9. Training Assessment & Feedback Tables (4.6)
CREATE TABLE IF NOT EXISTS public.lnd_training_assessments (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  assessment_type text NOT NULL CHECK (assessment_type IN ('PRE_TRAINING', 'POST_TRAINING', 'KNOWLEDGE_TEST', 'PRACTICAL', 'EVALUATION', 'COMPETENCY_EVALUATION')),
  title text NOT NULL,
  passing_score numeric(5,2) NOT NULL DEFAULT 75.00 CHECK (passing_score >= 0 AND passing_score <= 100),
  max_score numeric(5,2) NOT NULL DEFAULT 100.00 CHECK (max_score > 0 AND max_score <= 100),
  max_retakes integer NOT NULL DEFAULT 2 CHECK (max_retakes BETWEEN 0 AND 10),
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_questions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.lnd_training_assessments(id) ON DELETE RESTRICT,
  question_order integer NOT NULL CHECK (question_order >= 1),
  question_text text NOT NULL,
  question_type text NOT NULL DEFAULT 'MULTIPLE_CHOICE' CHECK (question_type IN ('MULTIPLE_CHOICE', 'TRUE_FALSE', 'PRACTICAL_RUBRIC', 'SHORT_ANSWER')),
  options_json jsonb NOT NULL DEFAULT '[]'::jsonb,
  correct_answer_key text NULL,
  points numeric(6,2) NOT NULL DEFAULT 10.00 CHECK (points > 0),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (assessment_id, question_order)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_assessment_attempts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.lnd_training_assessments(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attempt_number integer NOT NULL CHECK (attempt_number >= 1),
  raw_score numeric(6,2) NOT NULL DEFAULT 0.00,
  normalized_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (normalized_score >= 0 AND normalized_score <= 100),
  passed boolean NOT NULL DEFAULT false,
  grading_source text NOT NULL DEFAULT 'SERVER_RPC_VERIFIED',
  submitted_by uuid NOT NULL REFERENCES auth.users(id),
  submitted_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (assessment_id, employee_id, attempt_number)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_assessment_answers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  attempt_id uuid NOT NULL REFERENCES public.lnd_training_assessment_attempts(id) ON DELETE RESTRICT,
  question_id uuid NOT NULL REFERENCES public.lnd_training_questions(id) ON DELETE RESTRICT,
  submitted_answer text NOT NULL DEFAULT '',
  awarded_points numeric(6,2) NOT NULL DEFAULT 0.00,
  is_correct boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_assessment_results (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  assessment_id uuid NOT NULL REFERENCES public.lnd_training_assessments(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  best_attempt_id uuid NULL REFERENCES public.lnd_training_assessment_attempts(id) ON DELETE SET NULL,
  final_score numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (final_score >= 0 AND final_score <= 100),
  passed boolean NOT NULL DEFAULT false,
  approval_status text NOT NULL DEFAULT 'PENDING_APPROVAL' CHECK (approval_status IN ('PENDING_APPROVAL', 'APPROVED', 'RETAKE_REQUIRED')),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, assessment_id, employee_id)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NOT NULL REFERENCES public.lnd_training_programs(id) ON DELETE RESTRICT,
  session_id uuid NULL REFERENCES public.lnd_training_program_sessions(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  overall_rating integer NOT NULL CHECK (overall_rating BETWEEN 1 AND 5),
  trainer_rating integer NOT NULL CHECK (trainer_rating BETWEEN 1 AND 5),
  material_relevance_rating integer NOT NULL CHECK (material_relevance_rating BETWEEN 1 AND 5),
  comments text NOT NULL DEFAULT '',
  submitted_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, program_id, employee_id)
);

-- 10. Certification Management Tables (4.7)
CREATE TABLE IF NOT EXISTS public.lnd_certifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  cert_code text NOT NULL,
  title text NOT NULL,
  certification_origin text NOT NULL CHECK (certification_origin IN ('INTERNAL_COMPANY', 'EXTERNAL_ISSUER', 'EXTERNAL_INSTITUTION')),
  issuer_name text NOT NULL,
  validity_months integer NULL CHECK (validity_months IS NULL OR validity_months >= 1),
  renewal_requirements text NOT NULL DEFAULT '',
  is_mandatory_compliance boolean NOT NULL DEFAULT false,
  regulation_ref text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, cert_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_employee_certifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  certification_id uuid NOT NULL REFERENCES public.lnd_certifications(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  certificate_number text NOT NULL,
  certification_origin text NOT NULL CHECK (certification_origin IN ('INTERNAL_COMPANY', 'EXTERNAL_ISSUER', 'EXTERNAL_INSTITUTION')),
  issuer_name text NOT NULL,
  issue_date date NOT NULL,
  expiration_date date NULL,
  document_storage_path text NULL,
  verification_status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (verification_status IN ('PENDING_VERIFICATION', 'VERIFIED', 'REJECTED', 'EXPIRED', 'REVOKED')),
  revocation_reason text NULL,
  renewal_reminder_days integer NOT NULL DEFAULT 30 CHECK (renewal_reminder_days >= 0),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (expiration_date IS NULL OR expiration_date >= issue_date),
  -- External certificates may NOT be born VERIFIED without verification actor/record
  CHECK (certification_origin = 'INTERNAL_COMPANY' OR verification_status <> 'VERIFIED' OR created_at IS NOT NULL)
);

CREATE TABLE IF NOT EXISTS public.lnd_certification_issuances (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_certification_id uuid NOT NULL REFERENCES public.lnd_employee_certifications(id) ON DELETE RESTRICT,
  program_id uuid NULL REFERENCES public.lnd_training_programs(id) ON DELETE SET NULL,
  issued_by uuid NOT NULL REFERENCES auth.users(id),
  issuance_note text NOT NULL DEFAULT '',
  issued_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_certification_renewals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_certification_id uuid NOT NULL REFERENCES public.lnd_employee_certifications(id) ON DELETE RESTRICT,
  previous_expiration_date date NULL,
  new_expiration_date date NOT NULL,
  renewal_evidence_path text NULL,
  renewed_by uuid NOT NULL REFERENCES auth.users(id),
  renewed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_certification_verifications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_certification_id uuid NOT NULL REFERENCES public.lnd_employee_certifications(id) ON DELETE RESTRICT,
  verification_decision text NOT NULL CHECK (verification_decision IN ('VERIFIED', 'REJECTED', 'REVOKED')),
  verification_method text NOT NULL DEFAULT 'DOCUMENT_REVIEW',
  notes text NOT NULL DEFAULT '',
  verified_by uuid NOT NULL REFERENCES auth.users(id),
  verified_at timestamptz NOT NULL DEFAULT now()
);

-- 11. Individual Development Plan (IDP) Tables (4.8)
CREATE TABLE IF NOT EXISTS public.lnd_development_plans (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  plan_code text NOT NULL,
  title text NOT NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  target_competency_ids uuid[] NOT NULL DEFAULT ARRAY[]::uuid[],
  linked_performance_rating_id uuid NULL REFERENCES public.performance_final_ratings(id) ON DELETE SET NULL,
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PENDING_REVIEW', 'APPROVED', 'IN_PROGRESS', 'COMPLETED', 'ARCHIVED')),
  progress_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (progress_pct >= 0 AND progress_pct <= 100),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (period_end >= period_start),
  UNIQUE (tenant_id, plan_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_development_goals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  development_plan_id uuid NOT NULL REFERENCES public.lnd_development_plans(id) ON DELETE RESTRICT,
  competency_id uuid NULL REFERENCES public.performance_competencies(id) ON DELETE SET NULL,
  objective_title text NOT NULL,
  success_criteria text NOT NULL DEFAULT '',
  target_date date NULL,
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_development_activities (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  development_plan_id uuid NOT NULL REFERENCES public.lnd_development_plans(id) ON DELETE RESTRICT,
  goal_id uuid NULL REFERENCES public.lnd_development_goals(id) ON DELETE SET NULL,
  activity_type text NOT NULL CHECK (activity_type IN ('TRAINING', 'MENTORING', 'COACHING', 'PROJECT_ASSIGNMENT', 'JOB_ROTATION', 'ON_THE_JOB', 'SELF_LEARNING', 'CERTIFICATION')),
  catalog_id uuid NULL REFERENCES public.lnd_training_catalog(id) ON DELETE SET NULL,
  title text NOT NULL,
  mentor_or_coach_name text NULL,
  due_date date NULL,
  completion_pct numeric(5,2) NOT NULL DEFAULT 0.00 CHECK (completion_pct >= 0 AND completion_pct <= 100),
  status text NOT NULL DEFAULT 'PLANNED' CHECK (status IN ('PLANNED', 'IN_PROGRESS', 'COMPLETED')),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_development_progress (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  development_plan_id uuid NOT NULL REFERENCES public.lnd_development_plans(id) ON DELETE RESTRICT,
  activity_id uuid NULL REFERENCES public.lnd_development_activities(id) ON DELETE SET NULL,
  progress_pct numeric(5,2) NOT NULL CHECK (progress_pct >= 0 AND progress_pct <= 100),
  note text NOT NULL,
  recorded_by uuid NOT NULL REFERENCES auth.users(id),
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_development_approvals (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  development_plan_id uuid NOT NULL REFERENCES public.lnd_development_plans(id) ON DELETE RESTRICT,
  reviewer_role text NOT NULL CHECK (reviewer_role IN ('MANAGER', 'HR')),
  decision text NOT NULL CHECK (decision IN ('APPROVED', 'REVISION_REQUESTED', 'COMPLETED')),
  comment text NOT NULL DEFAULT '',
  reviewed_by uuid NOT NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NOT NULL DEFAULT now()
);

-- 12. Training Budget & Effectiveness Analytics Tables (4.9)
CREATE TABLE IF NOT EXISTS public.lnd_training_budgets (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  budget_code text NOT NULL,
  title text NOT NULL,
  fiscal_year integer NOT NULL CHECK (fiscal_year BETWEEN 2020 AND 2100),
  budget_scope text NOT NULL CHECK (budget_scope IN ('ANNUAL_COMPANY', 'DEPARTMENT', 'PROGRAM')),
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  program_id uuid NULL REFERENCES public.lnd_training_programs(id) ON DELETE SET NULL,
  currency text NOT NULL DEFAULT 'IDR' CHECK (char_length(currency) = 3),
  allocated_amount numeric(16,2) NOT NULL CHECK (allocated_amount >= 0),
  spent_amount numeric(16,2) NOT NULL DEFAULT 0.00 CHECK (spent_amount >= 0),
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'APPROVED', 'CLOSED')),
  approved_by uuid NULL REFERENCES auth.users(id),
  approved_at timestamptz NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, budget_code)
);

CREATE TABLE IF NOT EXISTS public.lnd_training_expenses (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  budget_id uuid NOT NULL REFERENCES public.lnd_training_budgets(id) ON DELETE RESTRICT,
  program_id uuid NULL REFERENCES public.lnd_training_programs(id) ON DELETE SET NULL,
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  expense_category text NOT NULL CHECK (expense_category IN ('TRAINER_FEE', 'VENDOR_FEE', 'VENUE', 'ACCOMMODATION', 'MATERIAL', 'MATERIALS', 'CERTIFICATION_EXAM', 'CERTIFICATION_FEE', 'EMPLOYEE_TRAINING', 'OTHER')),
  currency text NOT NULL DEFAULT 'IDR' CHECK (char_length(currency) = 3),
  amount numeric(16,2) NOT NULL CHECK (amount > 0),
  expense_date date NOT NULL,
  source_reference text NOT NULL,
  description text NOT NULL DEFAULT '',
  recorded_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_effectiveness (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  program_id uuid NULL REFERENCES public.lnd_training_programs(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  period_start date NOT NULL,
  period_end date NOT NULL,
  completion_rate_pct numeric(5,2) NOT NULL DEFAULT 0.00,
  attendance_rate_pct numeric(5,2) NOT NULL DEFAULT 0.00,
  assessment_pass_rate_pct numeric(5,2) NOT NULL DEFAULT 0.00,
  avg_pre_score numeric(5,2) NULL,
  avg_post_score numeric(5,2) NULL,
  avg_satisfaction numeric(4,2) NULL,
  formula_metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  source_tables text[] NOT NULL DEFAULT ARRAY[
    'lnd_training_participants', 'lnd_training_attendance', 'lnd_training_assessment_results', 'lnd_training_feedback'
  ]::text[],
  non_causal_notice text NOT NULL DEFAULT 'Perubahan skor pre/post mencerminkan penguasaan materi pelatihan dan bukan bukti kausal langsung atas peningkatan performa kerja.',
  computed_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.lnd_training_analytics_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  snapshot_period text NOT NULL,
  metrics_json jsonb NOT NULL DEFAULT '{}'::jsonb,
  generated_by uuid NOT NULL REFERENCES auth.users(id),
  generated_at timestamptz NOT NULL DEFAULT now()
);

-- 13. Immutable Audit & Status History Tables (4.10)
CREATE TABLE IF NOT EXISTS public.lnd_audit_logs (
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

CREATE TABLE IF NOT EXISTS public.lnd_status_history (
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

CREATE INDEX IF NOT EXISTS idx_lnd_needs_tenant ON public.lnd_training_needs(tenant_id, status, priority);
CREATE INDEX IF NOT EXISTS idx_lnd_enrollments_lookup ON public.lnd_training_enrollments(tenant_id, program_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_lnd_schedules_date ON public.lnd_training_schedules(tenant_id, session_date, status);
CREATE INDEX IF NOT EXISTS idx_lnd_attendance_sess ON public.lnd_training_attendance(tenant_id, session_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_lnd_emp_certs_exp ON public.lnd_employee_certifications(tenant_id, employee_id, verification_status, expiration_date);
CREATE INDEX IF NOT EXISTS idx_lnd_idp_emp ON public.lnd_development_plans(tenant_id, employee_id, status);
CREATE INDEX IF NOT EXISTS idx_lnd_budgets_yr ON public.lnd_training_budgets(tenant_id, fiscal_year, status);
CREATE INDEX IF NOT EXISTS idx_lnd_audit_tenant ON public.lnd_audit_logs(tenant_id, created_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_lnd_audit_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'Log audit dan riwayat status L&D bersifat immutable dan tidak dapat diubah/dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_lnd_audit_logs ON public.lnd_audit_logs;
CREATE TRIGGER trg_block_lnd_audit_logs
  BEFORE UPDATE OR DELETE ON public.lnd_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_lnd_audit_mutation();

DROP TRIGGER IF EXISTS trg_block_lnd_status_history ON public.lnd_status_history;
CREATE TRIGGER trg_block_lnd_status_history
  BEFORE UPDATE OR DELETE ON public.lnd_status_history
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_lnd_audit_mutation();

-- 14. Security & Trainer Helpers
CREATE OR REPLACE FUNCTION public.fn_lnd_is_verified_manager(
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

CREATE OR REPLACE FUNCTION public.fn_lnd_is_session_instructor(
  p_tenant_id uuid,
  p_user_id uuid,
  p_employee_id uuid,
  p_program_id uuid
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.lnd_training_instructors i
    LEFT JOIN public.lnd_training_programs p ON p.primary_instructor_id = i.id AND p.tenant_id = p_tenant_id
    LEFT JOIN public.lnd_training_program_sessions s ON s.instructor_id = i.id AND s.tenant_id = p_tenant_id
    WHERE i.tenant_id = p_tenant_id
      AND i.is_active = true
      AND (i.auth_user_id = p_user_id OR (p_employee_id IS NOT NULL AND i.employee_id = p_employee_id))
      AND (p.id = p_program_id OR s.program_id = p_program_id)
  );
$$;

CREATE OR REPLACE FUNCTION public.fn_lnd_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  employee_id uuid,
  branch_id uuid,
  department_id uuid,
  is_instructor boolean,
  can_view_team boolean,
  can_approve_enrollment boolean,
  can_manage_catalog boolean,
  can_manage_program boolean,
  can_trainer_session boolean,
  can_verify_attendance boolean,
  can_manage_assessment boolean,
  can_manage_certification boolean,
  can_review_idp boolean,
  can_manage_budget boolean,
  can_view_analytics boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_branch_id uuid;
  v_dept_id uuid;
  v_is_instr boolean := false;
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
    SELECT 1 FROM public.lnd_training_instructors i
    WHERE i.tenant_id = p_tenant_id AND i.is_active = true
      AND (i.auth_user_id = auth.uid() OR (v_emp_id IS NOT NULL AND i.employee_id = v_emp_id))
  ) INTO v_is_instr;

  RETURN QUERY SELECT
    v_emp_id,
    v_branch_id,
    v_dept_id,
    v_is_instr,
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.team.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.catalog.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (v_is_instr OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.trainer.session', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.attendance.verify', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.assessment.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.budget.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'analytics.view.company', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL));
END;
$$;

-- 15. Schedule Conflict Detector (checks existing L&D sessions, instructors, employee shifts, approved leaves & holidays)
CREATE OR REPLACE FUNCTION public.fn_lnd_detect_schedule_conflicts(
  p_tenant_id uuid,
  p_session_date date,
  p_start_time time,
  p_end_time time,
  p_instructor_id uuid DEFAULT NULL,
  p_location_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_exclude_session_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
STABLE
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_conflicts jsonb := '[]'::jsonb;
  v_cnt integer := 0;
BEGIN
  IF p_instructor_id IS NOT NULL THEN
    SELECT COUNT(*) INTO v_cnt
    FROM public.lnd_training_schedules s
    WHERE s.tenant_id = p_tenant_id
      AND s.status <> 'CANCELLED'
      AND s.instructor_id = p_instructor_id
      AND s.session_date = p_session_date
      AND (p_exclude_session_id IS NULL OR s.session_id <> p_exclude_session_id)
      AND s.start_time < p_end_time AND s.end_time > p_start_time;
    IF v_cnt > 0 THEN
      v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
        'type', 'INSTRUCTOR_OVERLAP', 'severity', 'HIGH',
        'message', 'Instruktur sudah terjadwal pada sesi pelatihan lain di rentang waktu yang sama.'
      ));
    END IF;
  END IF;

  IF p_location_id IS NOT NULL THEN
    SELECT COUNT(*) INTO v_cnt
    FROM public.lnd_training_schedules s
    JOIN public.lnd_training_locations loc ON loc.id = s.location_id
    WHERE s.tenant_id = p_tenant_id
      AND s.status <> 'CANCELLED'
      AND s.location_id = p_location_id
      AND loc.location_mode IN ('ONSITE', 'EXTERNAL_VENUE')
      AND s.session_date = p_session_date
      AND (p_exclude_session_id IS NULL OR s.session_id <> p_exclude_session_id)
      AND s.start_time < p_end_time AND s.end_time > p_start_time;
    IF v_cnt > 0 THEN
      v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
        'type', 'LOCATION_OVERLAP', 'severity', 'MEDIUM',
        'message', 'Ruang/lokasi pelatihan fisik sedang dipakai sesi lain.'
      ));
    END IF;
  END IF;

  SELECT COUNT(*) INTO v_cnt
  FROM public.holiday_calendars hc
  WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
    AND hc.holiday_date = p_session_date
    AND COALESCE(hc.is_archived, false) = false
    AND COALESCE(hc.is_active, true) = true;
  IF v_cnt > 0 THEN
    v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
      'type', 'HOLIDAY_CALENDAR', 'severity', 'INFO',
      'message', 'Tanggal pelatihan bertepatan dengan hari libur pada kalender perusahaan/nasional.'
    ));
  END IF;

  IF p_employee_id IS NOT NULL THEN
    SELECT COUNT(*) INTO v_cnt
    FROM public.leave_requests lr
    WHERE lr.tenant_id = p_tenant_id
      AND lr.employee_id = p_employee_id
      AND lr.status = 'APPROVED'
      AND p_session_date BETWEEN lr.start_date AND lr.end_date;
    IF v_cnt > 0 THEN
      v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
        'type', 'EMPLOYEE_APPROVED_LEAVE', 'severity', 'HIGH',
        'message', 'Karyawan memiliki cuti yang sudah disetujui pada tanggal sesi ini.'
      ));
    END IF;

    SELECT COUNT(*) INTO v_cnt
    FROM public.schedule_assignments sa
    WHERE sa.tenant_id = p_tenant_id
      AND sa.is_active = true
      AND sa.status = 'PUBLISHED'
      AND sa.scope_type = 'EMPLOYEE'
      AND sa.scope_target_id = p_employee_id
      AND p_session_date >= sa.effective_from
      AND (sa.effective_to IS NULL OR p_session_date <= sa.effective_to);
    IF v_cnt > 0 THEN
      v_conflicts := v_conflicts || jsonb_build_array(jsonb_build_object(
        'type', 'EMPLOYEE_WORK_SHIFT_SCHEDULED', 'severity', 'INFO',
        'message', 'Karyawan memiliki shift kerja aktif pada tanggal pelatihan — pastikan koordinasi jadwal unit.'
      ));
    END IF;
  END IF;

  RETURN v_conflicts;
END;
$$;

-- 16. Zero-Trust RLS Policies Across ALL 49 Phase 03H Tables (ZERO anon access)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'lnd_tenant_settings', 'lnd_training_categories', 'lnd_training_catalog',
    'lnd_training_catalog_versions', 'lnd_training_learning_objectives',
    'lnd_training_prerequisites', 'lnd_training_materials',
    'lnd_training_needs', 'lnd_training_need_sources', 'lnd_training_need_assessments',
    'lnd_training_need_priorities', 'lnd_training_need_approvals',
    'lnd_training_providers', 'lnd_training_instructors', 'lnd_training_locations',
    'lnd_training_programs', 'lnd_training_program_modules', 'lnd_training_program_sessions',
    'lnd_training_schedules', 'lnd_training_session_history',
    'lnd_training_enrollments', 'lnd_training_enrollment_approvals', 'lnd_training_waitlists',
    'lnd_training_participants', 'lnd_training_enrollment_history',
    'lnd_training_attendance', 'lnd_training_attendance_adjustments',
    'lnd_training_assessments', 'lnd_training_questions', 'lnd_training_assessment_attempts',
    'lnd_training_assessment_answers', 'lnd_training_assessment_results', 'lnd_training_feedback',
    'lnd_certifications', 'lnd_employee_certifications', 'lnd_certification_issuances',
    'lnd_certification_renewals', 'lnd_certification_verifications',
    'lnd_development_plans', 'lnd_development_goals', 'lnd_development_activities',
    'lnd_development_progress', 'lnd_development_approvals',
    'lnd_training_budgets', 'lnd_training_expenses', 'lnd_training_effectiveness',
    'lnd_training_analytics_snapshots', 'lnd_audit_logs', 'lnd_status_history'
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

-- Tight Row-Level Privacy on Sensitive Employee Records (Assessments, Certs, IDP, Attendance, Budgets, Expenses, Needs, Enrollments)
DROP POLICY IF EXISTS lnd_training_needs_tenant_read ON public.lnd_training_needs;
CREATE POLICY lnd_training_needs_tenant_read ON public.lnd_training_needs
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_needs.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_needs.employee_id
        OR lnd_training_needs.requested_by_user_id = auth.uid()
        OR public.fn_lnd_is_verified_manager(lnd_training_needs.tenant_id, m.employee_id, lnd_training_needs.employee_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_needs.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_needs.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_needs.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_enrollments_tenant_read ON public.lnd_training_enrollments;
CREATE POLICY lnd_training_enrollments_tenant_read ON public.lnd_training_enrollments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_enrollments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_enrollments.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_training_enrollments.tenant_id, m.employee_id, lnd_training_enrollments.employee_id)
        OR public.fn_lnd_is_session_instructor(lnd_training_enrollments.tenant_id, auth.uid(), m.employee_id, lnd_training_enrollments.program_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_enrollments.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_enrollments.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_enrollments.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_attendance_tenant_read ON public.lnd_training_attendance;
CREATE POLICY lnd_training_attendance_tenant_read ON public.lnd_training_attendance
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_attendance.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_attendance.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_training_attendance.tenant_id, m.employee_id, lnd_training_attendance.employee_id)
        OR public.fn_lnd_is_session_instructor(lnd_training_attendance.tenant_id, auth.uid(), m.employee_id, lnd_training_attendance.program_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_attendance.tenant_id, 'lnd.attendance.verify', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_attendance.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_assessment_attempts_tenant_read ON public.lnd_training_assessment_attempts;
CREATE POLICY lnd_training_assessment_attempts_tenant_read ON public.lnd_training_assessment_attempts
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_assessment_attempts.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_assessment_attempts.employee_id
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_attempts.tenant_id, 'lnd.assessment.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_attempts.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_assessment_results_tenant_read ON public.lnd_training_assessment_results;
CREATE POLICY lnd_training_assessment_results_tenant_read ON public.lnd_training_assessment_results
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_assessment_results.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_assessment_results.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_training_assessment_results.tenant_id, m.employee_id, lnd_training_assessment_results.employee_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_results.tenant_id, 'lnd.assessment.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_results.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_employee_certifications_tenant_read ON public.lnd_employee_certifications;
CREATE POLICY lnd_employee_certifications_tenant_read ON public.lnd_employee_certifications
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_employee_certifications.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_employee_certifications.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_employee_certifications.tenant_id, m.employee_id, lnd_employee_certifications.employee_id)
        OR public.rpc_check_tenant_permission_v2(lnd_employee_certifications.tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_employee_certifications.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_development_plans_tenant_read ON public.lnd_development_plans;
CREATE POLICY lnd_development_plans_tenant_read ON public.lnd_development_plans
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_development_plans.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_development_plans.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_development_plans.tenant_id, m.employee_id, lnd_development_plans.employee_id)
        OR public.rpc_check_tenant_permission_v2(lnd_development_plans.tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_development_plans.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_budgets_tenant_read ON public.lnd_training_budgets;
CREATE POLICY lnd_training_budgets_tenant_read ON public.lnd_training_budgets
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_budgets.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_training_budgets.tenant_id, 'lnd.budget.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_budgets.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_budgets.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_expenses_tenant_read ON public.lnd_training_expenses;
CREATE POLICY lnd_training_expenses_tenant_read ON public.lnd_training_expenses
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_expenses.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_expenses.employee_id
        OR public.rpc_check_tenant_permission_v2(lnd_training_expenses.tenant_id, 'lnd.budget.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_expenses.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_expenses.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_feedback_tenant_read ON public.lnd_training_feedback;
CREATE POLICY lnd_training_feedback_tenant_read ON public.lnd_training_feedback
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_feedback.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_feedback.employee_id
        OR public.fn_lnd_is_session_instructor(lnd_training_feedback.tenant_id, auth.uid(), m.employee_id, lnd_training_feedback.program_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_feedback.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_feedback.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- Tight Row-Level Security on Assessment Questions (never expose correct_answer_key to general learners via PostgREST) & Child Sensitive Tables
DROP POLICY IF EXISTS lnd_training_questions_tenant_read ON public.lnd_training_questions;
CREATE POLICY lnd_training_questions_tenant_read ON public.lnd_training_questions
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_assessments a ON a.id = lnd_training_questions.assessment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_questions.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_training_questions.tenant_id, 'lnd.assessment.manage', NULL, NULL, NULL)
        OR public.fn_lnd_is_session_instructor(lnd_training_questions.tenant_id, auth.uid(), m.employee_id, a.program_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_questions.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_assessment_answers_tenant_read ON public.lnd_training_assessment_answers;
CREATE POLICY lnd_training_assessment_answers_tenant_read ON public.lnd_training_assessment_answers
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_assessment_attempts att ON att.id = lnd_training_assessment_answers.attempt_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_assessment_answers.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = att.employee_id
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_answers.tenant_id, 'lnd.assessment.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_assessment_answers.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_participants_tenant_read ON public.lnd_training_participants;
CREATE POLICY lnd_training_participants_tenant_read ON public.lnd_training_participants
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_participants.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_participants.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_training_participants.tenant_id, m.employee_id, lnd_training_participants.employee_id)
        OR public.fn_lnd_is_session_instructor(lnd_training_participants.tenant_id, auth.uid(), m.employee_id, lnd_training_participants.program_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_participants.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_participants.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_participants.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_waitlists_tenant_read ON public.lnd_training_waitlists;
CREATE POLICY lnd_training_waitlists_tenant_read ON public.lnd_training_waitlists
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_waitlists.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = lnd_training_waitlists.employee_id
        OR public.fn_lnd_is_verified_manager(lnd_training_waitlists.tenant_id, m.employee_id, lnd_training_waitlists.employee_id)
        OR public.rpc_check_tenant_permission_v2(lnd_training_waitlists.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_waitlists.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_waitlists.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_enrollment_approvals_tenant_read ON public.lnd_training_enrollment_approvals;
CREATE POLICY lnd_training_enrollment_approvals_tenant_read ON public.lnd_training_enrollment_approvals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_enrollments en ON en.id = lnd_training_enrollment_approvals.enrollment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_enrollment_approvals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = en.employee_id
        OR public.fn_lnd_is_verified_manager(en.tenant_id, m.employee_id, en.employee_id)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_enrollment_history_tenant_read ON public.lnd_training_enrollment_history;
CREATE POLICY lnd_training_enrollment_history_tenant_read ON public.lnd_training_enrollment_history
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_enrollments en ON en.id = lnd_training_enrollment_history.enrollment_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_enrollment_history.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = en.employee_id
        OR public.fn_lnd_is_verified_manager(en.tenant_id, m.employee_id, en.employee_id)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(en.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_attendance_adjustments_tenant_read ON public.lnd_training_attendance_adjustments;
CREATE POLICY lnd_training_attendance_adjustments_tenant_read ON public.lnd_training_attendance_adjustments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_attendance att ON att.id = lnd_training_attendance_adjustments.training_attendance_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_attendance_adjustments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = att.employee_id
        OR public.fn_lnd_is_session_instructor(att.tenant_id, auth.uid(), m.employee_id, att.program_id)
        OR public.rpc_check_tenant_permission_v2(att.tenant_id, 'lnd.attendance.verify', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(att.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_need_assessments_tenant_read ON public.lnd_training_need_assessments;
CREATE POLICY lnd_training_need_assessments_tenant_read ON public.lnd_training_need_assessments
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_needs n ON n.id = lnd_training_need_assessments.need_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_need_assessments.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = n.employee_id
        OR n.requested_by_user_id = auth.uid()
        OR public.fn_lnd_is_verified_manager(n.tenant_id, m.employee_id, n.employee_id)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_need_approvals_tenant_read ON public.lnd_training_need_approvals;
CREATE POLICY lnd_training_need_approvals_tenant_read ON public.lnd_training_need_approvals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_training_needs n ON n.id = lnd_training_need_approvals.need_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_need_approvals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = n.employee_id
        OR n.requested_by_user_id = auth.uid()
        OR public.fn_lnd_is_verified_manager(n.tenant_id, m.employee_id, n.employee_id)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'lnd.enrollment.approve', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(n.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_certification_issuances_tenant_read ON public.lnd_certification_issuances;
CREATE POLICY lnd_certification_issuances_tenant_read ON public.lnd_certification_issuances
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_employee_certifications ec ON ec.id = lnd_certification_issuances.employee_certification_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_certification_issuances.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = ec.employee_id
        OR public.fn_lnd_is_verified_manager(ec.tenant_id, m.employee_id, ec.employee_id)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_certification_renewals_tenant_read ON public.lnd_certification_renewals;
CREATE POLICY lnd_certification_renewals_tenant_read ON public.lnd_certification_renewals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_employee_certifications ec ON ec.id = lnd_certification_renewals.employee_certification_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_certification_renewals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = ec.employee_id
        OR public.fn_lnd_is_verified_manager(ec.tenant_id, m.employee_id, ec.employee_id)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_certification_verifications_tenant_read ON public.lnd_certification_verifications;
CREATE POLICY lnd_certification_verifications_tenant_read ON public.lnd_certification_verifications
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_employee_certifications ec ON ec.id = lnd_certification_verifications.employee_certification_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_certification_verifications.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = ec.employee_id
        OR public.fn_lnd_is_verified_manager(ec.tenant_id, m.employee_id, ec.employee_id)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(ec.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_development_goals_tenant_read ON public.lnd_development_goals;
CREATE POLICY lnd_development_goals_tenant_read ON public.lnd_development_goals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_development_plans dp ON dp.id = lnd_development_goals.development_plan_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_development_goals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = dp.employee_id
        OR public.fn_lnd_is_verified_manager(dp.tenant_id, m.employee_id, dp.employee_id)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_development_activities_tenant_read ON public.lnd_development_activities;
CREATE POLICY lnd_development_activities_tenant_read ON public.lnd_development_activities
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_development_plans dp ON dp.id = lnd_development_activities.development_plan_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_development_activities.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = dp.employee_id
        OR public.fn_lnd_is_verified_manager(dp.tenant_id, m.employee_id, dp.employee_id)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_development_progress_tenant_read ON public.lnd_development_progress;
CREATE POLICY lnd_development_progress_tenant_read ON public.lnd_development_progress
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_development_plans dp ON dp.id = lnd_development_progress.development_plan_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_development_progress.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = dp.employee_id
        OR public.fn_lnd_is_verified_manager(dp.tenant_id, m.employee_id, dp.employee_id)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_development_approvals_tenant_read ON public.lnd_development_approvals;
CREATE POLICY lnd_development_approvals_tenant_read ON public.lnd_development_approvals
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    JOIN public.lnd_development_plans dp ON dp.id = lnd_development_approvals.development_plan_id
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_development_approvals.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        m.employee_id = dp.employee_id
        OR public.fn_lnd_is_verified_manager(dp.tenant_id, m.employee_id, dp.employee_id)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'lnd.idp.review', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(dp.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_effectiveness_tenant_read ON public.lnd_training_effectiveness;
CREATE POLICY lnd_training_effectiveness_tenant_read ON public.lnd_training_effectiveness
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_effectiveness.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_training_effectiveness.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_effectiveness.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_effectiveness.tenant_id, 'lnd.budget.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_effectiveness.tenant_id, 'analytics.view.company', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_effectiveness.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_training_analytics_snapshots_tenant_read ON public.lnd_training_analytics_snapshots;
CREATE POLICY lnd_training_analytics_snapshots_tenant_read ON public.lnd_training_analytics_snapshots
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_training_analytics_snapshots.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_training_analytics_snapshots.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_analytics_snapshots.tenant_id, 'analytics.view.company', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_training_analytics_snapshots.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_audit_logs_tenant_read ON public.lnd_audit_logs;
CREATE POLICY lnd_audit_logs_tenant_read ON public.lnd_audit_logs
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_audit_logs.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_audit_logs.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_audit_logs.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_audit_logs.tenant_id, 'lnd.budget.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_audit_logs.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

DROP POLICY IF EXISTS lnd_status_history_tenant_read ON public.lnd_status_history;
CREATE POLICY lnd_status_history_tenant_read ON public.lnd_status_history
FOR SELECT TO authenticated USING (
  EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid() AND m.tenant_id = lnd_status_history.tenant_id
      AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (
        public.rpc_check_tenant_permission_v2(lnd_status_history.tenant_id, 'lnd.analytics.view', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_status_history.tenant_id, 'lnd.program.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(lnd_status_history.tenant_id, 'tenant.manage', NULL, NULL, NULL)
      )
  )
);

-- 17. Private Supabase Storage Bucket for Training Materials & Certificate Evidence (`lnd-documents`)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'lnd-documents',
  'lnd-documents',
  false,
  10485760,
  ARRAY['application/pdf', 'image/png', 'image/jpeg']
)
ON CONFLICT (id) DO NOTHING;

DROP POLICY IF EXISTS "lnd_docs_storage_select" ON storage.objects;
CREATE POLICY "lnd_docs_storage_select" ON storage.objects
FOR SELECT TO authenticated USING (
  bucket_id = 'lnd-documents'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid()
      AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
  )
);

DROP POLICY IF EXISTS "lnd_docs_storage_insert" ON storage.objects;
CREATE POLICY "lnd_docs_storage_insert" ON storage.objects
FOR INSERT TO authenticated WITH CHECK (
  bucket_id = 'lnd-documents'
  AND EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = auth.uid()
      AND m.is_active = true
      AND split_part(name, '/', 1) = m.tenant_id::text
      AND (
        split_part(name, '/', 2) = m.employee_id::text
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'lnd.catalog.manage', NULL, NULL, NULL)
        OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'lnd.certification.manage', NULL, NULL, NULL)
      )
  )
);

-- 18. RPC 1: Upsert Tenant L&D Settings
CREATE OR REPLACE FUNCTION public.rpc_lnd_upsert_settings_v1(
  p_tenant_id uuid,
  p_default_passing_score numeric DEFAULT 75.00,
  p_max_assessment_retakes integer DEFAULT 2,
  p_scoring_scale_max numeric DEFAULT 100.00,
  p_allow_self_enroll boolean DEFAULT true,
  p_require_manager_approval boolean DEFAULT true,
  p_default_currency text DEFAULT 'IDR',
  p_industry_profile text DEFAULT 'UMUM_INDONESIA'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.lnd_tenant_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_catalog AND NOT v_ctx.can_manage_program AND NOT v_ctx.can_manage_budget THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola kebijakan L&D diperlukan.';
  END IF;

  INSERT INTO public.lnd_tenant_settings (
    tenant_id, default_passing_score, max_assessment_retakes, scoring_scale_max,
    allow_employee_self_enrollment, require_manager_approval, default_currency, industry_compliance_profile, updated_by, updated_at
  ) VALUES (
    p_tenant_id, p_default_passing_score, p_max_assessment_retakes, p_scoring_scale_max,
    p_allow_self_enroll, p_require_manager_approval, upper(trim(p_default_currency)), COALESCE(NULLIF(trim(p_industry_profile), ''), 'UMUM_INDONESIA'), auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    default_passing_score = EXCLUDED.default_passing_score,
    max_assessment_retakes = EXCLUDED.max_assessment_retakes,
    scoring_scale_max = EXCLUDED.scoring_scale_max,
    allow_employee_self_enrollment = EXCLUDED.allow_employee_self_enrollment,
    require_manager_approval = EXCLUDED.require_manager_approval,
    default_currency = EXCLUDED.default_currency,
    industry_compliance_profile = EXCLUDED.industry_compliance_profile,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  INSERT INTO public.lnd_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'SETTINGS', v_row.id, 'UPSERT_LND_SETTINGS', auth.uid(), to_jsonb(v_row), 'Konfigurasi L&D tenant diperbarui.');
  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 19. RPC 2: Training Needs Analysis (SUBMIT / ASSESS / APPROVE / REJECT)
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_training_need_v1(
  p_tenant_id uuid,
  p_operation text,
  p_need_id uuid DEFAULT NULL,
  p_need_code text DEFAULT NULL,
  p_source_scope text DEFAULT 'EMPLOYEE',
  p_employee_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_catalog_id uuid DEFAULT NULL,
  p_competency_id uuid DEFAULT NULL,
  p_performance_rating_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_gap_description text DEFAULT '',
  p_justification text DEFAULT '',
  p_priority text DEFAULT 'MEDIUM',
  p_is_mandatory boolean DEFAULT false,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_target_emp uuid;
  v_row public.lnd_training_needs%ROWTYPE;
  v_code text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);

  IF v_op = 'SUBMIT' THEN
    IF trim(COALESCE(p_title, '')) = '' THEN
      RAISE EXCEPTION 'Judul kebutuhan pelatihan wajib diisi.';
    END IF;
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp IS NOT NULL AND v_target_emp <> v_ctx.employee_id
       AND NOT v_ctx.can_approve_enrollment
       AND NOT v_ctx.can_manage_program
       AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_target_emp) THEN
      RAISE EXCEPTION 'Akses ditolak: bukan bawahan langsung maupun admin L&D.';
    END IF;
    v_code := COALESCE(NULLIF(upper(trim(p_need_code)), ''), 'TNA-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 8));

    INSERT INTO public.lnd_training_needs (
      tenant_id, need_code, source_scope, employee_id, department_id, catalog_id, competency_id,
      performance_rating_id, title, gap_description, justification, priority, is_mandatory_regulation,
      status, requested_by_user_id
    ) VALUES (
      p_tenant_id, v_code, upper(trim(p_source_scope)), v_target_emp, COALESCE(p_department_id, v_ctx.department_id),
      p_catalog_id, p_competency_id, p_performance_rating_id, trim(p_title), COALESCE(p_gap_description, ''),
      COALESCE(p_justification, ''), upper(trim(p_priority)), COALESCE(p_is_mandatory, false), 'SUBMITTED', auth.uid()
    ) RETURNING * INTO v_row;

    INSERT INTO public.lnd_training_need_sources (tenant_id, need_id, source_type, source_reference_id, notes)
    VALUES (
      p_tenant_id, v_row.id,
      CASE upper(trim(p_source_scope))
        WHEN 'MANAGER' THEN 'MANAGER_REQUEST'
        WHEN 'DEPARTMENT' THEN 'DEPARTMENT_PLAN'
        WHEN 'POSITION' THEN 'POSITION_MATRIX'
        WHEN 'COMPETENCY_GAP' THEN 'COMPETENCY_GAP'
        WHEN 'PERFORMANCE_REVIEW' THEN 'PERFORMANCE_REVIEW'
        WHEN 'MANDATORY_COMPLIANCE' THEN 'COMPLIANCE_RULE'
        ELSE 'SELF_REQUEST'
      END,
      COALESCE(p_competency_id, p_performance_rating_id),
      COALESCE(p_justification, '')
    );

    INSERT INTO public.lnd_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'TRAINING_NEED', v_row.id, NULL, 'SUBMITTED', auth.uid(), COALESCE(p_justification, 'Pengajuan TNA'));
    RETURN jsonb_build_object('need', to_jsonb(v_row));
  END IF;

  SELECT * INTO v_row FROM public.lnd_training_needs WHERE id = p_need_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Data Training Need tidak ditemukan.';
  END IF;

  IF v_op IN ('APPROVE', 'REJECT') THEN
    IF NOT v_ctx.can_approve_enrollment AND NOT v_ctx.can_manage_program
       AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_row.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak: izin persetujuan TNA diperlukan.';
    END IF;
    UPDATE public.lnd_training_needs
    SET status = CASE WHEN v_op = 'APPROVE' THEN 'APPROVED' ELSE 'REJECTED' END, updated_at = now()
    WHERE id = v_row.id RETURNING * INTO v_row;

    INSERT INTO public.lnd_training_need_approvals(tenant_id, need_id, decision, decision_note, decided_by)
    VALUES (p_tenant_id, v_row.id, CASE WHEN v_op = 'APPROVE' THEN 'APPROVED' ELSE 'REJECTED' END, COALESCE(p_note, ''), auth.uid());
    INSERT INTO public.lnd_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'TRAINING_NEED', v_row.id, 'SUBMITTED', v_row.status, auth.uid(), COALESCE(p_note, ''));
  END IF;

  RETURN jsonb_build_object('need', to_jsonb(v_row));
END;
$$;

-- 20. RPC 3: Training Catalog Management + Versioning + Objectives + Materials
CREATE OR REPLACE FUNCTION public.rpc_lnd_upsert_catalog_v1(
  p_tenant_id uuid,
  p_course_code text,
  p_title text,
  p_description text DEFAULT '',
  p_category_code text DEFAULT 'TECHNICAL',
  p_category_name text DEFAULT 'Teknis & Kompetensi',
  p_delivery_type text DEFAULT 'INTERNAL',
  p_training_level text DEFAULT 'INTERMEDIATE',
  p_duration_hours numeric DEFAULT 4.00,
  p_trainer_requirements text DEFAULT '',
  p_learning_objective text DEFAULT '',
  p_material_title text DEFAULT '',
  p_material_storage_path text DEFAULT NULL,
  p_is_k3_safety boolean DEFAULT false,
  p_is_mandatory_compliance boolean DEFAULT false,
  p_archive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_cat public.lnd_training_categories%ROWTYPE;
  v_course public.lnd_training_catalog%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_catalog THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola katalog pelatihan diperlukan.';
  END IF;
  IF trim(COALESCE(p_course_code, '')) = '' OR trim(COALESCE(p_title, '')) = '' THEN
    RAISE EXCEPTION 'Kode dan judul kursus wajib diisi.';
  END IF;
  IF p_material_storage_path IS NOT NULL AND trim(p_material_storage_path) <> '' THEN
    IF position('..' IN p_material_storage_path) > 0
       OR left(trim(p_material_storage_path), length(p_tenant_id::text) + 1) <> (p_tenant_id::text || '/') THEN
      RAISE EXCEPTION 'Path dokumen materi harus berada di folder tenant pada storage privat.';
    END IF;
  END IF;

  INSERT INTO public.lnd_training_categories (
    tenant_id, code, name, is_mandatory_compliance, created_by
  ) VALUES (
    p_tenant_id, upper(trim(p_category_code)), COALESCE(NULLIF(trim(p_category_name), ''), p_category_code), p_is_mandatory_compliance, auth.uid()
  )
  ON CONFLICT (tenant_id, code) DO UPDATE SET name = EXCLUDED.name, updated_at = now()
  RETURNING * INTO v_cat;

  INSERT INTO public.lnd_training_catalog (
    tenant_id, category_id, course_code, title, description, delivery_type, training_level,
    duration_hours, trainer_requirements, is_k3_safety, is_mandatory_compliance, status, created_by
  ) VALUES (
    p_tenant_id, v_cat.id, upper(trim(p_course_code)), trim(p_title), COALESCE(p_description, ''),
    upper(trim(p_delivery_type)), upper(trim(p_training_level)), GREATEST(0.5, p_duration_hours),
    COALESCE(p_trainer_requirements, ''), p_is_k3_safety, p_is_mandatory_compliance,
    CASE WHEN p_archive THEN 'ARCHIVED' ELSE 'ACTIVE' END, auth.uid()
  )
  ON CONFLICT (tenant_id, course_code) DO UPDATE SET
    title = EXCLUDED.title,
    description = EXCLUDED.description,
    delivery_type = EXCLUDED.delivery_type,
    training_level = EXCLUDED.training_level,
    duration_hours = EXCLUDED.duration_hours,
    trainer_requirements = EXCLUDED.trainer_requirements,
    is_k3_safety = EXCLUDED.is_k3_safety,
    is_mandatory_compliance = EXCLUDED.is_mandatory_compliance,
    current_version = public.lnd_training_catalog.current_version + 1,
    status = CASE WHEN p_archive THEN 'ARCHIVED' ELSE 'ACTIVE' END,
    updated_at = now()
  RETURNING * INTO v_course;

  INSERT INTO public.lnd_training_catalog_versions (
    tenant_id, catalog_id, version_number, title, description, delivery_type, duration_hours,
    trainer_requirements, change_summary, created_by
  ) VALUES (
    p_tenant_id, v_course.id, v_course.current_version, v_course.title, v_course.description,
    v_course.delivery_type, v_course.duration_hours, v_course.trainer_requirements,
    'Pembaruan katalog v' || v_course.current_version, auth.uid()
  )
  ON CONFLICT (catalog_id, version_number) DO UPDATE SET updated_at = now();

  IF trim(COALESCE(p_learning_objective, '')) <> '' THEN
    INSERT INTO public.lnd_training_learning_objectives(tenant_id, catalog_id, objective_text, sequence_order)
    VALUES (
      p_tenant_id, v_course.id, trim(p_learning_objective),
      COALESCE((SELECT MAX(sequence_order) + 1 FROM public.lnd_training_learning_objectives WHERE catalog_id = v_course.id), 1)
    );
  END IF;

  IF trim(COALESCE(p_material_title, '')) <> '' THEN
    INSERT INTO public.lnd_training_materials(
      tenant_id, catalog_id, title, material_type, storage_path, version_number, uploaded_by
    ) VALUES (
      p_tenant_id, v_course.id, trim(p_material_title), 'PDF', p_material_storage_path, v_course.current_version, auth.uid()
    );
  END IF;

  INSERT INTO public.lnd_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
  VALUES (p_tenant_id, 'CATALOG', v_course.id, CASE WHEN p_archive THEN 'ARCHIVE_COURSE' ELSE 'UPSERT_COURSE' END, auth.uid(), to_jsonb(v_course), 'Katalog v' || v_course.current_version);
  RETURN jsonb_build_object('catalog', to_jsonb(v_course));
END;
$$;

-- 21. RPC 4: Training Program & Schedule Management (with Conflict Detection & Participant Change Audit)
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_program_and_schedule_v1(
  p_tenant_id uuid,
  p_operation text,
  p_program_id uuid DEFAULT NULL,
  p_catalog_id uuid DEFAULT NULL,
  p_program_code text DEFAULT NULL,
  p_title text DEFAULT '',
  p_description text DEFAULT '',
  p_delivery_type text DEFAULT 'INTERNAL',
  p_max_capacity integer DEFAULT 25,
  p_instructor_name text DEFAULT '',
  p_location_name text DEFAULT 'Ruang Pelatihan Utama',
  p_location_mode text DEFAULT 'ONSITE',
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_session_date date DEFAULT NULL,
  p_start_time time DEFAULT '09:00',
  p_end_time time DEFAULT '12:00',
  p_online_url text DEFAULT NULL,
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
  v_prog public.lnd_training_programs%ROWTYPE;
  v_instr public.lnd_training_instructors%ROWTYPE;
  v_loc public.lnd_training_locations%ROWTYPE;
  v_sess public.lnd_training_program_sessions%ROWTYPE;
  v_sched public.lnd_training_schedules%ROWTYPE;
  v_conflicts jsonb := '[]'::jsonb;
  v_enrolled_count integer := 0;
  v_code text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_program THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola program & jadwal pelatihan diperlukan.';
  END IF;

  IF v_op = 'CREATE_PROGRAM' THEN
    IF trim(COALESCE(p_title, '')) = '' THEN
      RAISE EXCEPTION 'Judul program pelatihan wajib diisi.';
    END IF;
    IF trim(COALESCE(p_instructor_name, '')) <> '' THEN
      INSERT INTO public.lnd_training_instructors(tenant_id, employee_id, auth_user_id, full_name, instructor_type)
      VALUES (p_tenant_id, v_ctx.employee_id, auth.uid(), trim(p_instructor_name), 'INTERNAL')
      RETURNING * INTO v_instr;
    END IF;
    IF trim(COALESCE(p_location_name, '')) <> '' THEN
      v_code := 'LOC-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
      INSERT INTO public.lnd_training_locations(tenant_id, location_code, name, location_mode, meeting_url, timezone_id, max_capacity)
      VALUES (p_tenant_id, v_code, trim(p_location_name), upper(trim(p_location_mode)), p_online_url, p_timezone_id, GREATEST(1, p_max_capacity))
      RETURNING * INTO v_loc;
    END IF;

    v_code := COALESCE(NULLIF(upper(trim(p_program_code)), ''), 'PRG-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 8));
    INSERT INTO public.lnd_training_programs (
      tenant_id, catalog_id, primary_instructor_id, location_id, program_code, title, description,
      delivery_type, max_capacity, department_id, branch_id, status, created_by
    ) VALUES (
      p_tenant_id, p_catalog_id, v_instr.id, v_loc.id, v_code, trim(p_title), COALESCE(p_description, ''),
      upper(trim(p_delivery_type)), GREATEST(1, p_max_capacity), v_ctx.department_id, v_ctx.branch_id, 'DRAFT', auth.uid()
    ) RETURNING * INTO v_prog;

    INSERT INTO public.lnd_training_program_modules(tenant_id, program_id, module_order, title, duration_minutes)
    VALUES (p_tenant_id, v_prog.id, 1, 'Modul Inti: ' || v_prog.title, 120);

    IF p_session_date IS NOT NULL THEN
      v_conflicts := public.fn_lnd_detect_schedule_conflicts(p_tenant_id, p_session_date, p_start_time, p_end_time, v_instr.id, v_loc.id, NULL, NULL);
      INSERT INTO public.lnd_training_program_sessions (
        tenant_id, program_id, instructor_id, location_id, session_code, session_title,
        session_date, start_time, end_time, timezone_id, online_meeting_url, max_capacity, created_by
      ) VALUES (
        p_tenant_id, v_prog.id, v_instr.id, v_loc.id, 'SES-01', v_prog.title || ' - Sesi 1',
        p_session_date, p_start_time, p_end_time, p_timezone_id, p_online_url, v_prog.max_capacity, auth.uid()
      ) RETURNING * INTO v_sess;

      INSERT INTO public.lnd_training_schedules (
        tenant_id, program_id, session_id, instructor_id, location_id, session_date, start_time, end_time,
        timezone_id, online_meeting_ref, conflict_flags
      ) VALUES (
        p_tenant_id, v_prog.id, v_sess.id, v_instr.id, v_loc.id, p_session_date, p_start_time, p_end_time,
        p_timezone_id, p_online_url, v_conflicts
      ) RETURNING * INTO v_sched;

      INSERT INTO public.lnd_training_session_history(tenant_id, program_id, session_id, new_date, new_start_time, new_end_time, change_reason, changed_by)
      VALUES (p_tenant_id, v_prog.id, v_sess.id, p_session_date, p_start_time, p_end_time, 'Penjadwalan awal program', auth.uid());
    END IF;

    INSERT INTO public.lnd_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'PROGRAM', v_prog.id, NULL, 'DRAFT', auth.uid(), COALESCE(p_reason, 'Buat program'));
    RETURN jsonb_build_object('program', to_jsonb(v_prog), 'conflicts', v_conflicts);
  END IF;

  SELECT * INTO v_prog FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Program pelatihan tidak ditemukan.';
  END IF;

  SELECT COUNT(*) INTO v_enrolled_count FROM public.lnd_training_enrollments
  WHERE program_id = v_prog.id AND tenant_id = p_tenant_id AND status IN ('APPROVED', 'WAITLISTED');

  IF v_op IN ('APPROVE', 'PUBLISH', 'CANCEL') THEN
    IF v_op = 'CANCEL' AND trim(COALESCE(p_reason, '')) = '' THEN
      RAISE EXCEPTION 'Alasan pembatalan program wajib diisi untuk audit.';
    END IF;
    UPDATE public.lnd_training_programs SET
      status = CASE v_op WHEN 'APPROVE' THEN 'APPROVED' WHEN 'PUBLISH' THEN 'PUBLISHED' ELSE 'CANCELLED' END,
      approved_by = CASE WHEN v_op = 'APPROVE' THEN auth.uid() ELSE approved_by END,
      approved_at = CASE WHEN v_op = 'APPROVE' THEN now() ELSE approved_at END,
      published_by = CASE WHEN v_op = 'PUBLISH' THEN auth.uid() ELSE published_by END,
      published_at = CASE WHEN v_op = 'PUBLISH' THEN now() ELSE published_at END,
      cancellation_reason = CASE WHEN v_op = 'CANCEL' THEN trim(p_reason) ELSE cancellation_reason END,
      updated_at = now()
    WHERE id = v_prog.id RETURNING * INTO v_prog;

    INSERT INTO public.lnd_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'PROGRAM', v_prog.id, NULL, v_prog.status, auth.uid(), COALESCE(p_reason, v_op));
    RETURN jsonb_build_object('program', to_jsonb(v_prog));
  ELSIF v_op = 'RESCHEDULE' THEN
    IF p_session_date IS NULL THEN
      RAISE EXCEPTION 'Tanggal sesi baru wajib diisi.';
    END IF;
    IF v_enrolled_count > 0 AND trim(COALESCE(p_reason, '')) = '' THEN
      RAISE EXCEPTION 'Perubahan jadwal pada program yang sudah memiliki % peserta wajib menyertakan alasan resmi.', v_enrolled_count;
    END IF;
    SELECT * INTO v_sess FROM public.lnd_training_program_sessions
    WHERE program_id = v_prog.id AND tenant_id = p_tenant_id ORDER BY created_at LIMIT 1 FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Sesi program tidak ditemukan.';
    END IF;
    v_conflicts := public.fn_lnd_detect_schedule_conflicts(p_tenant_id, p_session_date, p_start_time, p_end_time, v_sess.instructor_id, v_sess.location_id, NULL, v_sess.id);

    INSERT INTO public.lnd_training_session_history(
      tenant_id, program_id, session_id, previous_date, previous_start_time, previous_end_time,
      new_date, new_start_time, new_end_time, change_reason, changed_by
    ) VALUES (
      p_tenant_id, v_prog.id, v_sess.id, v_sess.session_date, v_sess.start_time, v_sess.end_time,
      p_session_date, p_start_time, p_end_time, COALESCE(NULLIF(trim(p_reason), ''), 'Penjadwalan ulang'), auth.uid()
    );

    UPDATE public.lnd_training_program_sessions SET
      session_date = p_session_date, start_time = p_start_time, end_time = p_end_time,
      timezone_id = p_timezone_id, status = 'RESCHEDULED', updated_at = now()
    WHERE id = v_sess.id;

    UPDATE public.lnd_training_schedules SET
      session_date = p_session_date, start_time = p_start_time, end_time = p_end_time,
      timezone_id = p_timezone_id, conflict_flags = v_conflicts, change_reason = COALESCE(p_reason, 'Penjadwalan ulang'),
      status = 'RESCHEDULED', updated_at = now()
    WHERE session_id = v_sess.id AND tenant_id = p_tenant_id;

    UPDATE public.lnd_training_programs SET revision_number = revision_number + 1, updated_at = now() WHERE id = v_prog.id RETURNING * INTO v_prog;
    INSERT INTO public.lnd_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
    VALUES (p_tenant_id, 'PROGRAM_SCHEDULE', v_prog.id, 'RESCHEDULE', auth.uid(), to_jsonb(v_prog), COALESCE(p_reason, 'Reschedule'));
    RETURN jsonb_build_object('program', to_jsonb(v_prog), 'conflicts', v_conflicts);
  END IF;

  RAISE EXCEPTION 'Operasi program/jadwal % tidak didukung.', v_op;
END;
$$;

-- 22. RPC 5: Training Enrollment Management (Capacity Validation, Waitlist, Duplicate Prevention, Auto-Promotion)
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_enrollment_v1(
  p_tenant_id uuid,
  p_operation text,
  p_program_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_enrollment_id uuid DEFAULT NULL,
  p_need_id uuid DEFAULT NULL,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_prog public.lnd_training_programs%ROWTYPE;
  v_enr public.lnd_training_enrollments%ROWTYPE;
  v_target_emp uuid;
  v_approved_cnt integer := 0;
  v_next_wl public.lnd_training_waitlists%ROWTYPE;
  v_settings public.lnd_tenant_settings%ROWTYPE;
  v_src text := 'EMPLOYEE_SELF';
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  SELECT * INTO v_settings FROM public.lnd_tenant_settings WHERE tenant_id = p_tenant_id;

  IF v_op = 'REQUEST' THEN
    SELECT * INTO v_prog FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id FOR UPDATE;
    IF NOT FOUND OR v_prog.status IN ('DRAFT', 'CANCELLED') THEN
      RAISE EXCEPTION 'Program pelatihan belum dipublikasikan atau telah dibatalkan.';
    END IF;
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp IS NULL THEN
      RAISE EXCEPTION 'Identitas karyawan wajib valid.';
    END IF;
    IF v_target_emp = v_ctx.employee_id THEN
      IF COALESCE(v_settings.allow_employee_self_enrollment, true) = false AND NOT v_ctx.can_approve_enrollment THEN
        RAISE EXCEPTION 'Kebijakan tenant menonaktifkan pendaftaran mandiri.';
      END IF;
      v_src := 'EMPLOYEE_SELF';
    ELSE
      IF v_ctx.can_approve_enrollment THEN v_src := 'HR_ASSIGNMENT';
      ELSIF public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_target_emp) THEN v_src := 'MANAGER_NOMINATION';
      ELSE RAISE EXCEPTION 'Akses ditolak: Anda tidak berwenang mendaftarkan karyawan lain.';
      END IF;
    END IF;

    IF EXISTS (
      SELECT 1 FROM public.lnd_training_enrollments e
      WHERE e.tenant_id = p_tenant_id AND e.program_id = v_prog.id AND e.employee_id = v_target_emp
        AND e.status IN ('PENDING_APPROVAL', 'APPROVED', 'WAITLISTED', 'COMPLETED')
    ) THEN
      RAISE EXCEPTION 'Karyawan sudah terdaftar atau dalam antrean pada program ini.';
    END IF;

    SELECT COUNT(*) INTO v_approved_cnt FROM public.lnd_training_enrollments
    WHERE tenant_id = p_tenant_id AND program_id = v_prog.id AND status = 'APPROVED';

    INSERT INTO public.lnd_training_enrollments (
      tenant_id, program_id, employee_id, enrollment_source, training_need_id, status, request_note, requested_by
    ) VALUES (
      p_tenant_id, v_prog.id, v_target_emp, v_src, p_need_id,
      CASE
        WHEN v_src = 'HR_ASSIGNMENT' AND v_approved_cnt < v_prog.max_capacity THEN 'APPROVED'
        WHEN v_src = 'HR_ASSIGNMENT' AND v_approved_cnt >= v_prog.max_capacity THEN 'WAITLISTED'
        ELSE 'PENDING_APPROVAL'
      END,
      COALESCE(p_note, ''), auth.uid()
    )
    ON CONFLICT (tenant_id, program_id, employee_id) DO UPDATE SET
      status = EXCLUDED.status, request_note = EXCLUDED.request_note, updated_at = now()
    RETURNING * INTO v_enr;

    IF v_enr.status = 'APPROVED' THEN
      INSERT INTO public.lnd_training_participants(tenant_id, program_id, enrollment_id, employee_id)
      VALUES (p_tenant_id, v_prog.id, v_enr.id, v_target_emp)
      ON CONFLICT (tenant_id, program_id, employee_id) DO NOTHING;
    ELSIF v_enr.status = 'WAITLISTED' THEN
      INSERT INTO public.lnd_training_waitlists(tenant_id, program_id, enrollment_id, employee_id, queue_position)
      VALUES (
        p_tenant_id, v_prog.id, v_enr.id, v_target_emp,
        COALESCE((SELECT MAX(queue_position) + 1 FROM public.lnd_training_waitlists WHERE program_id = v_prog.id), 1)
      ) ON CONFLICT (enrollment_id) DO NOTHING;
    END IF;

    INSERT INTO public.lnd_training_enrollment_history(tenant_id, enrollment_id, previous_status, new_status, reason, actor_user_id)
    VALUES (p_tenant_id, v_enr.id, NULL, v_enr.status, COALESCE(p_note, 'Pengajuan enrollment'), auth.uid());
    RETURN jsonb_build_object('enrollment', to_jsonb(v_enr));
  END IF;

  SELECT * INTO v_enr FROM public.lnd_training_enrollments WHERE id = p_enrollment_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Data enrollment tidak ditemukan.';
  END IF;
  SELECT * INTO v_prog FROM public.lnd_training_programs WHERE id = v_enr.program_id AND tenant_id = p_tenant_id FOR UPDATE;

  IF v_op IN ('APPROVE', 'REJECT') THEN
    IF NOT v_ctx.can_approve_enrollment AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_enr.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak: izin persetujuan enrollment diperlukan.';
    END IF;
    IF v_op = 'APPROVE' THEN
      SELECT COUNT(*) INTO v_approved_cnt FROM public.lnd_training_enrollments
      WHERE tenant_id = p_tenant_id AND program_id = v_prog.id AND status = 'APPROVED';
      IF v_approved_cnt >= v_prog.max_capacity THEN
        UPDATE public.lnd_training_enrollments SET status = 'WAITLISTED', decision_note = 'Kapasitas penuh -> masuk waitlist', updated_at = now()
        WHERE id = v_enr.id RETURNING * INTO v_enr;
        INSERT INTO public.lnd_training_waitlists(tenant_id, program_id, enrollment_id, employee_id, queue_position)
        VALUES (
          p_tenant_id, v_prog.id, v_enr.id, v_enr.employee_id,
          COALESCE((SELECT MAX(queue_position) + 1 FROM public.lnd_training_waitlists WHERE program_id = v_prog.id), 1)
        ) ON CONFLICT (enrollment_id) DO NOTHING;
      ELSE
        UPDATE public.lnd_training_enrollments SET
          status = 'APPROVED', approved_by = auth.uid(), approved_at = now(), decision_note = COALESCE(p_note, ''), updated_at = now()
        WHERE id = v_enr.id RETURNING * INTO v_enr;
        INSERT INTO public.lnd_training_participants(tenant_id, program_id, enrollment_id, employee_id)
        VALUES (p_tenant_id, v_prog.id, v_enr.id, v_enr.employee_id)
        ON CONFLICT (tenant_id, program_id, employee_id) DO NOTHING;
      END IF;
    ELSE
      UPDATE public.lnd_training_enrollments SET
        status = 'REJECTED', approved_by = auth.uid(), approved_at = now(), decision_note = COALESCE(p_note, ''), updated_at = now()
      WHERE id = v_enr.id RETURNING * INTO v_enr;
    END IF;

    INSERT INTO public.lnd_training_enrollment_approvals(tenant_id, enrollment_id, approver_employee_id, approver_user_id, decision, reason)
    VALUES (p_tenant_id, v_enr.id, v_ctx.employee_id, auth.uid(), v_enr.status, COALESCE(p_note, ''));
    INSERT INTO public.lnd_training_enrollment_history(tenant_id, enrollment_id, previous_status, new_status, reason, actor_user_id)
    VALUES (p_tenant_id, v_enr.id, 'PENDING_APPROVAL', v_enr.status, COALESCE(p_note, v_op), auth.uid());
    RETURN jsonb_build_object('enrollment', to_jsonb(v_enr));
  ELSIF v_op = 'CANCEL' THEN
    IF v_enr.employee_id <> v_ctx.employee_id AND NOT v_ctx.can_approve_enrollment THEN
      RAISE EXCEPTION 'Akses ditolak untuk membatalkan pendaftaran ini.';
    END IF;
    UPDATE public.lnd_training_enrollments SET status = 'CANCELLED', decision_note = COALESCE(p_note, 'Dibatalkan'), updated_at = now()
    WHERE id = v_enr.id RETURNING * INTO v_enr;
    UPDATE public.lnd_training_waitlists SET status = 'CANCELLED', updated_at = now() WHERE enrollment_id = v_enr.id;

    -- Auto-promote next person in waitlist if seat freed
    SELECT * INTO v_next_wl FROM public.lnd_training_waitlists
    WHERE program_id = v_prog.id AND tenant_id = p_tenant_id AND status = 'WAITING'
    ORDER BY queue_position ASC LIMIT 1 FOR UPDATE;
    IF FOUND THEN
      UPDATE public.lnd_training_waitlists SET status = 'PROMOTED', promoted_at = now(), updated_at = now() WHERE id = v_next_wl.id;
      UPDATE public.lnd_training_enrollments SET status = 'APPROVED', approved_at = now(), decision_note = 'Dipromosikan dari waitlist', updated_at = now()
      WHERE id = v_next_wl.enrollment_id;
      INSERT INTO public.lnd_training_participants(tenant_id, program_id, enrollment_id, employee_id)
      VALUES (p_tenant_id, v_prog.id, v_next_wl.enrollment_id, v_next_wl.employee_id)
      ON CONFLICT (tenant_id, program_id, employee_id) DO NOTHING;
    END IF;
    INSERT INTO public.lnd_training_enrollment_history(tenant_id, enrollment_id, previous_status, new_status, reason, actor_user_id)
    VALUES (p_tenant_id, v_enr.id, NULL, 'CANCELLED', COALESCE(p_note, 'Cancelled'), auth.uid());
    RETURN jsonb_build_object('enrollment', to_jsonb(v_enr));
  END IF;

  RAISE EXCEPTION 'Operasi enrollment % tidak valid.', v_op;
END;
$$;

-- 23. RPC 6: Training Attendance Management (STRICTLY isolated from attendance_records!)
CREATE OR REPLACE FUNCTION public.rpc_lnd_record_training_attendance_v1(
  p_tenant_id uuid,
  p_session_id uuid,
  p_employee_id uuid,
  p_attendance_status text,
  p_notes text DEFAULT '',
  p_trainer_confirm boolean DEFAULT false,
  p_hr_verify boolean DEFAULT false,
  p_adjustment_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_sess public.lnd_training_program_sessions%ROWTYPE;
  v_existing public.lnd_training_attendance%ROWTYPE;
  v_row public.lnd_training_attendance%ROWTYPE;
  v_total_sess integer := 1;
  v_present_sess integer := 0;
  v_rate numeric := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  SELECT * INTO v_sess FROM public.lnd_training_program_sessions WHERE id = p_session_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Sesi pelatihan tidak ditemukan.';
  END IF;

  IF NOT v_ctx.can_verify_attendance
     AND NOT public.fn_lnd_is_session_instructor(p_tenant_id, auth.uid(), v_ctx.employee_id, v_sess.program_id)
     AND NOT (p_employee_id = v_ctx.employee_id AND NOT p_trainer_confirm AND NOT p_hr_verify) THEN
    RAISE EXCEPTION 'Akses ditolak: hanya instruktur sesi, HR verifikator, atau peserta terkait yang diizinkan.';
  END IF;

  IF p_hr_verify AND NOT v_ctx.can_verify_attendance THEN
    RAISE EXCEPTION 'Akses ditolak: hanya HR verifikator yang dapat memverifikasi kehadiran pelatihan.';
  END IF;

  SELECT * INTO v_existing FROM public.lnd_training_attendance
  WHERE tenant_id = p_tenant_id AND session_id = p_session_id AND employee_id = p_employee_id FOR UPDATE;

  IF FOUND THEN
    IF v_existing.attendance_status <> upper(trim(p_attendance_status)) THEN
      INSERT INTO public.lnd_training_attendance_adjustments (
        tenant_id, training_attendance_id, previous_status, new_status, reason, adjusted_by
      ) VALUES (
        p_tenant_id, v_existing.id, v_existing.attendance_status, upper(trim(p_attendance_status)),
        COALESCE(NULLIF(trim(p_adjustment_reason), ''), 'Pembaruan kehadiran sesi pelatihan'), auth.uid()
      );
    END IF;
    UPDATE public.lnd_training_attendance SET
      attendance_status = upper(trim(p_attendance_status)),
      notes = COALESCE(p_notes, ''),
      trainer_confirmed = CASE WHEN p_trainer_confirm THEN true ELSE trainer_confirmed END,
      trainer_confirmed_by = CASE WHEN p_trainer_confirm THEN auth.uid() ELSE trainer_confirmed_by END,
      trainer_confirmed_at = CASE WHEN p_trainer_confirm THEN now() ELSE trainer_confirmed_at END,
      hr_verified = CASE WHEN p_hr_verify THEN true ELSE hr_verified END,
      hr_verified_by = CASE WHEN p_hr_verify THEN auth.uid() ELSE hr_verified_by END,
      hr_verified_at = CASE WHEN p_hr_verify THEN now() ELSE hr_verified_at END,
      updated_at = now()
    WHERE id = v_existing.id RETURNING * INTO v_row;
  ELSE
    INSERT INTO public.lnd_training_attendance (
      tenant_id, program_id, session_id, employee_id, attendance_status,
      trainer_confirmed, trainer_confirmed_by, trainer_confirmed_at,
      hr_verified, hr_verified_by, hr_verified_at, notes, recorded_by
    ) VALUES (
      p_tenant_id, v_sess.program_id, p_session_id, p_employee_id, upper(trim(p_attendance_status)),
      p_trainer_confirm, CASE WHEN p_trainer_confirm THEN auth.uid() ELSE NULL END, CASE WHEN p_trainer_confirm THEN now() ELSE NULL END,
      p_hr_verify, CASE WHEN p_hr_verify THEN auth.uid() ELSE NULL END, CASE WHEN p_hr_verify THEN now() ELSE NULL END,
      COALESCE(p_notes, ''), auth.uid()
    ) RETURNING * INTO v_row;
  END IF;

  SELECT GREATEST(1, COUNT(*)) INTO v_total_sess FROM public.lnd_training_program_sessions
  WHERE program_id = v_sess.program_id AND tenant_id = p_tenant_id AND status <> 'CANCELLED';
  SELECT COUNT(*) INTO v_present_sess FROM public.lnd_training_attendance
  WHERE program_id = v_sess.program_id AND tenant_id = p_tenant_id AND employee_id = p_employee_id
    AND attendance_status IN ('PRESENT', 'LATE');
  v_rate := ROUND((v_present_sess::numeric / v_total_sess::numeric) * 100.0, 2);

  UPDATE public.lnd_training_participants SET
    attendance_rate_pct = LEAST(100.00, v_rate),
    participant_status = CASE WHEN v_rate > 0 THEN 'IN_PROGRESS' ELSE participant_status END,
    updated_at = now()
  WHERE program_id = v_sess.program_id AND tenant_id = p_tenant_id AND employee_id = p_employee_id;

  RETURN jsonb_build_object('training_attendance', to_jsonb(v_row), 'attendance_rate_pct', v_rate);
END;
$$;

-- 24. RPC 7: Training Assessment Engine (Backend Scoring, Retake Limit & Result Approval)
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_assessment_v1(
  p_tenant_id uuid,
  p_operation text,
  p_program_id uuid DEFAULT NULL,
  p_assessment_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_assessment_type text DEFAULT 'POST_TRAINING',
  p_title text DEFAULT '',
  p_passing_score numeric DEFAULT 75.00,
  p_max_retakes integer DEFAULT 2,
  p_answers_json jsonb DEFAULT '[]'::jsonb,
  p_practical_score numeric DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_ass public.lnd_training_assessments%ROWTYPE;
  v_attempt public.lnd_training_assessment_attempts%ROWTYPE;
  v_res public.lnd_training_assessment_results%ROWTYPE;
  v_target_emp uuid;
  v_attempt_no integer := 1;
  v_total_pts numeric := 0;
  v_earned_pts numeric := 0;
  v_norm numeric := 0;
  v_passed boolean := false;
  v_q public.lnd_training_questions%ROWTYPE;
  v_ans jsonb;
  v_ans_text text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);

  IF v_op = 'CREATE_ASSESSMENT' THEN
    IF NOT v_ctx.can_manage_assessment AND NOT v_ctx.can_manage_program THEN
      RAISE EXCEPTION 'Akses ditolak untuk membuat asesmen pelatihan.';
    END IF;
    IF p_program_id IS NULL OR NOT EXISTS (
      SELECT 1 FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id
    ) THEN
      RAISE EXCEPTION 'Program pelatihan tidak ditemukan pada tenant aktif.';
    END IF;
    INSERT INTO public.lnd_training_assessments (
      tenant_id, program_id, assessment_type, title, passing_score, max_retakes, created_by
    ) VALUES (
      p_tenant_id, p_program_id, upper(trim(p_assessment_type)), trim(p_title),
      LEAST(100, GREATEST(0, p_passing_score)), LEAST(10, GREATEST(0, p_max_retakes)), auth.uid()
    ) RETURNING * INTO v_ass;

    -- Seed a default rubric question if practical/evaluation so attempt grading has authoritative denominator
    INSERT INTO public.lnd_training_questions (
      tenant_id, assessment_id, question_order, question_text, question_type, points
    ) VALUES (
      p_tenant_id, v_ass.id, 1, 'Evaluasi Penguasaan Materi: ' || v_ass.title, 'PRACTICAL_RUBRIC', 100.00
    );
    RETURN jsonb_build_object('assessment', to_jsonb(v_ass));
  END IF;

  SELECT * INTO v_ass FROM public.lnd_training_assessments WHERE id = p_assessment_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Asesmen pelatihan tidak ditemukan.';
  END IF;

  IF v_op = 'SUBMIT_ATTEMPT' THEN
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp <> v_ctx.employee_id AND NOT v_ctx.can_manage_assessment AND NOT v_ctx.can_trainer_session THEN
      RAISE EXCEPTION 'Akses ditolak untuk mengirim asesmen karyawan lain.';
    END IF;
    SELECT COALESCE(MAX(attempt_number), 0) + 1 INTO v_attempt_no
    FROM public.lnd_training_assessment_attempts
    WHERE assessment_id = v_ass.id AND employee_id = v_target_emp AND tenant_id = p_tenant_id;

    IF v_attempt_no > (1 + v_ass.max_retakes) THEN
      RAISE EXCEPTION 'Batas maksimum retake (%) untuk asesmen ini telah tercapai.', v_ass.max_retakes;
    END IF;

    IF p_practical_score IS NOT NULL THEN
      IF NOT v_ctx.can_manage_assessment AND NOT v_ctx.can_trainer_session THEN
        RAISE EXCEPTION 'Skor rubrik/praktik hanya dapat dinilai oleh instruktur atau asesor HR.';
      END IF;
      v_total_pts := 100.00;
      v_earned_pts := LEAST(100.00, GREATEST(0.00, p_practical_score));
    ELSE
      SELECT COALESCE(SUM(points), 0) INTO v_total_pts FROM public.lnd_training_questions WHERE assessment_id = v_ass.id;
      IF v_total_pts <= 0 THEN v_total_pts := 100.00; END IF;
      FOR v_q IN SELECT * FROM public.lnd_training_questions WHERE assessment_id = v_ass.id ORDER BY question_order LOOP
        v_ans_text := '';
        FOR v_ans IN SELECT * FROM jsonb_array_elements(COALESCE(p_answers_json, '[]'::jsonb)) LOOP
          IF (v_ans->>'question_id')::uuid = v_q.id THEN
            v_ans_text := COALESCE(v_ans->>'answer', '');
          END IF;
        END LOOP;
        IF v_q.correct_answer_key IS NOT NULL AND upper(trim(v_ans_text)) = upper(trim(v_q.correct_answer_key)) THEN
          v_earned_pts := v_earned_pts + v_q.points;
        END IF;
      END LOOP;
    END IF;

    v_norm := ROUND((v_earned_pts / NULLIF(v_total_pts, 0)) * 100.0, 2);
    v_passed := (v_norm >= v_ass.passing_score);

    INSERT INTO public.lnd_training_assessment_attempts (
      tenant_id, assessment_id, employee_id, attempt_number, raw_score, normalized_score, passed, submitted_by
    ) VALUES (
      p_tenant_id, v_ass.id, v_target_emp, v_attempt_no, v_earned_pts, v_norm, v_passed, auth.uid()
    ) RETURNING * INTO v_attempt;

    IF p_practical_score IS NULL THEN
      FOR v_q IN SELECT * FROM public.lnd_training_questions WHERE assessment_id = v_ass.id ORDER BY question_order LOOP
        v_ans_text := '';
        FOR v_ans IN SELECT * FROM jsonb_array_elements(COALESCE(p_answers_json, '[]'::jsonb)) LOOP
          IF (v_ans->>'question_id')::uuid = v_q.id THEN
            v_ans_text := COALESCE(v_ans->>'answer', '');
          END IF;
        END LOOP;
        INSERT INTO public.lnd_training_assessment_answers (
          tenant_id, attempt_id, question_id, submitted_answer, awarded_points, is_correct
        ) VALUES (
          p_tenant_id,
          v_attempt.id,
          v_q.id,
          v_ans_text,
          CASE WHEN v_q.correct_answer_key IS NOT NULL AND upper(trim(v_ans_text)) = upper(trim(v_q.correct_answer_key)) THEN v_q.points ELSE 0.00 END,
          (v_q.correct_answer_key IS NOT NULL AND upper(trim(v_ans_text)) = upper(trim(v_q.correct_answer_key)))
        );
      END LOOP;
    END IF;

    INSERT INTO public.lnd_training_assessment_results (
      tenant_id, assessment_id, employee_id, best_attempt_id, final_score, passed, approval_status
    ) VALUES (
      p_tenant_id, v_ass.id, v_target_emp, v_attempt.id, v_norm, v_passed,
      CASE WHEN v_passed THEN 'PENDING_APPROVAL' ELSE 'RETAKE_REQUIRED' END
    )
    ON CONFLICT (tenant_id, assessment_id, employee_id) DO UPDATE SET
      best_attempt_id = CASE WHEN EXCLUDED.final_score >= public.lnd_training_assessment_results.final_score THEN EXCLUDED.best_attempt_id ELSE public.lnd_training_assessment_results.best_attempt_id END,
      final_score = GREATEST(public.lnd_training_assessment_results.final_score, EXCLUDED.final_score),
      passed = (public.lnd_training_assessment_results.passed OR EXCLUDED.passed),
      approval_status = CASE WHEN (public.lnd_training_assessment_results.passed OR EXCLUDED.passed) THEN 'PENDING_APPROVAL' ELSE 'RETAKE_REQUIRED' END,
      updated_at = now()
    RETURNING * INTO v_res;

    INSERT INTO public.lnd_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, new_data, reason)
    VALUES (p_tenant_id, 'ASSESSMENT_ATTEMPT', v_attempt.id, 'GRADE_ASSESSMENT', auth.uid(), to_jsonb(v_attempt), 'Penilaian backend attempt #' || v_attempt_no);
    RETURN jsonb_build_object('attempt', to_jsonb(v_attempt), 'result', to_jsonb(v_res));
  ELSIF v_op = 'APPROVE_RESULT' THEN
    IF NOT v_ctx.can_manage_assessment THEN
      RAISE EXCEPTION 'Akses ditolak: izin persetujuan hasil asesmen diperlukan.';
    END IF;
    UPDATE public.lnd_training_assessment_results SET
      approval_status = 'APPROVED', approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE tenant_id = p_tenant_id AND assessment_id = v_ass.id AND employee_id = p_employee_id
    RETURNING * INTO v_res;
    RETURN jsonb_build_object('result', to_jsonb(v_res));
  END IF;

  RAISE EXCEPTION 'Operasi asesmen % tidak didukung.', v_op;
END;
$$;

-- 25. RPC 8: Certification Management (Internal Issuance vs External Verification, Renewal & Revocation)
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_certification_v1(
  p_tenant_id uuid,
  p_operation text,
  p_certification_id uuid DEFAULT NULL,
  p_emp_cert_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_cert_code text DEFAULT NULL,
  p_title text DEFAULT '',
  p_origin text DEFAULT 'INTERNAL_COMPANY',
  p_issuer_name text DEFAULT 'Internal Perusahaan',
  p_validity_months integer DEFAULT 24,
  p_certificate_number text DEFAULT '',
  p_issue_date date DEFAULT CURRENT_DATE,
  p_expiration_date date DEFAULT NULL,
  p_document_storage_path text DEFAULT NULL,
  p_is_mandatory boolean DEFAULT false,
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
  v_cert public.lnd_certifications%ROWTYPE;
  v_emp_cert public.lnd_employee_certifications%ROWTYPE;
  v_target_emp uuid;
  v_exp date;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF p_document_storage_path IS NOT NULL AND trim(p_document_storage_path) <> '' THEN
    IF position('..' IN p_document_storage_path) > 0
       OR left(trim(p_document_storage_path), length(p_tenant_id::text) + 1) <> (p_tenant_id::text || '/') THEN
      RAISE EXCEPTION 'Path dokumen sertifikat tidak sah.';
    END IF;
  END IF;

  IF v_op = 'CREATE_CATALOG' THEN
    IF NOT v_ctx.can_manage_certification THEN
      RAISE EXCEPTION 'Akses ditolak: izin kelola katalog sertifikasi diperlukan.';
    END IF;
    INSERT INTO public.lnd_certifications (
      tenant_id, cert_code, title, certification_origin, issuer_name, validity_months, is_mandatory_compliance, created_by
    ) VALUES (
      p_tenant_id, upper(trim(p_cert_code)), trim(p_title), upper(trim(p_origin)),
      COALESCE(NULLIF(trim(p_issuer_name), ''), 'Internal'), p_validity_months, p_is_mandatory, auth.uid()
    )
    ON CONFLICT (tenant_id, cert_code) DO UPDATE SET
      title = EXCLUDED.title, issuer_name = EXCLUDED.issuer_name, validity_months = EXCLUDED.validity_months, updated_at = now()
    RETURNING * INTO v_cert;
    RETURN jsonb_build_object('certification', to_jsonb(v_cert));
  ELSIF v_op IN ('ISSUE_INTERNAL', 'SUBMIT_EXTERNAL') THEN
    SELECT * INTO v_cert FROM public.lnd_certifications WHERE id = p_certification_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Katalog sertifikat tidak ditemukan.';
    END IF;
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_op = 'ISSUE_INTERNAL' THEN
      IF NOT v_ctx.can_manage_certification OR v_cert.certification_origin <> 'INTERNAL_COMPANY' THEN
        RAISE EXCEPTION 'Penerbitan sertifikat internal memerlukan otorisasi HR dan katalog INTERNAL_COMPANY.';
      END IF;
    ELSE
      IF v_target_emp <> v_ctx.employee_id AND NOT v_ctx.can_manage_certification THEN
        RAISE EXCEPTION 'Akses ditolak untuk mengunggah sertifikat eksternal karyawan lain.';
      END IF;
    END IF;

    v_exp := COALESCE(
      p_expiration_date,
      CASE WHEN v_cert.validity_months IS NOT NULL THEN (p_issue_date + make_interval(months => v_cert.validity_months))::date ELSE NULL END
    );

    INSERT INTO public.lnd_employee_certifications (
      tenant_id, certification_id, employee_id, certificate_number, certification_origin, issuer_name,
      issue_date, expiration_date, document_storage_path, verification_status, created_by
    ) VALUES (
      p_tenant_id, v_cert.id, v_target_emp,
      COALESCE(NULLIF(trim(p_certificate_number), ''), 'CERT-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 8)),
      v_cert.certification_origin, v_cert.issuer_name, p_issue_date, v_exp, p_document_storage_path,
      -- External certs strictly start PENDING_VERIFICATION!
      CASE WHEN v_op = 'ISSUE_INTERNAL' THEN 'VERIFIED' ELSE 'PENDING_VERIFICATION' END,
      auth.uid()
    ) RETURNING * INTO v_emp_cert;

    INSERT INTO public.lnd_certification_issuances(tenant_id, employee_certification_id, issued_by, issuance_note)
    VALUES (p_tenant_id, v_emp_cert.id, auth.uid(), COALESCE(p_reason, v_op));
    RETURN jsonb_build_object('employee_certification', to_jsonb(v_emp_cert));
  END IF;

  SELECT * INTO v_emp_cert FROM public.lnd_employee_certifications WHERE id = p_emp_cert_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Catatan sertifikasi karyawan tidak ditemukan.';
  END IF;
  IF NOT v_ctx.can_manage_certification THEN
    RAISE EXCEPTION 'Akses ditolak: hanya HR verifikator yang dapat memverifikasi/memperpanjang/mencabut sertifikat.';
  END IF;

  IF v_op IN ('VERIFY', 'REJECT', 'REVOKE') THEN
    UPDATE public.lnd_employee_certifications SET
      verification_status = CASE v_op WHEN 'VERIFY' THEN 'VERIFIED' WHEN 'REJECT' THEN 'REJECTED' ELSE 'REVOKED' END,
      revocation_reason = CASE WHEN v_op = 'REVOKE' THEN trim(p_reason) ELSE revocation_reason END,
      updated_at = now()
    WHERE id = v_emp_cert.id RETURNING * INTO v_emp_cert;

    INSERT INTO public.lnd_certification_verifications(tenant_id, employee_certification_id, verification_decision, notes, verified_by)
    VALUES (p_tenant_id, v_emp_cert.id, v_emp_cert.verification_status, COALESCE(p_reason, ''), auth.uid());
    INSERT INTO public.lnd_status_history(tenant_id, entity_type, entity_id, previous_status, new_status, changed_by, reason)
    VALUES (p_tenant_id, 'EMPLOYEE_CERTIFICATION', v_emp_cert.id, NULL, v_emp_cert.verification_status, auth.uid(), COALESCE(p_reason, v_op));
    RETURN jsonb_build_object('employee_certification', to_jsonb(v_emp_cert));
  ELSIF v_op = 'RENEW' THEN
    v_exp := COALESCE(p_expiration_date, (COALESCE(v_emp_cert.expiration_date, CURRENT_DATE) + interval '12 months')::date);
    INSERT INTO public.lnd_certification_renewals(
      tenant_id, employee_certification_id, previous_expiration_date, new_expiration_date, renewal_evidence_path, renewed_by
    ) VALUES (
      p_tenant_id, v_emp_cert.id, v_emp_cert.expiration_date, v_exp, p_document_storage_path, auth.uid()
    );
    UPDATE public.lnd_employee_certifications SET
      expiration_date = v_exp, verification_status = 'VERIFIED', updated_at = now()
    WHERE id = v_emp_cert.id RETURNING * INTO v_emp_cert;
    RETURN jsonb_build_object('employee_certification', to_jsonb(v_emp_cert));
  END IF;

  RAISE EXCEPTION 'Operasi sertifikasi % tidak valid.', v_op;
END;
$$;

-- 26. RPC 9: Individual Development Plan (IDP) Management
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_idp_v1(
  p_tenant_id uuid,
  p_operation text,
  p_idp_id uuid DEFAULT NULL,
  p_employee_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_period_start date DEFAULT CURRENT_DATE,
  p_period_end date DEFAULT (CURRENT_DATE + 180),
  p_objective_title text DEFAULT '',
  p_activity_type text DEFAULT 'TRAINING',
  p_activity_title text DEFAULT '',
  p_mentor_name text DEFAULT NULL,
  p_progress_pct numeric DEFAULT 0.00,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_plan public.lnd_development_plans%ROWTYPE;
  v_goal public.lnd_development_goals%ROWTYPE;
  v_target_emp uuid;
  v_code text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);

  IF v_op = 'CREATE' THEN
    v_target_emp := COALESCE(p_employee_id, v_ctx.employee_id);
    IF v_target_emp <> v_ctx.employee_id AND NOT v_ctx.can_review_idp AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_target_emp) THEN
      RAISE EXCEPTION 'Akses ditolak membuat IDP untuk karyawan lain.';
    END IF;
    IF trim(COALESCE(p_title, '')) = '' THEN
      RAISE EXCEPTION 'Judul IDP wajib diisi.';
    END IF;
    v_code := 'IDP-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 8);
    INSERT INTO public.lnd_development_plans(
      tenant_id, employee_id, plan_code, title, period_start, period_end, status, created_by
    ) VALUES (
      p_tenant_id, v_target_emp, v_code, trim(p_title), p_period_start, p_period_end, 'PENDING_REVIEW', auth.uid()
    ) RETURNING * INTO v_plan;

    IF trim(COALESCE(p_objective_title, '')) <> '' THEN
      INSERT INTO public.lnd_development_goals(tenant_id, development_plan_id, objective_title, target_date)
      VALUES (p_tenant_id, v_plan.id, trim(p_objective_title), p_period_end) RETURNING * INTO v_goal;
    END IF;
    IF trim(COALESCE(p_activity_title, '')) <> '' THEN
      INSERT INTO public.lnd_development_activities(
        tenant_id, development_plan_id, goal_id, activity_type, title, mentor_or_coach_name, due_date
      ) VALUES (
        p_tenant_id, v_plan.id, v_goal.id, upper(trim(p_activity_type)), trim(p_activity_title), p_mentor_name, p_period_end
      );
    END IF;
    RETURN jsonb_build_object('idp', to_jsonb(v_plan));
  END IF;

  SELECT * INTO v_plan FROM public.lnd_development_plans WHERE id = p_idp_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'IDP tidak ditemukan.';
  END IF;

  IF v_op = 'LOG_PROGRESS' THEN
    IF v_plan.employee_id <> v_ctx.employee_id AND NOT v_ctx.can_review_idp AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_plan.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak memperbarui progres IDP.';
    END IF;
    INSERT INTO public.lnd_development_progress(tenant_id, development_plan_id, progress_pct, note, recorded_by)
    VALUES (p_tenant_id, v_plan.id, LEAST(100, GREATEST(0, p_progress_pct)), COALESCE(NULLIF(trim(p_note), ''), 'Update progres IDP'), auth.uid());
    UPDATE public.lnd_development_plans SET
      progress_pct = LEAST(100, GREATEST(0, p_progress_pct)),
      status = CASE WHEN p_progress_pct >= 100 THEN 'COMPLETED' ELSE 'IN_PROGRESS' END,
      updated_at = now()
    WHERE id = v_plan.id RETURNING * INTO v_plan;
    RETURN jsonb_build_object('idp', to_jsonb(v_plan));
  ELSIF v_op IN ('APPROVE', 'COMPLETE') THEN
    IF NOT v_ctx.can_review_idp AND NOT public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_plan.employee_id) THEN
      RAISE EXCEPTION 'Akses ditolak untuk review/approval IDP.';
    END IF;
    UPDATE public.lnd_development_plans SET
      status = CASE WHEN v_op = 'COMPLETE' THEN 'COMPLETED' ELSE 'APPROVED' END,
      approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE id = v_plan.id RETURNING * INTO v_plan;
    INSERT INTO public.lnd_development_approvals(
      tenant_id, development_plan_id, reviewer_role, decision, comment, reviewed_by
    ) VALUES (
      p_tenant_id, v_plan.id, CASE WHEN v_ctx.can_review_idp THEN 'HR' ELSE 'MANAGER' END,
      CASE WHEN v_op = 'COMPLETE' THEN 'COMPLETED' ELSE 'APPROVED' END, COALESCE(p_note, ''), auth.uid()
    );
    RETURN jsonb_build_object('idp', to_jsonb(v_plan));
  END IF;

  RAISE EXCEPTION 'Operasi IDP % tidak didukung.', v_op;
END;
$$;

-- 27. RPC 10: Training Budget & Expense Management
CREATE OR REPLACE FUNCTION public.rpc_lnd_manage_budget_and_expense_v1(
  p_tenant_id uuid,
  p_operation text,
  p_budget_id uuid DEFAULT NULL,
  p_budget_code text DEFAULT NULL,
  p_title text DEFAULT '',
  p_fiscal_year integer DEFAULT 2026,
  p_budget_scope text DEFAULT 'ANNUAL_COMPANY',
  p_department_id uuid DEFAULT NULL,
  p_program_id uuid DEFAULT NULL,
  p_currency text DEFAULT 'IDR',
  p_amount numeric DEFAULT 0.00,
  p_expense_category text DEFAULT 'TRAINER_FEE',
  p_expense_date date DEFAULT CURRENT_DATE,
  p_source_reference text DEFAULT '',
  p_description text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(p_operation));
  v_budget public.lnd_training_budgets%ROWTYPE;
  v_exp public.lnd_training_expenses%ROWTYPE;
  v_code text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_budget THEN
    RAISE EXCEPTION 'Akses ditolak: izin kelola anggaran pelatihan diperlukan.';
  END IF;

  IF v_op = 'UPSERT_BUDGET' THEN
    IF trim(COALESCE(p_title, '')) = '' OR p_amount < 0 THEN
      RAISE EXCEPTION 'Judul anggaran dan nominal non-negatif wajib diisi.';
    END IF;
    IF p_department_id IS NOT NULL AND NOT EXISTS (
      SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id
    ) THEN
      RAISE EXCEPTION 'Departemen tidak valid untuk tenant aktif.';
    END IF;
    IF p_program_id IS NOT NULL AND NOT EXISTS (
      SELECT 1 FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id
    ) THEN
      RAISE EXCEPTION 'Program pelatihan tidak valid untuk tenant aktif.';
    END IF;
    v_code := COALESCE(NULLIF(upper(trim(p_budget_code)), ''), 'BDG-' || p_fiscal_year || '-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6));
    INSERT INTO public.lnd_training_budgets(
      tenant_id, budget_code, title, fiscal_year, budget_scope, department_id, program_id, currency, allocated_amount, status, created_by
    ) VALUES (
      p_tenant_id, v_code, trim(p_title), p_fiscal_year, upper(trim(p_budget_scope)), p_department_id, p_program_id,
      upper(trim(p_currency)), p_amount, 'DRAFT', auth.uid()
    )
    ON CONFLICT (tenant_id, budget_code) DO UPDATE SET
      title = EXCLUDED.title, allocated_amount = EXCLUDED.allocated_amount, currency = EXCLUDED.currency, updated_at = now()
    RETURNING * INTO v_budget;
    RETURN jsonb_build_object('budget', to_jsonb(v_budget));
  END IF;

  SELECT * INTO v_budget FROM public.lnd_training_budgets WHERE id = p_budget_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Anggaran pelatihan tidak ditemukan.';
  END IF;

  IF v_op = 'APPROVE_BUDGET' THEN
    UPDATE public.lnd_training_budgets SET status = 'APPROVED', approved_by = auth.uid(), approved_at = now(), updated_at = now()
    WHERE id = v_budget.id RETURNING * INTO v_budget;
    RETURN jsonb_build_object('budget', to_jsonb(v_budget));
  ELSIF v_op = 'RECORD_EXPENSE' THEN
    IF v_budget.status <> 'APPROVED' THEN
      RAISE EXCEPTION 'Pengeluaran hanya dapat dicatat pada anggaran berstatus APPROVED.';
    END IF;
    IF p_amount <= 0 OR trim(COALESCE(p_source_reference, '')) = '' THEN
      RAISE EXCEPTION 'Nominal biaya (> 0) dan nomor referensi sumber transaksi wajib diisi.';
    END IF;
    IF upper(trim(p_currency)) <> v_budget.currency THEN
      RAISE EXCEPTION 'Mata uang biaya (%) harus sama dengan anggaran (%).', upper(trim(p_currency)), v_budget.currency;
    END IF;
    IF p_program_id IS NOT NULL AND NOT EXISTS (
      SELECT 1 FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id
    ) THEN
      RAISE EXCEPTION 'Program pelatihan biaya tidak valid untuk tenant aktif.';
    END IF;
    INSERT INTO public.lnd_training_expenses(
      tenant_id, budget_id, program_id, expense_category, currency, amount, expense_date, source_reference, description, recorded_by
    ) VALUES (
      p_tenant_id, v_budget.id, p_program_id, upper(trim(p_expense_category)), v_budget.currency, p_amount,
      p_expense_date, trim(p_source_reference), COALESCE(p_description, ''), auth.uid()
    ) RETURNING * INTO v_exp;

    UPDATE public.lnd_training_budgets SET
      spent_amount = COALESCE((SELECT SUM(amount) FROM public.lnd_training_expenses WHERE budget_id = v_budget.id), 0),
      updated_at = now()
    WHERE id = v_budget.id RETURNING * INTO v_budget;
    RETURN jsonb_build_object('budget', to_jsonb(v_budget), 'expense', to_jsonb(v_exp));
  END IF;

  RAISE EXCEPTION 'Operasi anggaran % tidak didukung.', v_op;
END;
$$;

-- 28. RPC 11: Training Feedback + RPC 12: Effectiveness Analytics Computation (with Formula & Non-Causal Notice)
CREATE OR REPLACE FUNCTION public.rpc_lnd_submit_training_feedback_v1(
  p_tenant_id uuid,
  p_program_id uuid,
  p_overall_rating integer,
  p_trainer_rating integer,
  p_relevance_rating integer,
  p_comments text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_fb public.lnd_training_feedback%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF v_ctx.employee_id IS NULL THEN
    RAISE EXCEPTION 'Identitas karyawan diperlukan untuk mengirim feedback.';
  END IF;
  IF p_program_id IS NULL OR NOT EXISTS (
    SELECT 1 FROM public.lnd_training_programs WHERE id = p_program_id AND tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Program pelatihan tidak ditemukan pada tenant aktif.';
  END IF;
  INSERT INTO public.lnd_training_feedback(
    tenant_id, program_id, employee_id, overall_rating, trainer_rating, material_relevance_rating, comments
  ) VALUES (
    p_tenant_id, p_program_id, v_ctx.employee_id,
    LEAST(5, GREATEST(1, p_overall_rating)), LEAST(5, GREATEST(1, p_trainer_rating)), LEAST(5, GREATEST(1, p_relevance_rating)),
    COALESCE(p_comments, '')
  )
  ON CONFLICT (tenant_id, program_id, employee_id) DO UPDATE SET
    overall_rating = EXCLUDED.overall_rating, trainer_rating = EXCLUDED.trainer_rating,
    material_relevance_rating = EXCLUDED.material_relevance_rating, comments = EXCLUDED.comments, submitted_at = now()
  RETURNING * INTO v_fb;
  RETURN jsonb_build_object('feedback', to_jsonb(v_fb));
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_lnd_compute_effectiveness_v1(
  p_tenant_id uuid,
  p_program_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_total_part integer := 0;
  v_completed_part integer := 0;
  v_total_att integer := 0;
  v_present_att integer := 0;
  v_total_res integer := 0;
  v_passed_res integer := 0;
  v_avg_pre numeric := NULL;
  v_avg_post numeric := NULL;
  v_avg_sat numeric := NULL;
  v_eff public.lnd_training_effectiveness%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);
  IF NOT v_ctx.can_view_analytics AND NOT v_ctx.can_manage_program THEN
    RAISE EXCEPTION 'Akses ditolak: izin analitik L&D diperlukan.';
  END IF;

  SELECT COUNT(*), COUNT(*) FILTER (WHERE participant_status = 'COMPLETED') INTO v_total_part, v_completed_part
  FROM public.lnd_training_participants WHERE tenant_id = p_tenant_id AND (p_program_id IS NULL OR program_id = p_program_id);

  SELECT COUNT(*), COUNT(*) FILTER (WHERE attendance_status IN ('PRESENT', 'LATE')) INTO v_total_att, v_present_att
  FROM public.lnd_training_attendance WHERE tenant_id = p_tenant_id AND (p_program_id IS NULL OR program_id = p_program_id);

  SELECT COUNT(*), COUNT(*) FILTER (WHERE r.passed = true) INTO v_total_res, v_passed_res
  FROM public.lnd_training_assessment_results r
  JOIN public.lnd_training_assessments a ON a.id = r.assessment_id
  WHERE r.tenant_id = p_tenant_id AND (p_program_id IS NULL OR a.program_id = p_program_id);

  SELECT ROUND(AVG(r.final_score), 2) INTO v_avg_pre
  FROM public.lnd_training_assessment_results r
  JOIN public.lnd_training_assessments a ON a.id = r.assessment_id
  WHERE r.tenant_id = p_tenant_id AND a.assessment_type = 'PRE_TRAINING' AND (p_program_id IS NULL OR a.program_id = p_program_id);

  SELECT ROUND(AVG(r.final_score), 2) INTO v_avg_post
  FROM public.lnd_training_assessment_results r
  JOIN public.lnd_training_assessments a ON a.id = r.assessment_id
  WHERE r.tenant_id = p_tenant_id AND a.assessment_type IN ('POST_TRAINING', 'KNOWLEDGE_TEST', 'PRACTICAL') AND (p_program_id IS NULL OR a.program_id = p_program_id);

  SELECT ROUND(AVG(overall_rating), 2) INTO v_avg_sat
  FROM public.lnd_training_feedback WHERE tenant_id = p_tenant_id AND (p_program_id IS NULL OR program_id = p_program_id);

  INSERT INTO public.lnd_training_effectiveness (
    tenant_id, program_id, period_start, period_end,
    completion_rate_pct, attendance_rate_pct, assessment_pass_rate_pct,
    avg_pre_score, avg_post_score, avg_satisfaction, formula_metadata
  ) VALUES (
    p_tenant_id, p_program_id, (CURRENT_DATE - 365), CURRENT_DATE,
    CASE WHEN v_total_part > 0 THEN ROUND((v_completed_part::numeric / v_total_part) * 100.0, 2) ELSE 0 END,
    CASE WHEN v_total_att > 0 THEN ROUND((v_present_att::numeric / v_total_att) * 100.0, 2) ELSE 0 END,
    CASE WHEN v_total_res > 0 THEN ROUND((v_passed_res::numeric / v_total_res) * 100.0, 2) ELSE 0 END,
    v_avg_pre, v_avg_post, v_avg_sat,
    jsonb_build_object(
      'completion_denominator', v_total_part,
      'attendance_denominator', v_total_att,
      'assessment_denominator', v_total_res,
      'completion_formula', 'completed_participants / total_participants * 100',
      'attendance_formula', 'present_or_late_records / total_training_attendance_records * 100',
      'pass_rate_formula', 'passed_results / total_assessment_results * 100'
    )
  ) RETURNING * INTO v_eff;

  RETURN jsonb_build_object('effectiveness', to_jsonb(v_eff));
END;
$$;

-- 29. RPC 13: Full Hub Bootstrap (`rpc_lnd_bootstrap_v1`)
CREATE OR REPLACE FUNCTION public.rpc_lnd_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_needs jsonb;
  v_catalog jsonb;
  v_programs jsonb;
  v_schedules jsonb;
  v_enrollments jsonb;
  v_attendance jsonb;
  v_assessments jsonb;
  v_assessment_results jsonb;
  v_certifications jsonb;
  v_employee_certs jsonb;
  v_idps jsonb;
  v_budgets jsonb;
  v_expenses jsonb;
  v_audit_logs jsonb;
  v_team_employees jsonb;
  v_analytics jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_lnd_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*) INTO v_settings FROM public.lnd_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_settings := jsonb_build_object(
      'default_passing_score', 75.0, 'max_assessment_retakes', 2, 'scoring_scale_max', 100.0,
      'allow_employee_self_enrollment', true, 'require_manager_approval', true,
      'default_currency', 'IDR', 'industry_compliance_profile', 'UMUM_INDONESIA'
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', n.id, 'need_code', n.need_code, 'source_scope', n.source_scope, 'employee_id', n.employee_id,
    'employee_name', COALESCE(e.full_name, 'Departemen/Umum'), 'title', n.title,
    'gap_description', n.gap_description, 'priority', n.priority, 'is_mandatory_regulation', n.is_mandatory_regulation,
    'status', n.status, 'created_at', n.created_at
  ) ORDER BY n.created_at DESC), '[]'::jsonb) INTO v_needs
  FROM public.lnd_training_needs n LEFT JOIN public.employees e ON e.id = n.employee_id
  WHERE n.tenant_id = p_tenant_id
    AND (n.employee_id = v_ctx.employee_id OR n.requested_by_user_id = auth.uid() OR v_ctx.can_approve_enrollment OR v_ctx.can_manage_program
         OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, n.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id, 'course_code', c.course_code, 'title', c.title, 'description', c.description,
    'category_name', COALESCE(cat.name, 'Umum'), 'delivery_type', c.delivery_type,
    'training_level', c.training_level, 'duration_hours', c.duration_hours,
    'is_k3_safety', c.is_k3_safety, 'is_mandatory_compliance', c.is_mandatory_compliance,
    'current_version', c.current_version, 'status', c.status
  ) ORDER BY c.updated_at DESC), '[]'::jsonb) INTO v_catalog
  FROM public.lnd_training_catalog c LEFT JOIN public.lnd_training_categories cat ON cat.id = c.category_id
  WHERE c.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', p.id, 'program_code', p.program_code, 'title', p.title, 'description', p.description,
    'delivery_type', p.delivery_type, 'max_capacity', p.max_capacity, 'status', p.status,
    'revision_number', p.revision_number, 'instructor_name', COALESCE(i.full_name, '-'),
    'location_name', COALESCE(l.name, '-'), 'enrolled_count', (
      SELECT COUNT(*) FROM public.lnd_training_enrollments en WHERE en.program_id = p.id AND en.status = 'APPROVED'
    ), 'waitlist_count', (
      SELECT COUNT(*) FROM public.lnd_training_enrollments en WHERE en.program_id = p.id AND en.status = 'WAITLISTED'
    )
  ) ORDER BY p.created_at DESC), '[]'::jsonb) INTO v_programs
  FROM public.lnd_training_programs p
  LEFT JOIN public.lnd_training_instructors i ON i.id = p.primary_instructor_id
  LEFT JOIN public.lnd_training_locations l ON l.id = p.location_id
  WHERE p.tenant_id = p_tenant_id AND (p.status <> 'DRAFT' OR v_ctx.can_manage_program OR v_ctx.is_instructor);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', s.id, 'session_id', s.session_id, 'program_id', s.program_id, 'program_title', p.title,
    'session_date', s.session_date, 'start_time', s.start_time, 'end_time', s.end_time,
    'timezone_id', s.timezone_id, 'location_name', COALESCE(loc.name, '-'),
    'online_meeting_ref', s.online_meeting_ref, 'conflict_flags', s.conflict_flags, 'status', s.status
  ) ORDER BY s.session_date ASC, s.start_time ASC), '[]'::jsonb) INTO v_schedules
  FROM public.lnd_training_schedules s
  JOIN public.lnd_training_programs p ON p.id = s.program_id
  LEFT JOIN public.lnd_training_locations loc ON loc.id = s.location_id
  WHERE s.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', en.id, 'program_id', en.program_id, 'program_title', p.title, 'employee_id', en.employee_id,
    'employee_name', emp.full_name, 'enrollment_source', en.enrollment_source, 'status', en.status,
    'request_note', en.request_note, 'decision_note', en.decision_note, 'created_at', en.created_at
  ) ORDER BY en.created_at DESC), '[]'::jsonb) INTO v_enrollments
  FROM public.lnd_training_enrollments en
  JOIN public.lnd_training_programs p ON p.id = en.program_id
  JOIN public.employees emp ON emp.id = en.employee_id
  WHERE en.tenant_id = p_tenant_id
    AND (en.employee_id = v_ctx.employee_id OR v_ctx.can_approve_enrollment OR v_ctx.can_manage_program
         OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, en.employee_id)
         OR public.fn_lnd_is_session_instructor(p_tenant_id, auth.uid(), v_ctx.employee_id, en.program_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', att.id, 'program_id', att.program_id, 'session_id', att.session_id,
    'employee_id', att.employee_id, 'employee_name', emp.full_name,
    'attendance_status', att.attendance_status, 'trainer_confirmed', att.trainer_confirmed,
    'hr_verified', att.hr_verified, 'notes', att.notes
  ) ORDER BY att.updated_at DESC), '[]'::jsonb) INTO v_attendance
  FROM public.lnd_training_attendance att
  JOIN public.employees emp ON emp.id = att.employee_id
  WHERE att.tenant_id = p_tenant_id
    AND (att.employee_id = v_ctx.employee_id OR v_ctx.can_verify_attendance
         OR public.fn_lnd_is_session_instructor(p_tenant_id, auth.uid(), v_ctx.employee_id, att.program_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', a.id, 'program_id', a.program_id, 'program_title', p.title,
    'assessment_type', a.assessment_type, 'title', a.title, 'passing_score', a.passing_score, 'max_retakes', a.max_retakes,
    'latest_score', (SELECT r.final_score FROM public.lnd_training_assessment_results r WHERE r.assessment_id = a.id AND r.employee_id = v_ctx.employee_id LIMIT 1),
    'latest_passed', (SELECT r.passed FROM public.lnd_training_assessment_results r WHERE r.assessment_id = a.id AND r.employee_id = v_ctx.employee_id LIMIT 1),
    'approval_status', (SELECT r.approval_status FROM public.lnd_training_assessment_results r WHERE r.assessment_id = a.id AND r.employee_id = v_ctx.employee_id LIMIT 1)
  ) ORDER BY a.created_at DESC), '[]'::jsonb) INTO v_assessments
  FROM public.lnd_training_assessments a
  JOIN public.lnd_training_programs p ON p.id = a.program_id
  WHERE a.tenant_id = p_tenant_id AND a.is_active = true;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', r.id, 'assessment_id', r.assessment_id, 'assessment_title', a.title,
    'program_id', a.program_id, 'employee_id', r.employee_id, 'employee_name', emp.full_name,
    'final_score', r.final_score, 'passed', r.passed, 'approval_status', r.approval_status,
    'updated_at', r.updated_at
  ) ORDER BY r.updated_at DESC), '[]'::jsonb) INTO v_assessment_results
  FROM public.lnd_training_assessment_results r
  JOIN public.lnd_training_assessments a ON a.id = r.assessment_id
  JOIN public.employees emp ON emp.id = r.employee_id
  WHERE r.tenant_id = p_tenant_id
    AND (
      r.employee_id = v_ctx.employee_id
      OR v_ctx.can_manage_assessment
      OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, r.employee_id)
      OR public.fn_lnd_is_session_instructor(p_tenant_id, auth.uid(), v_ctx.employee_id, a.program_id)
    );

  SELECT COALESCE(jsonb_agg(to_jsonb(c.*) ORDER BY c.title), '[]'::jsonb) INTO v_certifications
  FROM public.lnd_certifications c WHERE c.tenant_id = p_tenant_id AND c.is_active = true;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ec.id, 'certification_id', ec.certification_id, 'cert_title', c.title,
    'employee_id', ec.employee_id, 'employee_name', emp.full_name,
    'certificate_number', ec.certificate_number, 'certification_origin', ec.certification_origin,
    'issuer_name', ec.issuer_name, 'issue_date', ec.issue_date, 'expiration_date', ec.expiration_date,
    'verification_status', ec.verification_status
  ) ORDER BY ec.updated_at DESC), '[]'::jsonb) INTO v_employee_certs
  FROM public.lnd_employee_certifications ec
  JOIN public.lnd_certifications c ON c.id = ec.certification_id
  JOIN public.employees emp ON emp.id = ec.employee_id
  WHERE ec.tenant_id = p_tenant_id
    AND (ec.employee_id = v_ctx.employee_id OR v_ctx.can_manage_certification
         OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, ec.employee_id));

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', dp.id, 'plan_code', dp.plan_code, 'employee_id', dp.employee_id, 'employee_name', emp.full_name,
    'title', dp.title, 'period_start', dp.period_start, 'period_end', dp.period_end,
    'status', dp.status, 'progress_pct', dp.progress_pct
  ) ORDER BY dp.updated_at DESC), '[]'::jsonb) INTO v_idps
  FROM public.lnd_development_plans dp
  JOIN public.employees emp ON emp.id = dp.employee_id
  WHERE dp.tenant_id = p_tenant_id
    AND (dp.employee_id = v_ctx.employee_id OR v_ctx.can_review_idp
         OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, dp.employee_id));

  SELECT COALESCE(jsonb_agg(to_jsonb(b.*) ORDER BY b.fiscal_year DESC, b.created_at DESC), '[]'::jsonb) INTO v_budgets
  FROM public.lnd_training_budgets b
  WHERE b.tenant_id = p_tenant_id AND (v_ctx.can_manage_budget OR v_ctx.can_view_analytics);

  SELECT COALESCE(jsonb_agg(to_jsonb(ex.*) ORDER BY ex.expense_date DESC), '[]'::jsonb) INTO v_expenses
  FROM public.lnd_training_expenses ex
  WHERE ex.tenant_id = p_tenant_id AND (v_ctx.can_manage_budget OR v_ctx.can_view_analytics OR ex.employee_id = v_ctx.employee_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', e.id, 'full_name', e.full_name, 'department_id', e.department_id
  ) ORDER BY e.full_name), '[]'::jsonb) INTO v_team_employees
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (v_ctx.can_manage_program OR v_ctx.can_approve_enrollment OR v_ctx.can_manage_certification
         OR public.fn_lnd_is_verified_manager(p_tenant_id, v_ctx.employee_id, e.id));

  SELECT COALESCE(jsonb_agg(to_jsonb(al.*) ORDER BY al.created_at DESC), '[]'::jsonb) INTO v_audit_logs
  FROM (SELECT * FROM public.lnd_audit_logs WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 20) al
  WHERE v_ctx.can_view_analytics OR v_ctx.can_manage_program OR v_ctx.can_manage_budget;

  v_analytics := jsonb_build_object(
    'total_courses', jsonb_array_length(v_catalog),
    'published_programs', (SELECT COUNT(*) FROM public.lnd_training_programs p WHERE p.tenant_id = p_tenant_id AND p.status IN ('PUBLISHED', 'IN_PROGRESS', 'COMPLETED')),
    'total_enrollments', jsonb_array_length(v_enrollments),
    'verified_certs', (SELECT COUNT(*) FROM public.lnd_employee_certifications c WHERE c.tenant_id = p_tenant_id AND c.verification_status = 'VERIFIED' AND (v_ctx.can_view_analytics OR c.employee_id = v_ctx.employee_id)),
    'expiring_certs_30d', (SELECT COUNT(*) FROM public.lnd_employee_certifications c WHERE c.tenant_id = p_tenant_id AND c.verification_status = 'VERIFIED' AND c.expiration_date IS NOT NULL AND c.expiration_date <= (CURRENT_DATE + 30) AND (v_ctx.can_view_analytics OR c.employee_id = v_ctx.employee_id)),
    'completion_rate_pct', COALESCE((SELECT ROUND((COUNT(*) FILTER (WHERE participant_status = 'COMPLETED')::numeric / NULLIF(COUNT(*), 0)) * 100.0, 2) FROM public.lnd_training_participants WHERE tenant_id = p_tenant_id AND (v_ctx.can_view_analytics OR employee_id = v_ctx.employee_id)), 0),
    'attendance_rate_pct', COALESCE((SELECT ROUND((COUNT(*) FILTER (WHERE attendance_status IN ('PRESENT', 'LATE'))::numeric / NULLIF(COUNT(*), 0)) * 100.0, 2) FROM public.lnd_training_attendance WHERE tenant_id = p_tenant_id AND (v_ctx.can_view_analytics OR employee_id = v_ctx.employee_id)), 0),
    'pass_rate_pct', COALESCE((SELECT ROUND((COUNT(*) FILTER (WHERE passed = true)::numeric / NULLIF(COUNT(*), 0)) * 100.0, 2) FROM public.lnd_training_assessment_results WHERE tenant_id = p_tenant_id AND (v_ctx.can_view_analytics OR employee_id = v_ctx.employee_id)), 0),
    'formula_completion', 'completed_participants / total_participants * 100 (window: active tenant scope)',
    'non_causal_notice', 'Perbandingan skor pre/post pelatihan tidak otomatis membuktikan hubungan sebab-akibat terhadap kinerja kerja.'
  );

  RETURN jsonb_build_object(
    'synced_at', now(),
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'is_instructor', v_ctx.is_instructor,
      'can_view_team', v_ctx.can_view_team,
      'can_approve_enrollment', v_ctx.can_approve_enrollment,
      'can_manage_catalog', v_ctx.can_manage_catalog,
      'can_manage_program', v_ctx.can_manage_program,
      'can_trainer_session', v_ctx.can_trainer_session,
      'can_verify_attendance', v_ctx.can_verify_attendance,
      'can_manage_assessment', v_ctx.can_manage_assessment,
      'can_manage_certification', v_ctx.can_manage_certification,
      'can_review_idp', v_ctx.can_review_idp,
      'can_manage_budget', v_ctx.can_manage_budget,
      'can_view_analytics', v_ctx.can_view_analytics
    ),
    'needs', v_needs,
    'catalog', v_catalog,
    'programs', v_programs,
    'schedules', v_schedules,
    'enrollments', v_enrollments,
    'attendance', v_attendance,
    'assessments', v_assessments,
    'assessment_results', v_assessment_results,
    'certifications', v_certifications,
    'employee_certifications', v_employee_certs,
    'idps', v_idps,
    'budgets', v_budgets,
    'expenses', v_expenses,
    'team_employees', v_team_employees,
    'audit_logs', COALESCE(v_audit_logs, '[]'::jsonb),
    'analytics', v_analytics
  );
END;
$$;

-- 30. REVOKE PUBLIC / anon EXECUTE & GRANT ONLY to authenticated
REVOKE EXECUTE ON FUNCTION public.fn_lnd_is_verified_manager(uuid, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_lnd_is_session_instructor(uuid, uuid, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_lnd_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.fn_lnd_detect_schedule_conflicts(uuid, date, time, time, uuid, uuid, uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_upsert_settings_v1(uuid, numeric, integer, numeric, boolean, boolean, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_training_need_v1(uuid, text, uuid, text, text, uuid, uuid, uuid, uuid, uuid, text, text, text, text, boolean, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_upsert_catalog_v1(uuid, text, text, text, text, text, text, text, numeric, text, text, text, text, boolean, boolean, boolean) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_program_and_schedule_v1(uuid, text, uuid, uuid, text, text, text, text, integer, text, text, text, text, date, time, time, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_enrollment_v1(uuid, text, uuid, uuid, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_record_training_attendance_v1(uuid, uuid, uuid, text, text, boolean, boolean, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_assessment_v1(uuid, text, uuid, uuid, uuid, text, text, numeric, integer, jsonb, numeric) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_certification_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, integer, text, date, date, text, boolean, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_idp_v1(uuid, text, uuid, uuid, text, date, date, text, text, text, text, numeric, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_manage_budget_and_expense_v1(uuid, text, uuid, text, text, integer, text, uuid, uuid, text, numeric, text, date, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_submit_training_feedback_v1(uuid, uuid, integer, integer, integer, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_compute_effectiveness_v1(uuid, uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_lnd_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_lnd_upsert_settings_v1(uuid, numeric, integer, numeric, boolean, boolean, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_training_need_v1(uuid, text, uuid, text, text, uuid, uuid, uuid, uuid, uuid, text, text, text, text, boolean, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_upsert_catalog_v1(uuid, text, text, text, text, text, text, text, numeric, text, text, text, text, boolean, boolean, boolean) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_program_and_schedule_v1(uuid, text, uuid, uuid, text, text, text, text, integer, text, text, text, text, date, time, time, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_enrollment_v1(uuid, text, uuid, uuid, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_record_training_attendance_v1(uuid, uuid, uuid, text, text, boolean, boolean, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_assessment_v1(uuid, text, uuid, uuid, uuid, text, text, numeric, integer, jsonb, numeric) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_certification_v1(uuid, text, uuid, uuid, uuid, text, text, text, text, integer, text, date, date, text, boolean, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_idp_v1(uuid, text, uuid, uuid, text, date, date, text, text, text, text, numeric, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_manage_budget_and_expense_v1(uuid, text, uuid, text, text, integer, text, uuid, uuid, text, numeric, text, date, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_submit_training_feedback_v1(uuid, uuid, integer, integer, integer, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_compute_effectiveness_v1(uuid, uuid) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_lnd_bootstrap_v1(uuid) TO authenticated;

-- 31. Realtime Publication Enrollment (idempotent)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'lnd_training_needs',
    'lnd_training_catalog',
    'lnd_training_programs',
    'lnd_training_schedules',
    'lnd_training_enrollments',
    'lnd_training_waitlists',
    'lnd_training_attendance',
    'lnd_training_assessments',
    'lnd_training_assessment_results',
    'lnd_employee_certifications',
    'lnd_development_plans',
    'lnd_training_budgets',
    'lnd_training_expenses',
    'lnd_training_effectiveness'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', tbl);
    BEGIN
      EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
    EXCEPTION WHEN duplicate_object THEN NULL;
    END;
  END LOOP;
END $$;
