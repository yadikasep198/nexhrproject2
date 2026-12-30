-- NexHR Phase 02A security remediation: scope idempotent replay to authenticated employee.
-- Additive, non-destructive replacement of existing RPC implementations.
CREATE OR REPLACE FUNCTION public.rpc_check_in(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID',
  p_workplace_name text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_now timestamptz := now();
  v_elig jsonb;
  v_emp_id uuid;
  v_branch_id uuid;
  v_team_id uuid;
  v_work_date date;
  v_tz text;
  v_existing_evt record;
  v_open_rec record;
  v_new_rec record;
  v_late_min integer := 0;
  v_daily_status text := 'PRESENT';
  v_local_time time;
  v_shift_start time;
  v_delta_min integer;
  v_tolerance integer;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi';
  END IF;

  -- Authenticate tenant + employee ownership BEFORE looking up an idempotency replay.
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-in.';
  END IF;

  -- Idempotency replay is scoped to the authenticated employee.
  SELECT * INTO v_existing_evt
  FROM public.attendance_events
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
    AND employee_id = v_membership.employee_id
  LIMIT 1;

  IF FOUND THEN
    SELECT * INTO v_new_rec FROM public.attendance_records WHERE id = v_existing_evt.attendance_record_id;
    RETURN jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_new_rec));
  END IF;

  v_elig := public.rpc_validate_attendance_eligibility(p_tenant_id, NULL);
  IF NOT COALESCE((v_elig->>'eligible')::boolean, false) THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_uid, 'CHECK_IN', 'DENIED', COALESCE(v_elig->>'message', 'Tidak memenuhi syarat absensi'));
    RAISE EXCEPTION '%', COALESCE(v_elig->>'message', 'Tidak memenuhi syarat absensi');
  END IF;

  v_emp_id := (v_elig->>'employee_id')::uuid;
  v_branch_id := COALESCE(NULLIF(v_elig->>'branch_id', '')::uuid, p_tenant_id);
  v_team_id := COALESCE(NULLIF(v_elig->>'department_id', '')::uuid, p_tenant_id);
  v_work_date := (v_elig->>'work_date')::date;
  v_tz := COALESCE(v_elig->>'timezone_id', 'Asia/Jakarta');
  v_tolerance := COALESCE((v_elig->>'late_tolerance_minutes')::integer, 15);

  -- Compute server-authoritative lateness when shift exists & flexible hours disabled
  IF COALESCE(NULLIF(v_elig->>'shift_start_time', ''), '') <> ''
     AND NOT COALESCE((v_elig->>'allow_flexible_hours')::boolean, false) THEN
    v_local_time := (v_now AT TIME ZONE v_tz)::time;
    v_shift_start := (v_elig->>'shift_start_time')::time;
    v_delta_min := FLOOR(EXTRACT(EPOCH FROM (v_local_time - v_shift_start)) / 60)::integer;
    IF v_delta_min > v_tolerance THEN
      v_late_min := v_delta_min;
      v_daily_status := 'LATE';
    END IF;
  END IF;

  -- Serialize concurrent check-in requests for the same employee
  PERFORM pg_advisory_xact_lock(hashtext(p_tenant_id::text || ':' || v_emp_id::text));

  SELECT * INTO v_open_rec
  FROM public.attendance_records
  WHERE tenant_id = p_tenant_id
    AND employee_id = v_emp_id
    AND (is_active_session = true OR work_date = v_work_date)
    AND session_status <> 'CANCELLED'
  LIMIT 1;

  IF FOUND THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_open_rec.id, v_emp_id, v_uid, 'CHECK_IN', 'CONFLICT', 'Sudah terdapat sesi absensi aktif/hari ini');
    RAISE EXCEPTION 'Check-in ganda ditolak: sudah ada transaksi kehadiran untuk hari ini atau sesi aktif.';
  END IF;

  INSERT INTO public.attendance_records (
    tenant_id, team_id, branch_id, employee_id, work_date,
    shift_id, policy_id, check_in_at, late_minutes, state,
    daily_status, session_status, is_active_session,
    idempotency_key, source_surface, workplace_name,
    created_by, updated_by, updated_at
  ) VALUES (
    p_tenant_id, v_team_id, v_branch_id, v_emp_id, v_work_date,
    NULLIF(v_elig->>'shift_id', '')::uuid,
    NULLIF(v_elig->>'policy_id', '')::uuid,
    v_now, v_late_min, CASE WHEN v_daily_status = 'LATE' THEN 'LATE' ELSE 'PRESENT' END,
    v_daily_status, 'OPEN', true,
    p_idempotency_key,
    CASE WHEN p_source_surface IN ('ANDROID', 'WEB_TENANT') THEN p_source_surface ELSE 'ANDROID' END,
    COALESCE(p_workplace_name, ''),
    v_uid, v_uid, v_now
  ) RETURNING * INTO v_new_rec;

  INSERT INTO public.attendance_events (
    tenant_id, attendance_record_id, employee_id, event_type, idempotency_key, server_recorded_at, actor_user_id, source_surface
  ) VALUES (
    p_tenant_id, v_new_rec.id, v_emp_id, 'CHECK_IN', p_idempotency_key, v_now, v_uid, v_new_rec.source_surface
  );

  INSERT INTO public.attendance_daily_summaries (
    tenant_id, employee_id, work_date, attendance_record_id, daily_status,
    first_check_in_at, late_minutes, has_open_session, computed_at
  ) VALUES (
    p_tenant_id, v_emp_id, v_work_date, v_new_rec.id, v_daily_status,
    v_now, v_late_min, true, v_now
  )
  ON CONFLICT (tenant_id, employee_id, work_date) DO UPDATE SET
    attendance_record_id = EXCLUDED.attendance_record_id,
    daily_status = EXCLUDED.daily_status,
    first_check_in_at = EXCLUDED.first_check_in_at,
    late_minutes = EXCLUDED.late_minutes,
    has_open_session = true,
    computed_at = v_now;

  INSERT INTO public.attendance_audit_logs (
    tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason, after_state
  ) VALUES (
    p_tenant_id, v_new_rec.id, v_emp_id, v_uid, 'CHECK_IN', 'SUCCESS',
    CASE WHEN v_late_min > 0 THEN format('Check-in terlambat %sm (server time)', v_late_min) ELSE 'Check-in tepat waktu (server time)' END,
    to_jsonb(v_new_rec)
  );

  RETURN jsonb_build_object('idempotent_replay', false, 'record', to_jsonb(v_new_rec));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_check_in(uuid, text, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_in(uuid, text, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_check_out(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_membership record;
  v_existing_evt record;
  v_open_rec record;
  v_policy record;
  v_shift record;
  v_before jsonb;
  v_updated_rec record;
  v_work_minutes integer := 0;
  v_early_min integer := 0;
  v_final_daily_status text;
  v_local_time time;
  v_diff_min integer;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-out.';
  END IF;

  SELECT * INTO v_existing_evt
  FROM public.attendance_events
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
    AND employee_id = v_membership.employee_id
  LIMIT 1;

  IF FOUND THEN
    SELECT * INTO v_updated_rec FROM public.attendance_records WHERE id = v_existing_evt.attendance_record_id;
    RETURN jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_updated_rec));
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-out.';
  END IF;

  PERFORM pg_advisory_xact_lock(hashtext(p_tenant_id::text || ':' || v_membership.employee_id::text));

  SELECT * INTO v_open_rec
  FROM public.attendance_records
  WHERE tenant_id = p_tenant_id
    AND employee_id = v_membership.employee_id
    AND is_active_session = true
    AND session_status = 'OPEN'
  FOR UPDATE;

  IF NOT FOUND THEN
    INSERT INTO public.attendance_audit_logs (tenant_id, employee_id, actor_user_id, action_type, outcome, reason)
    VALUES (p_tenant_id, v_membership.employee_id, v_uid, 'CHECK_OUT', 'CONFLICT', 'Tidak ada sesi check-in aktif untuk check-out');
    RAISE EXCEPTION 'Check-out ditolak: tidak ada sesi check-in aktif.';
  END IF;

  SELECT p.* INTO v_policy
  FROM public.attendance_policies p
  WHERE p.id = v_open_rec.policy_id OR (p.tenant_id = p_tenant_id AND p.is_active = true)
  ORDER BY (p.id = v_open_rec.policy_id) DESC, p.effective_date DESC
  LIMIT 1;

  IF v_open_rec.shift_id IS NOT NULL AND NOT COALESCE(v_policy.allow_flexible_hours, false) THEN
    SELECT s.* INTO v_shift FROM public.shifts s WHERE s.id = v_open_rec.shift_id LIMIT 1;
    IF FOUND THEN
      v_local_time := (v_now AT TIME ZONE COALESCE(v_policy.timezone_id, 'Asia/Jakarta'))::time;
      v_diff_min := FLOOR(EXTRACT(EPOCH FROM (v_shift.end_time - v_local_time)) / 60)::integer;
      IF v_diff_min > COALESCE(v_policy.early_departure_tolerance_minutes, 0) THEN
        v_early_min := v_diff_min;
      END IF;
    END IF;
  END IF;

  v_final_daily_status :=
    CASE
      WHEN v_open_rec.daily_status = 'LATE' THEN 'LATE'
      WHEN v_early_min > 0 THEN 'EARLY_DEPARTURE'
      ELSE 'PRESENT'
    END;

  v_before := to_jsonb(v_open_rec);
  v_work_minutes := GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (v_now - v_open_rec.check_in_at)) / 60)::integer);

  UPDATE public.attendance_records SET
    check_out_at = v_now,
    working_duration_minutes = v_work_minutes,
    early_departure_minutes = v_early_min,
    daily_status = v_final_daily_status,
    session_status = 'CLOSED',
    is_active_session = false,
    updated_by = v_uid,
    updated_at = v_now
  WHERE id = v_open_rec.id
  RETURNING * INTO v_updated_rec;

  INSERT INTO public.attendance_events (
    tenant_id, attendance_record_id, employee_id, event_type, idempotency_key, server_recorded_at, actor_user_id, source_surface
  ) VALUES (
    p_tenant_id, v_updated_rec.id, v_membership.employee_id, 'CHECK_OUT', p_idempotency_key, v_now, v_uid,
    CASE WHEN p_source_surface IN ('ANDROID', 'WEB_TENANT') THEN p_source_surface ELSE 'ANDROID' END
  );

  UPDATE public.attendance_daily_summaries SET
    daily_status = v_final_daily_status,
    last_check_out_at = v_now,
    total_work_minutes = v_work_minutes,
    early_departure_minutes = v_early_min,
    has_open_session = false,
    computed_at = v_now
  WHERE tenant_id = p_tenant_id AND employee_id = v_membership.employee_id AND work_date = v_updated_rec.work_date;

  INSERT INTO public.attendance_audit_logs (
    tenant_id, attendance_record_id, employee_id, actor_user_id, action_type, outcome, reason, before_state, after_state
  ) VALUES (
    p_tenant_id, v_updated_rec.id, v_membership.employee_id, v_uid, 'CHECK_OUT', 'SUCCESS',
    format('Check-out durasi %sm (server time)', v_work_minutes), v_before, to_jsonb(v_updated_rec)
  );

  RETURN jsonb_build_object('idempotent_replay', false, 'record', to_jsonb(v_updated_rec));
END;
$$;
REVOKE ALL ON FUNCTION public.rpc_check_out(uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_out(uuid, text, text) TO authenticated;
