-- ============================================================================
-- NEXHR PHASE 03I — MIGRATION #63
-- INTERNAL MOBILITY PREFERENCES, HIRING MANAGER REVIEW WORKFLOW,
-- & FILTERED ANALYTICS CONSISTENCY HARDENING
--
-- Additive, idempotent, zero-anon, strict tenant isolation, advisory-only.
-- Preserves all Phase 00–03I (#1–#62) baselines without destructive changes.
-- ============================================================================

-- 1. Employee Internal Mobility Preferences (Career Interests)
CREATE TABLE IF NOT EXISTS public.internal_mobility_preferences (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  preferred_department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  preferred_division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL,
  preferred_branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  preferred_position_id uuid NULL REFERENCES public.positions(id) ON DELETE SET NULL,
  preferred_track text NOT NULL DEFAULT 'SPECIALIST'
    CHECK (preferred_track IN ('VERTICAL', 'HORIZONTAL', 'SPECIALIST', 'MANAGERIAL', 'LEADERSHIP', 'CROSS_FUNCTIONAL')),
  is_open_to_mobility boolean NOT NULL DEFAULT true,
  career_notes text NOT NULL DEFAULT '',
  updated_by uuid NOT NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, employee_id)
);

CREATE INDEX IF NOT EXISTS idx_mobility_prefs_tenant_emp
  ON public.internal_mobility_preferences (tenant_id, employee_id);
CREATE INDEX IF NOT EXISTS idx_mobility_prefs_tenant_dept
  ON public.internal_mobility_preferences (tenant_id, preferred_department_id);

-- 2. Extend internal_mobility_opportunities with optional division_id for org filtering
ALTER TABLE public.internal_mobility_opportunities
  ADD COLUMN IF NOT EXISTS division_id uuid NULL REFERENCES public.divisions(id) ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_mobility_opps_org_filters
  ON public.internal_mobility_opportunities (tenant_id, status, department_id, division_id, branch_id, position_id);

-- 3. Extend internal_mobility_applications status check constraint for full lifecycle
DO $$
DECLARE
  v_con record;
BEGIN
  FOR v_con IN
    SELECT con.conname
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
    WHERE nsp.nspname = 'public'
      AND rel.relname = 'internal_mobility_applications'
      AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) LIKE '%status%'
  LOOP
    EXECUTE format('ALTER TABLE public.internal_mobility_applications DROP CONSTRAINT IF EXISTS %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE public.internal_mobility_applications
  ADD CONSTRAINT chk_internal_mobility_applications_status
  CHECK (status IN (
    'DRAFT',
    'SUBMITTED',
    'UNDER_REVIEW',
    'ELIGIBLE_SCREENED',
    'SHORTLISTED',
    'INTERVIEW',
    'ASSESSMENT_IN_PROGRESS',
    'MANAGER_APPROVED',
    'HR_APPROVED',
    'SELECTED',
    'APPROVED',
    'REJECTED',
    'WITHDRAWN',
    'COMPLETED',
    'CANCELLED'
  ));

-- 4. Strict Row Level Security on internal_mobility_preferences (ZERO anon, ZERO direct mutation)
ALTER TABLE public.internal_mobility_preferences ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS internal_mobility_preferences_no_direct_insert ON public.internal_mobility_preferences;
DROP POLICY IF EXISTS internal_mobility_preferences_no_direct_update ON public.internal_mobility_preferences;
DROP POLICY IF EXISTS internal_mobility_preferences_no_direct_delete ON public.internal_mobility_preferences;
DROP POLICY IF EXISTS internal_mobility_preferences_owner_or_hr_select ON public.internal_mobility_preferences;

CREATE POLICY internal_mobility_preferences_no_direct_insert
  ON public.internal_mobility_preferences FOR INSERT TO authenticated WITH CHECK (false);
CREATE POLICY internal_mobility_preferences_no_direct_update
  ON public.internal_mobility_preferences FOR UPDATE TO authenticated USING (false) WITH CHECK (false);
CREATE POLICY internal_mobility_preferences_no_direct_delete
  ON public.internal_mobility_preferences FOR DELETE TO authenticated USING (false);

CREATE POLICY internal_mobility_preferences_owner_or_hr_select
  ON public.internal_mobility_preferences FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1
      FROM public.fn_career_caller_context(internal_mobility_preferences.tenant_id) ctx
      WHERE internal_mobility_preferences.employee_id = ctx.employee_id
         OR ctx.can_manage_mobility
    )
  );

-- 5. RPC: Upsert Employee Career Interests / Mobility Preferences
CREATE OR REPLACE FUNCTION public.rpc_career_manage_mobility_preferences_v1(
  p_tenant_id uuid,
  p_preferred_department_id uuid DEFAULT NULL,
  p_preferred_division_id uuid DEFAULT NULL,
  p_preferred_branch_id uuid DEFAULT NULL,
  p_preferred_position_id uuid DEFAULT NULL,
  p_preferred_track text DEFAULT 'SPECIALIST',
  p_is_open_to_mobility boolean DEFAULT true,
  p_career_notes text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_ctx record;
  v_track text := upper(trim(COALESCE(p_preferred_track, 'SPECIALIST')));
  v_pref public.internal_mobility_preferences%ROWTYPE;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);
  IF v_ctx.employee_id IS NULL THEN
    RAISE EXCEPTION 'Identitas karyawan diperlukan untuk menyimpan minat karier.';
  END IF;

  IF v_track NOT IN ('VERTICAL', 'HORIZONTAL', 'SPECIALIST', 'MANAGERIAL', 'LEADERSHIP', 'CROSS_FUNCTIONAL') THEN
    RAISE EXCEPTION 'Jalur karier pilihan % tidak valid.', v_track;
  END IF;

  IF p_preferred_department_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.departments WHERE id = p_preferred_department_id AND tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Departemen pilihan tidak ditemukan dalam tenant ini.';
  END IF;

  IF p_preferred_division_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.divisions WHERE id = p_preferred_division_id AND tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Divisi pilihan tidak ditemukan dalam tenant ini.';
  END IF;

  IF p_preferred_branch_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.branches WHERE id = p_preferred_branch_id AND tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Cabang pilihan tidak ditemukan dalam tenant ini.';
  END IF;

  IF p_preferred_position_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.positions WHERE id = p_preferred_position_id AND tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Posisi pilihan tidak ditemukan dalam tenant ini.';
  END IF;

  INSERT INTO public.internal_mobility_preferences(
    tenant_id, employee_id, preferred_department_id, preferred_division_id,
    preferred_branch_id, preferred_position_id, preferred_track,
    is_open_to_mobility, career_notes, updated_by, updated_at
  ) VALUES (
    p_tenant_id, v_ctx.employee_id, p_preferred_department_id, p_preferred_division_id,
    p_preferred_branch_id, p_preferred_position_id, v_track,
    COALESCE(p_is_open_to_mobility, true), left(COALESCE(p_career_notes, ''), 1000), auth.uid(), now()
  )
  ON CONFLICT (tenant_id, employee_id) DO UPDATE SET
    preferred_department_id = EXCLUDED.preferred_department_id,
    preferred_division_id = EXCLUDED.preferred_division_id,
    preferred_branch_id = EXCLUDED.preferred_branch_id,
    preferred_position_id = EXCLUDED.preferred_position_id,
    preferred_track = EXCLUDED.preferred_track,
    is_open_to_mobility = EXCLUDED.is_open_to_mobility,
    career_notes = EXCLUDED.career_notes,
    updated_by = auth.uid(),
    updated_at = now()
  RETURNING * INTO v_pref;

  INSERT INTO public.career_audit_logs(tenant_id, entity_type, entity_id, action_type, actor_user_id, reason, new_value)
  VALUES (
    p_tenant_id, 'internal_mobility_preferences', v_pref.id, 'UPSERT_PREFERENCES',
    auth.uid(), 'Karyawan memperbarui minat karier internal', to_jsonb(v_pref)
  );

  RETURN jsonb_build_object('preference', to_jsonb(v_pref));
END;
$$;

-- 6. RPC: Hiring Manager & HR Mobility Application Review / Stage Transitions
--    Strictly advisory: never mutates employees.position_id or department_id directly.
CREATE OR REPLACE FUNCTION public.rpc_career_review_mobility_v1(
  p_tenant_id uuid,
  p_application_id uuid,
  p_operation text,
  p_screening_score numeric DEFAULT NULL,
  p_conflict_verified_clear boolean DEFAULT true,
  p_assessor_notes text DEFAULT '',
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
  v_op text := upper(trim(COALESCE(p_operation, '')));
  v_app public.internal_mobility_applications%ROWTYPE;
  v_opp public.internal_mobility_opportunities%ROWTYPE;
  v_is_receiving_mgr boolean := false;
  v_is_current_mgr boolean := false;
  v_prev text;
  v_next text;
  v_stage text;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  SELECT * INTO v_app
  FROM public.internal_mobility_applications
  WHERE id = p_application_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Aplikasi mobilitas internal tidak ditemukan.';
  END IF;

  IF v_app.employee_id = v_ctx.employee_id THEN
    RAISE EXCEPTION 'Anti-self-approval: pelamar tidak dapat mengevaluasi atau menyetujui lamarannya sendiri.';
  END IF;

  IF v_app.status IN ('WITHDRAWN', 'COMPLETED', 'CANCELLED') THEN
    RAISE EXCEPTION 'Lamaran mobilitas dengan status akhir % tidak dapat diubah lagi.', v_app.status;
  END IF;

  IF v_app.opportunity_id IS NOT NULL THEN
    SELECT * INTO v_opp
    FROM public.internal_mobility_opportunities
    WHERE id = v_app.opportunity_id AND tenant_id = p_tenant_id;
    IF v_opp.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL
       AND v_opp.department_id = v_ctx.department_id AND v_ctx.can_view_team THEN
      v_is_receiving_mgr := true;
    END IF;
  END IF;

  v_is_current_mgr := public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, v_app.employee_id);

  IF NOT v_ctx.can_manage_mobility AND NOT v_is_current_mgr AND NOT v_is_receiving_mgr THEN
    RAISE EXCEPTION 'Akses ditolak mengevaluasi lamaran mobilitas internal ini.';
  END IF;

  IF p_screening_score IS NOT NULL AND (p_screening_score < 0 OR p_screening_score > 100) THEN
    RAISE EXCEPTION 'Skor evaluasi harus berada di rentang 0 sampai 100.';
  END IF;

  v_prev := v_app.status;
  v_next := CASE v_op
    WHEN 'UNDER_REVIEW' THEN 'UNDER_REVIEW'
    WHEN 'SHORTLIST' THEN 'SHORTLISTED'
    WHEN 'INTERVIEW' THEN 'INTERVIEW'
    WHEN 'ASSESS_APPLICATION' THEN 'ASSESSMENT_IN_PROGRESS'
    WHEN 'APPROVE_MANAGER' THEN 'MANAGER_APPROVED'
    WHEN 'APPROVE_HR' THEN 'HR_APPROVED'
    WHEN 'COMPLETE' THEN 'COMPLETED'
    WHEN 'REJECT' THEN 'REJECTED'
    ELSE NULL
  END;

  IF v_next IS NULL THEN
    RAISE EXCEPTION 'Operasi evaluasi mobilitas % tidak valid.', v_op;
  END IF;

  IF v_op IN ('APPROVE_HR', 'COMPLETE') AND NOT v_ctx.can_manage_mobility THEN
    RAISE EXCEPTION 'Hanya HR berwenang yang dapat melakukan %.', v_op;
  END IF;

  IF v_op = 'APPROVE_HR' AND COALESCE(p_conflict_verified_clear, true) = false THEN
    RAISE EXCEPTION 'Konflik kepentingan harus diselesaikan sebelum persetujuan HR.';
  END IF;

  IF p_screening_score IS NOT NULL OR trim(COALESCE(p_assessor_notes, '')) <> '' THEN
    INSERT INTO public.internal_mobility_assessments(
      tenant_id, application_id, screening_score, conflict_verified_clear, assessor_notes, assessed_by, assessed_at
    ) VALUES (
      p_tenant_id, v_app.id, COALESCE(p_screening_score, 0),
      COALESCE(p_conflict_verified_clear, true), left(COALESCE(p_assessor_notes, ''), 1500), auth.uid(), now()
    );
  END IF;

  UPDATE public.internal_mobility_applications SET
    status = v_next,
    has_conflict_of_interest = NOT COALESCE(p_conflict_verified_clear, true),
    conflict_note = CASE WHEN NOT COALESCE(p_conflict_verified_clear, true) THEN left(COALESCE(p_reason, p_assessor_notes, 'Potensi konflik kepentingan'), 500) ELSE conflict_note END,
    effective_date = CASE WHEN v_ctx.can_manage_mobility THEN COALESCE(p_effective_date, effective_date) ELSE effective_date END,
    updated_at = now()
  WHERE id = v_app.id
  RETURNING * INTO v_app;

  v_stage := CASE
    WHEN v_ctx.can_manage_mobility THEN 'HR'
    WHEN v_is_receiving_mgr THEN 'RECEIVING_MANAGER'
    ELSE 'CURRENT_MANAGER'
  END;

  IF v_op IN ('APPROVE_MANAGER', 'APPROVE_HR', 'REJECT', 'COMPLETE') THEN
    INSERT INTO public.internal_mobility_approvals(
      tenant_id, application_id, approver_stage, decision, reason, effective_date, approved_by
    ) VALUES (
      p_tenant_id, v_app.id, v_stage,
      CASE WHEN v_op = 'REJECT' THEN 'REJECTED' ELSE 'APPROVED' END,
      left(COALESCE(p_reason, v_op), 500), p_effective_date, auth.uid()
    );
  END IF;

  INSERT INTO public.internal_mobility_history(
    tenant_id, application_id, previous_status, new_status, reason, changed_by
  ) VALUES (
    p_tenant_id, v_app.id, v_prev, v_app.status,
    left(COALESCE(p_reason, p_assessor_notes, v_op), 500), auth.uid()
  );

  INSERT INTO public.career_audit_logs(
    tenant_id, entity_type, entity_id, action_type, actor_user_id, reason, previous_value, new_value
  ) VALUES (
    p_tenant_id, 'internal_mobility_applications', v_app.id, v_op, auth.uid(),
    left(COALESCE(p_reason, v_op), 500),
    jsonb_build_object('status', v_prev),
    jsonb_build_object('status', v_app.status, 'stage', v_stage, 'score', p_screening_score, 'conflict_clear', p_conflict_verified_clear)
  );

  RETURN jsonb_build_object('application', to_jsonb(v_app));
END;
$$;

-- 7. RPC: Filtered Bootstrap & Consistent Server-Side Analytics
CREATE OR REPLACE FUNCTION public.rpc_career_bootstrap_filtered_v1(
  p_tenant_id uuid,
  p_department_id uuid DEFAULT NULL,
  p_division_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_position_id uuid DEFAULT NULL,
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
  v_paths jsonb;
  v_progressions jsonb;
  v_readiness jsonb;
  v_opportunities jsonb;
  v_applications jsonb;
  v_preferences jsonb;
  v_talent_pools jsonb;
  v_talent_members jsonb;
  v_critical_positions jsonb;
  v_succession_plans jsonb;
  v_succession_candidates jsonb;
  v_dev_actions jsonb;
  v_positions jsonb;
  v_employees jsonb;
  v_departments jsonb;
  v_divisions jsonb;
  v_branches jsonb;
  v_audit_logs jsonb;
  v_analytics jsonb;
  v_crit_total integer := 0;
  v_crit_covered integer := 0;
  v_crit_without_succ integer := 0;
  v_readiness_dist jsonb := '{}'::jsonb;
  v_track_dist jsonb := '{}'::jsonb;
  v_mobility_dist jsonb := '{}'::jsonb;
  v_talent_dist jsonb := '{}'::jsonb;
  v_succ_readiness_dist jsonb := '{}'::jsonb;
BEGIN
  SELECT * INTO v_ctx FROM public.fn_career_caller_context(p_tenant_id);

  IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Filter departemen tidak valid untuk tenant ini.';
  END IF;
  IF p_division_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.divisions WHERE id = p_division_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Filter divisi tidak valid untuk tenant ini.';
  END IF;
  IF p_branch_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.branches WHERE id = p_branch_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Filter cabang tidak valid untuk tenant ini.';
  END IF;
  IF p_position_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.positions WHERE id = p_position_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Filter posisi tidak valid untuk tenant ini.';
  END IF;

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
  WHERE cp.tenant_id = p_tenant_id
    AND (cp.status = 'ACTIVE' OR v_ctx.can_manage_path)
    AND (p_department_id IS NULL OR cp.department_id = p_department_id);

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
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, pr.employee_id))
    AND (p_department_id IS NULL OR emp.department_id = p_department_id)
    AND (p_division_id IS NULL OR emp.division_id = p_division_id)
    AND (p_branch_id IS NULL OR emp.branch_id = p_branch_id)
    AND (p_position_id IS NULL OR pr.target_position_id = p_position_id OR emp.position_id = p_position_id);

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
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, a.employee_id))
    AND (p_department_id IS NULL OR emp.department_id = p_department_id)
    AND (p_division_id IS NULL OR emp.division_id = p_division_id)
    AND (p_branch_id IS NULL OR emp.branch_id = p_branch_id)
    AND (p_position_id IS NULL OR a.target_position_id = p_position_id OR emp.position_id = p_position_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', op.id, 'opportunity_code', op.opportunity_code, 'title', op.title,
    'mobility_type', op.mobility_type, 'department_id', op.department_id,
    'department_name', COALESCE(d.name, '-'), 'position_id', op.position_id,
    'position_title', COALESCE(pos.title, pos.name, '-'),
    'min_tenure_months', op.min_tenure_months, 'status', op.status,
    'description', COALESCE(op.description, ''),
    'requirements_summary', COALESCE(op.requirements_summary, ''),
    'closing_date', op.closing_date
  ) ORDER BY op.updated_at DESC), '[]'::jsonb) INTO v_opportunities
  FROM public.internal_mobility_opportunities op
  LEFT JOIN public.departments d ON d.id = op.department_id
  LEFT JOIN public.positions pos ON pos.id = op.position_id
  WHERE op.tenant_id = p_tenant_id
    AND (op.status = 'OPEN' OR v_ctx.can_manage_mobility)
    AND (p_department_id IS NULL OR op.department_id = p_department_id)
    AND (p_division_id IS NULL OR op.division_id = p_division_id)
    AND (p_branch_id IS NULL OR op.branch_id = p_branch_id)
    AND (p_position_id IS NULL OR op.position_id = p_position_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', app.id, 'opportunity_id', app.opportunity_id, 'opportunity_title', COALESCE(op.title, 'Permintaan Mobilitas'),
    'employee_id', app.employee_id, 'employee_name', emp.full_name,
    'is_eligible', app.is_eligible, 'eligibility_note', app.eligibility_note,
    'status', app.status, 'cover_note', app.cover_note,
    'has_conflict_of_interest', CASE WHEN (
      app.employee_id <> v_ctx.employee_id AND (
        v_ctx.can_manage_mobility
        OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
        OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
      )
    ) THEN app.has_conflict_of_interest ELSE false END,
    'latest_screening_score', CASE WHEN (
      app.employee_id <> v_ctx.employee_id AND (
        v_ctx.can_manage_mobility
        OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
        OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
      )
    ) THEN latest_ass.screening_score ELSE NULL END,
    'latest_assessor_notes', CASE WHEN (
      app.employee_id <> v_ctx.employee_id AND (
        v_ctx.can_manage_mobility
        OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
        OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
      )
    ) THEN COALESCE(latest_ass.assessor_notes, '') ELSE '' END,
    'conflict_verified_clear', CASE WHEN (
      app.employee_id <> v_ctx.employee_id AND (
        v_ctx.can_manage_mobility
        OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
        OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
      )
    ) THEN COALESCE(latest_ass.conflict_verified_clear, NOT app.has_conflict_of_interest) ELSE true END,
    'can_review', (
      app.employee_id <> v_ctx.employee_id AND (
        v_ctx.can_manage_mobility
        OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
        OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
      )
    )
  ) ORDER BY app.updated_at DESC), '[]'::jsonb) INTO v_applications
  FROM public.internal_mobility_applications app
  JOIN public.employees emp ON emp.id = app.employee_id
  LEFT JOIN public.internal_mobility_opportunities op ON op.id = app.opportunity_id
  LEFT JOIN LATERAL (
    SELECT ima.screening_score, ima.assessor_notes, ima.conflict_verified_clear
    FROM public.internal_mobility_assessments ima
    WHERE ima.application_id = app.id AND ima.tenant_id = p_tenant_id
    ORDER BY ima.assessed_at DESC LIMIT 1
  ) latest_ass ON true
  WHERE app.tenant_id = p_tenant_id
    AND (
      app.employee_id = v_ctx.employee_id
      OR v_ctx.can_manage_mobility
      OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, app.employee_id)
      OR (op.department_id IS NOT NULL AND v_ctx.department_id IS NOT NULL AND op.department_id = v_ctx.department_id AND v_ctx.can_view_team)
    )
    AND (p_department_id IS NULL OR emp.department_id = p_department_id OR op.department_id = p_department_id)
    AND (p_branch_id IS NULL OR emp.branch_id = p_branch_id OR op.branch_id = p_branch_id)
    AND (p_position_id IS NULL OR op.position_id = p_position_id);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', mp.id, 'employee_id', mp.employee_id, 'employee_name', emp.full_name,
    'preferred_department_id', mp.preferred_department_id,
    'preferred_department_name', COALESCE(d.name, '-'),
    'preferred_division_id', mp.preferred_division_id,
    'preferred_branch_id', mp.preferred_branch_id,
    'preferred_position_id', mp.preferred_position_id,
    'preferred_position_title', COALESCE(pos.title, pos.name, '-'),
    'preferred_track', mp.preferred_track,
    'is_open_to_mobility', mp.is_open_to_mobility,
    'career_notes', mp.career_notes,
    'updated_at', mp.updated_at
  ) ORDER BY mp.updated_at DESC), '[]'::jsonb) INTO v_preferences
  FROM public.internal_mobility_preferences mp
  JOIN public.employees emp ON emp.id = mp.employee_id
  LEFT JOIN public.departments d ON d.id = mp.preferred_department_id
  LEFT JOIN public.positions pos ON pos.id = mp.preferred_position_id
  WHERE mp.tenant_id = p_tenant_id
    AND (mp.employee_id = v_ctx.employee_id OR v_ctx.can_manage_mobility);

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
    WHERE tm.tenant_id = p_tenant_id
      AND (p_department_id IS NULL OR emp.department_id = p_department_id)
      AND (p_division_id IS NULL OR emp.division_id = p_division_id)
      AND (p_branch_id IS NULL OR emp.branch_id = p_branch_id)
      AND (p_position_id IS NULL OR emp.position_id = p_position_id);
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
    WHERE cp.tenant_id = p_tenant_id
      AND (p_department_id IS NULL OR cp.department_id = p_department_id)
      AND (p_position_id IS NULL OR cp.position_id = p_position_id);
  ELSE
    v_critical_positions := '[]'::jsonb;
  END IF;

  IF v_ctx.can_view_succession THEN
    SELECT COALESCE(jsonb_agg(to_jsonb(sp.*) ORDER BY sp.updated_at DESC), '[]'::jsonb) INTO v_succession_plans
    FROM public.succession_plans sp
    WHERE sp.tenant_id = p_tenant_id
      AND (p_period_label IS NULL OR trim(p_period_label) = '' OR sp.horizon_label = trim(p_period_label));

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
    JOIN public.succession_plans sp ON sp.id = pp.succession_plan_id
    JOIN public.positions pos ON pos.id = pp.position_id
    JOIN public.employees emp ON emp.id = sc.candidate_employee_id
    WHERE sc.tenant_id = p_tenant_id
      AND (p_department_id IS NULL OR pos.department_id = p_department_id OR emp.department_id = p_department_id)
      AND (p_position_id IS NULL OR pp.position_id = p_position_id)
      AND (p_period_label IS NULL OR trim(p_period_label) = '' OR sp.horizon_label = trim(p_period_label));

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

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', d.id, 'name', d.name) ORDER BY d.name), '[]'::jsonb)
  INTO v_departments FROM public.departments d WHERE d.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', dv.id, 'name', dv.name) ORDER BY dv.name), '[]'::jsonb)
  INTO v_divisions FROM public.divisions dv WHERE dv.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', b.id, 'name', b.name) ORDER BY b.name), '[]'::jsonb)
  INTO v_branches FROM public.branches b WHERE b.tenant_id = p_tenant_id;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', e.id, 'full_name', e.full_name) ORDER BY e.full_name), '[]'::jsonb)
  INTO v_employees FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.is_active = true
    AND (v_ctx.can_manage_talent OR v_ctx.can_manage_succession OR v_ctx.can_approve_progression
         OR v_ctx.can_manage_mobility OR v_ctx.can_view_team
         OR public.fn_career_is_verified_manager(p_tenant_id, v_ctx.employee_id, e.id));

  SELECT COALESCE(jsonb_agg(to_jsonb(al.*) ORDER BY al.created_at DESC), '[]'::jsonb) INTO v_audit_logs
  FROM (SELECT * FROM public.career_audit_logs WHERE tenant_id = p_tenant_id ORDER BY created_at DESC LIMIT 20) al
  WHERE v_ctx.can_view_analytics OR v_ctx.can_manage_succession;

  -- Server-derived distributions consistent with the visible filtered arrays
  SELECT COALESCE(jsonb_object_agg(k, cnt), '{}'::jsonb) INTO v_readiness_dist
  FROM (
    SELECT elem->>'readiness_band' AS k, COUNT(*)::int AS cnt
    FROM jsonb_array_elements(v_readiness) elem
    GROUP BY elem->>'readiness_band'
  ) r;

  SELECT COALESCE(jsonb_object_agg(k, cnt), '{}'::jsonb) INTO v_track_dist
  FROM (
    SELECT elem->>'category' AS k, COUNT(*)::int AS cnt
    FROM jsonb_array_elements(v_paths) elem
    GROUP BY elem->>'category'
  ) t;

  SELECT COALESCE(jsonb_object_agg(k, cnt), '{}'::jsonb) INTO v_mobility_dist
  FROM (
    SELECT elem->>'status' AS k, COUNT(*)::int AS cnt
    FROM jsonb_array_elements(v_applications) elem
    GROUP BY elem->>'status'
  ) m;

  IF v_ctx.can_view_talent THEN
    SELECT COALESCE(jsonb_object_agg(k, cnt), '{}'::jsonb) INTO v_talent_dist
    FROM (
      SELECT elem->>'pool_category' AS k, COUNT(*)::int AS cnt
      FROM jsonb_array_elements(v_talent_members) elem
      GROUP BY elem->>'pool_category'
    ) tp;
  END IF;

  IF v_ctx.can_view_analytics OR v_ctx.can_view_succession THEN
    SELECT COUNT(*)::int INTO v_crit_total
    FROM jsonb_array_elements(v_critical_positions) cp
    WHERE cp->>'status' = 'APPROVED';

    SELECT COUNT(*)::int INTO v_crit_covered
    FROM jsonb_array_elements(v_critical_positions) cp
    WHERE cp->>'status' = 'APPROVED'
      AND EXISTS (
        SELECT 1 FROM jsonb_array_elements(v_succession_candidates) sc
        WHERE sc->>'position_id' = cp->>'position_id'
          AND sc->>'nomination_status' IN ('APPROVED', 'PENDING_APPROVAL', 'NOMINATED')
      );
    v_crit_without_succ := GREATEST(0, v_crit_total - v_crit_covered);
  END IF;

  IF v_ctx.can_view_succession THEN
    SELECT COALESCE(jsonb_object_agg(k, cnt), '{}'::jsonb) INTO v_succ_readiness_dist
    FROM (
      SELECT elem->>'readiness_level_code' AS k, COUNT(*)::int AS cnt
      FROM jsonb_array_elements(v_succession_candidates) elem
      GROUP BY elem->>'readiness_level_code'
    ) sr;
  END IF;

  v_analytics := jsonb_build_object(
    'data_kind', 'ACTUAL_LIVE',
    'active_career_paths', jsonb_array_length(v_paths),
    'active_progressions', jsonb_array_length(v_progressions),
    'open_opportunities', jsonb_array_length(v_opportunities),
    'critical_positions_total', v_crit_total,
    'critical_positions_covered', v_crit_covered,
    'critical_positions_without_successors', v_crit_without_succ,
    'succession_coverage_pct', CASE WHEN v_crit_total > 0 THEN ROUND((v_crit_covered::numeric / v_crit_total) * 100.0, 2) ELSE 0 END,
    'perf_03g_linked_count', (SELECT COUNT(*)::int FROM jsonb_array_elements(v_readiness) r WHERE COALESCE((r->>'perf_03g_verified')::boolean, false) = true),
    'lnd_03h_linked_count', (SELECT COUNT(*)::int FROM jsonb_array_elements(v_dev_actions) d WHERE d->>'lnd_integration_status' = 'LINKED_03H'),
    'readiness_distribution', v_readiness_dist,
    'career_track_distribution', v_track_dist,
    'mobility_status_distribution', v_mobility_dist,
    'talent_pool_distribution', v_talent_dist,
    'successor_readiness_distribution', v_succ_readiness_dist,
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
    'mobility_preferences', v_preferences,
    'talent_pools', v_talent_pools,
    'talent_members', v_talent_members,
    'critical_positions', v_critical_positions,
    'succession_plans', v_succession_plans,
    'succession_candidates', v_succession_candidates,
    'succession_dev_actions', v_dev_actions,
    'positions', v_positions,
    'departments', v_departments,
    'divisions', v_divisions,
    'branches', v_branches,
    'team_employees', v_employees,
    'audit_logs', COALESCE(v_audit_logs, '[]'::jsonb),
    'analytics', v_analytics
  );
END;
$$;

-- Keep legacy 1-arg RPC delegating cleanly to filtered RPC (zero breaking change)
CREATE OR REPLACE FUNCTION public.rpc_career_bootstrap_v1(p_tenant_id uuid)
RETURNS jsonb
LANGUAGE sql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
  SELECT public.rpc_career_bootstrap_filtered_v1(p_tenant_id, NULL, NULL, NULL, NULL, NULL);
$$;

-- 8. Least-privilege EXECUTE grants (ZERO anon / PUBLIC)
REVOKE EXECUTE ON FUNCTION public.rpc_career_manage_mobility_preferences_v1(uuid, uuid, uuid, uuid, uuid, text, boolean, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_review_mobility_v1(uuid, uuid, text, numeric, boolean, text, date, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_bootstrap_filtered_v1(uuid, uuid, uuid, uuid, uuid, text) FROM PUBLIC, anon;
REVOKE EXECUTE ON FUNCTION public.rpc_career_bootstrap_v1(uuid) FROM PUBLIC, anon;

GRANT EXECUTE ON FUNCTION public.rpc_career_manage_mobility_preferences_v1(uuid, uuid, uuid, uuid, uuid, text, boolean, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_review_mobility_v1(uuid, uuid, text, numeric, boolean, text, date, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_bootstrap_filtered_v1(uuid, uuid, uuid, uuid, uuid, text) TO authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_career_bootstrap_v1(uuid) TO authenticated;

-- 9. Realtime Publication Enrollment (idempotent)
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    IF NOT EXISTS (
      SELECT 1 FROM pg_publication_tables
      WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = 'internal_mobility_preferences'
    ) THEN
      ALTER PUBLICATION supabase_realtime ADD TABLE public.internal_mobility_preferences;
    END IF;
  END IF;
END $$;
