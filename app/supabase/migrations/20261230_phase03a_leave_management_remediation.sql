-- =============================================================================
-- NexHR Migration: Phase 03A — Leave Management Engine (Production Remediation)
-- Date: 2026-12-30
-- Strictly additive & idempotent hardening on top of:
--   - 20261230_phase03a_leave_management.sql
--   - 20261229_phase02e_late_early_absence_engine.sql (attendance_exception_records / employee_absence_records)
--   - 20261230_phase02f_overtime_management.sql (overtime_requests conflict check)
--   - 20261227_universal_workflow_09d.sql (workflow_delegations)
--   - 20261228_phase01a_unified_iam.sql / 20261228_phase01b_auth_backend_completion.sql (memberships/roles/role_permissions)
--
-- Remediations Implemented:
--   1. Provision private Supabase Storage bucket `leave-attachments` + strict storage.objects RLS (zero public URLs).
--   2. Replace stale UI-01E JWT-only RLS on `holiday_calendars`, `leave_transactions`, `leave_calendar_entries`
--      with verified `memberships` + `rpc_check_tenant_permission_v2` (zero anon, zero direct client mutations).
--   3. Seed Phase 03A `leave.*` permissions into `public.role_permissions` for all existing tenants + helper RPC.
--   4. Upgrade `rpc_submit_leave_request_v2` to enforce `leave_types.effective_from..effective_to`,
--      `min_notice_days`, `min_tenure_months` (via `COALESCE(employment_start_date, join_date)`),
--      policy `allow_half_day` / `requires_approval` / `requires_attachment`, active `overtime_requests` overlap guard,
--      and `workflow_delegations` awareness.
--   5. Add `rpc_submit_draft_or_revision_leave_request_v2` for DRAFT completion & NEEDS_REVISION resubmit.
--   6. Upgrade `rpc_decide_leave_request_v2` to support `NEEDS_REVISION`, resolve dynamic `actor_role`,
--      honor active `workflow_delegations`, preserve step history on cancellation (no step overwrite),
--      and reconcile Phase 02E `attendance_exception_records` / `employee_absence_records` on final APPROVED / CANCELLED.
--   7. Add private document upload authorization, authorized download access (with audit log), and soft-deactivation RPCs.
-- =============================================================================

-- 1. Ensure all canonical Phase 03A + UI-02 leave permissions exist in public.permissions
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('leave.request.own', 'leave', 'Buat draft, ajukan, tarik, revisi, dan ajukan pembatalan cuti pribadi', FALSE),
  ('leave.read.own', 'leave', 'Lihat riwayat, status, dan dokumen cuti pribadi', TRUE),
  ('leave.approve', 'leave', 'Setujui, tolak, atau minta revisi pengajuan cuti tim sesuai cakupan', TRUE),
  ('leave.view_team', 'leave', 'Lihat daftar pengajuan cuti tim sesuai cakupan organisasi', TRUE),
  ('leave.review', 'leave', 'Tinjau pengajuan dan lampiran pendukung cuti tim', TRUE),
  ('leave.types.manage', 'leave', 'Buat, ubah, aktifkan, dan nonaktifkan jenis cuti tenant', TRUE),
  ('leave.policy.manage', 'leave', 'Kelola fondasi kebijakan dan versi aturan cuti tenant', TRUE),
  ('leave.calendar.view_company', 'leave', 'Lihat kalender cuti agregat/terbatas tingkat cabang dan perusahaan', FALSE),
  ('leave.document.view_authorized', 'leave', 'Akses dokumen pendukung cuti karyawan sesuai kewenangan HR/approver', TRUE),
  ('leave.cancel.approve', 'leave', 'Setujui atau tolak permintaan pembatalan cuti yang sudah disetujui', TRUE),
  ('leave.audit.view', 'leave', 'Lihat jejak audit perubahan jenis, kebijakan, dokumen, dan status cuti', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Seed Phase 03A leave.* permissions into role_permissions idempotently (existing + future tenants)
CREATE OR REPLACE FUNCTION public.rpc_seed_tenant_leave_permissions(p_tenant_id uuid)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_role record;
  v_perm text;
BEGIN
  FOR v_role IN
    SELECT id, upper(code) AS role_code
    FROM public.roles
    WHERE tenant_id = p_tenant_id AND is_active = true
  LOOP
    FOR v_perm IN
      SELECT unnest(CASE v_role.role_code
        WHEN 'TENANT_OWNER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view'
        ]
        WHEN 'TENANT_ADMIN' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view'
        ]
        WHEN 'HR_ADMIN' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view'
        ]
        WHEN 'HR_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.types.manage','leave.policy.manage','leave.calendar.view_company',
          'leave.document.view_authorized','leave.cancel.approve','leave.audit.view'
        ]
        WHEN 'BRANCH_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized'
        ]
        WHEN 'DEPARTMENT_MANAGER' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized'
        ]
        WHEN 'SUPERVISOR' THEN ARRAY[
          'leave.request.own','leave.read.own','leave.approve','leave.view_team','leave.review',
          'leave.document.view_authorized'
        ]
        WHEN 'EMPLOYEE' THEN ARRAY[
          'leave.request.own','leave.read.own'
        ]
        ELSE ARRAY[
          'leave.request.own','leave.read.own'
        ]
      END)
    LOOP
      IF EXISTS (SELECT 1 FROM public.permissions WHERE code = v_perm) THEN
        INSERT INTO public.role_permissions (tenant_id, role_id, permission_code)
        VALUES (p_tenant_id, v_role.id, v_perm)
        ON CONFLICT (tenant_id, role_id, permission_code) DO NOTHING;
      END IF;
    END LOOP;
  END LOOP;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_seed_tenant_leave_permissions(uuid) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.rpc_seed_tenant_leave_permissions(uuid) TO service_role;

DO $$
DECLARE
  v_t record;
BEGIN
  FOR v_t IN SELECT id FROM public.tenants LOOP
    PERFORM public.rpc_seed_tenant_leave_permissions(v_t.id);
  END LOOP;
END $$;

-- 3. Private Supabase Storage Bucket `leave-attachments` + Strict Scoped RLS (zero public URLs)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'leave-attachments',
  'leave-attachments',
  false,
  5242880,
  ARRAY['image/jpeg', 'image/png', 'application/pdf']
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 5242880,
  allowed_mime_types = ARRAY['image/jpeg', 'image/png', 'application/pdf'];

DROP POLICY IF EXISTS leave_docs_storage_select ON storage.objects;
CREATE POLICY leave_docs_storage_select ON storage.objects
  FOR SELECT TO authenticated
  USING (
    bucket_id = 'leave-attachments'
    AND EXISTS (
      SELECT 1
      FROM public.leave_request_attachments a
      JOIN public.leave_requests r
        ON r.id = a.leave_request_id AND r.tenant_id = a.tenant_id
      JOIN public.memberships m
        ON m.tenant_id = r.tenant_id
       AND m.user_id = auth.uid()
       AND m.is_active = true
       AND m.lifecycle_state = 'ACTIVE'
       AND m.status = 'ACTIVE'
       AND (m.expires_at IS NULL OR m.expires_at > now())
      WHERE (a.storage_path = storage.objects.name OR a.storage_path = ('leave-attachments/' || storage.objects.name))
        AND a.is_private = true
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

DROP POLICY IF EXISTS leave_docs_storage_insert ON storage.objects;
CREATE POLICY leave_docs_storage_insert ON storage.objects
  FOR INSERT TO authenticated
  WITH CHECK (
    bucket_id = 'leave-attachments'
    AND EXISTS (
      SELECT 1
      FROM public.memberships m
      JOIN public.leave_requests r
        ON r.tenant_id = m.tenant_id
      WHERE m.user_id = auth.uid()
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          storage.objects.name LIKE (r.tenant_id::text || '/' || r.employee_id::text || '/' || r.id::text || '/%')
        )
        AND (
          m.employee_id = r.employee_id
          OR public.rpc_check_tenant_permission_v2(
            r.tenant_id, 'leave.document.view_authorized', r.branch_id, r.department_id, r.employee_id
          )
        )
    )
  );

-- 4. Replace Stale UI-01E JWT-only RLS on `holiday_calendars`, `leave_transactions`, `leave_calendar_entries`
DO $$
DECLARE
  v_tbl text;
BEGIN
  FOREACH v_tbl IN ARRAY ARRAY['holiday_calendars', 'leave_transactions', 'leave_calendar_entries'] LOOP
    EXECUTE format('ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_rem_deny_ins', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR INSERT TO authenticated WITH CHECK (false)', v_tbl || '_p03a_rem_deny_ins', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_rem_deny_upd', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR UPDATE TO authenticated USING (false) WITH CHECK (false)', v_tbl || '_p03a_rem_deny_upd', v_tbl);
    EXECUTE format('DROP POLICY IF EXISTS %I ON public.%I', v_tbl || '_p03a_rem_deny_del', v_tbl);
    EXECUTE format('CREATE POLICY %I ON public.%I FOR DELETE TO authenticated USING (false)', v_tbl || '_p03a_rem_deny_del', v_tbl);
  END LOOP;
END $$;

DROP POLICY IF EXISTS holidays_select_accessible ON public.holiday_calendars;
CREATE POLICY holidays_select_accessible ON public.holiday_calendars
  FOR SELECT TO authenticated
  USING (
    tenant_id IS NULL
    OR EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = holiday_calendars.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS leave_transactions_select_own ON public.leave_transactions;
CREATE POLICY leave_transactions_select_own ON public.leave_transactions
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_transactions.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = leave_transactions.employee_id
          OR public.rpc_check_tenant_permission_v2(
            leave_transactions.tenant_id, 'leave.view_team', NULL, NULL, leave_transactions.employee_id
          )
          OR public.rpc_check_tenant_permission_v2(
            leave_transactions.tenant_id, 'leave.types.manage', NULL, NULL, leave_transactions.employee_id
          )
        )
    )
  );

DROP POLICY IF EXISTS leave_calendar_entries_select_own ON public.leave_calendar_entries;
CREATE POLICY leave_calendar_entries_select_own ON public.leave_calendar_entries
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = leave_calendar_entries.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = leave_calendar_entries.employee_id
          OR public.rpc_check_tenant_permission_v2(
            leave_calendar_entries.tenant_id, 'leave.calendar.view_company',
            leave_calendar_entries.branch_id, leave_calendar_entries.department_id, leave_calendar_entries.employee_id
          )
          OR public.rpc_check_tenant_permission_v2(
            leave_calendar_entries.tenant_id, 'leave.view_team',
            leave_calendar_entries.branch_id, leave_calendar_entries.department_id, leave_calendar_entries.employee_id
          )
        )
    )
  );

-- 5. Helper: Resolve authoritative actor role code from active membership
CREATE OR REPLACE FUNCTION public.rpc_internal_resolve_actor_role(
  p_tenant_id uuid,
  p_user_id uuid
)
RETURNS text
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public, auth
AS $$
  SELECT COALESCE((
    SELECT upper(r.code)
    FROM public.memberships m
    JOIN public.roles r ON r.id = m.role_id
    WHERE m.user_id = p_user_id
      AND m.tenant_id = p_tenant_id
      AND m.is_active = true
      AND m.lifecycle_state = 'ACTIVE'
      AND m.status = 'ACTIVE'
      AND (m.expires_at IS NULL OR m.expires_at > now())
    ORDER BY m.created_at ASC
    LIMIT 1
  ), 'EMPLOYEE');
$$;

REVOKE ALL ON FUNCTION public.rpc_internal_resolve_actor_role(uuid, uuid) FROM PUBLIC, anon, authenticated;

-- 6. Helper: Reconcile Phase 02E Absence Records with Approved/Cancelled Leave (Zero Duplication)
CREATE OR REPLACE FUNCTION public.rpc_internal_reconcile_leave_absence(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_leave_request_id uuid,
  p_start_date date,
  p_end_date date,
  p_mode text, -- 'APPROVE' or 'CANCEL'
  p_actor_user_id uuid
)
RETURNS void
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
BEGIN
  IF p_mode = 'APPROVE' THEN
    UPDATE public.attendance_exception_records aer
    SET status = 'RESOLVED',
        is_violation = false,
        hr_note = CASE
          WHEN trim(COALESCE(aer.hr_note, '')) = '' THEN 'Diselesaikan otomatis oleh cuti disetujui.'
          ELSE aer.hr_note
        END,
        resolved_by_user_id = p_actor_user_id,
        resolved_at = now(),
        updated_at = now()
    WHERE aer.tenant_id = p_tenant_id
      AND aer.employee_id = p_employee_id
      AND aer.exception_domain = 'ABSENCE'
      AND aer.work_date BETWEEN p_start_date AND p_end_date
      AND EXISTS (
        SELECT 1 FROM public.employee_absence_records ear
        WHERE ear.exception_record_id = aer.id
          AND ear.absence_category = 'UNEXCUSED_ABSENCE'
      );

    UPDATE public.employee_absence_records ear
    SET absence_category = 'APPROVED_LEAVE',
        linked_leave_request_id = p_leave_request_id,
        status = 'RESOLVED',
        hr_note = 'Terintegrasi dengan pengajuan cuti disetujui.',
        updated_at = now()
    WHERE ear.tenant_id = p_tenant_id
      AND ear.employee_id = p_employee_id
      AND ear.work_date BETWEEN p_start_date AND p_end_date
      AND ear.absence_category = 'UNEXCUSED_ABSENCE';
  ELSIF p_mode = 'CANCEL' THEN
    UPDATE public.attendance_exception_records aer
    SET status = 'DETECTED',
        is_violation = true,
        resolved_by_user_id = NULL,
        resolved_at = NULL,
        hr_note = 'Perlu evaluasi ulang absensi: cuti terkait dibatalkan.',
        updated_at = now()
    WHERE aer.tenant_id = p_tenant_id
      AND aer.employee_id = p_employee_id
      AND aer.exception_domain = 'ABSENCE'
      AND EXISTS (
        SELECT 1 FROM public.employee_absence_records ear
        WHERE ear.exception_record_id = aer.id
          AND ear.linked_leave_request_id = p_leave_request_id
      );

    UPDATE public.employee_absence_records ear
    SET absence_category = 'UNEXCUSED_ABSENCE',
        linked_leave_request_id = NULL,
        status = 'DETECTED',
        hr_note = 'Cuti yang menautkan tanggal ini dibatalkan; memerlukan pemeriksaan kehadiran ulang.',
        updated_at = now()
    WHERE ear.tenant_id = p_tenant_id
      AND ear.employee_id = p_employee_id
      AND ear.linked_leave_request_id = p_leave_request_id;
  END IF;
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_internal_reconcile_leave_absence(uuid, uuid, uuid, date, date, text, uuid) FROM PUBLIC, anon, authenticated;

-- 7. Upgrade `rpc_upsert_leave_type` & `rpc_upsert_leave_policy` with dynamic actor role logging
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
  v_actor_role text;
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
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
    RAISE EXCEPTION 'Tanggal berakhir efektif tidak boleh lebih awal dari tanggal mulai.';
  END IF;
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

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
  VALUES (p_tenant_id, 'LEAVE_TYPE', v_row.id, v_action, v_uid, v_actor_role, v_action || ': ' || v_row.code || ' (' || v_row.name || ')');

  RETURN jsonb_build_object('leave_type', to_jsonb(v_row));
END;
$$;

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
  v_actor_role text;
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
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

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
  VALUES (p_tenant_id, 'LEAVE_POLICY', v_row.id, 'LEAVE_POLICY_VERSION_CREATED', v_uid, v_actor_role, 'Versi ' || v_next_ver || ' dibuat (' || v_row.legal_verification_status || ')');

  RETURN jsonb_build_object('leave_policy', to_jsonb(v_row));
END;
$$;

-- 8. Upgrade `rpc_submit_leave_request_v2` (notice, tenure via join_date, effective dates, overtime overlap, absence sync, delegation)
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
  v_actor_role text;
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
  v_tenure_start date;
  v_tenure_months integer := 0;
  v_has_policy boolean := false;
  v_requires_approval boolean := true;
  v_allow_half boolean := false;
  v_requires_attachment boolean := false;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF p_idempotency_key IS NULL OR trim(p_idempotency_key) = '' THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;
  IF p_end_date < p_start_date THEN
    RAISE EXCEPTION 'Tanggal selesai tidak boleh lebih awal dari tanggal mulai.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan tenant atau profil karyawan tidak valid.';
  END IF;
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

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
  IF p_start_date < v_type.effective_from OR (v_type.effective_to IS NOT NULL AND p_start_date > v_type.effective_to) THEN
    RAISE EXCEPTION 'Jenis cuti % belum/tidak berlaku pada tanggal %.', v_type.name, p_start_date;
  END IF;

  IF v_emp.employment_status IS NOT NULL
     AND array_length(v_type.eligible_employment_statuses, 1) > 0
     AND NOT (v_emp.employment_status = ANY(v_type.eligible_employment_statuses)) THEN
    RAISE EXCEPTION 'Status kepegawaian % tidak memenuhi syarat untuk jenis cuti %.', v_emp.employment_status, v_type.name;
  END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = p_leave_type_id
    AND effective_from <= p_start_date
    AND (effective_to IS NULL OR effective_to >= p_start_date)
  ORDER BY version DESC LIMIT 1;
  v_has_policy := FOUND;

  v_allow_half := COALESCE(v_policy.allow_half_day, v_type.allow_half_day, false);
  v_requires_approval := COALESCE(v_policy.requires_approval, v_type.requires_approval, true);
  v_requires_attachment := COALESCE(v_type.requires_attachment, false) OR COALESCE(v_policy.requires_attachment, false);

  IF p_half_day_period <> 'FULL_DAY' AND (p_start_date <> p_end_date OR NOT v_allow_half) THEN
    RAISE EXCEPTION 'Pengajuan setengah hari tidak diizinkan untuk jenis cuti atau rentang tanggal ini.';
  END IF;

  IF NOT p_save_as_draft THEN
    IF p_start_date < CURRENT_DATE THEN
      IF NOT v_has_policy OR NOT COALESCE(v_policy.allow_past_date_requests, false) OR (CURRENT_DATE - p_start_date) > COALESCE(v_policy.max_past_days, 0) THEN
        RAISE EXCEPTION 'Pengajuan tanggal lampau tidak diizinkan oleh kebijakan perusahaan.';
      END IF;
    ELSIF v_has_policy AND COALESCE(v_policy.min_notice_days, 0) > 0 AND (p_start_date - CURRENT_DATE) < v_policy.min_notice_days THEN
      RAISE EXCEPTION 'Pengajuan wajib diajukan minimal % hari sebelum tanggal mulai.', v_policy.min_notice_days;
    END IF;

    IF v_has_policy AND COALESCE(v_policy.min_tenure_months, 0) > 0 THEN
      v_tenure_start := COALESCE(v_emp.employment_start_date, v_emp.join_date);
      IF v_tenure_start IS NOT NULL THEN
        v_tenure_months := (EXTRACT(YEAR FROM age(p_start_date, v_tenure_start))::integer * 12) +
                           EXTRACT(MONTH FROM age(p_start_date, v_tenure_start))::integer;
        IF v_tenure_months < v_policy.min_tenure_months THEN
          RAISE EXCEPTION 'Masa kerja (% bulan) belum memenuhi syarat minimum (% bulan).', GREATEST(0, v_tenure_months), v_policy.min_tenure_months;
        END IF;
      END IF;
    END IF;
  END IF;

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

  IF v_has_policy AND v_policy.max_consecutive_days IS NOT NULL AND v_days > v_policy.max_consecutive_days THEN
    RAISE EXCEPTION 'Durasi melebihi batas maksimal % hari berturut-turut.', v_policy.max_consecutive_days;
  END IF;

  PERFORM 1 FROM public.employees WHERE id = v_emp.id FOR UPDATE;
  IF EXISTS (
    SELECT 1 FROM public.leave_requests r
    WHERE r.tenant_id = p_tenant_id AND r.employee_id = v_emp.id
      AND r.status IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL', 'APPROVED', 'CANCEL_REQUESTED', 'AWAITING_DOCUMENT', 'NEEDS_REVISION')
      AND r.start_date <= p_end_date AND r.end_date >= p_start_date
  ) THEN
    RAISE EXCEPTION 'Rentang tanggal bertabrakan dengan pengajuan cuti aktif lainnya.';
  END IF;

  -- Overtime conflict prevention (full-day leave conflicts with active overtime on those dates)
  IF NOT p_save_as_draft AND p_half_day_period = 'FULL_DAY' AND EXISTS (
    SELECT 1 FROM public.overtime_requests ot
    WHERE ot.tenant_id = p_tenant_id AND ot.employee_id = v_emp.id
      AND ot.work_date BETWEEN p_start_date AND p_end_date
      AND ot.status NOT IN ('REJECTED', 'CANCELLED')
  ) THEN
    RAISE EXCEPTION 'Rentang tanggal bertabrakan dengan pengajuan lembur aktif karyawan.';
  END IF;

  IF NOT p_save_as_draft THEN
    IF trim(COALESCE(p_reason, '')) = '' OR length(trim(p_reason)) < 5 THEN
      RAISE EXCEPTION 'Alasan cuti wajib diisi minimal 5 karakter.';
    END IF;
    IF (v_requires_attachment OR (v_type.attachment_required_after_days IS NOT NULL AND v_days > v_type.attachment_required_after_days)) AND NOT p_has_attachment THEN
      RAISE EXCEPTION 'Dokumen pendukung wajib dilampirkan untuk jenis cuti ini.';
    END IF;
  END IF;

  v_status := CASE WHEN p_save_as_draft THEN 'DRAFT' WHEN v_requires_approval THEN 'PENDING_APPROVAL' ELSE 'APPROVED' END;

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
    required_approval_levels, attendance_synced_at, idempotency_key, created_by_user_id
  ) VALUES (
    'LV-' || to_char(now(), 'YYYYMMDD') || '-' || upper(substr(gen_random_uuid()::text, 1, 6)),
    p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_type.id,
    v_type.unit, p_start_date, p_end_date, p_half_day_period, v_duration, v_days,
    trim(COALESCE(p_reason, '')), trim(COALESCE(p_additional_note, '')), trim(COALESCE(p_delegate_name, '')),
    v_status, 1, v_levels,
    CASE WHEN v_status = 'APPROVED' THEN now() ELSE NULL END,
    p_idempotency_key, v_uid
  ) RETURNING * INTO v_req;

  IF NOT p_save_as_draft AND v_requires_approval THEN
    FOR v_role IN SELECT jsonb_array_elements_text(v_levels) LOOP
      INSERT INTO public.leave_approval_steps (tenant_id, leave_request_id, level_no, approver_role)
      VALUES (p_tenant_id, v_req.id, v_i, v_role);
      v_i := v_i + 1;
    END LOOP;
  END IF;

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

  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment, idempotency_key)
  VALUES (p_tenant_id, v_req.id, NULL, v_status, v_uid, v_actor_role, trim(COALESCE(p_reason, '')), p_idempotency_key);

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

    IF v_status = 'APPROVED' THEN
      PERFORM public.rpc_internal_reconcile_leave_absence(
        p_tenant_id, v_emp.id, v_req.id, p_start_date, p_end_date, 'APPROVE', v_uid
      );
    END IF;

    INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
    VALUES (p_tenant_id, v_emp.id, 'LEAVE', 'Pengajuan Cuti Terkirim', 'Pengajuan ' || v_type.name || ' (' || p_start_date::text || ') berhasil diajukan.', 'LEAVE_DETAIL', v_req.id::text);
  END IF;

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req), 'idempotent_replay', false);
END;
$$;

-- 9. New RPC: Edit & Submit Draft OR Edit & Resubmit NEEDS_REVISION Request
CREATE OR REPLACE FUNCTION public.rpc_submit_draft_or_revision_leave_request_v2(
  p_tenant_id uuid,
  p_request_id uuid,
  p_expected_version integer,
  p_leave_type_id uuid DEFAULT NULL,
  p_start_date date DEFAULT NULL,
  p_end_date date DEFAULT NULL,
  p_half_day_period text DEFAULT NULL,
  p_reason text DEFAULT NULL,
  p_additional_note text DEFAULT NULL,
  p_delegate_name text DEFAULT NULL,
  p_keep_as_draft boolean DEFAULT false,
  p_idempotency_key text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_role text;
  v_req record;
  v_emp record;
  v_type record;
  v_policy record;
  v_start date;
  v_end date;
  v_half text;
  v_reason text;
  v_note text;
  v_delegate text;
  v_days integer := 0;
  v_duration numeric(8,2) := 0;
  v_cursor date;
  v_avail numeric(8,2) := 0;
  v_new_status text;
  v_prev_status text;
  v_bal_ref record;
  v_tx_id uuid;
  v_ref_id uuid;
  v_has_active_att boolean := false;
  v_requires_approval boolean := true;
  v_allow_half boolean := false;
  v_requires_attachment boolean := false;
  v_i integer := 1;
  v_role text;
  v_tenure_start date;
  v_tenure_months integer := 0;
  v_has_policy boolean := false;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;
  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah.';
  END IF;
  IF v_req.status NOT IN ('DRAFT', 'NEEDS_REVISION') THEN
    RAISE EXCEPTION 'Hanya pengajuan DRAFT atau NEEDS_REVISION yang dapat diperbarui dan dikirim ulang.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id AND is_active = true LIMIT 1;
  IF NOT ((v_req.created_by_user_id IS NOT NULL AND v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid)) THEN
    RAISE EXCEPTION 'Tidak berwenang mengubah atau mengirim pengajuan milik karyawan lain.';
  END IF;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak aktif.'; END IF;

  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);
  v_prev_status := v_req.status;
  v_start := COALESCE(p_start_date, v_req.start_date);
  v_end := COALESCE(p_end_date, v_req.end_date);
  v_half := COALESCE(NULLIF(trim(p_half_day_period), ''), v_req.half_day_period);
  v_reason := COALESCE(p_reason, v_req.reason);
  v_note := COALESCE(p_additional_note, v_req.additional_note);
  v_delegate := COALESCE(p_delegate_name, v_req.delegate_name);

  IF v_end < v_start THEN RAISE EXCEPTION 'Tanggal selesai tidak boleh lebih awal dari tanggal mulai.'; END IF;

  SELECT * INTO v_type FROM public.leave_types WHERE id = COALESCE(p_leave_type_id, v_req.leave_type_id) AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT FOUND OR NOT v_type.is_active THEN
    RAISE EXCEPTION 'Jenis cuti tidak ditemukan atau sedang nonaktif.';
  END IF;
  IF v_start < v_type.effective_from OR (v_type.effective_to IS NOT NULL AND v_start > v_type.effective_to) THEN
    RAISE EXCEPTION 'Jenis cuti % tidak berlaku pada tanggal %.', v_type.name, v_start;
  END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = v_type.id
    AND effective_from <= v_start
    AND (effective_to IS NULL OR effective_to >= v_start)
  ORDER BY version DESC LIMIT 1;
  v_has_policy := FOUND;

  v_allow_half := COALESCE(v_policy.allow_half_day, v_type.allow_half_day, false);
  v_requires_approval := COALESCE(v_policy.requires_approval, v_type.requires_approval, true);
  v_requires_attachment := COALESCE(v_type.requires_attachment, false) OR COALESCE(v_policy.requires_attachment, false);

  IF v_half <> 'FULL_DAY' AND (v_start <> v_end OR NOT v_allow_half) THEN
    RAISE EXCEPTION 'Pengajuan setengah hari tidak diizinkan untuk jenis cuti atau rentang tanggal ini.';
  END IF;

  v_cursor := v_start;
  WHILE v_cursor <= v_end LOOP
    IF (COALESCE(v_policy.include_weekends, false) OR EXTRACT(ISODOW FROM v_cursor) < 6)
       AND (COALESCE(v_policy.include_public_holidays, false) OR NOT EXISTS (
         SELECT 1 FROM public.holiday_calendars hc
         WHERE hc.holiday_date = v_cursor AND (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
       )) THEN
      v_days := v_days + 1;
    END IF;
    v_cursor := v_cursor + 1;
  END LOOP;
  IF v_days <= 0 THEN RAISE EXCEPTION 'Rentang tanggal tidak memiliki hari kerja efektif.'; END IF;
  v_duration := CASE WHEN v_half <> 'FULL_DAY' THEN 0.5 ELSE v_days::numeric END;

  IF NOT (p_keep_as_draft AND v_prev_status = 'DRAFT') THEN
    IF v_start < CURRENT_DATE THEN
      IF NOT v_has_policy OR NOT COALESCE(v_policy.allow_past_date_requests, false) OR (CURRENT_DATE - v_start) > COALESCE(v_policy.max_past_days, 0) THEN
        RAISE EXCEPTION 'Pengajuan tanggal lampau tidak diizinkan oleh kebijakan.';
      END IF;
    ELSIF v_has_policy AND COALESCE(v_policy.min_notice_days, 0) > 0 AND (v_start - CURRENT_DATE) < v_policy.min_notice_days THEN
      RAISE EXCEPTION 'Pengajuan wajib diajukan minimal % hari sebelumnya.', v_policy.min_notice_days;
    END IF;
    IF v_has_policy AND COALESCE(v_policy.min_tenure_months, 0) > 0 THEN
      v_tenure_start := COALESCE(v_emp.employment_start_date, v_emp.join_date);
      IF v_tenure_start IS NOT NULL THEN
        v_tenure_months := (EXTRACT(YEAR FROM age(v_start, v_tenure_start))::integer * 12) +
                           EXTRACT(MONTH FROM age(v_start, v_tenure_start))::integer;
        IF v_tenure_months < v_policy.min_tenure_months THEN
          RAISE EXCEPTION 'Masa kerja (% bulan) belum memenuhi syarat minimum (% bulan).', GREATEST(0, v_tenure_months), v_policy.min_tenure_months;
        END IF;
      END IF;
    END IF;
    IF trim(COALESCE(v_reason, '')) = '' OR length(trim(v_reason)) < 5 THEN
      RAISE EXCEPTION 'Alasan cuti wajib diisi minimal 5 karakter.';
    END IF;
    SELECT EXISTS (
      SELECT 1 FROM public.leave_request_attachments a
      WHERE a.tenant_id = p_tenant_id AND a.leave_request_id = v_req.id AND a.is_active = true
    ) INTO v_has_active_att;
    IF (v_requires_attachment OR (v_type.attachment_required_after_days IS NOT NULL AND v_days > v_type.attachment_required_after_days)) AND NOT v_has_active_att THEN
      RAISE EXCEPTION 'Dokumen pendukung wajib dilampirkan untuk jenis cuti ini.';
    END IF;
    IF EXISTS (
      SELECT 1 FROM public.leave_requests r
      WHERE r.tenant_id = p_tenant_id AND r.employee_id = v_emp.id AND r.id <> v_req.id
        AND r.status IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL', 'APPROVED', 'CANCEL_REQUESTED', 'AWAITING_DOCUMENT', 'NEEDS_REVISION')
        AND r.start_date <= v_end AND r.end_date >= v_start
    ) THEN
      RAISE EXCEPTION 'Rentang tanggal bertabrakan dengan pengajuan cuti aktif lainnya.';
    END IF;
    IF v_half = 'FULL_DAY' AND EXISTS (
      SELECT 1 FROM public.overtime_requests ot
      WHERE ot.tenant_id = p_tenant_id AND ot.employee_id = v_emp.id
        AND ot.work_date BETWEEN v_start AND v_end
        AND ot.status NOT IN ('REJECTED', 'CANCELLED')
    ) THEN
      RAISE EXCEPTION 'Rentang tanggal bertabrakan dengan pengajuan lembur aktif karyawan.';
    END IF;
  END IF;

  v_new_status := CASE
    WHEN p_keep_as_draft AND v_prev_status = 'DRAFT' THEN 'DRAFT'
    WHEN v_requires_approval THEN 'PENDING_APPROVAL'
    ELSE 'APPROVED'
  END;

  IF v_type.uses_balance AND v_new_status <> 'DRAFT' AND COALESCE(v_policy.allow_negative_balance, false) = false THEN
    SELECT COALESCE(lb.total_quota - lb.permanent_used - lb.pending_reserved - lb.expired_units, 0)
    INTO v_avail
    FROM public.leave_balances lb
    WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;
    IF v_duration > COALESCE(v_avail, 0) THEN
      RAISE EXCEPTION 'Saldo % tidak mencukupi (tersedia: %, dibutuhkan: %).', v_type.name, COALESCE(v_avail, 0), v_duration;
    END IF;
  END IF;

  UPDATE public.leave_requests
  SET leave_type_id = v_type.id,
      unit = v_type.unit,
      start_date = v_start,
      end_date = v_end,
      half_day_period = v_half,
      duration_units = v_duration,
      working_days_count = v_days,
      reason = trim(COALESCE(v_reason, '')),
      additional_note = trim(COALESCE(v_note, '')),
      delegate_name = trim(COALESCE(v_delegate, '')),
      status = v_new_status,
      current_approval_level = 1,
      last_approver_user_id = NULL,
      attendance_synced_at = CASE WHEN v_new_status = 'APPROVED' THEN now() ELSE attendance_synced_at END,
      revision_number = CASE WHEN v_prev_status = 'NEEDS_REVISION' THEN revision_number + 1 ELSE revision_number END,
      version = version + 1,
      updated_at = now()
  WHERE id = v_req.id AND tenant_id = p_tenant_id
  RETURNING * INTO v_req;

  IF v_new_status = 'PENDING_APPROVAL' THEN
    DELETE FROM public.leave_approval_steps WHERE tenant_id = p_tenant_id AND leave_request_id = v_req.id;
    FOR v_role IN SELECT jsonb_array_elements_text(v_req.required_approval_levels) LOOP
      INSERT INTO public.leave_approval_steps (tenant_id, leave_request_id, level_no, approver_role)
      VALUES (p_tenant_id, v_req.id, v_i, v_role);
      v_i := v_i + 1;
    END LOOP;
  END IF;

  IF v_type.uses_balance AND v_new_status <> 'DRAFT' THEN
    SELECT * INTO v_bal_ref FROM public.leave_request_balance_references
    WHERE tenant_id = p_tenant_id AND leave_request_id = v_req.id FOR UPDATE;
    IF NOT FOUND OR v_bal_ref.contract_status = 'RELEASED' THEN
      IF COALESCE(v_policy.reserve_on_submit, true) THEN
        INSERT INTO public.leave_transactions (
          tenant_id, employee_id, leave_type_id, transaction_type, quantity,
          effective_date, reference_id, created_by, reason, source
        ) VALUES (
          p_tenant_id, v_emp.id, v_type.id,
          CASE WHEN v_new_status = 'APPROVED' THEN 'USAGE' ELSE 'RESERVATION' END,
          v_duration, v_start, v_req.id, v_uid,
          'Reservasi kirim/revisi ulang pengajuan cuti',
          'EMPLOYEE_REQUEST'
        ) RETURNING id INTO v_tx_id;
      END IF;
      IF NOT FOUND THEN
        INSERT INTO public.leave_request_balance_references (
          tenant_id, leave_request_id, employee_id, leave_type_id, leave_transaction_id,
          reserved_units, consumed_units, contract_status, idempotency_key
        ) VALUES (
          p_tenant_id, v_req.id, v_emp.id, v_type.id, v_tx_id,
          CASE WHEN v_new_status = 'APPROVED' THEN 0 ELSE v_duration END,
          CASE WHEN v_new_status = 'APPROVED' THEN v_duration ELSE 0 END,
          CASE WHEN v_new_status = 'APPROVED' THEN 'CONSUMED' WHEN v_tx_id IS NOT NULL THEN 'RESERVED' ELSE 'NEEDS_BALANCE_ENGINE' END,
          COALESCE(p_idempotency_key, v_req.idempotency_key) || '-rev' || v_req.revision_number::text
        ) RETURNING id INTO v_ref_id;
        UPDATE public.leave_requests SET balance_reservation_ref_id = v_ref_id WHERE id = v_req.id;
      ELSE
        UPDATE public.leave_request_balance_references
        SET leave_type_id = v_type.id,
            leave_transaction_id = v_tx_id,
            reserved_units = CASE WHEN v_new_status = 'APPROVED' THEN 0 ELSE v_duration END,
            consumed_units = CASE WHEN v_new_status = 'APPROVED' THEN v_duration ELSE 0 END,
            released_units = 0,
            contract_status = CASE WHEN v_new_status = 'APPROVED' THEN 'CONSUMED' WHEN v_tx_id IS NOT NULL THEN 'RESERVED' ELSE 'NEEDS_BALANCE_ENGINE' END,
            updated_at = now()
        WHERE id = v_bal_ref.id;
      END IF;
    END IF;
  END IF;

  IF v_new_status <> 'DRAFT' THEN
    DELETE FROM public.leave_calendar_entries WHERE tenant_id = p_tenant_id AND reference_request_id = v_req.id;
    v_cursor := v_start;
    WHILE v_cursor <= v_end LOOP
      INSERT INTO public.leave_calendar_entries (
        tenant_id, employee_id, branch_id, department_id, leave_type_id,
        entry_date, kind, title, subtitle, reference_request_id, status, is_privacy_masked
      ) VALUES (
        p_tenant_id, v_emp.id, v_emp.branch_id, v_emp.department_id, v_type.id,
        v_cursor, CASE WHEN v_new_status = 'APPROVED' THEN 'APPROVED_LEAVE' ELSE 'PENDING_LEAVE' END,
        'Cuti Karyawan', v_new_status, v_req.id, v_new_status, true
      );
      v_cursor := v_cursor + 1;
    END LOOP;

    IF v_new_status = 'APPROVED' THEN
      PERFORM public.rpc_internal_reconcile_leave_absence(
        p_tenant_id, v_emp.id, v_req.id, v_start, v_end, 'APPROVE', v_uid
      );
    END IF;
  END IF;

  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment, idempotency_key)
  VALUES (p_tenant_id, v_req.id, v_prev_status, v_new_status, v_uid, v_actor_role, trim(COALESCE(v_reason, '')), p_idempotency_key);

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req));
END;
$$;

-- 10. Upgrade `rpc_decide_leave_request_v2` (NEEDS_REVISION, delegation, step preservation on cancel, Phase 02E reconcile, dynamic actor role)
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
  v_actor_role text;
  v_req record;
  v_emp record;
  v_bal_ref record;
  v_total_levels integer;
  v_new_status text;
  v_new_level integer;
  v_prev_status text;
  v_delegator_user_id uuid;
  v_actor_emp_id uuid;
  v_step_role text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  IF p_decision NOT IN ('APPROVED', 'REJECTED', 'NEEDS_REVISION', 'CANCEL_APPROVED', 'CANCEL_REJECTED') THEN
    RAISE EXCEPTION 'Keputusan tidak valid.';
  END IF;

  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_request_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;
  IF v_req.version <> p_expected_version THEN
    RAISE EXCEPTION 'Konflik konkuren terdeteksi: data pengajuan telah berubah.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF (v_req.created_by_user_id IS NOT NULL AND v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid) THEN
    RAISE EXCEPTION 'Self-approval dilarang: karyawan tidak dapat memutus pengajuannya sendiri.';
  END IF;
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

  SELECT m.employee_id INTO v_actor_emp_id
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE'
  LIMIT 1;

  IF p_decision IN ('APPROVED', 'REJECTED', 'NEEDS_REVISION') THEN
    IF v_req.status NOT IN ('SUBMITTED', 'PENDING', 'PENDING_APPROVAL') THEN
      RAISE EXCEPTION 'Status % tidak dapat diputuskan.', v_req.status;
    END IF;
    IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.approve', v_req.branch_id, v_req.department_id, v_req.employee_id) THEN
      RAISE EXCEPTION 'Tidak memiliki kewenangan menyetujui cuti pada cakupan organisasi ini.';
    END IF;
    v_step_role := COALESCE(v_req.required_approval_levels ->> (v_req.current_approval_level - 1), 'MANAGER');
    IF v_actor_emp_id IS NOT NULL THEN
      SELECT e_del.auth_user_id INTO v_delegator_user_id
      FROM public.workflow_delegations wd
      JOIN public.employees e_del ON e_del.id = wd.delegator_employee_id AND e_del.tenant_id = wd.tenant_id
      WHERE wd.tenant_id = p_tenant_id
        AND wd.delegate_employee_id = v_actor_emp_id
        AND wd.is_active = true
        AND CURRENT_DATE BETWEEN wd.start_date AND wd.end_date
        AND (wd.applicable_modules = '{}'::text[] OR 'LEAVE' = ANY(wd.applicable_modules))
        AND (upper(wd.delegator_role_code) = upper(v_step_role) OR v_step_role = 'MANAGER')
      ORDER BY wd.created_at DESC LIMIT 1;
    END IF;
    IF p_decision = 'APPROVED' AND v_req.current_approval_level > 1 AND v_req.last_approver_user_id = v_uid AND v_delegator_user_id IS NULL THEN
      RAISE EXCEPTION 'Tahap persetujuan berjenjang berikutnya harus diputuskan oleh approver berbeda.';
    END IF;
    IF p_decision IN ('REJECTED', 'NEEDS_REVISION') AND trim(COALESCE(p_comment, '')) = '' THEN
      RAISE EXCEPTION 'Alasan penolakan atau catatan revisi wajib diisi.';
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
  ELSIF p_decision = 'NEEDS_REVISION' THEN
    v_new_status := 'NEEDS_REVISION';
    v_new_level := 1;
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

  -- Preserve original approval steps during cancellation decisions
  IF p_decision IN ('APPROVED', 'REJECTED', 'NEEDS_REVISION') THEN
    UPDATE public.leave_approval_steps
    SET approver_user_id = v_uid,
        delegated_from_user_id = v_delegator_user_id,
        decision = CASE WHEN p_decision = 'NEEDS_REVISION' THEN 'REJECTED' ELSE p_decision END,
        comment = trim(COALESCE(p_comment, '')),
        decided_at = now()
    WHERE tenant_id = p_tenant_id AND leave_request_id = p_request_id AND level_no = v_req.current_approval_level;
  END IF;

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
    ELSIF v_new_status IN ('REJECTED', 'CANCELLED', 'NEEDS_REVISION') AND v_bal_ref.contract_status = 'RESERVED' THEN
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

  IF v_new_status = 'APPROVED' THEN
    PERFORM public.rpc_internal_reconcile_leave_absence(
      p_tenant_id, v_req.employee_id, v_req.id, v_req.start_date, v_req.end_date, 'APPROVE', v_uid
    );
  ELSIF v_new_status = 'CANCELLED' THEN
    PERFORM public.rpc_internal_reconcile_leave_absence(
      p_tenant_id, v_req.employee_id, v_req.id, v_req.start_date, v_req.end_date, 'CANCEL', v_uid
    );
  END IF;

  UPDATE public.leave_calendar_entries
  SET status = v_new_status,
      kind = CASE WHEN v_new_status = 'APPROVED' THEN 'APPROVED_LEAVE' WHEN v_new_status IN ('REJECTED', 'CANCELLED', 'NEEDS_REVISION') THEN 'CANCELLED_LEAVE' ELSE 'PENDING_LEAVE' END,
      subtitle = v_new_status
  WHERE tenant_id = p_tenant_id AND reference_request_id = p_request_id;

  INSERT INTO public.leave_status_history (tenant_id, leave_request_id, previous_status, new_status, actor_user_id, actor_role, comment)
  VALUES (p_tenant_id, p_request_id, v_prev_status, v_new_status, v_uid, v_actor_role, trim(COALESCE(p_comment, '')));

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_REQUEST', v_req.id, 'LEAVE_' || p_decision, v_uid, v_actor_role, v_prev_status || ' -> ' || v_new_status || CASE WHEN v_delegator_user_id IS NOT NULL THEN ' (Delegated)' ELSE '' END);

  INSERT INTO public.notifications (tenant_id, recipient_employee_id, category, title, body, target_type, target_ref_id)
  VALUES (p_tenant_id, v_req.employee_id, 'LEAVE', 'Status Cuti Diperbarui', 'Pengajuan cuti Anda kini berstatus ' || v_new_status || '.', 'LEAVE_DETAIL', v_req.id::text);

  RETURN jsonb_build_object('leave_request', to_jsonb(v_req));
END;
$$;

-- 11. Private Leave Document Signed-Upload Authorization, Access Audit & Safe Deactivation RPCs
CREATE OR REPLACE FUNCTION public.rpc_authorize_leave_document_upload(
  p_tenant_id uuid,
  p_leave_request_id uuid,
  p_file_name text,
  p_extension text,
  p_mime_type text,
  p_size_bytes bigint,
  p_sha256_hash text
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
  v_ext text := lower(trim(COALESCE(p_extension, '')));
  v_object_path text;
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
    RAISE EXCEPTION 'MIME type tidak cocok dengan ekstensi file.';
  END IF;
  IF p_size_bytes IS NULL OR p_size_bytes <= 0 OR p_size_bytes > 5242880 THEN
    RAISE EXCEPTION 'Ukuran file harus antara 1 byte dan 5 MB.';
  END IF;
  IF trim(COALESCE(p_sha256_hash, '')) !~ '^[0-9a-fA-F]{64}$' THEN
    RAISE EXCEPTION 'Checksum SHA-256 wajib valid (64 karakter hex).';
  END IF;

  v_object_path := p_tenant_id::text || '/' || v_req.employee_id::text || '/' || p_leave_request_id::text || '/' || gen_random_uuid()::text || '.' || v_ext;
  RETURN jsonb_build_object(
    'bucket_id', 'leave-attachments',
    'storage_object_path', v_object_path,
    'storage_path', 'leave-attachments/' || v_object_path,
    'file_name', trim(COALESCE(p_file_name, 'dokumen.' || v_ext))
  );
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_get_leave_document_access(
  p_tenant_id uuid,
  p_leave_request_id uuid
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_role text;
  v_req record;
  v_emp record;
  v_docs jsonb := '[]'::jsonb;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_req FROM public.leave_requests WHERE id = p_leave_request_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  IF NOT (
    (FOUND AND v_emp.auth_user_id = v_uid)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.document.view_authorized', v_req.branch_id, v_req.department_id, v_req.employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.review', v_req.branch_id, v_req.department_id, v_req.employee_id)
  ) THEN
    RAISE EXCEPTION 'Tidak berwenang mengakses dokumen privat pengajuan cuti ini.';
  END IF;
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', a.id,
    'file_name', a.file_name,
    'extension', a.extension,
    'mime_type', a.mime_type,
    'size_bytes', a.size_bytes,
    'storage_path', a.storage_path,
    'object_path', CASE
      WHEN a.storage_path LIKE 'leave-attachments/%' THEN substr(a.storage_path, length('leave-attachments/') + 1)
      ELSE a.storage_path
    END,
    'sha256_hash', a.sha256_hash,
    'is_active', a.is_active,
    'created_at', a.created_at
  ) ORDER BY a.created_at DESC), '[]'::jsonb)
  INTO v_docs
  FROM public.leave_request_attachments a
  WHERE a.tenant_id = p_tenant_id AND a.leave_request_id = p_leave_request_id AND a.is_active = true;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_DOCUMENT', p_leave_request_id, 'LEAVE_DOCUMENT_VIEWED', v_uid, v_actor_role, 'Akses URL bertanda tangan jangka pendek untuk dokumen cuti.');

  RETURN jsonb_build_object('bucket_id', 'leave-attachments', 'documents', v_docs);
END;
$$;

CREATE OR REPLACE FUNCTION public.rpc_deactivate_leave_document(
  p_tenant_id uuid,
  p_attachment_id uuid,
  p_reason text DEFAULT 'Dinonaktifkan pengguna'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_role text;
  v_doc record;
  v_req record;
  v_emp record;
  v_is_owner boolean := false;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Autentikasi diperlukan.'; END IF;
  SELECT * INTO v_doc FROM public.leave_request_attachments WHERE id = p_attachment_id AND tenant_id = p_tenant_id FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Dokumen tidak ditemukan.'; END IF;
  SELECT * INTO v_req FROM public.leave_requests WHERE id = v_doc.leave_request_id AND tenant_id = p_tenant_id;
  SELECT * INTO v_emp FROM public.employees WHERE id = v_req.employee_id AND tenant_id = p_tenant_id LIMIT 1;
  v_is_owner := (v_req.created_by_user_id = v_uid) OR (FOUND AND v_emp.auth_user_id = v_uid);

  IF NOT (
    (v_is_owner AND v_req.status IN ('DRAFT', 'NEEDS_REVISION', 'PENDING_APPROVAL'))
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.types.manage', v_req.branch_id, v_req.department_id, v_req.employee_id)
  ) THEN
    RAISE EXCEPTION 'Dokumen cuti yang telah diarsipkan/disetujui tidak dapat dihapus.';
  END IF;
  v_actor_role := public.rpc_internal_resolve_actor_role(p_tenant_id, v_uid);

  UPDATE public.leave_request_attachments
  SET is_active = false, updated_at = now()
  WHERE id = p_attachment_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_doc;

  INSERT INTO public.leave_audit_logs (tenant_id, entity_type, entity_id, action, actor_user_id, actor_role, summary)
  VALUES (p_tenant_id, 'LEAVE_DOCUMENT', v_doc.id, 'LEAVE_DOCUMENT_DEACTIVATED', v_uid, v_actor_role, COALESCE(NULLIF(trim(p_reason), ''), 'Dokumen dinonaktifkan'));

  RETURN jsonb_build_object('document', to_jsonb(v_doc));
END;
$$;

-- Lock down all new/updated RPC grants strictly to authenticated (ZERO anon/PUBLIC)
REVOKE ALL ON FUNCTION public.rpc_submit_draft_or_revision_leave_request_v2(uuid, uuid, integer, uuid, date, date, text, text, text, text, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_draft_or_revision_leave_request_v2(uuid, uuid, integer, uuid, date, date, text, text, text, text, boolean, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_authorize_leave_document_upload(uuid, uuid, text, text, text, bigint, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_authorize_leave_document_upload(uuid, uuid, text, text, text, bigint, text) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_get_leave_document_access(uuid, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_leave_document_access(uuid, uuid) TO authenticated;

REVOKE ALL ON FUNCTION public.rpc_deactivate_leave_document(uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_deactivate_leave_document(uuid, uuid, text) TO authenticated;
