-- ============================================================================
-- NEXHR PHASE 03J — MIGRATION #64
-- EMPLOYEE ENGAGEMENT & EXPERIENCE ENGINE
--
-- Production invariants:
-- 1. Zero `anon` policies, zero `anon` EXECUTE grants, zero direct mutations.
-- 2. Strict anonymous survey privacy: participation tracking is physically
--    decoupled from response storage (employee_id = NULL, created_by = NULL,
--    submitted_date truncated to date).
-- 3. Default k-anonymity minimum aggregation threshold = 5 respondents
--    (configurable per tenant, min 3) enforced inside analytics RPCs.
-- 4. Standard eNPS = round((promoters - detractors) / valid_nps * 100),
--    never conflated with satisfaction averages or missing responses.
-- 5. Advisory-only risk indicators & non-monetary recognition only.
-- 6. Realtime enrolls ONLY safe non-anonymous tables.
-- ============================================================================

-- 1. Tenant Settings
CREATE TABLE IF NOT EXISTS public.engagement_tenant_settings (
  tenant_id uuid PRIMARY KEY REFERENCES public.tenants(id) ON DELETE RESTRICT,
  min_aggregation_threshold integer NOT NULL DEFAULT 5 CHECK (min_aggregation_threshold >= 3 AND min_aggregation_threshold <= 50),
  allow_confidential_feedback boolean NOT NULL DEFAULT true,
  allow_anonymous_feedback boolean NOT NULL DEFAULT true,
  allow_peer_recognition boolean NOT NULL DEFAULT true,
  allow_manager_recognition boolean NOT NULL DEFAULT true,
  allow_hr_recognition boolean NOT NULL DEFAULT true,
  allow_pulse_question_rotation boolean NOT NULL DEFAULT true,
  engagement_risk_threshold numeric(5,2) NOT NULL DEFAULT 55.00 CHECK (engagement_risk_threshold BETWEEN 0 AND 100),
  enps_risk_threshold integer NOT NULL DEFAULT -10 CHECK (enps_risk_threshold BETWEEN -100 AND 100),
  participation_risk_threshold numeric(5,2) NOT NULL DEFAULT 50.00 CHECK (participation_risk_threshold BETWEEN 0 AND 100),
  no_auto_disciplinary_action boolean NOT NULL DEFAULT true CHECK (no_auto_disciplinary_action = true),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Configurable Engagement Dimensions
CREATE TABLE IF NOT EXISTS public.engagement_dimensions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  description text NOT NULL DEFAULT '',
  weight numeric(5,2) NOT NULL DEFAULT 10.00 CHECK (weight > 0 AND weight <= 100),
  is_active boolean NOT NULL DEFAULT true,
  display_order integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

-- 3. Surveys & Recurring Pulse Configuration
CREATE TABLE IF NOT EXISTS public.engagement_surveys (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  survey_code text NOT NULL,
  title text NOT NULL,
  description text NOT NULL DEFAULT '',
  survey_type text NOT NULL CHECK (survey_type IN (
    'ENGAGEMENT', 'SATISFACTION', 'EXPERIENCE', 'ENPS', 'PULSE', 'CULTURE', 'WORKPLACE', 'CUSTOM'
  )),
  privacy_mode text NOT NULL DEFAULT 'ANONYMOUS' CHECK (privacy_mode IN ('IDENTIFIED', 'CONFIDENTIAL', 'ANONYMOUS')),
  status text NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'SCHEDULED', 'ACTIVE', 'PAUSED', 'CLOSED', 'ARCHIVED')),
  pulse_frequency text NOT NULL DEFAULT 'NONE' CHECK (pulse_frequency IN ('NONE', 'WEEKLY', 'BIWEEKLY', 'MONTHLY', 'QUARTERLY', 'CUSTOM')),
  rotation_enabled boolean NOT NULL DEFAULT false,
  allow_multiple_submissions boolean NOT NULL DEFAULT false,
  cycle_key text NOT NULL DEFAULT 'BASE',
  parent_survey_id uuid NULL REFERENCES public.engagement_surveys(id) ON DELETE SET NULL,
  start_at timestamptz NULL,
  end_at timestamptz NULL,
  is_archived boolean NOT NULL DEFAULT false,
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, survey_code),
  CHECK (end_at IS NULL OR start_at IS NULL OR end_at >= start_at)
);

CREATE INDEX IF NOT EXISTS idx_eng_surveys_tenant_status ON public.engagement_surveys (tenant_id, status, survey_type);

-- 4. Survey Questions (typed incl. NPS 0-10 & conditional)
CREATE TABLE IF NOT EXISTS public.engagement_survey_questions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  survey_id uuid NOT NULL REFERENCES public.engagement_surveys(id) ON DELETE CASCADE,
  dimension_id uuid NULL REFERENCES public.engagement_dimensions(id) ON DELETE SET NULL,
  question_text text NOT NULL,
  question_type text NOT NULL CHECK (question_type IN (
    'SINGLE_CHOICE', 'MULTIPLE_CHOICE', 'RATING_5', 'LIKERT_5',
    'NUMERIC_10', 'YES_NO', 'SHORT_TEXT', 'LONG_TEXT', 'NPS_0_10', 'CONDITIONAL'
  )),
  is_required boolean NOT NULL DEFAULT true,
  is_template boolean NOT NULL DEFAULT false,
  rotation_pool_group text NULL,
  condition_question_id uuid NULL REFERENCES public.engagement_survey_questions(id) ON DELETE SET NULL,
  condition_expected_value text NULL,
  display_order integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_eng_questions_survey ON public.engagement_survey_questions (tenant_id, survey_id, display_order);

-- 5. Survey Question Options
CREATE TABLE IF NOT EXISTS public.engagement_survey_options (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  question_id uuid NOT NULL REFERENCES public.engagement_survey_questions(id) ON DELETE CASCADE,
  label text NOT NULL,
  numeric_value numeric(6,2) NULL,
  display_order integer NOT NULL DEFAULT 0
);

-- 6. Survey Target Audiences
CREATE TABLE IF NOT EXISTS public.engagement_survey_audiences (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  survey_id uuid NOT NULL REFERENCES public.engagement_surveys(id) ON DELETE CASCADE,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE CASCADE,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE CASCADE,
  position_id uuid NULL REFERENCES public.positions(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 7. DECOUPLED Participation Tracker (No FK to responses!)
CREATE TABLE IF NOT EXISTS public.engagement_survey_participation (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  survey_id uuid NOT NULL REFERENCES public.engagement_surveys(id) ON DELETE RESTRICT,
  cycle_key text NOT NULL DEFAULT 'BASE',
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  submitted_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, survey_id, cycle_key, employee_id)
);

CREATE INDEX IF NOT EXISTS idx_eng_part_lookup ON public.engagement_survey_participation (tenant_id, survey_id, cycle_key);

-- 8. Survey Responses (PRIVACY BARRIER: NULL employee_id & NULL created_by for ANONYMOUS)
CREATE TABLE IF NOT EXISTS public.engagement_survey_responses (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  survey_id uuid NOT NULL REFERENCES public.engagement_surveys(id) ON DELETE RESTRICT,
  cycle_key text NOT NULL DEFAULT 'BASE',
  privacy_mode text NOT NULL CHECK (privacy_mode IN ('IDENTIFIED', 'CONFIDENTIAL', 'ANONYMOUS')),
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  created_by uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  org_department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  org_division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  org_branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  is_complete boolean NOT NULL DEFAULT true,
  submitted_date date NOT NULL DEFAULT CURRENT_DATE,
  CHECK (privacy_mode <> 'ANONYMOUS' OR (employee_id IS NULL AND created_by IS NULL))
);

CREATE INDEX IF NOT EXISTS idx_eng_resp_agg ON public.engagement_survey_responses (tenant_id, survey_id, cycle_key, submitted_date);

-- 9. Survey Answers (strictly blocked from direct SELECT on anonymous surveys)
CREATE TABLE IF NOT EXISTS public.engagement_survey_answers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  response_id uuid NOT NULL REFERENCES public.engagement_survey_responses(id) ON DELETE CASCADE,
  question_id uuid NOT NULL REFERENCES public.engagement_survey_questions(id) ON DELETE RESTRICT,
  dimension_id uuid NULL REFERENCES public.engagement_dimensions(id) ON DELETE SET NULL,
  question_type text NOT NULL,
  answer_numeric numeric(6,2) NULL,
  answer_boolean boolean NULL,
  answer_text text NULL,
  answer_choice_ids text[] NULL
);

CREATE INDEX IF NOT EXISTS idx_eng_ans_resp ON public.engagement_survey_answers (tenant_id, response_id, question_id);

-- 10. Employee Feedback (Identified / Confidential / Anonymous)
CREATE TABLE IF NOT EXISTS public.employee_feedback (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category text NOT NULL CHECK (category IN ('GENERAL', 'SUGGESTION', 'IMPROVEMENT', 'WORKPLACE', 'LEADERSHIP')),
  privacy_mode text NOT NULL DEFAULT 'CONFIDENTIAL' CHECK (privacy_mode IN ('IDENTIFIED', 'CONFIDENTIAL', 'ANONYMOUS')),
  employee_id uuid NULL REFERENCES public.employees(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  title text NOT NULL,
  content text NOT NULL,
  status text NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN (
    'SUBMITTED', 'UNDER_REVIEW', 'IN_PROGRESS', 'RESOLVED', 'REJECTED', 'CLOSED'
  )),
  assigned_reviewer_user_id uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  internal_hr_notes text NOT NULL DEFAULT '',
  resolution_note text NOT NULL DEFAULT '',
  created_by uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (privacy_mode <> 'ANONYMOUS' OR (employee_id IS NULL AND created_by IS NULL))
);

CREATE INDEX IF NOT EXISTS idx_emp_feedback_tenant_status ON public.employee_feedback (tenant_id, status, category);

-- 11. Immutable Employee Feedback History
CREATE TABLE IF NOT EXISTS public.employee_feedback_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  feedback_id uuid NOT NULL REFERENCES public.employee_feedback(id) ON DELETE RESTRICT,
  previous_status text NULL,
  new_status text NOT NULL,
  note text NOT NULL DEFAULT '',
  changed_by uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  changed_at timestamptz NOT NULL DEFAULT now()
);

-- 12. Non-Monetary Recognition Categories
CREATE TABLE IF NOT EXISTS public.recognition_categories (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  description text NOT NULL DEFAULT '',
  is_active boolean NOT NULL DEFAULT true,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

-- 13. Non-Monetary Employee Recognition
CREATE TABLE IF NOT EXISTS public.employee_recognition (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  category_id uuid NULL REFERENCES public.recognition_categories(id) ON DELETE SET NULL,
  category_code text NOT NULL DEFAULT 'ACHIEVEMENT',
  giver_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  recipient_employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  source_type text NOT NULL CHECK (source_type IN ('PEER', 'MANAGER', 'HR')),
  visibility text NOT NULL DEFAULT 'PUBLIC' CHECK (visibility IN ('PUBLIC', 'PRIVATE')),
  message text NOT NULL,
  is_monetary boolean NOT NULL DEFAULT false CHECK (is_monetary = false),
  created_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (giver_employee_id <> recipient_employee_id)
);

CREATE INDEX IF NOT EXISTS idx_emp_recognition_tenant ON public.employee_recognition (tenant_id, visibility, created_at DESC);

-- 14. Engagement Score Snapshots (per dimension)
CREATE TABLE IF NOT EXISTS public.engagement_score_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  period_label text NOT NULL,
  dimension_code text NOT NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  respondent_count integer NOT NULL DEFAULT 0,
  score_value numeric(5,2) NULL,
  suppressed boolean NOT NULL DEFAULT false,
  computed_at timestamptz NOT NULL DEFAULT now()
);

-- 15. Engagement & eNPS Analytics Snapshots
CREATE TABLE IF NOT EXISTS public.engagement_analytics_snapshots (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  period_label text NOT NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  respondent_count integer NOT NULL DEFAULT 0,
  participation_rate_pct numeric(5,2) NULL,
  engagement_score numeric(5,2) NULL,
  satisfaction_avg numeric(5,2) NULL,
  enps_score integer NULL CHECK (enps_score IS NULL OR enps_score BETWEEN -100 AND 100),
  promoter_pct numeric(5,2) NULL,
  passive_pct numeric(5,2) NULL,
  detractor_pct numeric(5,2) NULL,
  suppressed boolean NOT NULL DEFAULT false,
  computed_at timestamptz NOT NULL DEFAULT now()
);

-- 16. Advisory Engagement Risk Indicators (No auto disciplinary action)
CREATE TABLE IF NOT EXISTS public.engagement_risk_indicators (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  risk_type text NOT NULL CHECK (risk_type IN (
    'DECLINING_ENGAGEMENT', 'LOW_PARTICIPATION', 'LOW_ENPS',
    'NEGATIVE_FEEDBACK_CLUSTER', 'LOW_RECOGNITION_ACTIVITY'
  )),
  severity text NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH')),
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  title text NOT NULL,
  metric_value numeric(6,2) NOT NULL DEFAULT 0,
  threshold_value numeric(6,2) NOT NULL DEFAULT 0,
  supporting_data jsonb NOT NULL DEFAULT '{}'::jsonb,
  status text NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'FALSE_POSITIVE', 'RESOLVED')),
  auto_action_blocked boolean NOT NULL DEFAULT true CHECK (auto_action_blocked = true),
  reviewed_by uuid NULL REFERENCES auth.users(id) ON DELETE SET NULL,
  review_note text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 17. Immutable History Trigger
CREATE OR REPLACE FUNCTION public.fn_block_engagement_history_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Riwayat umpan balik bersifat imutabel dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_eng_feedback_history_mut ON public.employee_feedback_history;
CREATE TRIGGER trg_block_eng_feedback_history_mut
  BEFORE UPDATE OR DELETE ON public.employee_feedback_history
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_engagement_history_mutation();

-- 18. Caller Authorization Context
CREATE OR REPLACE FUNCTION public.fn_engagement_caller_context(p_tenant_id uuid)
RETURNS TABLE (
  employee_id uuid,
  branch_id uuid,
  department_id uuid,
  division_id uuid,
  can_view_team boolean,
  can_manage_surveys boolean,
  can_manage_feedback boolean,
  can_manage_recognition boolean,
  can_view_analytics boolean,
  can_manage_risks boolean
)
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
  v_branch_id uuid;
  v_dept_id uuid;
  v_div_id uuid;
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
    SELECT e.branch_id, e.department_id, e.division_id
    INTO v_branch_id, v_dept_id, v_div_id
    FROM public.employees e
    WHERE e.tenant_id = p_tenant_id AND e.id = v_emp_id;
  END IF;

  RETURN QUERY SELECT
    v_emp_id, v_branch_id, v_dept_id, v_div_id,
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.team.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.survey.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.feedback.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.recognition.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.analytics.view', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL)),
    (public.rpc_check_tenant_permission_v2(p_tenant_id, 'engagement.risk.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'hr.employee.manage', NULL, NULL, NULL));
END;
$$;

-- 19. Enable RLS on ALL 16 Phase 03J Tables (ZERO anon, ZERO direct mutation)
DO $$
DECLARE
  tbl text;
BEGIN
  FOREACH tbl IN ARRAY ARRAY[
    'engagement_tenant_settings', 'engagement_dimensions', 'engagement_surveys',
    'engagement_survey_questions', 'engagement_survey_options', 'engagement_survey_audiences',
    'engagement_survey_participation', 'engagement_survey_responses', 'engagement_survey_answers',
    'employee_feedback', 'employee_feedback_history', 'recognition_categories',
    'employee_recognition', 'engagement_score_snapshots', 'engagement_analytics_snapshots',
    'engagement_risk_indicators'
  ] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_insert ON public.%I', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_update ON public.%I', tbl, tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I_no_direct_delete ON public.%I', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_insert ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_update ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', tbl, tbl);
    EXECUTE format('CREATE POLICY %I_no_direct_delete ON public.%I FOR DELETE TO authenticated USING (false)', tbl, tbl);
  END LOOP;
END $$;

-- Read policies (strict least privilege)
DROP POLICY IF EXISTS engagement_tenant_settings_read ON public.engagement_tenant_settings;
CREATE POLICY engagement_tenant_settings_read ON public.engagement_tenant_settings FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_engagement_caller_context(engagement_tenant_settings.tenant_id)));

DROP POLICY IF EXISTS engagement_dimensions_read ON public.engagement_dimensions;
CREATE POLICY engagement_dimensions_read ON public.engagement_dimensions FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_engagement_caller_context(engagement_dimensions.tenant_id)));

DROP POLICY IF EXISTS engagement_surveys_read ON public.engagement_surveys;
CREATE POLICY engagement_surveys_read ON public.engagement_surveys FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_surveys.tenant_id) ctx
    WHERE engagement_surveys.status IN ('ACTIVE', 'CLOSED') OR ctx.can_manage_surveys
  ));

DROP POLICY IF EXISTS engagement_survey_questions_read ON public.engagement_survey_questions;
CREATE POLICY engagement_survey_questions_read ON public.engagement_survey_questions FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.engagement_surveys s
    JOIN public.fn_engagement_caller_context(s.tenant_id) ctx ON true
    WHERE s.id = engagement_survey_questions.survey_id
      AND (s.status IN ('ACTIVE', 'CLOSED') OR ctx.can_manage_surveys)
  ));

DROP POLICY IF EXISTS engagement_survey_options_read ON public.engagement_survey_options;
CREATE POLICY engagement_survey_options_read ON public.engagement_survey_options FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_engagement_caller_context(engagement_survey_options.tenant_id)));

DROP POLICY IF EXISTS engagement_survey_audiences_read ON public.engagement_survey_audiences;
CREATE POLICY engagement_survey_audiences_read ON public.engagement_survey_audiences FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_survey_audiences.tenant_id) ctx
    WHERE ctx.can_manage_surveys
  ));

DROP POLICY IF EXISTS engagement_survey_participation_read ON public.engagement_survey_participation;
CREATE POLICY engagement_survey_participation_read ON public.engagement_survey_participation FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_survey_participation.tenant_id) ctx
    WHERE engagement_survey_participation.employee_id = ctx.employee_id OR ctx.can_manage_surveys
  ));

-- Anonymous responses & answers are NEVER directly selectable
DROP POLICY IF EXISTS engagement_survey_responses_deny_anon_direct ON public.engagement_survey_responses;
CREATE POLICY engagement_survey_responses_deny_anon_direct ON public.engagement_survey_responses FOR SELECT TO authenticated
  USING (false);

DROP POLICY IF EXISTS engagement_survey_answers_deny_direct ON public.engagement_survey_answers;
CREATE POLICY engagement_survey_answers_deny_direct ON public.engagement_survey_answers FOR SELECT TO authenticated
  USING (false);

DROP POLICY IF EXISTS employee_feedback_read ON public.employee_feedback;
CREATE POLICY employee_feedback_read ON public.employee_feedback FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(employee_feedback.tenant_id) ctx
    WHERE (employee_feedback.privacy_mode <> 'ANONYMOUS' AND employee_feedback.employee_id = ctx.employee_id)
       OR ctx.can_manage_feedback
  ));

DROP POLICY IF EXISTS employee_feedback_history_read ON public.employee_feedback_history;
CREATE POLICY employee_feedback_history_read ON public.employee_feedback_history FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(employee_feedback_history.tenant_id) ctx
    WHERE ctx.can_manage_feedback
  ));

DROP POLICY IF EXISTS recognition_categories_read ON public.recognition_categories;
CREATE POLICY recognition_categories_read ON public.recognition_categories FOR SELECT TO authenticated
  USING (EXISTS (SELECT 1 FROM public.fn_engagement_caller_context(recognition_categories.tenant_id)));

DROP POLICY IF EXISTS employee_recognition_read ON public.employee_recognition;
CREATE POLICY employee_recognition_read ON public.employee_recognition FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(employee_recognition.tenant_id) ctx
    WHERE employee_recognition.visibility = 'PUBLIC'
       OR employee_recognition.giver_employee_id = ctx.employee_id
       OR employee_recognition.recipient_employee_id = ctx.employee_id
       OR ctx.can_manage_recognition
  ));

DROP POLICY IF EXISTS engagement_score_snapshots_read ON public.engagement_score_snapshots;
CREATE POLICY engagement_score_snapshots_read ON public.engagement_score_snapshots FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_score_snapshots.tenant_id) ctx
    WHERE ctx.can_view_analytics OR ctx.can_view_team
  ));

DROP POLICY IF EXISTS engagement_analytics_snapshots_read ON public.engagement_analytics_snapshots;
CREATE POLICY engagement_analytics_snapshots_read ON public.engagement_analytics_snapshots FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_analytics_snapshots.tenant_id) ctx
    WHERE ctx.can_view_analytics OR ctx.can_view_team
  ));

DROP POLICY IF EXISTS engagement_risk_indicators_read ON public.engagement_risk_indicators;
CREATE POLICY engagement_risk_indicators_read ON public.engagement_risk_indicators FOR SELECT TO authenticated
  USING (EXISTS (
    SELECT 1 FROM public.fn_engagement_caller_context(engagement_risk_indicators.tenant_id) ctx
    WHERE ctx.can_manage_risks
  ));

-- 20. RPC: Tenant Settings
CREATE OR REPLACE FUNCTION public.rpc_engagement_upsert_settings_v1(
  p_tenant_id uuid,
  p_min_aggregation_threshold integer DEFAULT 5,
  p_allow_confidential_feedback boolean DEFAULT true,
  p_allow_anonymous_feedback boolean DEFAULT true,
  p_allow_peer_recognition boolean DEFAULT true,
  p_allow_manager_recognition boolean DEFAULT true,
  p_allow_hr_recognition boolean DEFAULT true,
  p_allow_pulse_rotation boolean DEFAULT true,
  p_engagement_risk_threshold numeric DEFAULT 55,
  p_enps_risk_threshold integer DEFAULT -10,
  p_participation_risk_threshold numeric DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_row public.engagement_tenant_settings%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_surveys THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat mengubah kebijakan engagement tenant.';
  END IF;

  INSERT INTO public.engagement_tenant_settings(
    tenant_id, min_aggregation_threshold, allow_confidential_feedback, allow_anonymous_feedback,
    allow_peer_recognition, allow_manager_recognition, allow_hr_recognition, allow_pulse_question_rotation,
    engagement_risk_threshold, enps_risk_threshold, participation_risk_threshold,
    no_auto_disciplinary_action, updated_by, updated_at
  ) VALUES (
    p_tenant_id, LEAST(GREATEST(COALESCE(p_min_aggregation_threshold, 5), 3), 50),
    COALESCE(p_allow_confidential_feedback, true), COALESCE(p_allow_anonymous_feedback, true),
    COALESCE(p_allow_peer_recognition, true), COALESCE(p_allow_manager_recognition, true),
    COALESCE(p_allow_hr_recognition, true), COALESCE(p_allow_pulse_rotation, true),
    LEAST(GREATEST(COALESCE(p_engagement_risk_threshold, 55), 0), 100),
    LEAST(GREATEST(COALESCE(p_enps_risk_threshold, -10), -100), 100),
    LEAST(GREATEST(COALESCE(p_participation_risk_threshold, 50), 0), 100),
    true, auth.uid(), now()
  )
  ON CONFLICT (tenant_id) DO UPDATE SET
    min_aggregation_threshold = EXCLUDED.min_aggregation_threshold,
    allow_confidential_feedback = EXCLUDED.allow_confidential_feedback,
    allow_anonymous_feedback = EXCLUDED.allow_anonymous_feedback,
    allow_peer_recognition = EXCLUDED.allow_peer_recognition,
    allow_manager_recognition = EXCLUDED.allow_manager_recognition,
    allow_hr_recognition = EXCLUDED.allow_hr_recognition,
    allow_pulse_question_rotation = EXCLUDED.allow_pulse_question_rotation,
    engagement_risk_threshold = EXCLUDED.engagement_risk_threshold,
    enps_risk_threshold = EXCLUDED.enps_risk_threshold,
    participation_risk_threshold = EXCLUDED.participation_risk_threshold,
    no_auto_disciplinary_action = true,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_row;

  RETURN jsonb_build_object('settings', to_jsonb(v_row));
END;
$$;

-- 21. RPC: Survey Management & Idempotent Pulse Lifecycle
CREATE OR REPLACE FUNCTION public.rpc_engagement_manage_survey_v1(
  p_tenant_id uuid,
  p_operation text,
  p_survey_id uuid DEFAULT NULL,
  p_title text DEFAULT '',
  p_description text DEFAULT '',
  p_survey_type text DEFAULT 'ENGAGEMENT',
  p_privacy_mode text DEFAULT 'ANONYMOUS',
  p_pulse_frequency text DEFAULT 'NONE',
  p_rotation_enabled boolean DEFAULT false,
  p_start_at timestamptz DEFAULT NULL,
  p_end_at timestamptz DEFAULT NULL,
  p_cycle_key text DEFAULT NULL,
  p_question_text text DEFAULT '',
  p_question_type text DEFAULT 'LIKERT_5',
  p_dimension_id uuid DEFAULT NULL,
  p_is_required boolean DEFAULT true,
  p_is_template boolean DEFAULT false,
  p_rotation_pool_group text DEFAULT NULL,
  p_options_json jsonb DEFAULT '[]'::jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_survey public.engagement_surveys%ROWTYPE;
  v_new_survey public.engagement_surveys%ROWTYPE;
  v_q_id uuid;
  v_code text;
  v_cycle text;
  v_opt jsonb;
  v_idx integer := 0;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_surveys THEN
    RAISE EXCEPTION 'Akses ditolak mengelola survei engagement.';
  END IF;

  IF v_op = 'CREATE' THEN
    IF trim(COALESCE(p_title, '')) = '' THEN
      RAISE EXCEPTION 'Judul survei wajib diisi.';
    END IF;
    v_code := 'SRV-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.engagement_surveys(
      tenant_id, survey_code, title, description, survey_type, privacy_mode,
      status, pulse_frequency, rotation_enabled, start_at, end_at, cycle_key, created_by
    ) VALUES (
      p_tenant_id, v_code, trim(p_title), COALESCE(p_description, ''),
      upper(trim(p_survey_type)), upper(trim(p_privacy_mode)),
      'DRAFT', upper(trim(p_pulse_frequency)), COALESCE(p_rotation_enabled, false),
      p_start_at, p_end_at, COALESCE(NULLIF(trim(p_cycle_key), ''), 'BASE'), auth.uid()
    ) RETURNING * INTO v_survey;
    RETURN jsonb_build_object('survey', to_jsonb(v_survey));
  END IF;

  SELECT * INTO v_survey FROM public.engagement_surveys WHERE id = p_survey_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Survei tidak ditemukan dalam tenant ini.'; END IF;

  IF v_op = 'ADD_QUESTION' THEN
    IF trim(COALESCE(p_question_text, '')) = '' THEN
      RAISE EXCEPTION 'Teks pertanyaan wajib diisi.';
    END IF;
    IF p_dimension_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.engagement_dimensions WHERE id = p_dimension_id AND tenant_id = p_tenant_id) THEN
      RAISE EXCEPTION 'Dimensi engagement tidak valid.';
    END IF;
    SELECT COALESCE(MAX(display_order), 0) + 1 INTO v_idx FROM public.engagement_survey_questions WHERE survey_id = v_survey.id;
    INSERT INTO public.engagement_survey_questions(
      tenant_id, survey_id, dimension_id, question_text, question_type,
      is_required, is_template, rotation_pool_group, display_order
    ) VALUES (
      p_tenant_id, v_survey.id, p_dimension_id, trim(p_question_text), upper(trim(p_question_type)),
      COALESCE(p_is_required, true), COALESCE(p_is_template, false), NULLIF(trim(COALESCE(p_rotation_pool_group, '')), ''), v_idx
    ) RETURNING id INTO v_q_id;
    IF jsonb_typeof(COALESCE(p_options_json, '[]'::jsonb)) = 'array' THEN
      v_idx := 0;
      FOR v_opt IN SELECT * FROM jsonb_array_elements(COALESCE(p_options_json, '[]'::jsonb)) LOOP
        v_idx := v_idx + 1;
        INSERT INTO public.engagement_survey_options(tenant_id, question_id, label, numeric_value, display_order)
        VALUES (p_tenant_id, v_q_id, COALESCE(v_opt->>'label', v_opt #>> '{}'), NULLIF(v_opt->>'numeric_value', '')::numeric, v_idx);
      END LOOP;
    END IF;
    RETURN jsonb_build_object('question_id', v_q_id);
  ELSIF v_op = 'DUPLICATE' THEN
    v_code := 'SRV-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.engagement_surveys(
      tenant_id, survey_code, title, description, survey_type, privacy_mode,
      status, pulse_frequency, rotation_enabled, parent_survey_id, cycle_key, created_by
    ) VALUES (
      p_tenant_id, v_code, v_survey.title || ' (Salinan)', v_survey.description,
      v_survey.survey_type, v_survey.privacy_mode, 'DRAFT',
      v_survey.pulse_frequency, v_survey.rotation_enabled, v_survey.id, 'BASE', auth.uid()
    ) RETURNING * INTO v_new_survey;
    INSERT INTO public.engagement_survey_questions(
      tenant_id, survey_id, dimension_id, question_text, question_type, is_required, is_template, rotation_pool_group, display_order
    )
    SELECT p_tenant_id, v_new_survey.id, dimension_id, question_text, question_type, is_required, is_template, rotation_pool_group, display_order
    FROM public.engagement_survey_questions WHERE survey_id = v_survey.id ORDER BY display_order;
    RETURN jsonb_build_object('survey', to_jsonb(v_new_survey));
  ELSIF v_op = 'GENERATE_PULSE_CYCLE' THEN
    IF v_survey.pulse_frequency = 'NONE' THEN
      RAISE EXCEPTION 'Survei ini bukan pulse survey berulang.';
    END IF;
    v_cycle := COALESCE(NULLIF(trim(p_cycle_key), ''), to_char(now(), 'IYYY-"W"IW'));
    IF EXISTS (SELECT 1 FROM public.engagement_surveys WHERE tenant_id = p_tenant_id AND parent_survey_id = v_survey.id AND cycle_key = v_cycle) THEN
      SELECT * INTO v_new_survey FROM public.engagement_surveys WHERE tenant_id = p_tenant_id AND parent_survey_id = v_survey.id AND cycle_key = v_cycle LIMIT 1;
      RETURN jsonb_build_object('survey', to_jsonb(v_new_survey), 'idempotent_hit', true);
    END IF;
    v_code := 'PLS-' || substring(replace(gen_random_uuid()::text, '-', ''), 1, 6);
    INSERT INTO public.engagement_surveys(
      tenant_id, survey_code, title, description, survey_type, privacy_mode,
      status, pulse_frequency, rotation_enabled, parent_survey_id, cycle_key, start_at, end_at, created_by
    ) VALUES (
      p_tenant_id, v_code, v_survey.title || ' [' || v_cycle || ']', v_survey.description,
      v_survey.survey_type, v_survey.privacy_mode, 'ACTIVE',
      v_survey.pulse_frequency, v_survey.rotation_enabled, v_survey.id, v_cycle,
      COALESCE(p_start_at, now()), p_end_at, auth.uid()
    ) RETURNING * INTO v_new_survey;
    INSERT INTO public.engagement_survey_questions(
      tenant_id, survey_id, dimension_id, question_text, question_type, is_required, is_template, rotation_pool_group, display_order
    )
    SELECT p_tenant_id, v_new_survey.id, dimension_id, question_text, question_type, is_required, is_template, rotation_pool_group, display_order
    FROM public.engagement_survey_questions
    WHERE survey_id = v_survey.id
      AND (NOT v_survey.rotation_enabled OR rotation_pool_group IS NULL OR rotation_pool_group = v_cycle)
    ORDER BY display_order;
    RETURN jsonb_build_object('survey', to_jsonb(v_new_survey), 'idempotent_hit', false);
  ELSIF v_op IN ('SCHEDULE', 'PUBLISH', 'PAUSE', 'CLOSE', 'ARCHIVE') THEN
    IF v_op = 'PUBLISH' AND v_survey.status NOT IN ('DRAFT', 'SCHEDULED', 'PAUSED') THEN
      RAISE EXCEPTION 'Transisi ke ACTIVE tidak valid dari status %.', v_survey.status;
    ELSIF v_op = 'SCHEDULE' AND v_survey.status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Hanya survei DRAFT yang dapat dijadwalkan.';
    ELSIF v_op = 'PAUSE' AND v_survey.status <> 'ACTIVE' THEN
      RAISE EXCEPTION 'Hanya survei ACTIVE yang dapat dijeda.';
    ELSIF v_op = 'CLOSE' AND v_survey.status NOT IN ('ACTIVE', 'PAUSED') THEN
      RAISE EXCEPTION 'Hanya survei ACTIVE atau PAUSED yang dapat ditutup.';
    ELSIF v_op = 'ARCHIVE' AND v_survey.status NOT IN ('CLOSED', 'DRAFT') THEN
      RAISE EXCEPTION 'Hanya survei CLOSED atau DRAFT yang dapat diarsipkan.';
    END IF;
    UPDATE public.engagement_surveys SET
      status = CASE v_op
        WHEN 'SCHEDULE' THEN 'SCHEDULED'
        WHEN 'PUBLISH' THEN 'ACTIVE'
        WHEN 'PAUSE' THEN 'PAUSED'
        WHEN 'CLOSE' THEN 'CLOSED'
        ELSE 'ARCHIVED' END,
      is_archived = (v_op = 'ARCHIVE'),
      updated_at = now()
    WHERE id = v_survey.id RETURNING * INTO v_survey;
    RETURN jsonb_build_object('survey', to_jsonb(v_survey));
  END IF;

  RAISE EXCEPTION 'Operasi survei % tidak valid.', v_op;
END;
$$;

-- 22. RPC: Atomic Survey Submission (Decoupled Anonymous Storage!)
CREATE OR REPLACE FUNCTION public.rpc_engagement_submit_survey_v1(
  p_tenant_id uuid,
  p_survey_id uuid,
  p_answers jsonb
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_survey public.engagement_surveys%ROWTYPE;
  v_resp_id uuid;
  v_ans jsonb;
  v_q public.engagement_survey_questions%ROWTYPE;
  v_num numeric;
  v_is_anon boolean;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);
  IF v_ctx.employee_id IS NULL THEN
    RAISE EXCEPTION 'Identitas karyawan diperlukan untuk mengisi survei.';
  END IF;

  SELECT * INTO v_survey FROM public.engagement_surveys WHERE id = p_survey_id AND tenant_id = p_tenant_id;
  IF NOT FOUND OR v_survey.status <> 'ACTIVE' THEN
    RAISE EXCEPTION 'Survei tidak ditemukan atau tidak sedang aktif.';
  END IF;
  IF v_survey.end_at IS NOT NULL AND now() > v_survey.end_at THEN
    RAISE EXCEPTION 'Batas waktu survei telah berakhir.';
  END IF;

  IF NOT v_survey.allow_multiple_submissions AND EXISTS (
    SELECT 1 FROM public.engagement_survey_participation
    WHERE tenant_id = p_tenant_id AND survey_id = v_survey.id
      AND cycle_key = v_survey.cycle_key AND employee_id = v_ctx.employee_id
  ) THEN
    RAISE EXCEPTION 'Anda sudah berpartisipasi dalam siklus survei ini.';
  END IF;

  -- Record participation SEPARATELY (never linked by FK to response row!)
  INSERT INTO public.engagement_survey_participation(tenant_id, survey_id, cycle_key, employee_id, submitted_at)
  VALUES (p_tenant_id, v_survey.id, v_survey.cycle_key, v_ctx.employee_id, now())
  ON CONFLICT (tenant_id, survey_id, cycle_key, employee_id) DO NOTHING;

  v_is_anon := (v_survey.privacy_mode = 'ANONYMOUS');

  -- Privacy barrier: ANONYMOUS stores NULL employee_id, NULL created_by, date-only timestamp
  INSERT INTO public.engagement_survey_responses(
    tenant_id, survey_id, cycle_key, privacy_mode, employee_id, created_by,
    org_department_id, org_division_id, org_branch_id, is_complete, submitted_date
  ) VALUES (
    p_tenant_id, v_survey.id, v_survey.cycle_key, v_survey.privacy_mode,
    CASE WHEN v_is_anon THEN NULL ELSE v_ctx.employee_id END,
    CASE WHEN v_is_anon THEN NULL ELSE auth.uid() END,
    v_ctx.department_id, v_ctx.division_id, v_ctx.branch_id, true, CURRENT_DATE
  ) RETURNING id INTO v_resp_id;

  FOR v_ans IN SELECT * FROM jsonb_array_elements(COALESCE(p_answers, '[]'::jsonb)) LOOP
    SELECT * INTO v_q
    FROM public.engagement_survey_questions
    WHERE id = (v_ans->>'question_id')::uuid AND survey_id = v_survey.id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Pertanyaan survei tidak valid.';
    END IF;
    v_num := NULLIF(v_ans->>'answer_numeric', '')::numeric;
    IF v_q.question_type = 'NPS_0_10' AND v_num IS NOT NULL AND (v_num < 0 OR v_num > 10) THEN
      RAISE EXCEPTION 'Skor eNPS harus berada di rentang 0 sampai 10.';
    END IF;
    INSERT INTO public.engagement_survey_answers(
      tenant_id, response_id, question_id, dimension_id, question_type,
      answer_numeric, answer_boolean, answer_text
    ) VALUES (
      p_tenant_id, v_resp_id, v_q.id, v_q.dimension_id, v_q.question_type,
      v_num,
      CASE WHEN v_ans ? 'answer_boolean' AND v_ans->>'answer_boolean' IN ('true', 'false') THEN (v_ans->>'answer_boolean')::boolean ELSE NULL END,
      NULLIF(left(COALESCE(v_ans->>'answer_text', ''), 2000), '')
    );
  END LOOP;

  RETURN jsonb_build_object(
    'status', 'submitted',
    'privacy_mode', v_survey.privacy_mode,
    'anonymity_notice', CASE WHEN v_is_anon
      THEN 'Jawaban anonim disimpan terpisah dari identitas Anda. Hasil kelompok hanya ditampilkan jika memenuhi ambang minimal responden.'
      ELSE 'Partisipasi survei Anda telah tercatat.' END
  );
END;
$$;

-- 23. RPC: Feedback Management & Triage
CREATE OR REPLACE FUNCTION public.rpc_engagement_manage_feedback_v1(
  p_tenant_id uuid,
  p_operation text,
  p_feedback_id uuid DEFAULT NULL,
  p_category text DEFAULT 'GENERAL',
  p_privacy_mode text DEFAULT 'CONFIDENTIAL',
  p_title text DEFAULT '',
  p_content text DEFAULT '',
  p_internal_hr_notes text DEFAULT '',
  p_resolution_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_fb public.employee_feedback%ROWTYPE;
  v_is_anon boolean;
  v_prev text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);

  IF v_op = 'SUBMIT' THEN
    IF trim(COALESCE(p_title, '')) = '' OR trim(COALESCE(p_content, '')) = '' THEN
      RAISE EXCEPTION 'Judul dan isi umpan balik wajib diisi.';
    END IF;
    v_is_anon := (upper(trim(p_privacy_mode)) = 'ANONYMOUS');
    INSERT INTO public.employee_feedback(
      tenant_id, category, privacy_mode, employee_id, department_id,
      title, content, status, created_by
    ) VALUES (
      p_tenant_id, upper(trim(p_category)), upper(trim(p_privacy_mode)),
      CASE WHEN v_is_anon THEN NULL ELSE v_ctx.employee_id END,
      CASE WHEN v_is_anon THEN NULL ELSE v_ctx.department_id END,
      left(trim(p_title), 200), left(trim(p_content), 2000), 'SUBMITTED',
      CASE WHEN v_is_anon THEN NULL ELSE auth.uid() END
    ) RETURNING * INTO v_fb;
    INSERT INTO public.employee_feedback_history(tenant_id, feedback_id, new_status, note, changed_by)
    VALUES (p_tenant_id, v_fb.id, 'SUBMITTED', 'Umpan balik dikirim', CASE WHEN v_is_anon THEN NULL ELSE auth.uid() END);
    RETURN jsonb_build_object('feedback_id', v_fb.id, 'status', v_fb.status, 'privacy_mode', v_fb.privacy_mode);
  END IF;

  IF NOT v_ctx.can_manage_feedback THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat menindaklanjuti umpan balik.';
  END IF;

  SELECT * INTO v_fb FROM public.employee_feedback WHERE id = p_feedback_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Umpan balik tidak ditemukan.'; END IF;
  v_prev := v_fb.status;

  IF v_op IN ('UNDER_REVIEW', 'IN_PROGRESS', 'RESOLVED', 'REJECTED', 'CLOSED') THEN
    UPDATE public.employee_feedback SET
      status = v_op,
      assigned_reviewer_user_id = COALESCE(assigned_reviewer_user_id, auth.uid()),
      internal_hr_notes = CASE WHEN trim(COALESCE(p_internal_hr_notes, '')) <> '' THEN left(p_internal_hr_notes, 2000) ELSE internal_hr_notes END,
      resolution_note = CASE WHEN trim(COALESCE(p_resolution_note, '')) <> '' THEN left(p_resolution_note, 2000) ELSE resolution_note END,
      updated_at = now()
    WHERE id = v_fb.id RETURNING * INTO v_fb;
    INSERT INTO public.employee_feedback_history(tenant_id, feedback_id, previous_status, new_status, note, changed_by)
    VALUES (p_tenant_id, v_fb.id, v_prev, v_fb.status, left(COALESCE(NULLIF(p_resolution_note, ''), v_op), 500), auth.uid());
    RETURN jsonb_build_object('feedback_id', v_fb.id, 'status', v_fb.status);
  END IF;

  RAISE EXCEPTION 'Operasi umpan balik % tidak valid.', v_op;
END;
$$;

-- 24. RPC: Non-Monetary Recognition
CREATE OR REPLACE FUNCTION public.rpc_engagement_manage_recognition_v1(
  p_tenant_id uuid,
  p_operation text,
  p_recipient_employee_id uuid DEFAULT NULL,
  p_category_code text DEFAULT 'ACHIEVEMENT',
  p_source_type text DEFAULT 'PEER',
  p_visibility text DEFAULT 'PUBLIC',
  p_message text DEFAULT '',
  p_category_name text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_cat public.recognition_categories%ROWTYPE;
  v_rec public.employee_recognition%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);

  IF v_op = 'CREATE_CATEGORY' THEN
    IF NOT v_ctx.can_manage_recognition THEN RAISE EXCEPTION 'Hanya HR berwenang yang dapat membuat kategori apresiasi.'; END IF;
    INSERT INTO public.recognition_categories(tenant_id, code, name)
    VALUES (p_tenant_id, upper(trim(p_category_code)), left(trim(p_category_name), 120))
    ON CONFLICT (tenant_id, code) DO UPDATE SET name = EXCLUDED.name, is_active = true
    RETURNING * INTO v_cat;
    RETURN jsonb_build_object('category', to_jsonb(v_cat));
  ELSIF v_op = 'SEND' THEN
    IF v_ctx.employee_id IS NULL THEN RAISE EXCEPTION 'Identitas karyawan diperlukan untuk mengirim apresiasi.'; END IF;
    IF p_recipient_employee_id IS NULL OR p_recipient_employee_id = v_ctx.employee_id THEN
      RAISE EXCEPTION 'Tidak dapat mengirim apresiasi kepada diri sendiri.';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.employees WHERE id = p_recipient_employee_id AND tenant_id = p_tenant_id AND is_active = true) THEN
      RAISE EXCEPTION 'Penerima apresiasi tidak ditemukan dalam tenant ini.';
    END IF;
    IF trim(COALESCE(p_message, '')) = '' THEN RAISE EXCEPTION 'Pesan apresiasi wajib diisi.'; END IF;
    IF upper(trim(p_source_type)) = 'HR' AND NOT v_ctx.can_manage_recognition THEN
      RAISE EXCEPTION 'Hanya HR berwenang yang dapat mengirim apresiasi atas nama HR.';
    END IF;
    SELECT id INTO v_cat.id FROM public.recognition_categories WHERE tenant_id = p_tenant_id AND code = upper(trim(p_category_code)) LIMIT 1;
    INSERT INTO public.employee_recognition(
      tenant_id, category_id, category_code, giver_employee_id, recipient_employee_id,
      source_type, visibility, message, is_monetary, created_by
    ) VALUES (
      p_tenant_id, v_cat.id, upper(trim(p_category_code)), v_ctx.employee_id, p_recipient_employee_id,
      upper(trim(p_source_type)), upper(trim(p_visibility)), left(trim(p_message), 1000), false, auth.uid()
    ) RETURNING * INTO v_rec;
    RETURN jsonb_build_object('recognition', to_jsonb(v_rec));
  END IF;

  RAISE EXCEPTION 'Operasi apresiasi % tidak valid.', v_op;
END;
$$;

-- 25. RPC: Engagement Risk Indicator Review (Advisory Only)
CREATE OR REPLACE FUNCTION public.rpc_engagement_review_risk_v1(
  p_tenant_id uuid,
  p_risk_id uuid,
  p_operation text,
  p_review_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_risk public.engagement_risk_indicators%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);
  IF NOT v_ctx.can_manage_risks THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat meninjau indikator risiko engagement.';
  END IF;
  IF v_op NOT IN ('ACKNOWLEDGED', 'FALSE_POSITIVE', 'RESOLVED') THEN
    RAISE EXCEPTION 'Status tinjauan risiko % tidak valid.', v_op;
  END IF;
  UPDATE public.engagement_risk_indicators SET
    status = v_op,
    reviewed_by = auth.uid(),
    review_note = left(COALESCE(p_review_note, ''), 1000),
    updated_at = now()
  WHERE id = p_risk_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_risk;
  IF NOT FOUND THEN RAISE EXCEPTION 'Indikator risiko tidak ditemukan.'; END IF;
  RETURN jsonb_build_object('risk', to_jsonb(v_risk));
END;
$$;

-- 26. RPC: Filtered Hub Bootstrap with Strict k-Anonymity & Standard eNPS
CREATE OR REPLACE FUNCTION public.rpc_engagement_bootstrap_filtered_v1(
  p_tenant_id uuid,
  p_department_id uuid DEFAULT NULL,
  p_division_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_period_label text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_settings jsonb;
  v_threshold integer := 5;
  v_surveys jsonb;
  v_feedback jsonb;
  v_recognitions jsonb;
  v_categories jsonb;
  v_dimensions jsonb;
  v_risks jsonb;
  v_departments jsonb;
  v_divisions jsonb;
  v_branches jsonb;
  v_employees jsonb;
  v_resp_count integer := 0;
  v_active_emp_count integer := 0;
  v_nps_total integer := 0;
  v_promoters integer := 0;
  v_passives integer := 0;
  v_detractors integer := 0;
  v_sat_avg numeric(5,2) := NULL;
  v_eng_score numeric(5,2) := NULL;
  v_enps integer := NULL;
  v_suppressed boolean := false;
  v_analytics jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_engagement_caller_context(p_tenant_id);

  SELECT to_jsonb(s.*), s.min_aggregation_threshold INTO v_settings, v_threshold
  FROM public.engagement_tenant_settings s WHERE s.tenant_id = p_tenant_id;
  IF v_settings IS NULL THEN
    v_threshold := 5;
    v_settings := jsonb_build_object(
      'min_aggregation_threshold', 5,
      'allow_confidential_feedback', true,
      'allow_anonymous_feedback', true,
      'allow_peer_recognition', true,
      'allow_manager_recognition', true,
      'allow_hr_recognition', true,
      'allow_pulse_question_rotation', true,
      'engagement_risk_threshold', 55,
      'enps_risk_threshold', -10,
      'participation_risk_threshold', 50,
      'no_auto_disciplinary_action', true
    );
  END IF;

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', s.id, 'survey_code', s.survey_code, 'title', s.title, 'description', s.description,
    'survey_type', s.survey_type, 'privacy_mode', s.privacy_mode, 'status', s.status,
    'pulse_frequency', s.pulse_frequency, 'rotation_enabled', s.rotation_enabled,
    'cycle_key', s.cycle_key, 'start_at', s.start_at, 'end_at', s.end_at,
    'has_participated', EXISTS (
      SELECT 1 FROM public.engagement_survey_participation p
      WHERE p.tenant_id = p_tenant_id AND p.survey_id = s.id AND p.cycle_key = s.cycle_key AND p.employee_id = v_ctx.employee_id
    ),
    'participant_count', (
      SELECT COUNT(*)::int FROM public.engagement_survey_participation p
      WHERE p.tenant_id = p_tenant_id AND p.survey_id = s.id AND p.cycle_key = s.cycle_key
    ),
    'questions', COALESCE((
      SELECT jsonb_agg(jsonb_build_object(
        'id', q.id, 'question_text', q.question_text, 'question_type', q.question_type,
        'is_required', q.is_required, 'dimension_id', q.dimension_id, 'display_order', q.display_order,
        'options', COALESCE((SELECT jsonb_agg(jsonb_build_object('id', o.id, 'label', o.label, 'numeric_value', o.numeric_value) ORDER BY o.display_order) FROM public.engagement_survey_options o WHERE o.question_id = q.id), '[]'::jsonb)
      ) ORDER BY q.display_order)
      FROM public.engagement_survey_questions q WHERE q.survey_id = s.id
    ), '[]'::jsonb)
  ) ORDER BY s.updated_at DESC), '[]'::jsonb) INTO v_surveys
  FROM public.engagement_surveys s
  WHERE s.tenant_id = p_tenant_id
    AND (s.status IN ('ACTIVE', 'CLOSED') OR v_ctx.can_manage_surveys);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', f.id, 'category', f.category, 'privacy_mode', f.privacy_mode,
    'title', f.title, 'content', f.content, 'status', f.status,
    'resolution_note', f.resolution_note,
    'internal_hr_notes', CASE WHEN v_ctx.can_manage_feedback THEN f.internal_hr_notes ELSE '' END,
    'employee_name', CASE WHEN f.privacy_mode = 'ANONYMOUS' THEN 'Anonim' ELSE COALESCE(e.full_name, '-') END,
    'created_at', f.created_at
  ) ORDER BY f.updated_at DESC), '[]'::jsonb) INTO v_feedback
  FROM public.employee_feedback f
  LEFT JOIN public.employees e ON e.id = f.employee_id AND f.privacy_mode <> 'ANONYMOUS'
  WHERE f.tenant_id = p_tenant_id
    AND ((f.privacy_mode <> 'ANONYMOUS' AND f.employee_id = v_ctx.employee_id) OR v_ctx.can_manage_feedback)
    AND (p_department_id IS NULL OR f.department_id = p_department_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', r.id, 'category_code', r.category_code, 'source_type', r.source_type,
    'visibility', r.visibility, 'message', r.message,
    'giver_name', g.full_name, 'recipient_name', rec.full_name,
    'giver_employee_id', r.giver_employee_id, 'recipient_employee_id', r.recipient_employee_id,
    'created_at', r.created_at
  ) ORDER BY r.created_at DESC), '[]'::jsonb) INTO v_recognitions
  FROM public.employee_recognition r
  JOIN public.employees g ON g.id = r.giver_employee_id
  JOIN public.employees rec ON rec.id = r.recipient_employee_id
  WHERE r.tenant_id = p_tenant_id
    AND (r.visibility = 'PUBLIC' OR r.giver_employee_id = v_ctx.employee_id OR r.recipient_employee_id = v_ctx.employee_id OR v_ctx.can_manage_recognition)
    AND (p_department_id IS NULL OR rec.department_id = p_department_id);

  SELECT COALESCE(jsonb_agg(to_jsonb(c.*) ORDER BY c.name), '[]'::jsonb) INTO v_categories
  FROM public.recognition_categories c WHERE c.tenant_id = p_tenant_id AND c.is_active = true;

  SELECT COALESCE(jsonb_agg(to_jsonb(d.*) ORDER BY d.display_order), '[]'::jsonb) INTO v_dimensions
  FROM public.engagement_dimensions d WHERE d.tenant_id = p_tenant_id AND d.is_active = true;

  IF v_ctx.can_manage_risks THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(rk.*) ORDER BY rk.created_at DESC), '[]'::jsonb) INTO v_risks
    FROM public.engagement_risk_indicators rk
    WHERE rk.tenant_id = p_tenant_id AND (p_department_id IS NULL OR rk.department_id = p_department_id);
  ELSE
    v_risks := '[]'::jsonb;
  END IF;

  -- Aggregate Engagement, Satisfaction & Standard eNPS with k-anonymity enforcement
  SELECT COUNT(*)::int INTO v_resp_count
  FROM public.engagement_survey_responses resp
  WHERE resp.tenant_id = p_tenant_id AND resp.is_complete = true
    AND (p_department_id IS NULL OR resp.org_department_id = p_department_id)
    AND (p_division_id IS NULL OR resp.org_division_id = p_division_id)
    AND (p_branch_id IS NULL OR resp.org_branch_id = p_branch_id)
    AND (NULLIF(trim(COALESCE(p_period_label, '')), '') IS NULL OR resp.cycle_key = trim(p_period_label));

  SELECT COUNT(*)::int INTO v_active_emp_count
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (p_department_id IS NULL OR e.department_id = p_department_id)
    AND (p_division_id IS NULL OR e.division_id = p_division_id)
    AND (p_branch_id IS NULL OR e.branch_id = p_branch_id);

  v_suppressed := (v_resp_count > 0 AND v_resp_count < v_threshold);

  IF NOT v_suppressed AND v_resp_count >= v_threshold THEN
    SELECT
      COUNT(*) FILTER (WHERE a.question_type = 'NPS_0_10' AND a.answer_numeric BETWEEN 0 AND 10)::int,
      COUNT(*) FILTER (WHERE a.question_type = 'NPS_0_10' AND a.answer_numeric BETWEEN 9 AND 10)::int,
      COUNT(*) FILTER (WHERE a.question_type = 'NPS_0_10' AND a.answer_numeric BETWEEN 7 AND 8)::int,
      COUNT(*) FILTER (WHERE a.question_type = 'NPS_0_10' AND a.answer_numeric BETWEEN 0 AND 6)::int,
      ROUND(AVG(CASE WHEN a.question_type IN ('LIKERT_5', 'RATING_5') AND a.answer_numeric BETWEEN 1 AND 5 THEN a.answer_numeric * 20.0 END)::numeric, 2),
      ROUND(AVG(CASE WHEN a.question_type IN ('LIKERT_5', 'RATING_5') AND a.answer_numeric BETWEEN 1 AND 5 THEN a.answer_numeric * 20.0
                     WHEN a.question_type = 'NUMERIC_10' AND a.answer_numeric BETWEEN 0 AND 10 THEN a.answer_numeric * 10.0 END)::numeric, 2)
    INTO v_nps_total, v_promoters, v_passives, v_detractors, v_sat_avg, v_eng_score
    FROM public.engagement_survey_answers a
    JOIN public.engagement_survey_responses resp ON resp.id = a.response_id
    WHERE resp.tenant_id = p_tenant_id AND resp.is_complete = true
      AND (p_department_id IS NULL OR resp.org_department_id = p_department_id)
      AND (p_division_id IS NULL OR resp.org_division_id = p_division_id)
      AND (p_branch_id IS NULL OR resp.org_branch_id = p_branch_id)
      AND (NULLIF(trim(COALESCE(p_period_label, '')), '') IS NULL OR resp.cycle_key = trim(p_period_label));

    IF v_nps_total > 0 THEN
      v_enps := ROUND(((v_promoters::numeric - v_detractors::numeric) / v_nps_total::numeric) * 100.0)::int;
    END IF;
  END IF;

  v_analytics := jsonb_build_object(
    'data_kind', 'ACTUAL_LIVE',
    'respondent_count', v_resp_count,
    'active_employee_count', v_active_emp_count,
    'participation_rate_pct', CASE WHEN v_active_emp_count > 0 THEN ROUND((LEAST(v_resp_count, v_active_emp_count)::numeric / v_active_emp_count::numeric) * 100.0, 2) ELSE 0 END,
    'min_aggregation_threshold', v_threshold,
    'suppressed', v_suppressed,
    'engagement_score', v_eng_score,
    'satisfaction_avg', v_sat_avg,
    'enps_score', v_enps,
    'enps_respondent_count', CASE WHEN v_suppressed THEN 0 ELSE v_nps_total END,
    'promoter_pct', CASE WHEN NOT v_suppressed AND v_nps_total > 0 THEN ROUND((v_promoters::numeric / v_nps_total::numeric) * 100.0, 2) ELSE NULL END,
    'passive_pct', CASE WHEN NOT v_suppressed AND v_nps_total > 0 THEN ROUND((v_passives::numeric / v_nps_total::numeric) * 100.0, 2) ELSE NULL END,
    'detractor_pct', CASE WHEN NOT v_suppressed AND v_nps_total > 0 THEN ROUND((v_detractors::numeric / v_nps_total::numeric) * 100.0, 2) ELSE NULL END,
    'privacy_notice', CASE WHEN v_suppressed
      THEN 'Hasil kelompok disembunyikan karena jumlah responden (' || v_resp_count || ') di bawah ambang privasi minimal (' || v_threshold || ').'
      ELSE 'Skor eNPS dihitung terpisah dari rata-rata kepuasan hanya dari jawaban valid 0–10. Jawaban kosong tidak dianggap negatif.' END
  );

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', d.id, 'name', d.name) ORDER BY d.name), '[]'::jsonb)
  INTO v_departments FROM public.departments d WHERE d.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', dv.id, 'name', dv.name) ORDER BY dv.name), '[]'::jsonb)
  INTO v_divisions FROM public.divisions dv WHERE dv.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', b.id, 'name', b.name) ORDER BY b.name), '[]'::jsonb)
  INTO v_branches FROM public.branches b WHERE b.tenant_id = p_tenant_id;
  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'full_name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
  INTO v_employees FROM public.employees e WHERE e.tenant_id = p_tenant_id AND e.is_active = true;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'settings', v_settings,
    'permissions', jsonb_build_object(
      'can_view_team', v_ctx.can_view_team,
      'can_manage_surveys', v_ctx.can_manage_surveys,
      'can_manage_feedback', v_ctx.can_manage_feedback,
      'can_manage_recognition', v_ctx.can_manage_recognition,
      'can_view_analytics', v_ctx.can_view_analytics,
      'can_manage_risks', v_ctx.can_manage_risks
    ),
    'surveys', v_surveys,
    'feedback_items', v_feedback,
    'recognitions', v_recognitions,
    'recognition_categories', v_categories,
    'dimensions', v_dimensions,
    'risk_indicators', v_risks,
    'departments', v_departments,
    'divisions', v_divisions,
    'branches', v_branches,
    'employees', v_employees,
    'analytics', v_analytics
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_engagement_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb LANGUAGE sql SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$ SELECT public.rpc_engagement_bootstrap_filtered_v1(p_tenant_id, NULL, NULL, NULL, NULL); $$;

-- 27. Least-privilege EXECUTE grants (ZERO anon / PUBLIC)
REVOKE EXECUTE ON FUNCTION public.fn_engagement_caller_context(uuid) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_upsert_settings_v1(uuid, integer, boolean, boolean, boolean, boolean, boolean, boolean, numeric, integer, numeric) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_manage_survey_v1(uuid, text, uuid, text, text, text, text, text, boolean, timestamptz, timestamptz, text, text, text, uuid, boolean, boolean, text, jsonb) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_submit_survey_v1(uuid, uuid, jsonb) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_manage_feedback_v1(uuid, text, uuid, text, text, text, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_manage_recognition_v1(uuid, text, uuid, text, text, text, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_review_risk_v1(uuid, uuid, text, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_bootstrap_filtered_v1(uuid, uuid, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_engagement_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_engagement_upsert_settings_v1(uuid, integer, boolean, boolean, boolean, boolean, boolean, boolean, numeric, integer, numeric) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_manage_survey_v1(uuid, text, uuid, text, text, text, text, text, boolean, timestamptz, timestamptz, text, text, text, uuid, boolean, boolean, text, jsonb) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_submit_survey_v1(uuid, uuid, jsonb) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_manage_feedback_v1(uuid, text, uuid, text, text, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_manage_recognition_v1(uuid, text, uuid, text, text, text, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_review_risk_v1(uuid, uuid, text, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_bootstrap_filtered_v1(uuid, uuid, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_engagement_bootstrap_v1(uuid) TO authenticated;

-- 28. Safe Realtime Publication (ONLY non-anonymous tables!)
DO $$
DECLARE
  tbl text;
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    FOREACH tbl IN ARRAY ARRAY[
      'engagement_surveys',
      'employee_feedback',
      'employee_recognition',
      'engagement_risk_indicators',
      'recognition_categories'
    ] LOOP
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = tbl
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', tbl);
      END IF;
    END LOOP;
  END IF;
END $$;
