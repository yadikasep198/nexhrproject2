-- =============================================================================
-- NexHR Migration: Phase 03A — Leave Management Engine (Production-Grade)
-- Date: 2026-12-30
-- Strictly additive & idempotent upgrade on top of:
--   UI-01E (leave_types, leave_policies, leave_accrual_rules, holiday_calendars,
--           leave_requests, leave_request_attachments, leave_transactions,
--           leave_balances view, leave_calendar_entries),
--   UI-01F (employees, branches, notifications),
--   UI-03  (departments),
--   Phase 01A/01B (memberships.user_id, is_active, lifecycle_state, status,
--                  scope_type, expires_at, rpc_check_tenant_permission_v2),
--   Phase 02E (absence_records linked_leave_request_id reconciliation).
--
-- Phase Boundaries:
--   - Does NOT replace UI-01E leave_transactions/leave_balances ledger.
--   - Establishes leave_request_balance_references contract for Phase 03B.
--   - Marks unverified statutory configurations as 'NEEDS_LEGAL_CONFIGURATION'.
--   - Zero destructive drops; preserves legacy UI-01E statuses & columns.
--   - RLS enabled on every table; zero anon access; direct writes blocked.
-- =============================================================================

-- 1. Seed canonical Phase 03A permissions (idempotent; preserves UI-02 leave.* permissions)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('leave.request.own', 'leave', 'Buat draft, ajukan, tarik, dan ajukan pembatalan cuti pribadi', FALSE),
  ('leave.read.own', 'leave', 'Lihat riwayat, status, dan dokumen cuti pribadi', TRUE),
  ('leave.types.manage', 'leave', 'Buat, ubah, aktifkan, dan nonaktifkan jenis cuti tenant', TRUE),
  ('leave.policy.manage', 'leave', 'Kelola fondasi kebijakan dan versi aturan cuti tenant', TRUE),
  ('leave.calendar.view_company', 'leave', 'Lihat kalender cuti agregat/terbatas tingkat cabang dan perusahaan', FALSE),
  ('leave.document.view_authorized', 'leave', 'Akses dokumen pendukung cuti karyawan sesuai kewenangan HR/approver', TRUE),
  ('leave.cancel.approve', 'leave', 'Setujui atau tolak permintaan pembatalan cuti yang sudah disetujui', TRUE),
  ('leave.audit.view', 'leave', 'Lihat jejak audit perubahan jenis, kebijakan, dan status cuti', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Additive upgrade: public.leave_types (preserve UI-01E rows & unique(tenant_id, code))
ALTER TABLE public.leave_types
  ADD COLUMN IF NOT EXISTS category_tier text NOT NULL DEFAULT 'COMPANY_BENEFIT',
  ADD COLUMN IF NOT EXISTS is_paid boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS requires_approval boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS eligible_employment_statuses text[] NOT NULL DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
  ADD COLUMN IF NOT EXISTS effective_from date NOT NULL DEFAULT CURRENT_DATE,
  ADD COLUMN IF NOT EXISTS effective_to date NULL,
  ADD COLUMN IF NOT EXISTS updated_by_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lt_category_tier_chk' AND conrelid = 'public.leave_types'::regclass) THEN
    ALTER TABLE public.leave_types
      ADD CONSTRAINT lt_category_tier_chk CHECK (category_tier IN ('STATUTORY', 'COMPANY_BENEFIT', 'CUSTOM'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lt_effective_window_chk' AND conrelid = 'public.leave_types'::regclass) THEN
    ALTER TABLE public.leave_types
      ADD CONSTRAINT lt_effective_window_chk CHECK (effective_to IS NULL OR effective_to >= effective_from);
  END IF;
END $$;

-- 3. Additive upgrade: public.leave_policies (Policy Configuration Foundation for Phase 03B)
ALTER TABLE public.leave_policies
  ADD COLUMN IF NOT EXISTS policy_name text NOT NULL DEFAULT 'Kebijakan Cuti Tenant',
  ADD COLUMN IF NOT EXISTS include_weekends boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS include_public_holidays boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS allow_half_day boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS requires_attachment boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS requires_approval boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS allow_past_date_requests boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS max_past_days integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS eligible_employment_statuses text[] NOT NULL DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
  ADD COLUMN IF NOT EXISTS entitlement_reference text NULL,
  ADD COLUMN IF NOT EXISTS accrual_reference text NULL,
  ADD COLUMN IF NOT EXISTS carry_over_reference text NULL,
  ADD COLUMN IF NOT EXISTS expiration_reference text NULL,
  ADD COLUMN IF NOT EXISTS legal_verification_status text NOT NULL DEFAULT 'NEEDS_LEGAL_CONFIGURATION',
  ADD COLUMN IF NOT EXISTS updated_by_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lp_legal_status_chk' AND conrelid = 'public.leave_policies'::regclass) THEN
    ALTER TABLE public.leave_policies
      ADD CONSTRAINT lp_legal_status_chk CHECK (legal_verification_status IN ('VERIFIED', 'NEEDS_LEGAL_CONFIGURATION'));
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lp_max_past_days_chk' AND conrelid = 'public.leave_policies'::regclass) THEN
    ALTER TABLE public.leave_policies
      ADD CONSTRAINT lp_max_past_days_chk CHECK (max_past_days >= 0);
  END IF;
END $$;

-- 4. Additive upgrade: public.leave_requests (preserve all UI-01E & Phase 02E compatibility)
ALTER TABLE public.leave_requests
  ADD COLUMN IF NOT EXISTS branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS current_approval_level integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS required_approval_levels jsonb NOT NULL DEFAULT '["MANAGER","HR_ADMIN"]'::jsonb,
  ADD COLUMN IF NOT EXISTS last_approver_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS rejection_reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS cancellation_reason text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS balance_reservation_ref_id uuid NULL,
  ADD COLUMN IF NOT EXISTS attendance_synced_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS revision_number integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS created_by_user_id uuid NULL REFERENCES auth.users(id);

-- Backfill branch_id & department_id from public.employees where missing
UPDATE public.leave_requests r
SET branch_id = COALESCE(r.branch_id, e.branch_id),
    department_id = COALESCE(r.department_id, e.department_id)
FROM public.employees e
WHERE e.id = r.employee_id AND e.tenant_id = r.tenant_id
  AND (r.branch_id IS NULL OR r.department_id IS NULL);

-- Widen status CHECK idempotently (keeps UI-01E legacy + Phase 03A canonical lifecycle)
DO $$
DECLARE
  v_con record;
BEGIN
  FOR v_con IN
    SELECT c.conname
    FROM pg_constraint c
    JOIN pg_class t ON t.oid = c.conrelid
    JOIN pg_namespace n ON n.oid = t.relnamespace
    WHERE n.nspname = 'public'
      AND t.relname = 'leave_requests'
      AND c.contype = 'c'
      AND (
        pg_get_constraintdef(c.oid) ILIKE '%status%'
        OR c.conname IN ('lr_status_chk', 'lr_version_chk', 'lr_approval_level_chk', 'lr_revision_chk')
      )
  LOOP
    EXECUTE format('ALTER TABLE public.leave_requests DROP CONSTRAINT IF EXISTS %I', v_con.conname);
  END LOOP;
END $$;

ALTER TABLE public.leave_requests
  ADD CONSTRAINT lr_status_chk CHECK (status IN (
    'DRAFT', 'SUBMITTED', 'PENDING', 'PENDING_APPROVAL',
    'APPROVED', 'REJECTED', 'CANCEL_REQUESTED', 'CANCELLED',
    'WITHDRAWN', 'NEEDS_REVISION', 'AWAITING_DOCUMENT'
  )),
  ADD CONSTRAINT lr_version_chk CHECK (version >= 1),
  ADD CONSTRAINT lr_approval_level_chk CHECK (current_approval_level >= 1),
  ADD CONSTRAINT lr_revision_chk CHECK (revision_number >= 1);

-- 5. Additive upgrade: public.leave_request_attachments (private bucket security metadata)
ALTER TABLE public.leave_request_attachments
  ADD COLUMN IF NOT EXISTS mime_type text NOT NULL DEFAULT 'application/octet-stream',
  ADD COLUMN IF NOT EXISTS sha256_hash text NULL,
  ADD COLUMN IF NOT EXISTS is_private boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS replaced_by_attachment_id uuid NULL REFERENCES public.leave_request_attachments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS uploaded_by_user_id uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

DO $$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lra_private_only_chk' AND conrelid = 'public.leave_request_attachments'::regclass) THEN
    ALTER TABLE public.leave_request_attachments
      ADD CONSTRAINT lra_private_only_chk CHECK (is_private = true);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'lra_ext_chk' AND conrelid = 'public.leave_request_attachments'::regclass) THEN
    ALTER TABLE public.leave_request_attachments
      ADD CONSTRAINT lra_ext_chk CHECK (lower(extension) IN ('pdf', 'jpg', 'jpeg', 'png'));
  END IF;
END $$;

-- 6. Additive upgrade: public.leave_calendar_entries (privacy-safe org filtering)
ALTER TABLE public.leave_calendar_entries
  ADD COLUMN IF NOT EXISTS branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS leave_type_id uuid NULL REFERENCES public.leave_types(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS status text NOT NULL DEFAULT 'APPROVED',
  ADD COLUMN IF NOT EXISTS is_privacy_masked boolean NOT NULL DEFAULT true;

-- 7. New Phase 03A Supporting Tables (no duplication of UI-01E tables)
CREATE TABLE IF NOT EXISTS public.leave_approval_steps (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  leave_request_id uuid NOT NULL REFERENCES public.leave_requests(id) ON DELETE CASCADE,
  level_no integer NOT NULL CHECK (level_no >= 1),
  approver_role text NOT NULL,
  approver_user_id uuid NULL REFERENCES auth.users(id),
  delegated_from_user_id uuid NULL REFERENCES auth.users(id),
  decision text NOT NULL DEFAULT 'PENDING'
    CHECK (decision IN ('PENDING', 'APPROVED', 'REJECTED', 'CANCEL_APPROVED', 'CANCEL_REJECTED', 'SKIPPED')),
  comment text NOT NULL DEFAULT '',
  decided_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, leave_request_id, level_no)
);

CREATE TABLE IF NOT EXISTS public.leave_status_history (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  leave_request_id uuid NOT NULL REFERENCES public.leave_requests(id) ON DELETE CASCADE,
  previous_status text NULL,
  new_status text NOT NULL,
  actor_user_id uuid NOT NULL REFERENCES auth.users(id),
  actor_role text NOT NULL,
  comment text NOT NULL DEFAULT '',
  idempotency_key text NULL,
  transitioned_at timestamptz NOT NULL DEFAULT now()
);

-- Contract table for Phase 03B Leave Balance & Policy Engine (does NOT replace leave_transactions!)
CREATE TABLE IF NOT EXISTS public.leave_request_balance_references (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  leave_request_id uuid NOT NULL REFERENCES public.leave_requests(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  leave_type_id uuid NOT NULL REFERENCES public.leave_types(id) ON DELETE RESTRICT,
  leave_transaction_id uuid NULL REFERENCES public.leave_transactions(id) ON DELETE SET NULL,
  reserved_units numeric(8,2) NOT NULL DEFAULT 0 CHECK (reserved_units >= 0),
  consumed_units numeric(8,2) NOT NULL DEFAULT 0 CHECK (consumed_units >= 0),
  released_units numeric(8,2) NOT NULL DEFAULT 0 CHECK (released_units >= 0),
  contract_status text NOT NULL DEFAULT 'NOT_REQUIRED'
    CHECK (contract_status IN ('NOT_REQUIRED', 'RESERVED', 'CONSUMED', 'RELEASED', 'NEEDS_BALANCE_ENGINE')),
  idempotency_key text NOT NULL,
  updated_at timestamptz NOT NULL DEFAULT now(),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, leave_request_id),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS public.leave_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  action text NOT NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  actor_role text NOT NULL,
  summary text NOT NULL,
  metadata jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 8. Performance Indexes
CREATE INDEX IF NOT EXISTS idx_leave_requests_dept_branch_dates
  ON public.leave_requests (tenant_id, department_id, branch_id, start_date DESC);
CREATE INDEX IF NOT EXISTS idx_leave_approval_steps_req
  ON public.leave_approval_steps (tenant_id, leave_request_id, level_no);
CREATE INDEX IF NOT EXISTS idx_leave_status_hist_req_time
  ON public.leave_status_history (tenant_id, leave_request_id, transitioned_at DESC);
CREATE INDEX IF NOT EXISTS idx_leave_bal_ref_emp_type
  ON public.leave_request_balance_references (tenant_id, employee_id, leave_type_id);
CREATE INDEX IF NOT EXISTS idx_leave_audit_tenant_time
  ON public.leave_audit_logs (tenant_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_leave_cal_tenant_date_org
  ON public.leave_calendar_entries (tenant_id, entry_date, department_id, branch_id);

-- 9. Enable RLS & Enforce Zero Direct Client Writes on All Phase 03A Tables
DO $$
DECLARE
  v_tbl text;
BEGIN
  FOREACH v_tbl IN ARRAY ARRAY[
    'leave_types',
    'leave_policies',
    'leave_requests',
    'leave_request_attachments',
    'leave_calendar_entries',
    'leave_approval_steps',
    'leave_status_history',
    'leave_request_balance_references',
    'leave_audit_logs'
  ]
  LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_deny_ins', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', v_tbl || '_p03a_deny_ins', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_deny_upd', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', v_tbl || '_p03a_deny_upd', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_deny_del', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR DELETE TO authenticated USING (false)', v_tbl || '_p03a_deny_del', v_tbl);
  END LOOP;
END $$;

-- Read policies strictly membership-verified & zero-anon
DROP POLICY IF EXISTS leave_types_select_tenant ON public.leave_types;
CREATE POLICY leave_types_select_tenant ON public.leave_types
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_types.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
    AND (
      is_active = true
      OR public.rpc_check_tenant_permission_v2(leave_types.tenant_id, 'leave.types.manage', NULL, NULL, NULL)
    )
  );

DROP POLICY IF EXISTS leave_policies_select_tenant ON public.leave_policies;
CREATE POLICY leave_policies_select_tenant ON public.leave_policies
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_policies.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS leave_requests_select_own ON public.leave_requests;
CREATE POLICY leave_requests_select_own ON public.leave_requests
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_requests.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = leave_requests.employee_id
          OR public.rpc_check_tenant_permission_v2(
            leave_requests.tenant_id, 'leave.view_team',
            leave_requests.branch_id, leave_requests.department_id, leave_requests.employee_id
          )
          OR public.rpc_check_tenant_permission_v2(
            leave_requests.tenant_id, 'hr.process.view',
            leave_requests.branch_id, leave_requests.department_id, leave_requests.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS leave_attachments_select_own ON public.leave_request_attachments;
CREATE POLICY leave_attachments_select_own ON public.leave_request_attachments
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.leave_requests r
      JOIN public.memberships m ON m.tenant_id = r.tenant_id
        AND m.user_id = auth.uid()
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
      WHERE r.id = leave_request_attachments.leave_request_id
        AND r.tenant_id = leave_request_attachments.tenant_id
        AND (
          m.employee_id = r.employee_id
          OR public.rpc_check_tenant_permission_v2(
            r.tenant_id, 'leave.document.view_authorized', r.branch_id, r.department_id, r.employee_id
          )
          OR public.rpc_check_tenant_permission_v2(
            r.tenant_id, 'leave.review', r.branch_id, r.department_id, r.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS leave_approval_steps_select_scoped ON public.leave_approval_steps;
CREATE POLICY leave_approval_steps_select_scoped ON public.leave_approval_steps
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.leave_requests r
      WHERE r.id = leave_approval_steps.leave_request_id
        AND r.tenant_id = leave_approval_steps.tenant_id
    )
  );

DROP POLICY IF EXISTS leave_status_history_select_scoped ON public.leave_status_history;
CREATE POLICY leave_status_history_select_scoped ON public.leave_status_history
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.leave_requests r
      WHERE r.id = leave_status_history.leave_request_id
        AND r.tenant_id = leave_status_history.tenant_id
    )
  );

DROP POLICY IF EXISTS leave_bal_ref_select_scoped ON public.leave_request_balance_references;
CREATE POLICY leave_bal_ref_select_scoped ON public.leave_request_balance_references
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_request_balance_references.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (
          m.employee_id = leave_request_balance_references.employee_id
          OR public.rpc_check_tenant_permission_v2(
            leave_request_balance_references.tenant_id, 'leave.view_team',
            NULL, NULL, leave_request_balance_references.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS leave_audit_select_hr ON public.leave_audit_logs;
CREATE POLICY leave_audit_select_hr ON public.leave_audit_logs
  FOR SELECT TO authenticated
  USING (
    public.rpc_check_tenant_permission_v2(leave_audit_logs.tenant_id, 'leave.audit.view', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(leave_audit_logs.tenant_id, 'leave.types.manage', NULL, NULL, NULL)
  );

-- 10. RPC: Create / Edit / Activate / Deactivate Leave Type (No hard delete of referenced types!)
CREATE OR REPLACE FUNCTION public.rpc_upsert_leave_type(
  p_tenant_id uuid,
  p_id uuid DEFAULT NULL,
  p_code text DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_description text DEFAULT '',
  p_category_tier text DEFAULT 'COMPANY_BENEFIT',
  p_is_paid boolean DEFAULT true,
  p_unit text DEFAULT 'DAY',
  p_accent_color_key text DEFAULT 'emerald',
  p_is_active boolean DEFAULT true,
  p_uses_balance boolean DEFAULT true,
  p_allow_half_day boolean DEFAULT false,
  p_requires_attachment boolean DEFAULT false,
  p_attachment_required_after_days integer DEFAULT NULL,
  p_requires_approval boolean DEFAULT true,
  p_eligible_employment_statuses text[] DEFAULT ARRAY['PKWTT','PKWT','PROBATION'],
  p_effective_from date DEFAULT CURRENT_DATE,
  p_effective_to date DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row record;
  v_action text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.types.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Tidak memiliki izin mengelola jenis cuti.';
  END IF;
  IF trim(COALESCE(p_code, '')) = '' OR trim(COALESCE(p_name, '')) = '' THEN
    RAISE EXCEPTION 'Kode dan nama jenis cuti wajib diisi.';
  END IF;

  IF p_id IS NULL THEN
    IF EXISTS (
      SELECT 1 FROM public.leave_types
      WHERE tenant_id = p_tenant_id AND upper(code) = upper(trim(p_code))
    ) THEN
      RAISE EXCEPTION 'Kode jenis cuti % sudah digunakan pada tenant ini.', upper(trim(p_code));
    END IF;
    INSERT INTO public.leave_types (
      tenant_id, code, name, description, category_tier, is_paid, unit,
      accent_color_key, is_active, uses_balance, allow_half_day,
      requires_attachment, attachment_required_after_days, requires_approval,
      eligible_employment_statuses, effective_from, effective_to, updated_by_user_id
    ) VALUES (
      p_tenant_id, upper(trim(p_code)), trim(p_name), COALESCE(p_description, ''), p_category_tier,
      p_is_paid, p_unit, COALESCE(p_accent_color_key, 'emerald'), p_is_active, p_uses_balance,
      p_allow_half_day, p_requires_attachment, p_attachment_required_after_days, p_requires_approval,
      p_eligible_employment_statuses, p_effective_from, p_effective_to, v_uid
    ) RETURNING * INTO v_row;
    v_action := 'LEAVE_TYPE_CREATED';
  ELSE
    UPDATE public.leave_types
    SET name = trim(p_name),
        description = COALESCE(p_description, ''),
        category_tier = p_category_tier,
        is_paid = p_is_paid,
        unit = p_unit,
        accent_color_key = COALESCE(p_accent_color_key, accent_color_key),
        is_active = p_is_active,
        uses_balance = p_uses_balance,
        allow_half_day = p_allow_half_day,
        requires_attachment = p_requires_attachment,
        attachment_required_after_days = p_attachment_required_after_days,
        requires_approval = p_requires_approval,
        eligible_employment_statuses = p_eligible_employment_statuses,
        effective_from = p_effective_from,
        effective_to = p_effective_to,
        updated_by_user_id = v_uid,
        updated_at = now()
    WHERE id = p_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.';
    END IF;
    v_action := CASE WHEN p_is_active THEN 'LEAVE_TYPE_UPDATED' ELSE 'LEAVE_TYPE_DEACTIVATED' END;
  END IF;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_TYPE', v_row.id, v_action, v_uid, 'HR_ADMIN', v_action || ': ' || v_row.code || ' (' || v_row.name || ')');

  RETURN jsonb_build_object('leave_type', to_jsonb(v_row));
END;
$$;

-- 11. RPC: Versioned Leave Policy Foundation (explicit NEEDS_LEGAL_CONFIGURATION safety)
CREATE OR REPLACE FUNCTION public.rpc_upsert_leave_policy(
  p_tenant_id uuid,
  p_leave_type_id uuid,
  p_policy_name text,
  p_source_tier text,
  p_source_reference text,
  p_effective_from date,
  p_effective_to date DEFAULT NULL,
  p_min_tenure_months integer DEFAULT 0,
  p_max_consecutive_days integer DEFAULT NULL,
  p_min_notice_days integer DEFAULT 0,
  p_include_weekends boolean DEFAULT false,
  p_include_public_holidays boolean DEFAULT false,
  p_allow_half_day boolean DEFAULT false,
  p_allow_negative_balance boolean DEFAULT false,
  p_reserve_on_submit boolean DEFAULT true,
  p_requires_attachment boolean DEFAULT false,
  p_requires_approval boolean DEFAULT true,
  p_allow_past_date_requests boolean DEFAULT false,
  p_max_past_days integer DEFAULT 0,
  p_entitlement_reference text DEFAULT NULL,
  p_accrual_reference text DEFAULT NULL,
  p_carry_over_reference text DEFAULT NULL,
  p_expiration_reference text DEFAULT NULL,
  p_legal_verification_status text DEFAULT 'NEEDS_LEGAL_CONFIGURATION'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_next_ver integer;
  v_row record;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.policy.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Tidak memiliki izin mengelola kebijakan cuti.';
  END IF;
  PERFORM 1 FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Jenis cuti tidak ditemukan pada tenant ini.';
  END IF;

  SELECT COALESCE(MAX(version), 0) + 1 INTO v_next_ver
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = p_leave_type_id;

  INSERT INTO public.leave_policies (
    tenant_id, leave_type_id, version, policy_name, source_tier, source_reference,
    effective_from, effective_to, min_tenure_months, max_consecutive_days, min_notice_days,
    include_weekends, include_public_holidays, allow_half_day, allow_negative_balance,
    reserve_on_submit, requires_attachment, requires_approval,
    allow_past_date_requests, max_past_days,
    entitlement_reference, accrual_reference, carry_over_reference, expiration_reference,
    legal_verification_status, updated_by_user_id
  ) VALUES (
    p_tenant_id, p_leave_type_id, v_next_ver, COALESCE(NULLIF(trim(p_policy_name), ''), 'Kebijakan Cuti'),
    p_source_tier, p_source_reference, p_effective_from, p_effective_to,
    GREATEST(0, p_min_tenure_months), p_max_consecutive_days, GREATEST(0, p_min_notice_days),
    p_include_weekends, p_include_public_holidays, p_allow_half_day, p_allow_negative_balance,
    p_reserve_on_submit, p_requires_attachment, p_requires_approval,
    p_allow_past_date_requests, GREATEST(0, p_max_past_days),
    p_entitlement_reference, p_accrual_reference, p_carry_over_reference, p_expiration_reference,
    CASE WHEN p_legal_verification_status = 'VERIFIED' THEN 'VERIFIED' ELSE 'NEEDS_LEGAL_CONFIGURATION' END,
    v_uid
  ) RETURNING * INTO v_row;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_POLICY', v_row.id, 'LEAVE_POLICY_VERSION_CREATED', v_uid, 'HR_ADMIN', 'Versi ' || v_next_ver || ' dibuat (' || v_row.legal_verification_status || ')');

  RETURN jsonb_build_object('leave_policy', to_jsonb(v_row));
END;
$$;

-- 12. RPC: Submit / Save Draft Leave Request (server-resolved identity, overlap guard, balance reservation contract)
CREATE OR REPLACE FUNCTION public.rpc_submit_leave_request_v2(
  p_tenant_id uuid,
  p_leave_type_id uuid,
  p_start_date date,
  p_end_date date,
  p_half_day_period text DEFAULT 'FULL_DAY',
  p_reason text DEFAULT '',
  p_additional_note text DEFAULT '',
  p_delegate_name text DEFAULT '',
  p_save_as_draft boolean DEFAULT false,
  p_has_attachment boolean DEFAULT false,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_emp record;
  v_type record;
  v_policy record;
  v_existing record;
  v_days integer := 0;
  v_duration numeric(8,2) := 0;
  v_cursor date;
  v_avail numeric(8,2) := 0;
  v_status text;
  v_req record;
  v_ref_id uuid;
  v_tx_id uuid;
  v_levels jsonb := '["MANAGER","HR_ADMIN"]'::jsonb;
  v_i integer := 1;
  v_role text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF p_idempotency_key IS NULL OR trim(p_idempotency_key) = '' THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;
  IF p_end_date < p_start_date THEN
    RAISE EXCEPTION 'Tanggal selesai tidak boleh lebih awal dari tanggal mulai.';
  END IF;

  -- Resolve identity strictly from server membership (NEVER trust client employee_id/tenant_id)
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan tenant atau profil karyawan tidak valid.';
  END IF;

  -- Idempotency replay
  SELECT * INTO v_existing
  FROM public.leave_requests
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('leave_request', to_jsonb(v_existing), 'idempotent_replay', true);
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_membership.employee_id AND tenant_id = p_tenant_id AND is_active = true LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak aktif atau tidak ditemukan.'; END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = p_leave_type_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT FOUND OR NOT v_type.is_active THEN
    RAISE EXCEPTION 'Jenis cuti tidak ditemukan atau sedang nonaktif.';
  END IF;
  IF v_emp.employment_status IS NOT NULL
     AND array_length(v_type.eligible_employment_statuses, 1) > 0
     AND NOT (v_emp.employment_status = ANY(v_type.eligible_employment_statuses)) THEN
    RAISE EXCEPTION 'Status kepegawaian % tidak memenuhi syarat untuk jenis cuti %.', v_emp.employment_status, v_type.name;
  END IF;
  IF p_half_day_period <> 'FULL_DAY' AND (p_start_date <> p_end_date OR NOT v_type.allow_half_day) THEN
    RAISE EXCEPTION 'Pengajuan setengah hari tidak diizinkan untuk jenis cuti atau rentang tanggal ini.';
  END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = p_leave_type_id
    AND effective_from <= p_start_date
    AND (effective_to IS NULL OR effective_to >= p_start_date)
  ORDER BY version DESC LIMIT 1;

  IF p_start_date < CURRENT_DATE AND NOT p_save_as_draft THEN
    IF v_policy IS NULL OR NOT v_policy.allow_past_date_requests OR (CURRENT_DATE - p_start_date) > v_policy.max_past_days THEN
      RAISE EXCEPTION 'Pengajuan tanggal lampau tidak diizinkan oleh kebijakan perusahaan.';
    END IF;
  END IF;

  -- Calculate working days respecting tenant holiday_calendars & policy weekend/holiday rules
  v_cursor := p_start_date;
  WHILE v_cursor <= p_end_date LOOP
    IF (COALESCE(v_policy.include_weekends, false) OR EXTRACT(ISODOW FROM v_cursor) < 6)
       AND (COALESCE(v_policy.include_public_holidays, false) OR NOT EXISTS (
         SELECT 1 FROM public.holiday_calendars hc
         WHERE hc.holiday_date = v_cursor AND (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
       )) THEN
      v_days := v_days + 1;
    END IF;
    v_cursor := v_cursor + 1;
  END LOOP;

  IF v_days <= 0 THEN RAISE EXCEPTION 'Rentang tanggal terpilih tidak memiliki hari kerja efektif.'; END IF;
  v_duration := CASE WHEN p_half_day_period <> 'FULL_DAY' THEN 0.5 ELSE v_days::numeric END;

  IF v_policy IS NOT NULL AND v_policy.max_consecutive_days IS NOT NULL AND v_days > v_policy.max_consecutive_days THEN
    RAISE EXCEPTION 'Durasi melebihi batas maksimal % hari berturut-turut.', v_policy.max_consecutive_days;
  END IF;

  -- Overlapping active requests check (locked on employee row to prevent races)
  PERFORM 1 FROM public.employees WHERE id = v_emp.id FOR UPDATE;
  IF EXISTS (
    SELECT 1 FROM public.leave_requests r
    WHERE r.tenant_id = p_tenant_id AND r.employee_id = v_emp.id
      AND r.status IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL', 'APPROVED', 'CANCEL_REQUESTED', 'AWAITING_DOCUMENT', 'NEEDS_REVISION')
      AND r.start_date <= p_end_date AND r.end_date >= p_start_date
  ) THEN
    RAISE EXCEPTION 'Rentang tanggal bertabrakan dengan pengajuan cuti aktif lainnya.';
  END IF;

  IF NOT p_save_as_draft THEN
    IF trim(COALESCE(p_reason, '')) = '' OR length(trim(p_reason)) < 5 THEN
      RAISE EXCEPTION 'Alasan cuti wajib diisi minimal 5 karakter.';
    END IF;
    IF (v_type.requires_attachment OR (v_type.attachment_required_after_days IS NOT NULL AND v_days > v_type.attachment_required_after_days)) AND NOT p_has_attachment THEN
      RAISE EXCEPTION 'Dokumen pendukung wajib dilampirkan untuk jenis cuti ini.';
    END IF;
  END IF;

  v_status := CASE WHEN p_save_as_draft THEN 'DRAFT' WHEN v_type.requires_approval THEN 'PENDING_APPROVAL' ELSE 'APPROVED' END;

  -- Read authoritative UI-01E leave_balances view if available (Phase 03B balance engine contract)
  IF v_type.uses_balance AND NOT p_save_as_draft AND COALESCE(v_policy.allow_negative_balance, false) = false THEN
    SELECT COALESCE(lb.total_quota - lb.permanent_used - lb.pending_reserved - lb.expired_units, 0)
    INTO v_avail
    FROM public.leave_balances lb
    WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;
    v_avail := COALESCE(v_avail, 0);
    IF v_duration > v_avail THEN
      RAISE EXCEPTION 'Saldo % tidak mencukupi (tersedia: %, dibutuhkan: %).', v_type.name, v_avail, v_duration;
    END IF;
  END IF;

  INSERT INTO public.leave_requests (
    request_number, tenant_id, employee_id, branch_id, department_id, leave_type_id,
    unit, start_date, end_date, half_day_period, duration_units, working_days_count,
    reason, additional_note, delegate_name, status, current_approval_level,
    required_approval_levels, idempotency_key, created_by_user_id
  ) VALUES (
    'LV-' || to_char(now(), 'YYYYMMDD') || '-' || upper(substr(gen_random_uuid()::text, 1, 6)),
    p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_type.id,
    v_type.unit, p_start_date, p_end_date, p_half_day_period, v_duration, v_days,
    trim(COALESCE(p_reason, '')), trim(COALESCE(p_additional_note, '')), trim(COALESCE(p_delegate_name, '')),
    v_status, 1, v_levels, p_idempotency_key, v_uid
  ) RETURNING * INTO v_req;

  -- Create approval step rows when approval is required
  IF NOT p_save_as_draft AND v_type.requires_approval THEN
    FOR v_role IN SELECT jsonb_array_elements_text(v_levels) LOOP
      INSERT INTO public.leave_approval_steps (tenant_id, leave_request_id, level_no, approver_role)
      VALUES (p_tenant_id, v_req.id, v_i, v_role);
      v_i := v_i + 1;
    END LOOP;
  END IF;

  -- Phase 03B balance integration contract (never creates duplicate ledger)
  IF v_type.uses_balance AND NOT p_save_as_draft THEN
    IF COALESCE(v_policy.reserve_on_submit, true) THEN
      INSERT INTO public.leave_transactions (
        tenant_id, employee_id, leave_type_id, transaction_type, quantity,
        effective_date, reference_id, created_by, reason, source
      ) VALUES (
        p_tenant_id, v_emp.id, v_type.id,
        CASE WHEN v_status = 'APPROVED' THEN 'USAGE' ELSE 'RESERVATION' END,
        v_duration, p_start_date, v_req.id, v_uid,
        CASE WHEN v_status = 'APPROVED' THEN 'Pemakaian otomatis cuti disetujui' ELSE 'Reservasi pengajuan cuti' END,
        'EMPLOYEE_REQUEST'
      ) RETURNING id INTO v_tx_id;
    END IF;
    INSERT INTO public.leave_request_balance_references (
      tenant_id, leave_request_id, employee_id, leave_type_id, leave_transaction_id,
      reserved_units, consumed_units, contract_status, idempotency_key
    ) VALUES (
      p_tenant_id, v_req.id, v_emp.id, v_type.id, v_tx_id,
      CASE WHEN v_status = 'APPROVED' THEN 0 ELSE v_duration END,
      CASE WHEN v_status = 'APPROVED' THEN v_duration ELSE 0 END,
      CASE WHEN v_status = 'APPROVED' THEN 'CONSUMED' WHEN v_tx_id IS NOT NULL THEN 'RESERVED' ELSE 'NEEDS_BALANCE_ENGINE' END,
      p_idempotency_key || '-bal'
    ) RETURNING id INTO v_ref_id;
    UPDATE public.leave_requests SET balance_reservation_ref_id = v_ref_id WHERE id = v_req.id;
  END IF;

  -- Immutable status history & privacy-safe calendar entry
  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment, idempotency_key)
  VALUES (p_tenant_id, v_req.id, NULL, v_status, v_uid, 'EMPLOYEE', trim(COALESCE(p_reason, '')), p_idempotency_key);

  IF NOT p_save_as_draft THEN
    v_cursor := p_start_date;
    WHILE v_cursor <= p_end_date LOOP
      INSERT INTO public.leave_calendar_entries (
        tenant_id, employee_id, branch_id, department_id, leave_type_id,
        entry_date, kind, title, subtitle, reference_request_id, status, is_privacy_masked
      ) VALUES (
        p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_type.id,
        v_cursor, CASE WHEN v_status = 'APPROVED' THEN 'APPROVED_LEAVE' ELSE 'PENDING_LEAVE' END,
        'Cuti Karyawan', v_status, v_req.id, v_status, true
      );
      v_cursor := v_cursor + 1;
    END LOOP;

    INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
    VALUES (p_tenant_id, v_emp.id, 'LEAVE', 'Pengajuan Cuti Terkirim', 'Pengajuan ' || v_type.name || ' (' || p_start_date::text || ') berhasil diajukan.', 'LEAVE_DETAIL', v_req.id::text);
  END IF;

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req), 'idempotent_replay', false);
END;
$$;

-- 13. RPC: Decide Leave Request (FOR UPDATE + optimistic version + strict self-approval block + Phase 03B balance confirm/release)
CREATE OR REPLACE FUNCTION public.rpc_decide_leave_request_v2(
  p_tenant_id uuid,
  p_request_id uuid,
  p_decision text,
  p_expected_version integer,
  p_comment text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_emp record;
  v_bal_ref record;
  v_total_levels integer;
  v_new_status text;
  v_new_level integer;
  v_prev_status text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF p_decision NOT IN ('APPROVED', 'REJECTED', 'CANCEL_APPROVED', 'CANCEL_REJECTED') THEN
    RAISE EXCEPTION 'Keputusan tidak valid.';
  END IF;

  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;
  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah.';
  END IF;

  -- Strict self-approval block
  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF (v_req.created_by_user_id IS NOT NULL AND v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid) THEN
    RAISE EXCEPTION 'Self-approval dilarang: karyawan tidak dapat memutus pengajuannya sendiri.';
  END IF;

  IF p_decision IN ('APPROVED', 'REJECTED') THEN
    IF v_req.status NOT IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL') THEN
      RAISE EXCEPTION 'Status % tidak dapat diputuskan.', v_req.status;
    END IF;
    IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.approve', v_req.branch_id, v_req.department_id, v_req.employee_id) THEN
      RAISE EXCEPTION 'Tidak memiliki kewenangan menyetujui cuti pada cakupan organisasi ini.';
    END IF;
    IF p_decision = 'APPROVED' AND v_req.current_approval_level > 1 AND v_req.last_approver_user_id = v_uid THEN
      RAISE EXCEPTION 'Tahap persetujuan berjenjang berikutnya harus diputuskan oleh approver berbeda.';
    END IF;
    IF p_decision = 'REJECTED' AND trim(COALESCE(p_comment, '')) = '' THEN
      RAISE EXCEPTION 'Alasan penolakan wajib diisi.';
    END IF;
  ELSE
    IF v_req.status <> 'CANCEL_REQUESTED' THEN
      RAISE EXCEPTION 'Hanya pengajuan CANCEL_REQUESTED yang dapat diputus pembatalannya.';
    END IF;
    IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.cancel.approve', v_req.branch_id, v_req.department_id, v_req.employee_id) THEN
      RAISE EXCEPTION 'Tidak memiliki kewenangan memutus pembatalan cuti.';
    END IF;
  END IF;

  v_prev_status := v_req.status;
  v_total_levels := GREATEST(1, jsonb_array_length(v_req.required_approval_levels));

  IF p_decision = 'REJECTED' THEN
    v_new_status := 'REJECTED';
    v_new_level := v_req.current_approval_level;
  ELSIF p_decision = 'APPROVED' THEN
    IF v_req.current_approval_level < v_total_levels THEN
      v_new_status := 'PENDING_APPROVAL';
      v_new_level := v_req.current_approval_level + 1;
    ELSE
      v_new_status := 'APPROVED';
      v_new_level := v_req.current_approval_level;
    END IF;
  ELSIF p_decision = 'CANCEL_APPROVED' THEN
    v_new_status := 'CANCELLED';
    v_new_level := v_req.current_approval_level;
  ELSE
    v_new_status := 'APPROVED';
    v_new_level := v_req.current_approval_level;
  END IF;

  UPDATE public.leave_approval_steps
  SET approver_user_id = v_uid,
      decision = p_decision,
      comment = trim(COALESCE(p_comment, '')),
      decided_at = now()
  WHERE tenant_id = p_tenant_id AND leave_request_id = p_request_id AND level_no = v_req.current_approval_level;

  UPDATE public.leave_requests
  SET status = v_new_status,
      current_approval_level = v_new_level,
      last_approver_user_id = v_uid,
      decision_note = trim(COALESCE(p_comment, '')),
      rejection_reason = CASE WHEN p_decision = 'REJECTED' THEN trim(COALESCE(p_comment, '')) ELSE rejection_reason END,
      attendance_synced_at = CASE WHEN v_new_status IN ('APPROVED', 'CANCELLED') THEN now() ELSE attendance_synced_at END,
      version = version + 1,
      updated_at = now()
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_req;

  -- Duplicate-proof Phase 03B balance reference confirmation / release
  SELECT * INTO v_bal_ref FROM public.leave_request_balance_references
  WHERE tenant_id = p_tenant_id AND leave_request_id = p_request_id FOR UPDATE;
  IF FOUND THEN
    IF v_new_status = 'APPROVED' AND v_bal_ref.contract_status = 'RESERVED' THEN
      INSERT INTO public.leave_transactions (tenant_id, employee_id, leave_type_id, transaction_type, quantity, effective_date, reference_id, created_by, reason, source)
      VALUES
        (p_tenant_id, v_req.employee_id, v_req.leave_type_id, 'RESERVATION_RELEASE', v_bal_ref.reserved_units, v_req.start_date, v_req.id, v_uid, 'Konversi reservasi ke pemakaian', 'APPROVAL_ENGINE'),
        (p_tenant_id, v_req.employee_id, v_req.leave_type_id, 'USAGE', v_bal_ref.reserved_units, v_req.start_date, v_req.id, v_uid, 'Cuti disetujui final', 'APPROVAL_ENGINE');
      UPDATE public.leave_request_balance_references
      SET consumed_units = reserved_units, reserved_units = 0, contract_status = 'CONSUMED', updated_at = now()
      WHERE id = v_bal_ref.id;
    ELSIF v_new_status IN ('REJECTED', 'CANCELLED') AND v_bal_ref.contract_status = 'RESERVED' THEN
      INSERT INTO public.leave_transactions (tenant_id, employee_id, leave_type_id, transaction_type, quantity, effective_date, reference_id, created_by, reason, source)
      VALUES (p_tenant_id, v_req.employee_id, v_req.leave_type_id, 'RESERVATION_RELEASE', v_bal_ref.reserved_units, v_req.start_date, v_req.id, v_uid, 'Pelepasan reservasi cuti ' || v_new_status, 'APPROVAL_ENGINE');
      UPDATE public.leave_request_balance_references
      SET released_units = reserved_units, reserved_units = 0, contract_status = 'RELEASED', updated_at = now()
      WHERE id = v_bal_ref.id;
    ELSIF v_new_status = 'CANCELLED' AND v_bal_ref.contract_status = 'CONSUMED' THEN
      INSERT INTO public.leave_transactions (tenant_id, employee_id, leave_type_id, transaction_type, quantity, effective_date, reference_id, created_by, reason, source)
      VALUES (p_tenant_id, v_req.employee_id, v_req.leave_type_id, 'REVERSAL', v_bal_ref.consumed_units, v_req.start_date, v_req.id, v_uid, 'Pembalikan pemakaian cuti dibatalkan', 'APPROVAL_ENGINE');
      UPDATE public.leave_request_balance_references
      SET released_units = consumed_units, consumed_units = 0, contract_status = 'RELEASED', updated_at = now()
      WHERE id = v_bal_ref.id;
    END IF;
  END IF;

  UPDATE public.leave_calendar_entries
  SET status = v_new_status,
      kind = CASE WHEN v_new_status = 'APPROVED' THEN 'APPROVED_LEAVE' WHEN v_new_status IN ('REJECTED', 'CANCELLED') THEN 'CANCELLED_LEAVE' ELSE 'PENDING_LEAVE' END,
      subtitle = v_new_status
  WHERE tenant_id = p_tenant_id AND reference_request_id = p_request_id;

  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment)
  VALUES (p_tenant_id, p_request_id, v_prev_status, v_new_status, v_uid, 'AUTHORIZED_APPROVER', trim(COALESCE(p_comment, '')));

  INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
  VALUES (p_tenant_id, v_req.employee_id, 'LEAVE', 'Status Cuti Diperbarui', 'Pengajuan cuti Anda kini berstatus ' || v_new_status || '.', 'LEAVE_DETAIL', v_req.id::text);

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req));
END;
$$;

-- 14. RPC: Withdraw or Request Cancellation (owner only or authorized HR)
CREATE OR REPLACE FUNCTION public.rpc_cancel_leave_request_v2(
  p_tenant_id uuid,
  p_request_id uuid,
  p_expected_version integer,
  p_reason text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_emp record;
  v_bal_ref record;
  v_is_owner boolean := false;
  v_new_status text;
  v_prev_status text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;
  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  v_is_owner := (v_req.created_by_user_id IS NOT NULL AND v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid);
  IF NOT v_is_owner AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.cancel.approve', v_req.branch_id, v_req.department_id, v_req.employee_id) THEN
    RAISE EXCEPTION 'Tidak berwenang membatalkan pengajuan cuti ini.';
  END IF;

  v_prev_status := v_req.status;
  IF v_req.status IN ('DRAFT', 'SUBMITTED', 'PENDING', 'PENDING_APPROVAL') THEN
    v_new_status := 'WITHDRAWN';
  ELSIF v_req.status = 'APPROVED' THEN
    v_new_status := 'CANCEL_REQUESTED';
  ELSE
    RAISE EXCEPTION 'Status % tidak dapat dibatalkan.', v_req.status;
  END IF;

  UPDATE public.leave_requests
  SET status = v_new_status,
      cancellation_reason = COALESCE(NULLIF(trim(p_reason), ''), 'Dibatalkan oleh pengguna.'),
      version = version + 1,
      updated_at = now()
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_req;

  IF v_new_status = 'WITHDRAWN' THEN
    SELECT * INTO v_bal_ref FROM public.leave_request_balance_references
    WHERE tenant_id = p_tenant_id AND leave_request_id = p_request_id FOR UPDATE;
    IF FOUND AND v_bal_ref.contract_status = 'RESERVED' THEN
      INSERT INTO public.leave_transactions (tenant_id, employee_id, leave_type_id, transaction_type, quantity, effective_date, reference_id, created_by, reason, source)
      VALUES (p_tenant_id, v_req.employee_id, v_req.leave_type_id, 'RESERVATION_RELEASE', v_bal_ref.reserved_units, v_req.start_date, v_req.id, v_uid, 'Pengajuan ditarik karyawan', 'EMPLOYEE_REQUEST');
      UPDATE public.leave_request_balance_references
      SET released_units = reserved_units, reserved_units = 0, contract_status = 'RELEASED', updated_at = now()
      WHERE id = v_bal_ref.id;
    END IF;
    UPDATE public.leave_calendar_entries SET status = 'WITHDRAWN', kind = 'CANCELLED_LEAVE', subtitle = 'WITHDRAWN'
    WHERE tenant_id = p_tenant_id AND reference_request_id = p_request_id;
  END IF;

  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment)
  VALUES (p_tenant_id, p_request_id, v_prev_status, v_new_status, v_uid, CASE WHEN v_is_owner THEN 'EMPLOYEE' ELSE 'HR_ADMIN' END, COALESCE(NULLIF(trim(p_reason), ''), v_new_status));

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req));
END;
$$;

-- 15. RPC: Register Private Leave Document Metadata (zero public URLs, SHA-256 + MIME + size validated)
CREATE OR REPLACE FUNCTION public.rpc_register_leave_document(
  p_tenant_id uuid,
  p_leave_request_id uuid,
  p_file_name text,
  p_extension text,
  p_mime_type text,
  p_size_bytes bigint,
  p_storage_path text,
  p_sha256_hash text DEFAULT NULL,
  p_replaces_attachment_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_req record;
  v_emp record;
  v_doc record;
  v_ext text := lower(trim(COALESCE(p_extension, '')));
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_leave_request_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT ((FOUND AND v_emp.auth_user_id = v_uid) OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.document.view_authorized', v_req.branch_id, v_req.department_id, v_req.employee_id)) THEN
    RAISE EXCEPTION 'Tidak berwenang mengunggah dokumen untuk pengajuan ini.';
  END IF;

  IF v_ext NOT IN ('pdf', 'jpg', 'jpeg', 'png') THEN
    RAISE EXCEPTION 'Ekstensi file tidak diizinkan (hanya pdf, jpg, jpeg, png).';
  END IF;
  IF NOT (
    (v_ext = 'pdf' AND lower(COALESCE(p_mime_type, '')) = 'application/pdf')
    OR (v_ext IN ('jpg', 'jpeg') AND lower(COALESCE(p_mime_type, '')) = 'image/jpeg')
    OR (v_ext = 'png' AND lower(COALESCE(p_mime_type, '')) = 'image/png')
  ) THEN
    RAISE EXCEPTION 'MIME type file tidak cocok dengan ekstensi file.';
  END IF;
  IF p_size_bytes IS NULL OR p_size_bytes <= 0 OR p_size_bytes > 5242880 THEN
    RAISE EXCEPTION 'Ukuran file harus antara 1 byte dan 5 MB.';
  END IF;
  IF p_storage_path LIKE '%..%' OR p_storage_path LIKE '%\\%' OR p_storage_path LIKE 'http%' THEN
    RAISE EXCEPTION 'Jalur penyimpanan tidak aman atau mengarah ke URL publik.';
  END IF;
  IF p_storage_path NOT LIKE ('leave-attachments/' || p_tenant_id::text || '/' || v_req.employee_id::text || '/' || p_leave_request_id::text || '/%') THEN
    RAISE EXCEPTION 'Jalur penyimpanan privat tidak valid (harus terisolasi per tenant/karyawan/pengajuan).';
  END IF;
  IF p_sha256_hash IS NOT NULL AND trim(p_sha256_hash) <> '' AND trim(p_sha256_hash) !~ '^[0-9a-fA-F]{64}$' THEN
    RAISE EXCEPTION 'Format checksum SHA-256 tidak valid.';
  END IF;

  INSERT INTO public.leave_request_attachments (
    tenant_id, leave_request_id, file_name, extension, mime_type, size_bytes,
    storage_path, sha256_hash, is_private, is_active, uploaded_by_user_id
  ) VALUES (
    p_tenant_id, p_leave_request_id, trim(p_file_name), v_ext, lower(p_mime_type),
    p_size_bytes, p_storage_path, NULLIF(trim(COALESCE(p_sha256_hash, '')), ''), true, true, v_uid
  ) RETURNING * INTO v_doc;

  IF p_replaces_attachment_id IS NOT NULL THEN
    UPDATE public.leave_request_attachments
    SET is_active = false, replaced_by_attachment_id = v_doc.id, updated_at = now()
    WHERE id = p_replaces_attachment_id AND tenant_id = p_tenant_id AND leave_request_id = p_leave_request_id;
  END IF;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_DOCUMENT', v_doc.id, 'LEAVE_DOCUMENT_UPLOADED', v_uid, 'EMPLOYEE', 'Dokumen privat diunggah (' || v_ext || ', ' || p_size_bytes || ' bytes).');

  RETURN jsonb_build_object('document', to_jsonb(v_doc));
END;
$$;

-- 16. RPC: Privacy-Safe Leave Calendar Query (masks medical reasons & peer details)
CREATE OR REPLACE FUNCTION public.rpc_get_leave_calendar_v2(
  p_tenant_id uuid,
  p_start_date date,
  p_end_date date,
  p_leave_type_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_m record;
  v_can_company boolean;
  v_can_team boolean;
  v_entries jsonb := '[]'::jsonb;
  v_holidays jsonb := '[]'::jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_m FROM public.memberships
  WHERE user_id = v_uid AND tenant_id = p_tenant_id
    AND is_active = true AND lifecycle_state = 'ACTIVE' AND status = 'ACTIVE'
    AND (expires_at IS NULL OR expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Akses tenant ditolak.'; END IF;

  v_can_company := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.calendar.view_company', p_branch_id, p_department_id, NULL);
  v_can_team := public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.view_team', p_branch_id, p_department_id, NULL);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', c.id,
    'entry_date', c.entry_date,
    'status', c.status,
    'leave_type_id', c.leave_type_id,
    'department_id', c.department_id,
    'branch_id', c.branch_id,
    'is_own', (c.employee_id = v_m.employee_id),
    'label', CASE WHEN c.employee_id = v_m.employee_id OR v_can_company OR v_can_team THEN c.title ELSE 'Rekan Tidak Hadir' END,
    'is_privacy_masked', NOT (c.employee_id = v_m.employee_id)
  ) ORDER BY c.entry_date ASC), '[]'::jsonb)
  INTO v_entries
  FROM public.leave_calendar_entries c
  WHERE c.tenant_id = p_tenant_id
    AND c.entry_date BETWEEN p_start_date AND p_end_date
    AND c.status IN ('PENDING', 'PENDING_APPROVAL', 'APPROVED', 'CANCEL_REQUESTED')
    AND (p_leave_type_id IS NULL OR c.leave_type_id = p_leave_type_id)
    AND (p_department_id IS NULL OR c.department_id = p_department_id)
    AND (p_branch_id IS NULL OR c.branch_id = p_branch_id)
    AND (
      c.employee_id = v_m.employee_id
      OR v_can_company
      OR (v_can_team AND public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.view_team', c.branch_id, c.department_id, c.employee_id))
    );

  SELECT COALESCE(jsonb_agg(jsonb_build_object('holiday_date', h.holiday_date, 'name', h.name, 'is_national', h.is_national)), '[]'::jsonb)
  INTO v_holidays
  FROM public.holiday_calendars h
  WHERE h.holiday_date BETWEEN p_start_date AND p_end_date
    AND (h.tenant_id IS NULL OR h.tenant_id = p_tenant_id);

  RETURN jsonb_build_object('entries', v_entries, 'holidays', v_holidays);
END;
$$;

-- 17. Lock down all RPC grants strictly to authenticated (ZERO anon/PUBLIC)
REVOKE ALL ON FUNCTION public.rpc_upsert_leave_type(uuid, uuid, text, text, text, text, boolean, text, text, boolean, boolean, boolean, boolean, integer, boolean, text[], date, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_leave_type(uuid, uuid, text, text, text, text, boolean, text, text, boolean, boolean, boolean, boolean, integer, boolean, text[], date, date) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_upsert_leave_policy(uuid, uuid, text, text, text, date, date, integer, integer, integer, boolean, boolean, boolean, boolean, boolean, boolean, boolean, boolean, integer, text, text, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_leave_policy(uuid, uuid, text, text, text, date, date, integer, integer, integer, boolean, boolean, boolean, boolean, boolean, boolean, boolean, boolean, integer, text, text, text, text, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_submit_leave_request_v2(uuid, uuid, date, date, text, text, text, text, boolean, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_leave_request_v2(uuid, uuid, date, date, text, text, text, text, boolean, boolean, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_decide_leave_request_v2(uuid, uuid, text, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_decide_leave_request_v2(uuid, uuid, text, integer, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_cancel_leave_request_v2(uuid, uuid, integer, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_cancel_leave_request_v2(uuid, uuid, integer, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_register_leave_document(uuid, uuid, text, text, text, bigint, text, text, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_register_leave_document(uuid, uuid, text, text, text, bigint, text, text, uuid) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_get_leave_calendar_v2(uuid, date, date, uuid, uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_leave_calendar_v2(uuid, date, date, uuid, uuid, uuid) TO authenticated;
