-- =========================================================================
-- NEXHR PHASE 09F: ADVANCED ANOMALY & RISK INTELLIGENCE
-- Migration: 20261227_anomaly_fraud_detection_09f.sql
--
-- Core Guarantees:
--   * Strict tenant isolation + sensitivity-scope RLS (Employee/Super Admin excluded).
--   * Immutable findings, evidence, and status history (DELETE blocked via trigger).
--   * Distinguishes Severity (impact), Risk Score (priority), and Confidence (certainty).
--   * UU No. 27 Tahun 2022 (PDP) retention & sensitive-attribute exclusion.
--   * Server-side RPC for status transitions with actor/timestamp/reason audit.
-- =========================================================================

-- 1. SEED GRANULAR ANOMALY & COPILOT CONTEXT PERMISSIONS
INSERT INTO public.permissions (code, description) VALUES
  ('anomaly.dashboard.view', 'View Anomaly & Risk Intelligence dashboard'),
  ('anomaly.summary.operational', 'View operational team anomaly summary'),
  ('anomaly.summary.department_aggregate', 'View aggregated department risk insights'),
  ('anomaly.findings.attendance.view', 'View attendance anomaly findings'),
  ('anomaly.findings.overtime.view', 'View overtime anomaly findings'),
  ('anomaly.findings.payroll.view', 'View payroll & explainability anomaly findings'),
  ('anomaly.findings.workflow.view', 'View workflow & approval anomaly findings'),
  ('anomaly.findings.admin.view', 'View administrative & security anomaly findings'),
  ('anomaly.investigation.hr.view', 'View sensitive HR investigation details'),
  ('anomaly.investigation.payroll.view', 'View payroll trace investigation details'),
  ('anomaly.investigation.manage', 'Assign, annotate, and transition authorized investigations'),
  ('anomaly.investigation.escalate', 'Escalate anomaly findings to higher governance authority'),
  ('anomaly.false_positive.mark', 'Mark reviewed findings as False Positive with mandatory reason'),
  ('anomaly.rules.view', 'View detection rules and false-positive quality metrics'),
  ('anomaly.rules.tune', 'Tune detection thresholds and toggle rules with audit log'),
  ('anomaly.batch.run', 'Trigger incremental anomaly detection batch jobs'),
  ('anomaly.audit.view', 'View immutable anomaly detection and investigation audit logs'),
  ('copilot.context.anomaly', 'Allow read-only AI Copilot explanation of authorized anomaly findings')
ON CONFLICT (code) DO NOTHING;

-- 2. EVENT COLLECTION & NORMALIZED FEATURES (IDEMPOTENT)
CREATE TABLE IF NOT EXISTS public.anomaly_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  idempotency_key TEXT NOT NULL,
  category TEXT NOT NULL CHECK (category IN ('ATTENDANCE', 'OVERTIME', 'PAYROLL', 'WORKFLOW', 'ADMIN_SECURITY', 'DATA_QUALITY')),
  source_module TEXT NOT NULL,
  source_record_id TEXT NOT NULL,
  occurred_at_utc TIMESTAMPTZ,
  actor_id TEXT,
  department_id TEXT,
  branch_id TEXT,
  numeric_value NUMERIC(18,4),
  attributes_sanitized JSONB NOT NULL DEFAULT '{}'::jsonb,
  quality_issues TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
  is_eligible BOOLEAN NOT NULL DEFAULT TRUE,
  expires_at TIMESTAMPTZ NOT NULL DEFAULT (now() + INTERVAL '365 days'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_anom_events_tenant_cat ON public.anomaly_events(tenant_id, category, occurred_at_utc DESC);

CREATE TABLE IF NOT EXISTS public.anomaly_features (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  unit_scope TEXT NOT NULL,
  category TEXT NOT NULL,
  window_label TEXT NOT NULL,
  sample_count INT NOT NULL CHECK (sample_count >= 0),
  mean_value NUMERIC(18,4),
  stddev_value NUMERIC(18,4),
  median_value NUMERIC(18,4),
  mad_value NUMERIC(18,4),
  iqr_upper_fence NUMERIC(18,4),
  computed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 3. VERSIONED DETECTION RULES
CREATE TABLE IF NOT EXISTS public.anomaly_detection_rules (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  rule_code TEXT NOT NULL,
  category TEXT NOT NULL,
  title TEXT NOT NULL,
  description TEXT NOT NULL,
  detection_method TEXT NOT NULL,
  current_version TEXT NOT NULL DEFAULT 'v1.0',
  threshold_value NUMERIC(14,4) NOT NULL DEFAULT 0,
  threshold_unit TEXT NOT NULL,
  is_enabled BOOLEAN NOT NULL DEFAULT TRUE,
  updated_by UUID REFERENCES auth.users(id),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, rule_code)
);

CREATE TABLE IF NOT EXISTS public.anomaly_rule_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  rule_id UUID NOT NULL REFERENCES public.anomaly_detection_rules(id) ON DELETE CASCADE,
  version_label TEXT NOT NULL,
  threshold_value NUMERIC(14,4) NOT NULL,
  is_enabled BOOLEAN NOT NULL,
  change_reason TEXT NOT NULL,
  changed_by UUID REFERENCES auth.users(id),
  changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (rule_id, version_label)
);

-- 4. FINDINGS & IMMUTABLE EVIDENCE
CREATE TABLE IF NOT EXISTS public.anomaly_findings (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  idempotency_key TEXT NOT NULL,
  category TEXT NOT NULL,
  sensitivity_scope TEXT NOT NULL CHECK (sensitivity_scope IN ('OPERATIONAL_AGGREGATE', 'HR_INVESTIGATION', 'PAYROLL_TRACE', 'ADMIN_SECURITY')),
  title TEXT NOT NULL,
  explanation TEXT NOT NULL,
  limitations TEXT NOT NULL DEFAULT '',
  rule_code TEXT NOT NULL,
  rule_version TEXT NOT NULL,
  detection_method TEXT NOT NULL,
  severity TEXT NOT NULL CHECK (severity IN ('INFORMATIONAL', 'LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
  risk_score INT NOT NULL CHECK (risk_score BETWEEN 0 AND 100),
  confidence_score NUMERIC(4,3) NOT NULL CHECK (confidence_score BETWEEN 0 AND 1),
  confidence_level TEXT NOT NULL CHECK (confidence_level IN ('INSUFFICIENT_DATA', 'LOW', 'MODERATE', 'HIGH')),
  affected_process TEXT NOT NULL,
  department_id TEXT,
  branch_id TEXT,
  subject_ref_masked TEXT,
  status TEXT NOT NULL CHECK (status IN ('NEW', 'ACKNOWLEDGED', 'UNDER_REVIEW', 'AWAITING_INFO', 'ESCALATED', 'RESOLVED', 'FALSE_POSITIVE', 'CLOSED')) DEFAULT 'NEW',
  resolution_reason TEXT,
  detected_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);
CREATE INDEX IF NOT EXISTS idx_anom_findings_query ON public.anomaly_findings(tenant_id, status, severity, category, risk_score DESC);

CREATE TABLE IF NOT EXISTS public.anomaly_evidence (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  source_table TEXT NOT NULL,
  source_record_id TEXT NOT NULL,
  summary TEXT NOT NULL,
  snapshot_hash TEXT,
  captured_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 5. INVESTIGATION MANAGEMENT & IMMUTABLE HISTORY
CREATE TABLE IF NOT EXISTS public.anomaly_investigations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL UNIQUE REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  assigned_to_user_id UUID REFERENCES auth.users(id),
  assigned_role TEXT,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  closed_at TIMESTAMPTZ
);

CREATE TABLE IF NOT EXISTS public.anomaly_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  assignee_user_id UUID NOT NULL REFERENCES auth.users(id),
  assigned_by UUID NOT NULL REFERENCES auth.users(id),
  reason TEXT NOT NULL CHECK (length(trim(reason)) >= 5),
  assigned_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.anomaly_investigation_notes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  author_user_id UUID NOT NULL REFERENCES auth.users(id),
  author_role TEXT NOT NULL,
  body TEXT NOT NULL CHECK (length(trim(body)) >= 5),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.anomaly_status_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  from_status TEXT NOT NULL,
  to_status TEXT NOT NULL,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  actor_role TEXT NOT NULL,
  reason TEXT NOT NULL CHECK (length(trim(reason)) >= 5),
  changed_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.anomaly_feedback (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  finding_id UUID NOT NULL REFERENCES public.anomaly_findings(id) ON DELETE RESTRICT,
  actor_user_id UUID NOT NULL REFERENCES auth.users(id),
  is_false_positive BOOLEAN NOT NULL,
  review_reason TEXT NOT NULL CHECK (length(trim(review_reason)) >= 5),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 6. BATCH MONITORING & EVALUATION QUALITY
CREATE TABLE IF NOT EXISTS public.anomaly_detection_runs (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  idempotency_key TEXT NOT NULL,
  rule_pack_version TEXT NOT NULL,
  duration_ms BIGINT NOT NULL DEFAULT 0,
  events_scanned INT NOT NULL DEFAULT 0,
  duplicates_skipped INT NOT NULL DEFAULT 0,
  data_quality_failures INT NOT NULL DEFAULT 0,
  findings_produced INT NOT NULL DEFAULT 0,
  dead_letter_count INT NOT NULL DEFAULT 0,
  ml_model_status TEXT NOT NULL DEFAULT 'NOT_ENABLED_INSUFFICIENT_LABELED_DATASET',
  started_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS public.anomaly_model_evaluations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  rule_pack_version TEXT NOT NULL,
  reviewed_count INT NOT NULL DEFAULT 0,
  false_positive_count INT NOT NULL DEFAULT 0,
  measured_fpr_pct NUMERIC(6,2) NOT NULL DEFAULT 0,
  measured_precision_pct NUMERIC(6,2), -- NULL until valid ground truth exists
  measured_recall_pct NUMERIC(6,2),    -- NULL until valid ground truth exists
  evaluated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 7. IMMUTABILITY GUARD (PREVENT DELETION OF FINDINGS, EVIDENCE & HISTORY)
CREATE OR REPLACE FUNCTION public.trg_block_anomaly_tampering()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Anomaly findings, evidence, and investigation history are immutable and cannot be deleted.';
END;
$$;

DROP TRIGGER IF EXISTS trg_anom_findings_no_delete ON public.anomaly_findings;
CREATE TRIGGER trg_anom_findings_no_delete
BEFORE DELETE ON public.anomaly_findings
FOR EACH ROW EXECUTE FUNCTION public.trg_block_anomaly_tampering();

DROP TRIGGER IF EXISTS trg_anom_evidence_no_delete ON public.anomaly_evidence;
CREATE TRIGGER trg_anom_evidence_no_delete
BEFORE DELETE ON public.anomaly_evidence
FOR EACH ROW EXECUTE FUNCTION public.trg_block_anomaly_tampering();

DROP TRIGGER IF EXISTS trg_anom_history_no_delete ON public.anomaly_status_history;
CREATE TRIGGER trg_anom_history_no_delete
BEFORE DELETE ON public.anomaly_status_history
FOR EACH ROW EXECUTE FUNCTION public.trg_block_anomaly_tampering();

-- 8. SERVER-SIDE INVESTIGATION TRANSITION RPC (WITH LOCK & AUDIT)
CREATE OR REPLACE FUNCTION public.anom_transition_finding(
  p_tenant_id UUID,
  p_finding_id UUID,
  p_target_status TEXT,
  p_reason TEXT
)
RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_finding public.anomaly_findings%ROWTYPE;
  v_role TEXT := coalesce(auth.jwt() ->> 'role', 'EMPLOYEE');
BEGIN
  IF v_role IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN') THEN
    RAISE EXCEPTION 'Unauthorized role % for anomaly investigation transition', v_role;
  END IF;
  IF length(coalesce(trim(p_reason), '')) < 5 THEN
    RAISE EXCEPTION 'Reason (min 5 chars) is required for investigation transition';
  END IF;

  SELECT * INTO v_finding
  FROM public.anomaly_findings
  WHERE id = p_finding_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Finding not found or cross-tenant access denied';
  END IF;

  UPDATE public.anomaly_findings
  SET status = p_target_status,
      resolution_reason = trim(p_reason)
  WHERE id = p_finding_id AND tenant_id = p_tenant_id;

  INSERT INTO public.anomaly_status_history (
    tenant_id, finding_id, from_status, to_status, actor_user_id, actor_role, reason
  ) VALUES (
    p_tenant_id, p_finding_id, v_finding.status, p_target_status, auth.uid(), v_role, trim(p_reason)
  );

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'ANOMALY_STATUS_' || p_target_status, 'anomaly_findings', p_finding_id,
    jsonb_build_object('from_status', v_finding.status, 'reason', trim(p_reason))
  );

  RETURN jsonb_build_object('finding_id', p_finding_id, 'status', p_target_status);
END;
$$;

-- 9. ROW LEVEL SECURITY (TENANT + ROLE SENSITIVITY ISOLATION)
ALTER TABLE public.anomaly_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_features ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_detection_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_rule_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_findings ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_investigations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_investigation_notes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_status_history ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_feedback ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_detection_runs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.anomaly_model_evaluations ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS anom_findings_role_select ON public.anomaly_findings;
CREATE POLICY anom_findings_role_select ON public.anomaly_findings
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') NOT IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN')
    AND (
      sensitivity_scope = 'OPERATIONAL_AGGREGATE'
      OR (sensitivity_scope = 'HR_INVESTIGATION' AND (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER') OR (sensitivity_scope = 'HR_INVESTIGATION' AND status = 'ESCALATED' AND (auth.jwt() ->> 'role') = 'TENANT_OWNER'))
      OR (sensitivity_scope = 'PAYROLL_TRACE' AND (auth.jwt() ->> 'role') IN ('PAYROLL_ADMIN', 'FINANCE', 'TENANT_OWNER'))
      OR (sensitivity_scope = 'ADMIN_SECURITY' AND (auth.jwt() ->> 'role') IN ('TENANT_ADMIN', 'TENANT_OWNER'))
    )
  );

DROP POLICY IF EXISTS anom_evidence_role_select ON public.anomaly_evidence;
CREATE POLICY anom_evidence_role_select ON public.anomaly_evidence
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND EXISTS (SELECT 1 FROM public.anomaly_findings f WHERE f.id = finding_id)
  );

DROP POLICY IF EXISTS anom_notes_role_select ON public.anomaly_investigation_notes;
CREATE POLICY anom_notes_role_select ON public.anomaly_investigation_notes
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER', 'PAYROLL_ADMIN', 'FINANCE')
  );

DROP POLICY IF EXISTS anom_history_role_select ON public.anomaly_status_history;
CREATE POLICY anom_history_role_select ON public.anomaly_status_history
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') NOT IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN')
  );

DROP POLICY IF EXISTS anom_rules_tenant_select ON public.anomaly_detection_rules;
CREATE POLICY anom_rules_tenant_select ON public.anomaly_detection_rules
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER', 'PAYROLL_ADMIN', 'FINANCE', 'TENANT_ADMIN', 'TENANT_OWNER')
  );

DROP POLICY IF EXISTS anom_runs_tenant_select ON public.anomaly_detection_runs;
CREATE POLICY anom_runs_tenant_select ON public.anomaly_detection_runs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') NOT IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN')
  );

DROP POLICY IF EXISTS anom_eval_tenant_select ON public.anomaly_model_evaluations;
CREATE POLICY anom_eval_tenant_select ON public.anomaly_model_evaluations
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (auth.jwt() ->> 'role') IN ('HR_ADMIN', 'HR_MANAGER', 'PAYROLL_ADMIN', 'FINANCE', 'TENANT_ADMIN', 'TENANT_OWNER')
  );

-- =========================================================================
-- ROLLBACK NOTES (execute manually only if reverting Phase 09F):
-- DROP FUNCTION IF EXISTS public.anom_transition_finding;
-- DROP TRIGGER IF EXISTS trg_anom_history_no_delete ON public.anomaly_status_history;
-- DROP TRIGGER IF EXISTS trg_anom_evidence_no_delete ON public.anomaly_evidence;
-- DROP TRIGGER IF EXISTS trg_anom_findings_no_delete ON public.anomaly_findings;
-- DROP FUNCTION IF EXISTS public.trg_block_anomaly_tampering;
-- DROP TABLE IF EXISTS public.anomaly_model_evaluations, public.anomaly_detection_runs,
--   public.anomaly_feedback, public.anomaly_status_history, public.anomaly_investigation_notes,
--   public.anomaly_assignments, public.anomaly_investigations, public.anomaly_evidence,
--   public.anomaly_findings, public.anomaly_rule_versions, public.anomaly_detection_rules,
--   public.anomaly_features, public.anomaly_events CASCADE;
-- =========================================================================
