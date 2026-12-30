-- NEXHR PHASE 09B — PAYROLL EXPLAINABILITY ENGINE
-- Reuses existing UI-05 tables: payroll_periods, payroll_runs, payroll_run_items, payroll_calculation_details,
-- payroll_exceptions, payroll_corrections, salary_components, bpjs_rule_versions, tax_rule_versions, thr_records,
-- and Phase 09A table: regulatory_sources.
-- Adds ONLY missing Phase 09B explainability, versioning, snapshot, simulation, variance, and explanation cache tables.
-- Status: Draft SQL — NOT yet executed against live Supabase (BLOCKED: live credentials unavailable).

CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- =========================================================================
-- 1. SEED GRANULAR PAYROLL EXPLAINABILITY PERMISSIONS
-- =========================================================================

INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('payroll.explain.own', 'payroll', 'Lihat penjelasan slip gaji milik sendiri', FALSE),
  ('payroll.trace.view_all', 'payroll', 'Lihat jejak kalkulasi seluruh karyawan dalam tenant', TRUE),
  ('payroll.trace.export', 'payroll', 'Ekspor laporan jejak kalkulasi payroll', TRUE),
  ('payroll.simulation.run', 'payroll', 'Jalankan simulasi payroll terisolasi non-produksi', TRUE),
  ('payroll.variance.view', 'payroll', 'Lihat analisis variance payroll rinci', TRUE),
  ('payroll.variance.view_aggregate', 'payroll', 'Lihat ringkasan variance biaya tenaga kerja agregat', TRUE),
  ('payroll.rule_version.view', 'payroll', 'Lihat versi aturan dan referensi regulasi payroll', FALSE),
  ('payroll.rule_version.manage', 'payroll', 'Ajukan versi baru komponen/aturan payroll', TRUE),
  ('payroll.ai_explain.request', 'payroll', 'Minta penjelasan awal berbasis trace via AI backend', TRUE)
ON CONFLICT (code) DO NOTHING;

-- =========================================================================
-- 2. PHASE 09B TABLES (REUSING EXISTING UI-05 & PHASE 09A ENTITIES)
-- =========================================================================

-- Versioned component definitions with explicit tax/BPJS treatment & regulatory references
CREATE TABLE IF NOT EXISTS public.payroll_component_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  salary_component_id UUID REFERENCES public.salary_components(id) ON DELETE RESTRICT,
  component_code TEXT NOT NULL,
  version_label TEXT NOT NULL,
  formula_id TEXT NOT NULL,
  formula_version TEXT NOT NULL,
  calculation_basis TEXT NOT NULL,
  is_taxable BOOLEAN NOT NULL DEFAULT TRUE,
  tax_treatment_label TEXT NOT NULL,
  included_in_bpjs_kes BOOLEAN NOT NULL DEFAULT FALSE,
  included_in_bpjs_tk BOOLEAN NOT NULL DEFAULT FALSE,
  bpjs_treatment_label TEXT NOT NULL,
  regulatory_source_id UUID REFERENCES public.regulatory_sources(id) ON DELETE SET NULL,
  company_policy_ref TEXT,
  effective_date DATE NOT NULL,
  end_date DATE,
  is_verified_for_production BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, component_code, version_label)
);

-- Immutable input snapshots proving exact reproducibility of historical payroll runs
CREATE TABLE IF NOT EXISTS public.payroll_input_snapshots (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  engine_version TEXT NOT NULL,
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  input_payload JSONB NOT NULL,
  snapshot_sha256 TEXT NOT NULL,
  idempotency_key TEXT NOT NULL,
  is_finalized_immutable BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key),
  UNIQUE (tenant_id, run_id, employee_id)
);

-- Explicit immutable linkage between payroll runs and active rule versions / Phase 09A regulations
CREATE TABLE IF NOT EXISTS public.payroll_rule_references (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE RESTRICT,
  rule_domain TEXT NOT NULL CHECK (rule_domain IN ('WAGE','PPH21_TER','PPH21_PASAL17','BPJS_KES','BPJS_TK','OVERTIME','THR','PRORATION','UNPAID_LEAVE','COMPANY_POLICY')),
  rule_id TEXT NOT NULL,
  rule_version TEXT NOT NULL,
  regulatory_source_id UUID REFERENCES public.regulatory_sources(id) ON DELETE SET NULL,
  company_policy_ref TEXT,
  effective_date DATE NOT NULL,
  is_verified_for_production BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Detailed step-by-step calculation traces per employee & component (immutable once finalized)
CREATE TABLE IF NOT EXISTS public.payroll_calculation_traces (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  run_id UUID NOT NULL REFERENCES public.payroll_runs(id) ON DELETE RESTRICT,
  run_item_id UUID REFERENCES public.payroll_run_items(id) ON DELETE RESTRICT,
  input_snapshot_id UUID REFERENCES public.payroll_input_snapshots(id) ON DELETE RESTRICT,
  period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  component_code TEXT NOT NULL,
  component_label TEXT NOT NULL,
  component_category TEXT NOT NULL CHECK (component_category IN ('EARNING','DEDUCTION')),
  input_values JSONB NOT NULL DEFAULT '{}'::jsonb,
  input_source TEXT NOT NULL,
  formula_id TEXT NOT NULL,
  formula_version TEXT NOT NULL,
  applied_rule_id TEXT NOT NULL,
  rule_version TEXT NOT NULL,
  regulatory_ref_code TEXT,
  company_policy_ref TEXT,
  effective_date DATE NOT NULL,
  calculation_steps JSONB NOT NULL DEFAULT '[]'::jsonb,
  final_amount NUMERIC(18,2) NOT NULL,
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  rounding_policy TEXT NOT NULL,
  engine_version TEXT NOT NULL,
  trace_status TEXT NOT NULL CHECK (trace_status IN ('ESTIMATED','CALCULATED','PENDING_APPROVAL','FINALIZED_IMMUTABLE','CORRECTED_SUPERSEDED')),
  is_read_only_historical BOOLEAN NOT NULL DEFAULT FALSE,
  calculated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Isolated simulation headers & scenarios (STRICTLY separated from finalized payroll_runs)
CREATE TABLE IF NOT EXISTS public.payroll_simulations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  created_by_user_id UUID NOT NULL REFERENCES auth.users(id),
  scenario_name TEXT NOT NULL,
  is_simulation_only BOOLEAN NOT NULL DEFAULT TRUE CHECK (is_simulation_only = TRUE),
  engine_version TEXT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('COMPLETED','ARCHIVED')) DEFAULT 'COMPLETED',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.payroll_simulation_scenarios (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  simulation_id UUID NOT NULL REFERENCES public.payroll_simulations(id) ON DELETE CASCADE,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  assumptions_payload JSONB NOT NULL,
  baseline_net NUMERIC(18,2) NOT NULL,
  simulated_net NUMERIC(18,2) NOT NULL,
  baseline_pph21 NUMERIC(18,2) NOT NULL,
  simulated_pph21 NUMERIC(18,2) NOT NULL,
  net_delta NUMERIC(18,2) NOT NULL,
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  trace_preview_payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Evidence-backed period-to-period variance records
CREATE TABLE IF NOT EXISTS public.payroll_variance_records (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  previous_period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  current_period_id UUID NOT NULL REFERENCES public.payroll_periods(id) ON DELETE RESTRICT,
  employee_id UUID REFERENCES public.employees(id) ON DELETE RESTRICT,
  metric_code TEXT NOT NULL,
  previous_amount NUMERIC(18,2) NOT NULL,
  current_amount NUMERIC(18,2) NOT NULL,
  difference NUMERIC(18,2) NOT NULL,
  percentage_diff NUMERIC(10,2),
  currency_code TEXT NOT NULL DEFAULT 'IDR',
  explanation_status TEXT NOT NULL CHECK (explanation_status IN ('SUPPORTED_BY_DATA','PARTIAL_DATA','UNIDENTIFIED_CAUSE')),
  supported_reasons JSONB NOT NULL DEFAULT '[]'::jsonb,
  contributing_components JSONB NOT NULL DEFAULT '[]'::jsonb,
  rule_changes JSONB NOT NULL DEFAULT '[]'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Non-authoritative AI/deterministic explanation cache linked strictly to trace IDs
CREATE TABLE IF NOT EXISTS public.payroll_explanation_cache (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  employee_id UUID NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  trace_id UUID REFERENCES public.payroll_calculation_traces(id) ON DELETE CASCADE,
  source_kind TEXT NOT NULL CHECK (source_kind IN ('DETERMINISTIC_TEMPLATE','AI_PRELIMINARY')),
  is_authoritative BOOLEAN NOT NULL DEFAULT FALSE CHECK (source_kind = 'DETERMINISTIC_TEMPLATE' OR is_authoritative = FALSE),
  explanation_text TEXT NOT NULL,
  referenced_trace_ids JSONB NOT NULL DEFAULT '[]'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- =========================================================================
-- 3. INDEXES
-- =========================================================================

CREATE INDEX IF NOT EXISTS idx_pct_tenant_emp_period ON public.payroll_calculation_traces(tenant_id, employee_id, period_id);
CREATE INDEX IF NOT EXISTS idx_pct_tenant_run ON public.payroll_calculation_traces(tenant_id, run_id);
CREATE INDEX IF NOT EXISTS idx_pis_tenant_hash ON public.payroll_input_snapshots(tenant_id, snapshot_sha256);
CREATE INDEX IF NOT EXISTS idx_pvr_tenant_periods ON public.payroll_variance_records(tenant_id, previous_period_id, current_period_id);
CREATE INDEX IF NOT EXISTS idx_psim_tenant_period ON public.payroll_simulations(tenant_id, period_id);
CREATE INDEX IF NOT EXISTS idx_pcv_tenant_code ON public.payroll_component_versions(tenant_id, component_code, effective_date DESC);

-- =========================================================================
-- 4. IMMUTABILITY TRIGGERS (PREVENT SILENT OVERWRITE OF FINALIZED TRACES)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.prevent_finalized_trace_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
  IF OLD.is_read_only_historical = TRUE OR OLD.trace_status = 'FINALIZED_IMMUTABLE' THEN
    RAISE EXCEPTION 'Finalized payroll calculation traces are immutable. Use payroll_corrections workflow instead.';
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_pct_immutable ON public.payroll_calculation_traces;
CREATE TRIGGER trg_pct_immutable
  BEFORE UPDATE OR DELETE ON public.payroll_calculation_traces
  FOR EACH ROW EXECUTE FUNCTION public.prevent_finalized_trace_mutation();

CREATE OR REPLACE FUNCTION public.prevent_finalized_snapshot_mutation()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
  IF OLD.is_finalized_immutable = TRUE THEN
    RAISE EXCEPTION 'Finalized payroll input snapshots cannot be modified or deleted.';
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_pis_immutable ON public.payroll_input_snapshots;
CREATE TRIGGER trg_pis_immutable
  BEFORE UPDATE OR DELETE ON public.payroll_input_snapshots
  FOR EACH ROW EXECUTE FUNCTION public.prevent_finalized_snapshot_mutation();

-- =========================================================================
-- 5. STRICT ROW-LEVEL SECURITY (RLS)
-- =========================================================================

ALTER TABLE public.payroll_component_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_input_snapshots ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_rule_references ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_calculation_traces ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_simulations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_simulation_scenarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_variance_records ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.payroll_explanation_cache ENABLE ROW LEVEL SECURITY;

-- Calculation Traces: Employee sees OWN only; Payroll/Finance with payroll.trace.view_all sees tenant scope
DROP POLICY IF EXISTS p_pct_select ON public.payroll_calculation_traces;
CREATE POLICY p_pct_select ON public.payroll_calculation_traces
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
    OR (
      employee_id IN (SELECT id FROM public.employees WHERE auth_user_id = auth.uid() AND tenant_id = payroll_calculation_traces.tenant_id)
      AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
    )
  );

DROP POLICY IF EXISTS p_pct_insert ON public.payroll_calculation_traces;
CREATE POLICY p_pct_insert ON public.payroll_calculation_traces
  FOR INSERT WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.calculate'));

-- Component Versions & Rule References
DROP POLICY IF EXISTS p_pcv_select ON public.payroll_component_versions;
CREATE POLICY p_pcv_select ON public.payroll_component_versions
  FOR SELECT USING (public.has_tenant_permission(tenant_id, 'payroll.rule_version.view'));

DROP POLICY IF EXISTS p_pcv_write ON public.payroll_component_versions;
CREATE POLICY p_pcv_write ON public.payroll_component_versions
  FOR ALL USING (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'))
  WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.rule_version.manage'));

DROP POLICY IF EXISTS p_prr_select ON public.payroll_rule_references;
CREATE POLICY p_prr_select ON public.payroll_rule_references
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.rule_version.view')
    OR public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
  );

-- Input Snapshots
DROP POLICY IF EXISTS p_pis_select ON public.payroll_input_snapshots;
CREATE POLICY p_pis_select ON public.payroll_input_snapshots
  FOR SELECT USING (public.has_tenant_permission(tenant_id, 'payroll.trace.view_all'));

DROP POLICY IF EXISTS p_pis_insert ON public.payroll_input_snapshots;
CREATE POLICY p_pis_insert ON public.payroll_input_snapshots
  FOR INSERT WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.calculate'));

-- Simulations (isolated, Payroll/Finance only)
DROP POLICY IF EXISTS p_psim_all ON public.payroll_simulations;
CREATE POLICY p_psim_all ON public.payroll_simulations
  FOR ALL USING (public.has_tenant_permission(tenant_id, 'payroll.simulation.run'))
  WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.simulation.run'));

DROP POLICY IF EXISTS p_psims_all ON public.payroll_simulation_scenarios;
CREATE POLICY p_psims_all ON public.payroll_simulation_scenarios
  FOR ALL USING (public.has_tenant_permission(tenant_id, 'payroll.simulation.run'))
  WITH CHECK (public.has_tenant_permission(tenant_id, 'payroll.simulation.run'));

-- Variance Records (aggregate visible to managers/HR/owners if granted; employee rows require payroll.variance.view)
DROP POLICY IF EXISTS p_pvr_select ON public.payroll_variance_records;
CREATE POLICY p_pvr_select ON public.payroll_variance_records
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.variance.view')
    OR (employee_id IS NULL AND public.has_tenant_permission(tenant_id, 'payroll.variance.view_aggregate'))
  );

-- Explanation Cache (own employee or trace viewer)
DROP POLICY IF EXISTS p_pec_select ON public.payroll_explanation_cache;
CREATE POLICY p_pec_select ON public.payroll_explanation_cache
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
    OR (
      employee_id IN (SELECT id FROM public.employees WHERE auth_user_id = auth.uid() AND tenant_id = payroll_explanation_cache.tenant_id)
      AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
    )
  );

-- =========================================================================
-- 6. IDEMPOTENT SNAPSHOT RPC (NO DUPLICATE PAYROLL RESULTS)
-- =========================================================================

CREATE OR REPLACE FUNCTION public.rpc_create_payroll_input_snapshot(
  p_tenant_id UUID,
  p_run_id UUID,
  p_employee_id UUID,
  p_period_id UUID,
  p_engine_version TEXT,
  p_input_payload JSONB,
  p_snapshot_sha256 TEXT,
  p_idempotency_key TEXT
)
RETURNS public.payroll_input_snapshots
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_row public.payroll_input_snapshots%ROWTYPE;
BEGIN
  IF NOT public.has_tenant_permission(p_tenant_id, 'payroll.calculate') THEN
    RAISE EXCEPTION 'Unauthorized: payroll.calculate required';
  END IF;

  INSERT INTO public.payroll_input_snapshots (
    tenant_id, run_id, employee_id, period_id, engine_version,
    currency_code, input_payload, snapshot_sha256, idempotency_key
  ) VALUES (
    p_tenant_id, p_run_id, p_employee_id, p_period_id, p_engine_version,
    'IDR', p_input_payload, p_snapshot_sha256, p_idempotency_key
  )
  ON CONFLICT (tenant_id, idempotency_key) DO NOTHING;

  SELECT * INTO v_row
  FROM public.payroll_input_snapshots
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key;

  RETURN v_row;
END;
$$;

-- =========================================================================
-- 7. ROLLBACK REFERENCE (RUN MANUALLY ONLY IF REVERTING PHASE 09B)
-- =========================================================================
-- DROP FUNCTION IF EXISTS public.rpc_create_payroll_input_snapshot(UUID, UUID, UUID, UUID, TEXT, JSONB, TEXT, TEXT);
-- DROP TABLE IF EXISTS public.payroll_explanation_cache;
-- DROP TABLE IF EXISTS public.payroll_variance_records;
-- DROP TABLE IF EXISTS public.payroll_simulation_scenarios;
-- DROP TABLE IF EXISTS public.payroll_simulations;
-- DROP TABLE IF EXISTS public.payroll_calculation_traces;
-- DROP TABLE IF EXISTS public.payroll_rule_references;
-- DROP TABLE IF EXISTS public.payroll_input_snapshots;
-- DROP TABLE IF EXISTS public.payroll_component_versions;
-- DROP FUNCTION IF EXISTS public.prevent_finalized_trace_mutation();
-- DROP FUNCTION IF EXISTS public.prevent_finalized_snapshot_mutation();
