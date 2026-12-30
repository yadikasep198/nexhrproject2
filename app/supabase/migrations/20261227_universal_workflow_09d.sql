-- =========================================================================
-- NEXHR PHASE 09D: UNIVERSAL WORKFLOW ENGINE
-- Migration: 20261227_universal_workflow_09d.sql
-- Reuses existing public.workflows, public.approval_instances,
-- public.approval_steps, public.audit_logs, public.permissions.
-- Platform Super Admin is web-only and excluded from Android execution.
-- =========================================================================

-- 1. SEED GRANULAR WORKFLOW PERMISSIONS
INSERT INTO public.permissions (code, description) VALUES
  ('workflow.instance.view_own', 'View own workflow requests and approval timeline'),
  ('workflow.instance.view_team', 'View direct team workflow approvals'),
  ('workflow.instance.view_dept', 'View department-scoped workflow instances'),
  ('workflow.instance.view_company', 'View company-wide workflow instances'),
  ('workflow.task.approve', 'Approve, reject, or request revision on assigned tasks'),
  ('workflow.task.reassign', 'Reassign active workflow tasks within scope'),
  ('workflow.instance.withdraw_own', 'Withdraw own pending or revision workflow request'),
  ('workflow.delegation.manage_own', 'Manage own temporary approval delegations'),
  ('workflow.delegation.manage_any', 'Manage tenant approval delegations'),
  ('workflow.template.view', 'View reusable workflow template catalog'),
  ('workflow.definition.manage', 'Create and edit draft workflow definitions'),
  ('workflow.version.publish', 'Validate and publish immutable workflow versions'),
  ('workflow.policy.manage', 'Manage approval threshold and maker-checker policies'),
  ('workflow.monitor.view', 'View workflow monitoring center and SLA metrics'),
  ('workflow.escalation.trigger', 'Trigger SLA overdue checks and escalations'),
  ('workflow.audit.view', 'View immutable workflow audit trail')
ON CONFLICT (code) DO NOTHING;

-- 2. BACKWARD-COMPATIBLE EXTENSIONS ON EXISTING APPROVAL_INSTANCES
ALTER TABLE IF EXISTS public.approval_instances
  ADD COLUMN IF NOT EXISTS workflow_version_id UUID,
  ADD COLUMN IF NOT EXISTS module_code TEXT,
  ADD COLUMN IF NOT EXISTS business_transaction_id TEXT,
  ADD COLUMN IF NOT EXISTS revision_number INT NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS is_high_impact_sensitive BOOLEAN NOT NULL DEFAULT FALSE;

-- 3. CORE WORKFLOW DEFINITIONS & IMMUTABLE VERSIONS
CREATE TABLE IF NOT EXISTS public.workflow_definitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  code TEXT NOT NULL,
  name TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  module_code TEXT NOT NULL,
  trigger_event TEXT NOT NULL,
  category TEXT NOT NULL,
  applicable_population TEXT NOT NULL DEFAULT 'ALL_EMPLOYEES',
  branch_scope TEXT NOT NULL DEFAULT 'ALL',
  department_scope TEXT NOT NULL DEFAULT 'ALL',
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  created_by UUID REFERENCES auth.users(id),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code)
);

CREATE TABLE IF NOT EXISTS public.workflow_versions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  definition_id UUID NOT NULL REFERENCES public.workflow_definitions(id) ON DELETE CASCADE,
  version_number INT NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED')) DEFAULT 'DRAFT',
  effective_from DATE NOT NULL,
  change_summary TEXT NOT NULL DEFAULT '',
  published_by UUID REFERENCES auth.users(id),
  published_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (definition_id, version_number)
);
CREATE INDEX IF NOT EXISTS idx_wf_versions_tenant_def ON public.workflow_versions(tenant_id, definition_id, status);

-- Immutability guard: published workflow versions cannot be modified in place
CREATE OR REPLACE FUNCTION public.trg_guard_wf_version_immutability()
RETURNS TRIGGER LANGUAGE plpgsql AS $$
BEGIN
  IF OLD.status = 'PUBLISHED' AND NEW.status <> 'ARCHIVED' THEN
    RAISE EXCEPTION 'Published workflow versions are immutable. Create a new DRAFT version instead.';
  END IF;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_wf_versions_immutable ON public.workflow_versions;
CREATE TRIGGER trg_wf_versions_immutable
BEFORE UPDATE ON public.workflow_versions
FOR EACH ROW EXECUTE FUNCTION public.trg_guard_wf_version_immutability();

-- 4. NODES, TRANSITIONS & TYPED CONDITIONS (ZERO ARBITRARY SQL/CODE)
CREATE TABLE IF NOT EXISTS public.workflow_sla_policies (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  name TEXT NOT NULL,
  target_duration_hours INT NOT NULL CHECK (target_duration_hours > 0),
  calendar_mode TEXT NOT NULL CHECK (calendar_mode IN ('CALENDAR_HOURS', 'WORKING_HOURS')) DEFAULT 'WORKING_HOURS',
  work_schedule_code TEXT NOT NULL DEFAULT 'MON_FRI_08_17',
  holiday_calendar_code TEXT NOT NULL DEFAULT 'ID_NATIONAL_2026',
  reminder_before_hours INT NOT NULL DEFAULT 4,
  escalation_threshold_hours INT NOT NULL DEFAULT 24,
  escalate_to_role TEXT NOT NULL,
  auto_decide_allowed BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workflow_nodes (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  version_id UUID NOT NULL REFERENCES public.workflow_versions(id) ON DELETE CASCADE,
  node_key TEXT NOT NULL,
  label TEXT NOT NULL,
  node_type TEXT NOT NULL CHECK (node_type IN ('START', 'APPROVAL', 'CONDITION', 'END_APPROVED', 'END_REJECTED')),
  approval_mode TEXT NOT NULL CHECK (approval_mode IN ('SEQUENTIAL', 'PARALLEL')) DEFAULT 'SEQUENTIAL',
  parallel_rule TEXT NOT NULL CHECK (parallel_rule IN ('ALL_MUST_APPROVE', 'ANY_ONE_APPROVES', 'MIN_COUNT')) DEFAULT 'ALL_MUST_APPROVE',
  parallel_min_count INT NOT NULL DEFAULT 1,
  approver_rules JSONB NOT NULL DEFAULT '[]'::jsonb,
  sla_policy_id UUID REFERENCES public.workflow_sla_policies(id) ON DELETE SET NULL,
  allow_delegation BOOLEAN NOT NULL DEFAULT TRUE,
  require_maker_checker BOOLEAN NOT NULL DEFAULT FALSE,
  reject_stops_workflow BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (version_id, node_key)
);

CREATE TABLE IF NOT EXISTS public.workflow_conditions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  field_key TEXT NOT NULL CHECK (field_key IN (
    'leave_duration_days', 'overtime_hours', 'amount_idr',
    'department_id', 'branch_id', 'employee_category', 'request_type'
  )),
  operator TEXT NOT NULL CHECK (operator IN ('EQ', 'NEQ', 'GT', 'GTE', 'LT', 'LTE', 'IN')),
  expected_value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS public.workflow_transitions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  version_id UUID NOT NULL REFERENCES public.workflow_versions(id) ON DELETE CASCADE,
  from_node_id UUID NOT NULL REFERENCES public.workflow_nodes(id) ON DELETE CASCADE,
  to_node_id UUID NOT NULL REFERENCES public.workflow_nodes(id) ON DELETE CASCADE,
  condition_id UUID REFERENCES public.workflow_conditions(id) ON DELETE SET NULL,
  is_fallback_branch BOOLEAN NOT NULL DEFAULT FALSE
);

-- 5. ASSIGNMENTS, DELEGATIONS, ESCALATIONS, EVENTS & IDEMPOTENCY
CREATE TABLE IF NOT EXISTS public.workflow_assignments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  approval_step_id UUID NOT NULL REFERENCES public.approval_steps(id) ON DELETE CASCADE,
  original_approver_employee_id UUID NOT NULL,
  effective_approver_employee_id UUID NOT NULL,
  approver_role_code TEXT NOT NULL,
  delegated_from_employee_id UUID,
  delegation_id UUID,
  status TEXT NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'REVISION_REQUESTED', 'CANCELLED')) DEFAULT 'PENDING',
  decided_at TIMESTAMPTZ,
  decision_comment TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_wf_assignments_approver_status ON public.workflow_assignments(tenant_id, effective_approver_employee_id, status);

CREATE TABLE IF NOT EXISTS public.workflow_delegations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  delegator_employee_id UUID NOT NULL,
  delegate_employee_id UUID NOT NULL,
  delegator_role_code TEXT NOT NULL,
  delegate_role_code TEXT NOT NULL,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  applicable_modules TEXT[] NOT NULL DEFAULT '{}'::text[],
  scope_label TEXT NOT NULL,
  reason TEXT NOT NULL,
  is_active BOOLEAN NOT NULL DEFAULT TRUE,
  revoked_at TIMESTAMPTZ,
  revoked_reason TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (delegator_employee_id <> delegate_employee_id),
  CHECK (end_date >= start_date)
);

CREATE TABLE IF NOT EXISTS public.workflow_escalation_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  approval_instance_id UUID NOT NULL REFERENCES public.approval_instances(id) ON DELETE CASCADE,
  approval_step_id UUID NOT NULL REFERENCES public.approval_steps(id) ON DELETE CASCADE,
  escalated_to_role TEXT NOT NULL,
  reason TEXT NOT NULL,
  reminder_only BOOLEAN NOT NULL DEFAULT FALSE,
  triggered_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.workflow_events (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id UUID NOT NULL,
  approval_instance_id UUID NOT NULL REFERENCES public.approval_instances(id) ON DELETE CASCADE,
  actor_user_id UUID REFERENCES auth.users(id),
  actor_employee_id UUID,
  actor_role_code TEXT NOT NULL,
  action TEXT NOT NULL,
  node_label TEXT,
  comment TEXT,
  delegated_from_employee_id UUID,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX IF NOT EXISTS idx_wf_events_tenant_inst ON public.workflow_events(tenant_id, approval_instance_id, created_at);

CREATE TABLE IF NOT EXISTS public.workflow_idempotency_keys (
  tenant_id UUID NOT NULL,
  idempotency_key TEXT NOT NULL,
  action_type TEXT NOT NULL,
  response_payload JSONB NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  PRIMARY KEY (tenant_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS public.workflow_templates (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code TEXT UNIQUE NOT NULL,
  name TEXT NOT NULL,
  module_code TEXT NOT NULL,
  category TEXT NOT NULL,
  description TEXT NOT NULL,
  recommended_mode TEXT NOT NULL CHECK (recommended_mode IN ('SEQUENTIAL', 'PARALLEL')),
  default_sla_hours INT NOT NULL DEFAULT 24,
  blueprint JSONB NOT NULL DEFAULT '{}'::jsonb,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 6. TRANSACTIONAL SERVER-SIDE RPC (ROW LOCK + IDEMPOTENCY + SELF-APPROVAL BLOCK)
CREATE OR REPLACE FUNCTION public.wf_execute_action(
  p_tenant_id UUID,
  p_instance_id UUID,
  p_actor_employee_id UUID,
  p_actor_role TEXT,
  p_action TEXT,
  p_comment TEXT,
  p_expected_revision INT,
  p_idempotency_key TEXT
) RETURNS JSONB
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_cached JSONB;
  v_inst public.approval_instances%ROWTYPE;
  v_result JSONB;
BEGIN
  -- 1. Idempotency replay protection
  SELECT response_payload INTO v_cached
  FROM public.workflow_idempotency_keys
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key;
  IF FOUND THEN
    RETURN v_cached;
  END IF;

  -- 2. Lock instance row to prevent concurrent race conditions
  SELECT * INTO v_inst
  FROM public.approval_instances
  WHERE id = p_instance_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Workflow instance not found or cross-tenant access denied';
  END IF;

  -- 3. Optimistic concurrency check
  IF v_inst.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale workflow state: please refresh before acting';
  END IF;

  -- 4. Self-approval protection
  IF p_action = 'APPROVE' AND v_inst.requester_employee_id = p_actor_employee_id THEN
    RAISE EXCEPTION 'Self-approval is strictly prohibited';
  END IF;

  -- 5. Reason required for rejection / revision / cancellation
  IF p_action IN ('REJECT', 'REQUEST_REVISION', 'CANCEL') AND length(coalesce(trim(p_comment), '')) < 5 THEN
    RAISE EXCEPTION 'Reason (min 5 chars) is required for %', p_action;
  END IF;

  -- 6. Apply state transition atomically
  UPDATE public.approval_instances
  SET status = CASE p_action
        WHEN 'APPROVE' THEN 'APPROVED'
        WHEN 'REJECT' THEN 'REJECTED'
        WHEN 'REQUEST_REVISION' THEN 'ACTION_REQUIRED'
        WHEN 'CANCEL' THEN 'CANCELLED'
        ELSE status
      END,
      revision_number = revision_number + 1,
      updated_at = now()
  WHERE id = p_instance_id AND tenant_id = p_tenant_id;

  -- 7. Record immutable workflow event & audit log
  INSERT INTO public.workflow_events (
    tenant_id, approval_instance_id, actor_user_id, actor_employee_id, actor_role_code, action, comment
  ) VALUES (
    p_tenant_id, p_instance_id, auth.uid(), p_actor_employee_id, p_actor_role, p_action, p_comment
  );

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'WF_' || p_action, 'approval_instances', p_instance_id,
    jsonb_build_object('revision', p_expected_revision + 1, 'idempotency_key', p_idempotency_key)
  );

  v_result := jsonb_build_object('instance_id', p_instance_id, 'action', p_action, 'revision', p_expected_revision + 1);
  INSERT INTO public.workflow_idempotency_keys (tenant_id, idempotency_key, action_type, response_payload)
  VALUES (p_tenant_id, p_idempotency_key, p_action, v_result);

  RETURN v_result;
END;
$$;

-- 7. ROW LEVEL SECURITY (STRICT TENANT ISOLATION)
ALTER TABLE public.workflow_definitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_nodes ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_transitions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_conditions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_sla_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_assignments ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_delegations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_escalation_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_idempotency_keys ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.workflow_templates ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS wf_defs_tenant_select ON public.workflow_definitions;
CREATE POLICY wf_defs_tenant_select ON public.workflow_definitions
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS wf_versions_tenant_select ON public.workflow_versions;
CREATE POLICY wf_versions_tenant_select ON public.workflow_versions
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS wf_assignments_tenant_select ON public.workflow_assignments;
CREATE POLICY wf_assignments_tenant_select ON public.workflow_assignments
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS wf_delegations_tenant_select ON public.workflow_delegations;
CREATE POLICY wf_delegations_tenant_select ON public.workflow_delegations
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS wf_events_tenant_select ON public.workflow_events;
CREATE POLICY wf_events_tenant_select ON public.workflow_events
  FOR SELECT USING (tenant_id = (auth.jwt() ->> 'tenant_id')::uuid);

DROP POLICY IF EXISTS wf_templates_read_all ON public.workflow_templates;
CREATE POLICY wf_templates_read_all ON public.workflow_templates
  FOR SELECT USING (auth.role() = 'authenticated');

-- =========================================================================
-- ROLLBACK NOTES (execute manually only if reverting Phase 09D):
-- DROP FUNCTION IF EXISTS public.wf_execute_action;
-- DROP TRIGGER IF EXISTS trg_wf_versions_immutable ON public.workflow_versions;
-- DROP FUNCTION IF EXISTS public.trg_guard_wf_version_immutability;
-- DROP TABLE IF EXISTS public.workflow_idempotency_keys, public.workflow_events,
--   public.workflow_escalation_events, public.workflow_delegations,
--   public.workflow_assignments, public.workflow_transitions,
--   public.workflow_conditions, public.workflow_nodes,
--   public.workflow_sla_policies, public.workflow_versions,
--   public.workflow_definitions, public.workflow_templates CASCADE;
-- =========================================================================
