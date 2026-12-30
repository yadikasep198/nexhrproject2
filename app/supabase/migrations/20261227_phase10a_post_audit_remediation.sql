-- ============================================================================
-- NEXHR — PHASE 10A POST-AUDIT REMEDIATION MIGRATION
-- Date: 2026-12-27
-- Strictly additive, idempotent, non-destructive remediation closing Critical
-- & Major database security, schema consistency, RLS, and RPC audit findings
-- across UI-01E .. Phase 09G.
-- Note: Status in repository is Draft SQL — deployment to live Supabase is
-- BLOCKED until Supabase credentials/CLI access are provided.
-- ============================================================================

-- 1. SCHEMA HARMONIZATION & PERMISSIONS DEFAULT
ALTER TABLE IF EXISTS public.permissions
  ALTER COLUMN module SET DEFAULT 'general';

ALTER TABLE IF EXISTS public.membership_scopes
  DROP CONSTRAINT IF EXISTS membership_scopes_scope_type_check;
ALTER TABLE IF EXISTS public.membership_scopes
  ADD CONSTRAINT membership_scopes_scope_type_check
  CHECK (scope_type IN ('DIRECT_TEAM', 'DEPARTMENT', 'BRANCH', 'REPORTING_LINE', 'COMPANY'));

-- Reconcile UI-01F & UI-03 organization master columns
ALTER TABLE IF EXISTS public.departments
  ADD COLUMN IF NOT EXISTS head_employee_id UUID,
  ADD COLUMN IF NOT EXISTS effective_from DATE NOT NULL DEFAULT CURRENT_DATE,
  ADD COLUMN IF NOT EXISTS effective_to DATE,
  ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE IF EXISTS public.positions
  ADD COLUMN IF NOT EXISTS department_id UUID REFERENCES public.departments(id),
  ADD COLUMN IF NOT EXISTS title TEXT,
  ADD COLUMN IF NOT EXISTS is_vacant BOOLEAN NOT NULL DEFAULT FALSE;

-- 2. HARDEN AUTH / PBAC / SCOPE HELPERS (JWT TENANT BINDING + EXCLUDE SUPER ADMIN)
CREATE OR REPLACE FUNCTION public.has_tenant_permission(p_tenant_id UUID, p_permission TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
     AND EXISTS (
       SELECT 1
       FROM public.memberships m
       JOIN public.role_permissions rp
         ON rp.role_id = m.role_id AND rp.tenant_id = m.tenant_id
       WHERE m.tenant_id = p_tenant_id
         AND m.user_id = auth.uid()
         AND m.is_active = TRUE
         AND rp.permission_code = p_permission
     );
$$;

CREATE OR REPLACE FUNCTION public.has_permission(p_tenant_id UUID, p_permission TEXT)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT public.has_tenant_permission(p_tenant_id, p_permission);
$$;

CREATE OR REPLACE FUNCTION public.has_team_scope(p_tenant_id UUID, p_team_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
     AND EXISTS (
       SELECT 1
       FROM public.memberships m
       JOIN public.membership_scopes ms
         ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
       WHERE m.tenant_id = p_tenant_id
         AND m.user_id = auth.uid()
         AND m.is_active = TRUE
         AND ms.scope_type IN ('DIRECT_TEAM', 'REPORTING_LINE', 'COMPANY')
         AND (ms.scope_type = 'COMPANY' OR ms.scope_ref_id = p_team_id)
     );
$$;

CREATE OR REPLACE FUNCTION public.has_department_scope(p_tenant_id UUID, p_department_id UUID)
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
     AND EXISTS (
       SELECT 1
       FROM public.memberships m
       JOIN public.membership_scopes ms
         ON ms.membership_id = m.id AND ms.tenant_id = m.tenant_id
       WHERE m.tenant_id = p_tenant_id
         AND m.user_id = auth.uid()
         AND m.is_active = TRUE
         AND ms.scope_type IN ('DEPARTMENT', 'COMPANY')
         AND (ms.scope_type = 'COMPANY' OR ms.scope_ref_id = p_department_id)
     );
$$;

-- 3. FIX EMPLOYEE OWNERSHIP RLS (auth_user_id MAPPING IN UI-01E, UI-05 & 09B)
DROP POLICY IF EXISTS leave_requests_select_own ON public.leave_requests;
CREATE POLICY leave_requests_select_own ON public.leave_requests
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      EXISTS (
        SELECT 1 FROM public.employees e
        WHERE e.id = leave_requests.employee_id
          AND e.tenant_id = leave_requests.tenant_id
          AND e.auth_user_id = auth.uid()
      )
      OR public.has_tenant_permission(tenant_id, 'leave.view_team')
      OR public.has_tenant_permission(tenant_id, 'hr.process.view')
    )
  );

DROP POLICY IF EXISTS leave_transactions_select_own ON public.leave_transactions;
CREATE POLICY leave_transactions_select_own ON public.leave_transactions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      EXISTS (
        SELECT 1 FROM public.employees e
        WHERE e.id = leave_transactions.employee_id
          AND e.tenant_id = leave_transactions.tenant_id
          AND e.auth_user_id = auth.uid()
      )
      OR public.has_tenant_permission(tenant_id, 'hr.process.view')
    )
  );

DROP POLICY IF EXISTS leave_attachments_select_own ON public.leave_request_attachments;
CREATE POLICY leave_attachments_select_own ON public.leave_request_attachments
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND EXISTS (
      SELECT 1
      FROM public.leave_requests r
      JOIN public.employees e ON e.id = r.employee_id AND e.tenant_id = r.tenant_id
      WHERE r.id = leave_request_attachments.leave_request_id
        AND r.tenant_id = leave_request_attachments.tenant_id
        AND (
          e.auth_user_id = auth.uid()
          OR public.has_tenant_permission(r.tenant_id, 'leave.review')
          OR public.has_tenant_permission(r.tenant_id, 'hr.document.view')
        )
    )
  );

DROP POLICY IF EXISTS leave_calendar_entries_select_own ON public.leave_calendar_entries;
CREATE POLICY leave_calendar_entries_select_own ON public.leave_calendar_entries
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND EXISTS (
      SELECT 1 FROM public.employees e
      WHERE e.id = leave_calendar_entries.employee_id
        AND e.tenant_id = leave_calendar_entries.tenant_id
        AND e.auth_user_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS payslips_select_own_or_all ON public.payslips;
CREATE POLICY payslips_select_own_or_all ON public.payslips FOR SELECT TO authenticated
  USING (
    public.has_tenant_permission(tenant_id, 'payroll.payslip.view_all')
    OR EXISTS (
      SELECT 1 FROM public.employees e
      WHERE e.id = payslips.employee_id
        AND e.tenant_id = payslips.tenant_id
        AND e.auth_user_id = auth.uid()
    )
  );

DROP POLICY IF EXISTS p_pct_select ON public.payroll_calculation_traces;
CREATE POLICY p_pct_select ON public.payroll_calculation_traces
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
    OR (
      employee_id IN (
        SELECT id FROM public.employees
        WHERE auth_user_id = auth.uid() AND tenant_id = payroll_calculation_traces.tenant_id
      )
      AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
    )
  );

DROP POLICY IF EXISTS p_pec_select ON public.payroll_explanation_cache;
CREATE POLICY p_pec_select ON public.payroll_explanation_cache
  FOR SELECT USING (
    public.has_tenant_permission(tenant_id, 'payroll.trace.view_all')
    OR (
      employee_id IN (
        SELECT id FROM public.employees
        WHERE auth_user_id = auth.uid() AND tenant_id = payroll_explanation_cache.tenant_id
      )
      AND public.has_tenant_permission(tenant_id, 'payroll.explain.own')
    )
  );

-- 4. REBUILD PHASE 07 BROKEN COMPOSITE INDEXES WITH ACTUAL SCHEMA COLUMNS
DROP INDEX IF EXISTS public.idx_attendance_tenant_emp_date;
CREATE INDEX IF NOT EXISTS idx_attendance_tenant_emp_date
  ON public.attendance_records (tenant_id, employee_id, work_date DESC);

DROP INDEX IF EXISTS public.idx_leave_req_tenant_status_created;
CREATE INDEX IF NOT EXISTS idx_leave_req_tenant_status_created
  ON public.leave_requests (tenant_id, status, submitted_at DESC);

DROP INDEX IF EXISTS public.idx_payroll_items_tenant_run;
CREATE INDEX IF NOT EXISTS idx_payroll_items_tenant_run
  ON public.payroll_run_items (tenant_id, run_id);

DROP INDEX IF EXISTS public.idx_payslips_tenant_emp_period;
CREATE INDEX IF NOT EXISTS idx_payslips_tenant_emp_period
  ON public.payslips (tenant_id, employee_id, issued_at DESC);

DROP INDEX IF EXISTS public.idx_notifications_tenant_emp_unread;
CREATE INDEX IF NOT EXISTS idx_notifications_tenant_emp_unread
  ON public.notifications (tenant_id, recipient_employee_id, status, created_at DESC);

-- 5. HARDEN PHASE 09D RPC (wf_execute_action) & ADD MISSING RLS POLICIES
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
  v_actor_role TEXT := coalesce(auth.jwt() ->> 'role', 'EMPLOYEE');
  v_result JSONB;
  v_next_status TEXT;
BEGIN
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant workflow action denied';
  END IF;
  IF v_actor_role = 'PLATFORM_SUPER_ADMIN' THEN
    RAISE EXCEPTION 'Platform Super Admin cannot execute tenant workflow actions';
  END IF;
  IF p_action NOT IN ('APPROVE', 'REJECT', 'REQUEST_REVISION', 'CANCEL', 'WITHDRAW') THEN
    RAISE EXCEPTION 'Invalid workflow action: %', p_action;
  END IF;

  -- Bind actor employee ID strictly to authenticated caller in the same tenant
  IF NOT EXISTS (
    SELECT 1 FROM public.employees e
    WHERE e.id = p_actor_employee_id
      AND e.tenant_id = p_tenant_id
      AND e.auth_user_id = auth.uid()
  ) AND NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.employee_id = p_actor_employee_id
      AND m.tenant_id = p_tenant_id
      AND m.user_id = auth.uid()
      AND m.is_active = TRUE
  ) THEN
    RAISE EXCEPTION 'Actor employee identity mismatch';
  END IF;

  -- 1. Idempotency replay protection (after auth & tenant verification)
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

  -- 3. Action-level authorization check
  IF p_action = 'WITHDRAW' THEN
    IF v_inst.requester_employee_id <> p_actor_employee_id THEN
      RAISE EXCEPTION 'Only the requester can withdraw this workflow instance';
    END IF;
  ELSIF p_action IN ('APPROVE', 'REJECT', 'REQUEST_REVISION') THEN
    IF NOT public.has_tenant_permission(p_tenant_id, 'workflow.task.approve') THEN
      RAISE EXCEPTION 'Missing permission workflow.task.approve';
    END IF;
  ELSIF p_action = 'CANCEL' THEN
    IF v_inst.requester_employee_id <> p_actor_employee_id
       AND NOT public.has_tenant_permission(p_tenant_id, 'workflow.task.approve') THEN
      RAISE EXCEPTION 'Unauthorized workflow cancellation';
    END IF;
  END IF;

  -- 4. Optimistic concurrency check
  IF v_inst.revision_number <> p_expected_revision THEN
    RAISE EXCEPTION 'Stale workflow state: please refresh before acting';
  END IF;

  -- 5. Self-approval protection
  IF p_action = 'APPROVE' AND v_inst.requester_employee_id = p_actor_employee_id THEN
    RAISE EXCEPTION 'Self-approval is strictly prohibited';
  END IF;

  -- 6. Reason required for rejection / revision / cancellation
  IF p_action IN ('REJECT', 'REQUEST_REVISION', 'CANCEL') AND length(coalesce(trim(p_comment), '')) < 5 THEN
    RAISE EXCEPTION 'Reason (min 5 chars) is required for %', p_action;
  END IF;

  v_next_status := CASE p_action
    WHEN 'APPROVE' THEN 'APPROVED'
    WHEN 'REJECT' THEN 'REJECTED'
    WHEN 'REQUEST_REVISION' THEN 'ACTION_REQUIRED'
    WHEN 'WITHDRAW' THEN 'CANCELLED'
    WHEN 'CANCEL' THEN 'CANCELLED'
    ELSE v_inst.status
  END;

  UPDATE public.approval_instances
  SET status = v_next_status,
      revision_number = revision_number + 1,
      updated_at = now()
  WHERE id = p_instance_id AND tenant_id = p_tenant_id;

  INSERT INTO public.workflow_events (
    tenant_id, approval_instance_id, actor_user_id, actor_employee_id, actor_role_code, action, comment
  ) VALUES (
    p_tenant_id, p_instance_id, auth.uid(), p_actor_employee_id, v_actor_role, p_action, p_comment
  );

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, metadata
  ) VALUES (
    p_tenant_id, auth.uid(), 'WF_' || p_action, 'approval_instances', p_instance_id,
    jsonb_build_object('revision', p_expected_revision + 1, 'idempotency_key', p_idempotency_key)
  );

  v_result := jsonb_build_object('instance_id', p_instance_id, 'action', p_action, 'status', v_next_status, 'revision', p_expected_revision + 1);
  INSERT INTO public.workflow_idempotency_keys (tenant_id, idempotency_key, action_type, response_payload)
  VALUES (p_tenant_id, p_idempotency_key, p_action, v_result);

  RETURN v_result;
END;
$$;

-- Close policy-less Phase 09D RLS tables
DROP POLICY IF EXISTS wf_nodes_tenant_select ON public.workflow_nodes;
CREATE POLICY wf_nodes_tenant_select ON public.workflow_nodes
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS wf_transitions_tenant_select ON public.workflow_transitions;
CREATE POLICY wf_transitions_tenant_select ON public.workflow_transitions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS wf_conditions_tenant_select ON public.workflow_conditions;
CREATE POLICY wf_conditions_tenant_select ON public.workflow_conditions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS wf_sla_tenant_select ON public.workflow_sla_policies;
CREATE POLICY wf_sla_tenant_select ON public.workflow_sla_policies
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

DROP POLICY IF EXISTS wf_escalations_tenant_select ON public.workflow_escalation_events;
CREATE POLICY wf_escalations_tenant_select ON public.workflow_escalation_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'workflow.monitor.view')
  );

DROP POLICY IF EXISTS wf_idempotency_tenant_select ON public.workflow_idempotency_keys;
CREATE POLICY wf_idempotency_tenant_select ON public.workflow_idempotency_keys
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'workflow.audit.view')
  );

-- 6. HARDEN PHASE 09E CLEANUP FUNCTION & GOVERNANCE/SAFETY LOG RLS
REVOKE ALL ON FUNCTION public.ai_purge_expired_conversations() FROM PUBLIC;
REVOKE ALL ON FUNCTION public.ai_purge_expired_conversations() FROM anon;
REVOKE ALL ON FUNCTION public.ai_purge_expired_conversations() FROM authenticated;
GRANT EXECUTE ON FUNCTION public.ai_purge_expired_conversations() TO service_role;

DROP POLICY IF EXISTS ai_tool_logs_tenant_select ON public.ai_tool_execution_logs;
DROP POLICY IF EXISTS ai_tool_logs_scoped_select ON public.ai_tool_execution_logs;
CREATE POLICY ai_tool_logs_scoped_select ON public.ai_tool_execution_logs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      actor_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'copilot.governance.view')
    )
  );

DROP POLICY IF EXISTS ai_usage_tenant_select ON public.ai_usage_logs;
DROP POLICY IF EXISTS ai_usage_scoped_select ON public.ai_usage_logs;
CREATE POLICY ai_usage_scoped_select ON public.ai_usage_logs
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND (
      actor_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'copilot.usage.view')
    )
  );

DROP POLICY IF EXISTS ai_safety_tenant_select ON public.ai_safety_events;
DROP POLICY IF EXISTS ai_safety_scoped_select ON public.ai_safety_events;
CREATE POLICY ai_safety_scoped_select ON public.ai_safety_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND public.has_tenant_permission(tenant_id, 'copilot.safety.view')
  );

-- 7. HARDEN PHASE 09F ANOMALY RPC & CLOSE POLICY-LESS ANOMALY TABLES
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
  IF auth.uid() IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF (auth.jwt() ->> 'tenant_id') IS DISTINCT FROM p_tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant anomaly transition denied';
  END IF;
  IF v_role IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN') THEN
    RAISE EXCEPTION 'Unauthorized role % for anomaly investigation transition', v_role;
  END IF;
  IF NOT public.has_tenant_permission(p_tenant_id, 'anomaly.investigation.manage') THEN
    RAISE EXCEPTION 'Missing permission anomaly.investigation.manage';
  END IF;
  IF p_target_status = 'FALSE_POSITIVE' AND NOT public.has_tenant_permission(p_tenant_id, 'anomaly.false_positive.mark') THEN
    RAISE EXCEPTION 'Missing permission anomaly.false_positive.mark';
  END IF;
  IF p_target_status = 'ESCALATED' AND NOT public.has_tenant_permission(p_tenant_id, 'anomaly.investigation.escalate') THEN
    RAISE EXCEPTION 'Missing permission anomaly.investigation.escalate';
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

DROP POLICY IF EXISTS anom_events_role_select ON public.anomaly_events;
CREATE POLICY anom_events_role_select ON public.anomaly_events
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'anomaly.dashboard.view')
  );

DROP POLICY IF EXISTS anom_features_role_select ON public.anomaly_features;
CREATE POLICY anom_features_role_select ON public.anomaly_features
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'anomaly.dashboard.view')
  );

DROP POLICY IF EXISTS anom_rule_versions_role_select ON public.anomaly_rule_versions;
CREATE POLICY anom_rule_versions_role_select ON public.anomaly_rule_versions
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'anomaly.rules.view')
  );

DROP POLICY IF EXISTS anom_investigations_role_select ON public.anomaly_investigations;
CREATE POLICY anom_investigations_role_select ON public.anomaly_investigations
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') NOT IN ('EMPLOYEE', 'PLATFORM_SUPER_ADMIN')
    AND EXISTS (SELECT 1 FROM public.anomaly_findings f WHERE f.id = finding_id)
  );

DROP POLICY IF EXISTS anom_assignments_role_select ON public.anomaly_assignments;
CREATE POLICY anom_assignments_role_select ON public.anomaly_assignments
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND (
      assignee_user_id = auth.uid()
      OR public.has_tenant_permission(tenant_id, 'anomaly.audit.view')
    )
  );

DROP POLICY IF EXISTS anom_feedback_role_select ON public.anomaly_feedback;
CREATE POLICY anom_feedback_role_select ON public.anomaly_feedback
  FOR SELECT USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND public.has_tenant_permission(tenant_id, 'anomaly.rules.view')
  );

-- 8. TIGHTEN PHASE 09G WITH CHECK ON EMPLOYEE_TASKS & EMPLOYEE_PREFERENCES
DROP POLICY IF EXISTS exp_pref_own_all ON public.employee_preferences;
CREATE POLICY exp_pref_own_all ON public.employee_preferences
  FOR ALL USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  ) WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND employee_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
    AND mandatory_compliance_locked = TRUE
  );

DROP POLICY IF EXISTS exp_tasks_own_all ON public.employee_tasks;
CREATE POLICY exp_tasks_own_all ON public.employee_tasks
  FOR ALL USING (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND owner_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  ) WITH CHECK (
    tenant_id = (auth.jwt() ->> 'tenant_id')::uuid
    AND owner_user_id = auth.uid()
    AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
  );

-- ============================================================================
-- MANUAL ROLLBACK NOTES (execute only if reverting Phase 10A SQL hardening):
-- * Policies and functions above replace older definitions idempotently.
-- * To revert, re-apply specific prior migration policy/function definitions.
-- ============================================================================
