-- NEXHR PHASE UI-03 — MANAGER / DEPARTMENT HEAD, PERFORMANCE, WORKFORCE INTELLIGENCE & REQUISITIONS
-- Reuses UI-01E leave tables, UI-01F inbox/profile tables, and UI-02 RBAC/approval/attendance/audit tables.
-- Status: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. SEED GRANULAR MANAGER PBAC PERMISSIONS (idempotent into existing permissions table)
-- =========================================================================

INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('department.view', 'department', 'Lihat ringkasan departemen sesuai scope', FALSE),
  ('department.manage', 'department', 'Kelola struktur departemen (non-aktif default)', TRUE),
  ('department.members.view', 'department', 'Lihat anggota departemen tanpa PII sensitif', FALSE),
  ('department.structure.view', 'department', 'Lihat hierarki dan posisi kosong departemen', FALSE),
  ('workforce.view', 'workforce', 'Lihat ringkasan tenaga kerja departemen', FALSE),
  ('workforce.planning.view', 'workforce', 'Lihat rencana kebutuhan tenaga kerja', FALSE),
  ('workforce.planning.manage', 'workforce', 'Ajukan perubahan workforce plan', TRUE),
  ('workforce.forecast.view', 'workforce', 'Lihat proyeksi kebutuhan tenaga kerja', FALSE),
  ('performance.view', 'performance', 'Lihat ringkasan kinerja departemen', FALSE),
  ('performance.goal.view', 'performance', 'Lihat KPI & OKR departemen', FALSE),
  ('performance.goal.manage', 'performance', 'Buat dan perbarui target departemen', FALSE),
  ('performance.review.view', 'performance', 'Lihat evaluasi kinerja dalam scope', TRUE),
  ('performance.review.manage', 'performance', 'Isi penilaian evaluasi kinerja dalam scope', TRUE),
  ('analytics.view', 'analytics', 'Lihat laporan analitik non-finansial departemen', FALSE),
  ('analytics.export', 'analytics', 'Ekspor laporan departemen di server', TRUE),
  ('attendance.department.view', 'attendance', 'Lihat agregasi kehadiran departemen', FALSE),
  ('leave.department.view', 'leave', 'Lihat agregasi cuti departemen', FALSE),
  ('overtime.department.view', 'overtime', 'Lihat agregasi lembur departemen', FALSE),
  ('recruitment.requisition.view', 'recruitment', 'Lihat status headcount requisition', FALSE),
  ('recruitment.requisition.create', 'recruitment', 'Ajukan kebutuhan tenaga kerja baru', FALSE),
  ('recruitment.requisition.approve', 'recruitment', 'Setujui requisition sesuai tahap workflow', TRUE),
  ('budget.department.view', 'budget', 'Lihat estimasi anggaran posisi (non-aktif default)', TRUE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. DEPARTMENT ORGANIZATION TABLES
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.departments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  parent_department_id UUID REFERENCES public.departments(id) ON DELETE SET NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  head_employee_id UUID,
  effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  effective_to DATE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.positions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  grade_level TEXT,
  is_vacant BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.department_memberships (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  employee_id UUID NOT NULL,
  position_id UUID REFERENCES public.positions(id) ON DELETE SET NULL,
  team_id UUID,
  branch_id UUID,
  manager_employee_id UUID,
  is_direct_report BOOLEAN NOT NULL DEFAULT FALSE,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  effective_to DATE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, department_id, employee_id, effective_from)
);
CREATE INDEX IF NOT EXISTS idx_dept_memberships_lookup ON public.department_memberships(tenant_id, department_id, is_active);

-- Helper: strict department scope check
CREATE OR REPLACE FUNCTION public.has_department_scope(p_tenant_id UUID, p_department_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.memberships m
    JOIN public.membership_scopes ms
      ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
    WHERE m.tenant_id = p_tenant_id
      AND m.user_id = auth.uid()
      AND m.is_active = TRUE
      AND ms.scope_type = 'DEPARTMENT'
      AND ms.scope_ref_id = p_department_id
  );
$$;

-- =========================================================================
-- 3. PERFORMANCE: KPI, OKR, GOALS, REVIEW CYCLES & REVIEWS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.kpi_definitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  scope_level TEXT NOT NULL CHECK (scope_level IN ('DEPARTMENT', 'TEAM', 'INDIVIDUAL')),
  name TEXT NOT NULL,
  definition TEXT NOT NULL,
  unit TEXT NOT NULL,
  target_value NUMERIC(12,2) NOT NULL CHECK (target_value > 0),
  actual_value NUMERIC(12,2),
  period_label TEXT NOT NULL,
  owner_employee_id UUID,
  is_data_integrated BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.goals (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  parent_goal_id UUID REFERENCES public.goals(id) ON DELETE SET NULL,
  alignment_level TEXT NOT NULL CHECK (alignment_level IN ('COMPANY', 'DEPARTMENT', 'TEAM', 'INDIVIDUAL')),
  title TEXT NOT NULL,
  owner_employee_id UUID NOT NULL,
  period_label TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('ON_TRACK', 'AT_RISK', 'BEHIND', 'ACHIEVED', 'NOT_AVAILABLE')) DEFAULT 'ON_TRACK',
  indicator_note TEXT NOT NULL DEFAULT '',
  is_source_integrated BOOLEAN NOT NULL DEFAULT FALSE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.key_results (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  goal_id UUID NOT NULL REFERENCES public.goals(id) ON DELETE CASCADE,
  title TEXT NOT NULL,
  owner_employee_id UUID NOT NULL,
  target_value NUMERIC(12,2) NOT NULL CHECK (target_value > 0),
  current_value NUMERIC(12,2) NOT NULL DEFAULT 0 CHECK (current_value >= 0),
  unit TEXT NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.review_cycles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  name TEXT NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.performance_reviews (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  review_cycle_id UUID NOT NULL REFERENCES public.review_cycles(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL,
  reviewer_employee_id UUID NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('NOT_STARTED', 'SELF_ASSESSMENT', 'MANAGER_REVIEW', 'PENDING_CALIBRATION', 'COMPLETED')) DEFAULT 'NOT_STARTED',
  self_assessment_note TEXT,
  manager_assessment_note TEXT,
  feedback_summary TEXT,
  goal_achievement_percent NUMERIC(5,2),
  is_confidential BOOLEAN NOT NULL DEFAULT TRUE,
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, review_cycle_id, employee_id)
);

-- =========================================================================
-- 4. WORKFORCE PLANNING & HEADCOUNT REQUISITIONS
-- =========================================================================

CREATE TABLE IF NOT EXISTS public.workforce_plans (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  period_label TEXT NOT NULL,
  planned_headcount INT NOT NULL CHECK (planned_headcount >= 0),
  projected_attrition INT NOT NULL DEFAULT 0 CHECK (projected_attrition >= 0),
  approved_in_pipeline INT NOT NULL DEFAULT 0 CHECK (approved_in_pipeline >= 0),
  capacity_note TEXT NOT NULL DEFAULT '',
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, department_id, period_label)
);

CREATE TABLE IF NOT EXISTS public.headcount_requisitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  department_id UUID NOT NULL REFERENCES public.departments(id) ON DELETE CASCADE,
  position_title TEXT NOT NULL,
  requested_count INT NOT NULL CHECK (requested_count BETWEEN 1 AND 50),
  justification TEXT NOT NULL,
  priority TEXT NOT NULL CHECK (priority IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')) DEFAULT 'MEDIUM',
  target_fulfillment_date DATE NOT NULL,
  estimated_monthly_budget_idr BIGINT CHECK (estimated_monthly_budget_idr IS NULL OR estimated_monthly_budget_idr >= 0),
  status TEXT NOT NULL CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'APPROVED', 'IN_RECRUITMENT', 'FULFILLED', 'REJECTED')) DEFAULT 'PENDING_APPROVAL',
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_requisitions_dept_status ON public.headcount_requisitions(tenant_id, department_id, status);

-- =========================================================================
-- 5. ATOMIC RPC FOR GOAL UPDATE (ENFORCES AUDIT TRAIL)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.rpc_update_key_result_progress(
  p_key_result_id UUID,
  p_new_value NUMERIC,
  p_note TEXT DEFAULT ''
)
RETURNS public.key_results
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_kr public.key_results%ROWTYPE;
  v_dept_id UUID;
BEGIN
  SELECT kr.* INTO v_kr
  FROM public.key_results kr
  WHERE kr.id = p_key_result_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Key result not found';
  END IF;

  SELECT g.department_id INTO v_dept_id
  FROM public.goals g
  WHERE g.id = v_kr.goal_id AND g.tenant_id = v_kr.tenant_id;

  IF NOT public.has_tenant_permission(v_kr.tenant_id, 'performance.goal.manage')
     OR NOT public.has_department_scope(v_kr.tenant_id, v_dept_id) THEN
    RAISE EXCEPTION 'Unauthorized goal update';
  END IF;

  UPDATE public.key_results
  SET current_value = GREATEST(0, LEAST(p_new_value, target_value)),
      updated_at = now()
  WHERE id = v_kr.id
  RETURNING * INTO v_kr;

  INSERT INTO public.audit_logs (tenant_id, actor_user_id, action, entity_type, entity_id, metadata)
  VALUES (
    v_kr.tenant_id,
    auth.uid(),
    'KEY_RESULT_UPDATED',
    'key_results',
    v_kr.id,
    jsonb_build_object('new_value', v_kr.current_value, 'note', p_note)
  );

  RETURN v_kr;
END;
$$;

-- =========================================================================
-- 6. STRICT ROW LEVEL SECURITY (TENANT + DEPARTMENT SCOPE + WITH CHECK)
-- =========================================================================

ALTER TABLE public.departments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.positions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.department_memberships ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.kpi_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.goals ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.key_results ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.review_cycles ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.performance_reviews ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workforce_plans ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.headcount_requisitions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS departments_select_scoped ON public.departments;
CREATE POLICY departments_select_scoped ON public.departments
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'department.view')
    AND public.has_department_scope(tenant_id, id)
  );

DROP POLICY IF EXISTS positions_select_scoped ON public.positions;
CREATE POLICY positions_select_scoped ON public.positions
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'department.structure.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS dept_memberships_select_scoped ON public.department_memberships;
CREATE POLICY dept_memberships_select_scoped ON public.department_memberships
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'department.members.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS kpi_select_scoped ON public.kpi_definitions;
CREATE POLICY kpi_select_scoped ON public.kpi_definitions
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'performance.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS goals_select_scoped ON public.goals;
CREATE POLICY goals_select_scoped ON public.goals
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'performance.goal.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS goals_insert_scoped ON public.goals;
CREATE POLICY goals_insert_scoped ON public.goals
  FOR INSERT TO authenticated
  WITH CHECK (
    public.has_tenant_permission(tenant_id, 'performance.goal.manage')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS key_results_select_scoped ON public.key_results;
CREATE POLICY key_results_select_scoped ON public.key_results
  FOR SELECT TO authenticated USING (
    EXISTS (
      SELECT 1 FROM public.goals g
      WHERE g.id = key_results.goal_id
        AND g.tenant_id = key_results.tenant_id
        AND public.has_tenant_permission(g.tenant_id, 'performance.goal.view')
        AND public.has_department_scope(g.tenant_id, g.department_id)
    )
  );

DROP POLICY IF EXISTS review_cycles_select_tenant ON public.review_cycles;
CREATE POLICY review_cycles_select_tenant ON public.review_cycles
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'performance.review.view')
  );

DROP POLICY IF EXISTS reviews_select_scoped ON public.performance_reviews;
CREATE POLICY reviews_select_scoped ON public.performance_reviews
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'performance.review.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS reviews_update_manager ON public.performance_reviews;
CREATE POLICY reviews_update_manager ON public.performance_reviews
  FOR UPDATE TO authenticated
  USING (
    public.has_tenant_permission(tenant_id, 'performance.review.manage')
    AND public.has_department_scope(tenant_id, department_id)
  )
  WITH CHECK (
    public.has_tenant_permission(tenant_id, 'performance.review.manage')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS workforce_plans_select_scoped ON public.workforce_plans;
CREATE POLICY workforce_plans_select_scoped ON public.workforce_plans
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'workforce.planning.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS requisitions_select_scoped ON public.headcount_requisitions;
CREATE POLICY requisitions_select_scoped ON public.headcount_requisitions
  FOR SELECT TO authenticated USING (
    public.has_tenant_permission(tenant_id, 'recruitment.requisition.view')
    AND public.has_department_scope(tenant_id, department_id)
  );

DROP POLICY IF EXISTS requisitions_insert_scoped ON public.headcount_requisitions;
CREATE POLICY requisitions_insert_scoped ON public.headcount_requisitions
  FOR INSERT TO authenticated
  WITH CHECK (
    created_by_user_id = auth.uid()
    AND public.has_tenant_permission(tenant_id, 'recruitment.requisition.create')
    AND public.has_department_scope(tenant_id, department_id)
  );

-- =========================================================================
-- 7. NON-INDIVIDUALIZED AGGREGATED DEPARTMENT VIEW (SECURITY INVOKER)
-- =========================================================================

CREATE OR REPLACE VIEW public.v_department_workforce_summary
WITH (security_invoker = true) AS
SELECT
  dm.tenant_id,
  dm.department_id,
  COUNT(*) AS total_headcount,
  COUNT(*) FILTER (WHERE dm.is_active) AS active_employees,
  COUNT(DISTINCT dm.team_id) AS team_count,
  COUNT(DISTINCT dm.branch_id) AS branch_count
FROM public.department_memberships dm
GROUP BY dm.tenant_id, dm.department_id;
