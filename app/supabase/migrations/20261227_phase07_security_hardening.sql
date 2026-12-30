-- =============================================================================
-- NexHR Migration: PHASE 07 — Full System Security, RLS, RPC & Performance Hardening
-- Date: 2026-12-27
-- Non-destructive additive migration closing audit gaps across UI-01..UI-06:
--   1. Enables RLS on bpjs_rule_versions & tax_rule_versions (read-only).
--   2. Adds permission-scoped RLS policies for 6 policy-less UI-05 payroll tables.
--   3. Replaces broad FOR ALL tenant-only policies on companies/branch_geofences/
--      invitations with granular has_permission(...) policies.
--   4. Adds complete RLS policies for all 16 policy-less UI-06 governance tables.
--   5. Hardens rpc_transfer_tenant_ownership() with JWT tenant binding,
--      FOR UPDATE lock, active same-tenant target check & atomic audit log write.
--   6. Adds backend module entitlement helper has_module_entitlement().
--   7. Adds immutable audit log protection trigger blocking UPDATE/DELETE.
--   8. Adds composite tenant-scoped indexes for 100..10,000 employee scale.
-- =============================================================================

-- Ensure public.has_permission exists cleanly and delegates to public.has_tenant_permission
CREATE OR REPLACE FUNCTION public.has_permission(
  p_tenant_id uuid,
  p_permission text
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT (auth.jwt() ->> 'tenant_id') = p_tenant_id::text
     AND coalesce(auth.jwt() ->> 'role', 'EMPLOYEE') <> 'PLATFORM_SUPER_ADMIN'
     AND public.has_tenant_permission(p_tenant_id, p_permission);
$$;

-- 1. Enable RLS & read-only policies for regulatory reference tables (UI-05)
ALTER TABLE public.bpjs_rule_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.tax_rule_versions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS bpjs_rules_select_auth ON public.bpjs_rule_versions;
CREATE POLICY bpjs_rules_select_auth ON public.bpjs_rule_versions
  FOR SELECT TO authenticated USING (true);

DROP POLICY IF EXISTS tax_rules_select_auth ON public.tax_rule_versions;
CREATE POLICY tax_rules_select_auth ON public.tax_rule_versions
  FOR SELECT TO authenticated USING (true);

-- 2. Close 6 policy-less UI-05 payroll tables with strict tenant + PBAC checks
DROP POLICY IF EXISTS salary_structures_select_scoped ON public.salary_structures;
CREATE POLICY salary_structures_select_scoped ON public.salary_structures
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'payroll.component.view')
  );

DROP POLICY IF EXISTS payroll_calc_details_select_scoped ON public.payroll_calculation_details;
CREATE POLICY payroll_calc_details_select_scoped ON public.payroll_calculation_details
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'payroll.view_salary')
      OR public.has_permission(tenant_id, 'payroll.approve')
    )
  );

DROP POLICY IF EXISTS payroll_exceptions_select_scoped ON public.payroll_exceptions;
CREATE POLICY payroll_exceptions_select_scoped ON public.payroll_exceptions
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'payroll.calculate')
      OR public.has_permission(tenant_id, 'payroll.approve')
    )
  );

DROP POLICY IF EXISTS payroll_corrections_select_scoped ON public.payroll_corrections;
CREATE POLICY payroll_corrections_select_scoped ON public.payroll_corrections
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'payroll.correction.submit')
      OR public.has_permission(tenant_id, 'payroll.correction.approve')
    )
  );

DROP POLICY IF EXISTS reimbursements_select_scoped ON public.reimbursement_requests;
CREATE POLICY reimbursements_select_scoped ON public.reimbursement_requests
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'payroll.reimbursement.view')
      OR public.has_permission(tenant_id, 'payroll.reimbursement.approve')
    )
  );

DROP POLICY IF EXISTS thr_records_select_scoped ON public.thr_records;
CREATE POLICY thr_records_select_scoped ON public.thr_records
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'payroll.view_salary')
  );

-- 3. Replace overly broad FOR ALL policies in UI-06 with granular PBAC policies
DROP POLICY IF EXISTS companies_rw_own ON public.companies;
DROP POLICY IF EXISTS companies_select_tenant ON public.companies;
CREATE POLICY companies_select_tenant ON public.companies
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.company.view')
  );
DROP POLICY IF EXISTS companies_write_managed ON public.companies;
CREATE POLICY companies_write_managed ON public.companies
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.company.manage')
  );
DROP POLICY IF EXISTS companies_update_managed ON public.companies;
CREATE POLICY companies_update_managed ON public.companies
  FOR UPDATE TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.company.manage')
  )
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.company.manage')
  );

DROP POLICY IF EXISTS branch_geofences_rw_own ON public.branch_geofences;
DROP POLICY IF EXISTS branch_geofences_select_tenant ON public.branch_geofences;
CREATE POLICY branch_geofences_select_tenant ON public.branch_geofences
  FOR SELECT TO authenticated
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'));
DROP POLICY IF EXISTS branch_geofences_insert_managed ON public.branch_geofences;
CREATE POLICY branch_geofences_insert_managed ON public.branch_geofences
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.branch.manage')
  );
DROP POLICY IF EXISTS branch_geofences_update_managed ON public.branch_geofences;
CREATE POLICY branch_geofences_update_managed ON public.branch_geofences
  FOR UPDATE TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.branch.manage')
  )
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.branch.manage')
  );

DROP POLICY IF EXISTS invitations_rw_own ON public.invitations;
DROP POLICY IF EXISTS invitations_select_managed ON public.invitations;
CREATE POLICY invitations_select_managed ON public.invitations
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.user.view')
  );
DROP POLICY IF EXISTS invitations_insert_managed ON public.invitations;
CREATE POLICY invitations_insert_managed ON public.invitations
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.user.invite')
    AND lower(role_code) <> 'platform_super_admin'
  );
DROP POLICY IF EXISTS invitations_update_managed ON public.invitations;
CREATE POLICY invitations_update_managed ON public.invitations
  FOR UPDATE TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.user.manage')
  )
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.user.manage')
  );

-- 4. Complete RLS policies for all 16 previously policy-less UI-06 tables
DROP POLICY IF EXISTS tenant_owners_select_tenant ON public.tenant_owners;
CREATE POLICY tenant_owners_select_tenant ON public.tenant_owners
  FOR SELECT TO authenticated
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'));

DROP POLICY IF EXISTS subscriptions_select_scoped ON public.subscriptions;
CREATE POLICY subscriptions_select_scoped ON public.subscriptions
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.subscription.view')
  );

DROP POLICY IF EXISTS subscription_entitlements_select_tenant ON public.subscription_entitlements;
CREATE POLICY subscription_entitlements_select_tenant ON public.subscription_entitlements
  FOR SELECT TO authenticated
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'));

DROP POLICY IF EXISTS invoices_select_owner_only ON public.invoices;
CREATE POLICY invoices_select_owner_only ON public.invoices
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS payments_select_owner_only ON public.payments;
CREATE POLICY payments_select_owner_only ON public.payments
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.billing.view')
  );

DROP POLICY IF EXISTS usage_records_select_scoped ON public.usage_records;
CREATE POLICY usage_records_select_scoped ON public.usage_records
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.dashboard.view')
  );

DROP POLICY IF EXISTS module_configs_select_tenant ON public.module_configurations;
CREATE POLICY module_configs_select_tenant ON public.module_configurations
  FOR SELECT TO authenticated
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'));
DROP POLICY IF EXISTS module_configs_update_owner ON public.module_configurations;
CREATE POLICY module_configs_update_owner ON public.module_configurations
  FOR UPDATE TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.module.manage')
  )
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.module.manage')
  );

DROP POLICY IF EXISTS company_settings_select_scoped ON public.company_settings;
CREATE POLICY company_settings_select_scoped ON public.company_settings
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.policy.view')
  );
DROP POLICY IF EXISTS company_settings_write_scoped ON public.company_settings;
CREATE POLICY company_settings_write_scoped ON public.company_settings
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.policy.manage')
  );

DROP POLICY IF EXISTS attendance_policies_select_scoped ON public.attendance_policies;
CREATE POLICY attendance_policies_select_scoped ON public.attendance_policies
  FOR SELECT TO authenticated
  USING (tenant_id::text = (auth.jwt() ->> 'tenant_id'));
DROP POLICY IF EXISTS attendance_policies_write_scoped ON public.attendance_policies;
CREATE POLICY attendance_policies_write_scoped ON public.attendance_policies
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.policy.manage')
  );

DROP POLICY IF EXISTS payroll_settings_select_scoped ON public.payroll_settings;
CREATE POLICY payroll_settings_select_scoped ON public.payroll_settings
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND (
      public.has_permission(tenant_id, 'tenant.policy.view')
      OR public.has_permission(tenant_id, 'payroll.period.view')
    )
  );

DROP POLICY IF EXISTS integrations_select_scoped ON public.integrations;
CREATE POLICY integrations_select_scoped ON public.integrations
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.integration.view')
  );

DROP POLICY IF EXISTS integration_logs_select_scoped ON public.integration_logs;
CREATE POLICY integration_logs_select_scoped ON public.integration_logs
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.integration.view')
  );

DROP POLICY IF EXISTS security_events_select_scoped ON public.security_events;
CREATE POLICY security_events_select_scoped ON public.security_events
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.security.view')
  );

DROP POLICY IF EXISTS retention_policies_select_scoped ON public.retention_policies;
CREATE POLICY retention_policies_select_scoped ON public.retention_policies
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.privacy.view')
  );

DROP POLICY IF EXISTS privacy_requests_select_scoped ON public.privacy_requests;
CREATE POLICY privacy_requests_select_scoped ON public.privacy_requests
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.privacy.view')
  );
DROP POLICY IF EXISTS privacy_requests_insert_scoped ON public.privacy_requests;
CREATE POLICY privacy_requests_insert_scoped ON public.privacy_requests
  FOR INSERT TO authenticated
  WITH CHECK (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.privacy.manage')
    AND requested_by_user_id = auth.uid()
  );

DROP POLICY IF EXISTS ownership_transfers_select_owner ON public.ownership_transfers;
CREATE POLICY ownership_transfers_select_owner ON public.ownership_transfers
  FOR SELECT TO authenticated
  USING (
    tenant_id::text = (auth.jwt() ->> 'tenant_id')
    AND public.has_permission(tenant_id, 'tenant.ownership.transfer')
  );

-- 5. Backend Entitlement Enforcement Helper (server-side, never UI-only)
CREATE OR REPLACE FUNCTION public.has_module_entitlement(
  p_tenant_id uuid,
  p_module_code text
)
RETURNS boolean
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
  SELECT EXISTS (
    SELECT 1
    FROM public.subscriptions s
    JOIN public.subscription_entitlements e ON e.subscription_id = s.id
    WHERE s.tenant_id = p_tenant_id
      AND s.status IN ('TRIAL', 'TRIALING', 'ACTIVE', 'PAST_DUE', 'PAYMENT_RETRY', 'GRACE_PERIOD', 'CANCEL_AT_PERIOD_END')
      AND e.module_code = p_module_code
      AND e.is_entitled = true
  );
$$;

-- 6. Harden rpc_transfer_tenant_ownership() (JWT tenant binding, FOR UPDATE lock,
--    active target membership verification & atomic audit log insertion)
CREATE OR REPLACE FUNCTION public.rpc_transfer_tenant_ownership(
  p_tenant_id uuid,
  p_target_user_id uuid,
  p_reason text
)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  v_actor uuid := auth.uid();
  v_jwt_tenant text := auth.jwt() ->> 'tenant_id';
  v_owner_row_id uuid;
  v_transfer_id uuid;
BEGIN
  IF v_actor IS NULL THEN
    RAISE EXCEPTION 'Authentication required';
  END IF;
  IF v_jwt_tenant IS NULL OR v_jwt_tenant <> p_tenant_id::text THEN
    RAISE EXCEPTION 'Cross-tenant ownership transfer denied';
  END IF;
  IF length(trim(coalesce(p_reason, ''))) < 8 THEN
    RAISE EXCEPTION 'Reason must be at least 8 characters';
  END IF;
  IF v_actor = p_target_user_id THEN
    RAISE EXCEPTION 'Cannot transfer ownership to self';
  END IF;

  -- Lock current primary owner row to prevent race conditions / dual primary owner
  SELECT id INTO v_owner_row_id
  FROM public.tenant_owners
  WHERE tenant_id = p_tenant_id
    AND user_id = v_actor
    AND is_primary = true
    AND revoked_at IS NULL
  FOR UPDATE;

  IF v_owner_row_id IS NULL THEN
    RAISE EXCEPTION 'Only active primary tenant owner can transfer ownership';
  END IF;

  -- Verify target belongs to the SAME tenant with active membership
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.tenant_id = p_tenant_id
      AND m.user_id = p_target_user_id
      AND m.is_active = true
  ) THEN
    RAISE EXCEPTION 'Target user must be an active member of the same tenant';
  END IF;

  UPDATE public.tenant_owners
    SET is_primary = false, revoked_at = now()
    WHERE id = v_owner_row_id;

  INSERT INTO public.tenant_owners (tenant_id, user_id, is_primary)
    VALUES (p_tenant_id, p_target_user_id, true);

  INSERT INTO public.ownership_transfers (
    tenant_id, current_owner_user_id, target_user_id, reason, status, reauthenticated_at, completed_at
  )
    VALUES (p_tenant_id, v_actor, p_target_user_id, trim(p_reason), 'COMPLETED', now(), now())
    RETURNING id INTO v_transfer_id;

  INSERT INTO public.audit_logs (
    tenant_id, actor_user_id, action, entity_type, entity_id, metadata
  )
    VALUES (
      p_tenant_id,
      v_actor,
      'OWNERSHIP_TRANSFER_COMPLETED',
      'ownership_transfer',
      v_transfer_id,
      jsonb_build_object('target_user_id', p_target_user_id::text)
    );

  RETURN v_transfer_id;
END;
$$;

-- 7. Immutable Audit Log Protection Trigger (no UPDATE or DELETE allowed)
CREATE OR REPLACE FUNCTION public.prevent_audit_log_mutation()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
  RAISE EXCEPTION 'Audit logs are immutable append-only records';
END;
$$;

DROP TRIGGER IF EXISTS trg_audit_logs_immutable ON public.audit_logs;
CREATE TRIGGER trg_audit_logs_immutable
  BEFORE UPDATE OR DELETE ON public.audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

DROP TRIGGER IF EXISTS trg_payroll_audit_logs_immutable ON public.payroll_audit_logs;
CREATE TRIGGER trg_payroll_audit_logs_immutable
  BEFORE UPDATE OR DELETE ON public.payroll_audit_logs
  FOR EACH ROW EXECUTE FUNCTION public.prevent_audit_log_mutation();

-- 8. Composite Tenant-Scoped Performance Indexes (100 .. 10,000+ employee scale)
CREATE INDEX IF NOT EXISTS idx_employees_tenant_status
  ON public.employees (tenant_id, employment_status);
CREATE INDEX IF NOT EXISTS idx_attendance_tenant_emp_date
  ON public.attendance_records (tenant_id, employee_id, work_date DESC);
CREATE INDEX IF NOT EXISTS idx_leave_req_tenant_status_created
  ON public.leave_requests (tenant_id, status, submitted_at DESC);
CREATE INDEX IF NOT EXISTS idx_payroll_items_tenant_run
  ON public.payroll_run_items (tenant_id, run_id);
CREATE INDEX IF NOT EXISTS idx_payslips_tenant_emp_period
  ON public.payslips (tenant_id, employee_id, issued_at DESC);
CREATE INDEX IF NOT EXISTS idx_invitations_tenant_status_exp
  ON public.invitations (tenant_id, status, expires_at);
CREATE INDEX IF NOT EXISTS idx_security_events_tenant_created
  ON public.security_events (tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_notifications_tenant_emp_unread
  ON public.notifications (tenant_id, recipient_employee_id, status, created_at DESC);

-- =============================================================================
-- ROLLBACK SQL (manual emergency rollback reference)
-- DROP TRIGGER IF EXISTS trg_payroll_audit_logs_immutable ON public.payroll_audit_logs;
-- DROP TRIGGER IF EXISTS trg_audit_logs_immutable ON public.audit_logs;
-- DROP FUNCTION IF EXISTS public.prevent_audit_log_mutation();
-- DROP FUNCTION IF EXISTS public.has_module_entitlement(uuid, text);
-- DROP INDEX IF EXISTS idx_employees_tenant_status, idx_attendance_tenant_emp_date,
--   idx_leave_req_tenant_status_created, idx_payroll_items_tenant_run,
--   idx_payslips_tenant_emp_period, idx_invitations_tenant_status_exp,
--   idx_security_events_tenant_created, idx_notifications_tenant_emp_unread;
-- =============================================================================
