-- =============================================================================
-- NexHR Migration: Phase 03B — Realtime Replica Identity & Modify Reservation Sync
-- Date: 2026-12-31
-- Strictly additive & idempotent forward patch on top of:
--   - 20261231_phase03a_leave_production_hardening.sql
--   - 20261231_phase03b_leave_balance_policy_engine.sql
--
-- Fixes Verified in Loop 2 Audit:
--   1. Atomic reservation recalculation when modifying a NEEDS_REVISION request
--      that already holds contract_status = 'RESERVED' (releases old reservation
--      and creates new reservation for updated duration/leave type without double deduction).
--   2. Enforce eligible_job_level_codes from active leave_policies during modify/resubmit.
--   3. Set REPLICA IDENTITY FULL on Phase 03A/03B realtime-subscribed tables so
--      Supabase Realtime postgres_changes filters always receive tenant_id cleanly.
-- =============================================================================

-- 1. Atomic reservation recalculation + job-level eligibility on modify/resubmit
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
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_actor_role text;
  v_emp public.employees%ROWTYPE;
  v_emp_job_level_code text;
  v_req public.leave_requests%ROWTYPE;
  v_type public.leave_types%ROWTYPE;
  v_policy public.leave_policies%ROWTYPE;
  v_has_policy boolean := false;
  v_bal_ref public.leave_request_balance_references%ROWTYPE;
  v_has_bal_ref boolean := false;
  v_start date;
  v_end date;
  v_half text;
  v_reason text;
  v_note text;
  v_delegate text;
  v_cursor date;
  v_days integer := 0;
  v_duration numeric;
  v_avail numeric := 0;
  v_prev_reserved numeric := 0;
  v_prev_status text;
  v_new_status text;
  v_requires_approval boolean;
  v_requires_attachment boolean;
  v_allow_half boolean;
  v_tenure_start date;
  v_tenure_months integer;
  v_has_active_att boolean := false;
  v_tx_id uuid;
  v_ref_id uuid;
  v_role text;
  v_i integer := 1;
  v_tx_idem text;
BEGIN
  IF v_uid IS NULL THEN RAISE EXCEPTION 'Sesi tidak terautentikasi.'; END IF;
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.request.own') THEN
    RAISE EXCEPTION 'Tidak memiliki izin mengubah pengajuan cuti.';
  END IF;

  SELECT e.*
  INTO v_emp
  FROM public.employees e
  WHERE e.tenant_id = p_tenant_id AND e.user_id = v_uid
  LIMIT 1;
  IF NOT FOUND THEN RAISE EXCEPTION 'Profil karyawan tidak ditemukan.'; END IF;

  SELECT jl.code INTO v_emp_job_level_code
  FROM public.job_levels jl
  WHERE jl.id = v_emp.job_level_id AND jl.tenant_id = p_tenant_id;

  PERFORM 1 FROM public.employees WHERE id = v_emp.id FOR UPDATE;

  SELECT * INTO v_req
  FROM public.leave_requests
  WHERE id = p_request_id AND tenant_id = p_tenant_id
  FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Pengajuan cuti tidak ditemukan.'; END IF;
  IF v_req.employee_id <> v_emp.id THEN RAISE EXCEPTION 'Anda hanya dapat mengubah pengajuan milik sendiri.'; END IF;
  IF v_req.version <> p_expected_version THEN RAISE EXCEPTION 'Data pengajuan telah berubah. Muat ulang dan coba lagi.'; END IF;
  IF v_req.status NOT IN ('DRAFT', 'NEEDS_REVISION', 'AWAITING_DOCUMENT') THEN
    RAISE EXCEPTION 'Pengajuan berstatus % tidak dapat diubah.', v_req.status;
  END IF;

  v_prev_status := v_req.status;
  v_start := COALESCE(p_start_date, v_req.start_date);
  v_end := COALESCE(p_end_date, v_req.end_date);
  v_half := upper(trim(COALESCE(p_half_day_period, v_req.half_day_period)));
  v_reason := COALESCE(p_reason, v_req.reason);
  v_note := COALESCE(p_additional_note, v_req.additional_note);
  v_delegate := COALESCE(p_delegate_name, v_req.delegate_name);

  IF v_end < v_start THEN RAISE EXCEPTION 'Tanggal selesai tidak boleh lebih awal dari tanggal mulai.'; END IF;

  SELECT * INTO v_type
  FROM public.leave_types
  WHERE id = COALESCE(p_leave_type_id, v_req.leave_type_id) AND tenant_id = p_tenant_id AND is_active = true;
  IF NOT FOUND THEN RAISE EXCEPTION 'Jenis cuti tidak aktif atau tidak ditemukan.'; END IF;

  SELECT * INTO v_policy
  FROM public.leave_policies
  WHERE tenant_id = p_tenant_id AND leave_type_id = v_type.id AND is_active = true
    AND effective_from <= v_start AND (effective_to IS NULL OR effective_to >= v_start)
  ORDER BY version DESC LIMIT 1;
  v_has_policy := FOUND;

  v_actor_role := public.rpc_internal_resolve_leave_actor_role(p_tenant_id, v_uid);
  v_requires_approval := CASE WHEN v_has_policy THEN COALESCE(v_policy.requires_approval, v_type.requires_approval) ELSE v_type.requires_approval END;
  v_requires_attachment := CASE WHEN v_has_policy THEN COALESCE(v_policy.requires_attachment, v_type.requires_attachment) ELSE v_type.requires_attachment END;
  v_allow_half := CASE WHEN v_has_policy THEN (v_type.allow_half_day AND COALESCE(v_policy.allow_half_day, true)) ELSE v_type.allow_half_day END;

  IF v_half <> 'FULL_DAY' AND (v_start <> v_end OR NOT v_allow_half) THEN
    RAISE EXCEPTION 'Pengajuan setengah hari tidak diizinkan untuk jenis cuti atau rentang tanggal ini.';
  END IF;

  IF NOT (p_keep_as_draft AND v_prev_status = 'DRAFT') THEN
    -- Employment status eligibility
    IF array_length(v_type.eligible_employment_statuses, 1) > 0
       AND NOT (upper(COALESCE(v_emp.employment_status, '')) = ANY(v_type.eligible_employment_statuses)) THEN
      RAISE EXCEPTION 'Status kepegawaian % tidak berhak mengajukan %.', v_emp.employment_status, v_type.name;
    END IF;
    -- Job level eligibility (Phase 03B policy field)
    IF v_has_policy AND array_length(v_policy.eligible_job_level_codes, 1) > 0
       AND (v_emp_job_level_code IS NULL OR NOT (upper(v_emp_job_level_code) = ANY(v_policy.eligible_job_level_codes))) THEN
      RAISE EXCEPTION 'Level jabatan tidak memenuhi syarat kebijakan %.', v_type.name;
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

  IF v_has_policy AND v_policy.max_consecutive_days IS NOT NULL AND v_days > v_policy.max_consecutive_days THEN
    RAISE EXCEPTION 'Durasi melebihi batas maksimal % hari berturut-turut.', v_policy.max_consecutive_days;
  END IF;

  IF NOT (p_keep_as_draft AND v_prev_status = 'DRAFT') THEN
    SELECT EXISTS (
      SELECT 1 FROM public.leave_request_attachments a
      WHERE a.tenant_id = p_tenant_id AND a.leave_request_id = v_req.id AND a.is_active = true
    ) INTO v_has_active_att;
    IF (v_requires_attachment OR (v_type.attachment_required_after_days IS NOT NULL AND v_days > v_type.attachment_required_after_days)) AND NOT v_has_active_att THEN
      RAISE EXCEPTION 'Dokumen pendukung wajib diunggah dan terdaftar sebelum pengajuan dapat dikirim.';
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

  SELECT * INTO v_bal_ref
  FROM public.leave_request_balance_references
  WHERE tenant_id = p_tenant_id AND leave_request_id = v_req.id
  FOR UPDATE;
  v_has_bal_ref := FOUND;

  IF v_has_bal_ref AND v_bal_ref.contract_status = 'RESERVED' AND v_bal_ref.leave_type_id = v_type.id THEN
    v_prev_reserved := COALESCE(v_bal_ref.reserved_units, 0);
  END IF;

  IF v_type.uses_balance AND v_new_status <> 'DRAFT' AND COALESCE(v_policy.allow_negative_balance, false) = false THEN
    SELECT COALESCE(lb.available_balance, 0) INTO v_avail
    FROM public.leave_balances lb
    WHERE lb.tenant_id = p_tenant_id AND lb.employee_id = v_emp.id AND lb.leave_type_id = v_type.id;
    -- Include this request's own prior reservation only when staying on same leave type
    IF v_duration > (COALESCE(v_avail, 0) + v_prev_reserved) THEN
      RAISE EXCEPTION 'Saldo % tidak mencukupi (tersedia efektif: %, dibutuhkan: %).', v_type.name, (COALESCE(v_avail, 0) + v_prev_reserved), v_duration;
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

  -- Atomic release of existing reservation before re-reserving updated duration/type (prevents double deduction!)
  IF v_has_bal_ref AND v_bal_ref.contract_status = 'RESERVED' AND v_new_status <> 'DRAFT' THEN
    INSERT INTO public.leave_transactions (
      tenant_id, employee_id, leave_type_id, transaction_type, quantity,
      effective_date, reference_id, created_by, reason, source,
      idempotency_key, policy_id, policy_version, actor_role
    ) VALUES (
      p_tenant_id, v_emp.id, v_bal_ref.leave_type_id, 'RESERVATION_RELEASE', v_bal_ref.reserved_units,
      v_start, v_req.id, v_uid, 'Pelepasan reservasi lama akibat revisi pengajuan cuti', 'APPROVAL_ENGINE',
      'rel-rev|' || v_req.id::text || '|v' || v_req.version::text, v_policy.id, v_policy.version, v_actor_role
    );
  END IF;

  IF v_type.uses_balance AND v_new_status <> 'DRAFT' THEN
    v_tx_idem := 'res-rev|' || v_req.id::text || '|v' || v_req.version::text;
    IF COALESCE(v_policy.reserve_on_submit, true) THEN
      INSERT INTO public.leave_transactions (
        tenant_id, employee_id, leave_type_id, transaction_type, quantity,
        effective_date, reference_id, created_by, reason, source,
        idempotency_key, policy_id, policy_version, actor_role
      ) VALUES (
        p_tenant_id, v_emp.id, v_type.id,
        CASE WHEN v_new_status = 'APPROVED' THEN 'USAGE' ELSE 'RESERVATION' END,
        v_duration, v_start, v_req.id, v_uid,
        'Reservasi ulang hasil revisi pengajuan cuti',
        'EMPLOYEE_REQUEST',
        v_tx_idem, v_policy.id, v_policy.version, v_actor_role
      ) RETURNING id INTO v_tx_id;
    END IF;
    IF NOT v_has_bal_ref THEN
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
  ELSIF v_has_bal_ref AND v_bal_ref.contract_status = 'RESERVED' AND NOT v_type.uses_balance THEN
    UPDATE public.leave_request_balance_references
    SET leave_type_id = v_type.id,
        reserved_units = 0,
        released_units = v_bal_ref.reserved_units,
        contract_status = 'RELEASED',
        updated_at = now()
    WHERE id = v_bal_ref.id;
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

REVOKE ALL ON FUNCTION public.rpc_submit_draft_or_revision_leave_request_v2(uuid, uuid, integer, uuid, date, date, text, text, text, text, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_submit_draft_or_revision_leave_request_v2(uuid, uuid, integer, uuid, date, date, text, text, text, text, boolean, text) TO authenticated, service_role;

-- 2. Enforce REPLICA IDENTITY FULL on realtime-subscribed Leave Balance & Policy tables
DO $$
DECLARE
  v_tbl text;
BEGIN
  FOREACH v_tbl IN ARRAY ARRAY[
    'leave_types',
    'leave_policies',
    'leave_policy_activation_history',
    'leave_accrual_rules',
    'leave_accrual_runs',
    'leave_transactions',
    'leave_request_balance_references'
  ] LOOP
    IF pg_catalog.to_regclass(format('public.%I', v_tbl)) IS NOT NULL THEN
      EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', v_tbl);
    END IF;
  END LOOP;
END $$;
