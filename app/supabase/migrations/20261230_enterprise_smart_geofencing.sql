-- =============================================================================
-- NexHR Migration: Enterprise Smart Geofencing & Location Intelligence Engine
-- Date: 2026-12-30
-- Strictly additive & idempotent enhancement over Phase 02B.
-- Reuses: public.work_locations, public.geofence_policies,
--   public.employee_work_locations, public.attendance_location_events.
-- Geospatial strategy:
--   Pure PostgreSQL WGS-84 Haversine + ray-casting polygon evaluation
--   (zero mandatory PostGIS extension requirement; non-destructive).
-- Security guarantees:
--   - RLS enabled on every new table; ZERO policies granted to anon.
--   - DROP POLICY IF EXISTS before every CREATE POLICY.
--   - Immutable audit, version, and fraud event tables block direct client writes.
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon.
--   - Never trusts client-claimed is_inside_geofence, risk_score, or client timestamps.
--   - Platform Owner has NO automatic access to tenant location coordinates.
-- =============================================================================

-- 1. Pure PostgreSQL Polygon Validation Helper (validates JSONB array of {lat, lng})
CREATE OR REPLACE FUNCTION public.fn_is_valid_polygon(p_coords jsonb)
RETURNS boolean
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
  v_len integer;
  v_pt jsonb;
  v_lat double precision;
  v_lng double precision;
BEGIN
  IF p_coords IS NULL OR jsonb_typeof(p_coords) <> 'array' THEN
    RETURN false;
  END IF;
  v_len := jsonb_array_length(p_coords);
  IF v_len < 3 OR v_len > 200 THEN
    RETURN false;
  END IF;
  FOR v_pt IN SELECT jsonb_array_elements(p_coords) LOOP
    IF jsonb_typeof(v_pt) <> 'object' OR NOT (v_pt ? 'lat') OR NOT (v_pt ? 'lng') THEN
      RETURN false;
    END IF;
    v_lat := (v_pt->>'lat')::double precision;
    v_lng := (v_pt->>'lng')::double precision;
    IF v_lat IS NULL OR v_lng IS NULL OR v_lat < -90 OR v_lat > 90 OR v_lng < -180 OR v_lng > 180 THEN
      RETURN false;
    END IF;
  END LOOP;
  RETURN true;
EXCEPTION WHEN OTHERS THEN
  RETURN false;
END;
$$;

-- 2. Pure PostgreSQL Ray-Casting Point-In-Polygon Helper
CREATE OR REPLACE FUNCTION public.fn_point_in_polygon(
  p_lat double precision,
  p_lng double precision,
  p_coords jsonb
)
RETURNS boolean
LANGUAGE plpgsql
IMMUTABLE
AS $$
DECLARE
  v_len integer;
  v_i integer;
  v_j integer;
  v_yi double precision;
  v_xi double precision;
  v_yj double precision;
  v_xj double precision;
  v_denom double precision;
  v_inside boolean := false;
BEGIN
  IF NOT public.fn_is_valid_polygon(p_coords) THEN
    RETURN false;
  END IF;
  v_len := jsonb_array_length(p_coords);
  v_j := v_len - 1;
  FOR v_i IN 0..(v_len - 1) LOOP
    v_yi := (p_coords->v_i->>'lat')::double precision;
    v_xi := (p_coords->v_i->>'lng')::double precision;
    v_yj := (p_coords->v_j->>'lat')::double precision;
    v_xj := (p_coords->v_j->>'lng')::double precision;
    v_denom := v_yj - v_yi;
    IF abs(v_denom) < 1e-12 THEN
      v_denom := 1e-12;
    END IF;
    IF ((v_yi > p_lat) <> (v_yj > p_lat))
       AND (p_lng < (v_xj - v_xi) * (p_lat - v_yi) / v_denom + v_xi) THEN
      v_inside := NOT v_inside;
    END IF;
    v_j := v_i;
  END LOOP;
  RETURN v_inside;
END;
$$;

-- 3. Additive columns on existing work_locations
ALTER TABLE IF EXISTS public.work_locations
  ADD COLUMN IF NOT EXISTS geometry_type text NOT NULL DEFAULT 'CIRCLE',
  ADD COLUMN IF NOT EXISTS polygon_coordinates jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS nested_parent_id uuid NULL REFERENCES public.work_locations(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS priority integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS effective_until date NULL,
  ADD COLUMN IF NOT EXISTS allowed_departments jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS allowed_employee_groups jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS allowed_shift_ids jsonb NOT NULL DEFAULT '[]'::jsonb,
  ADD COLUMN IF NOT EXISTS attendance_policy_id uuid NULL,
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS is_temporary boolean NOT NULL DEFAULT false;

-- Relax location_type CHECK to include PROJECT_SITE, REMOTE_WORK, CUSTOM (idempotently)
DO $$
BEGIN
  ALTER TABLE public.work_locations DROP CONSTRAINT IF EXISTS work_locations_location_type_check;
  ALTER TABLE public.work_locations ADD CONSTRAINT work_locations_location_type_check
    CHECK (location_type IN (
      'HEAD_OFFICE', 'FACTORY', 'BRANCH', 'WAREHOUSE',
      'FIELD_SITE', 'PROJECT_SITE', 'REMOTE_WORK', 'CUSTOM', 'OTHER'
    ));
  ALTER TABLE public.work_locations DROP CONSTRAINT IF EXISTS work_locations_geometry_type_check;
  ALTER TABLE public.work_locations ADD CONSTRAINT work_locations_geometry_type_check
    CHECK (geometry_type IN ('CIRCLE', 'POLYGON', 'HYBRID'));
EXCEPTION WHEN undefined_table THEN
  NULL;
END $$;

-- 4. Additive columns on existing geofence_policies
ALTER TABLE IF EXISTS public.geofence_policies
  ADD COLUMN IF NOT EXISTS high_confidence_accuracy_meters integer NOT NULL DEFAULT 20,
  ADD COLUMN IF NOT EXISTS boundary_tolerance_meters integer NOT NULL DEFAULT 10,
  ADD COLUMN IF NOT EXISTS hysteresis_meters integer NOT NULL DEFAULT 8,
  ADD COLUMN IF NOT EXISTS min_samples_for_stability integer NOT NULL DEFAULT 3,
  ADD COLUMN IF NOT EXISTS max_sample_spread_meters integer NOT NULL DEFAULT 35,
  ADD COLUMN IF NOT EXISTS allow_offline_attendance boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS offline_max_queue_hours integer NOT NULL DEFAULT 24,
  ADD COLUMN IF NOT EXISTS require_play_integrity_check boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS medium_risk_threshold integer NOT NULL DEFAULT 25,
  ADD COLUMN IF NOT EXISTS high_risk_threshold integer NOT NULL DEFAULT 55,
  ADD COLUMN IF NOT EXISTS critical_risk_threshold integer NOT NULL DEFAULT 80,
  ADD COLUMN IF NOT EXISTS uncertain_boundary_action text NOT NULL DEFAULT 'FLAG_FOR_REVIEW';

-- 5. Additive columns on existing employee_work_locations
ALTER TABLE IF EXISTS public.employee_work_locations
  ADD COLUMN IF NOT EXISTS employee_group text NULL,
  ADD COLUMN IF NOT EXISTS department_id text NULL,
  ADD COLUMN IF NOT EXISTS allowed_shift_ids jsonb NOT NULL DEFAULT '[]'::jsonb;

-- 6. Additive columns on existing attendance_location_events
ALTER TABLE IF EXISTS public.attendance_location_events
  ADD COLUMN IF NOT EXISTS smart_result text NULL,
  ADD COLUMN IF NOT EXISTS confidence_level text NULL,
  ADD COLUMN IF NOT EXISTS risk_level text NOT NULL DEFAULT 'LOW_RISK',
  ADD COLUMN IF NOT EXISTS geofence_version integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS geometry_type text NOT NULL DEFAULT 'CIRCLE',
  ADD COLUMN IF NOT EXISTS boundary_state text NULL,
  ADD COLUMN IF NOT EXISTS sample_count integer NOT NULL DEFAULT 1,
  ADD COLUMN IF NOT EXISTS gps_spread_meters numeric(8,2) NULL,
  ADD COLUMN IF NOT EXISTS device_ref_hash text NULL,
  ADD COLUMN IF NOT EXISTS selfie_evidence_ref text NULL;

-- 7. Geofence Version History Table (Immutable)
CREATE TABLE IF NOT EXISTS public.geofence_versions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  work_location_id uuid NOT NULL REFERENCES public.work_locations(id) ON DELETE CASCADE,
  version integer NOT NULL CHECK (version >= 1),
  snapshot_name text NOT NULL,
  geometry_type text NOT NULL CHECK (geometry_type IN ('CIRCLE', 'POLYGON', 'HYBRID')),
  latitude numeric(9,6) NOT NULL,
  longitude numeric(9,6) NOT NULL,
  radius_meters integer NOT NULL,
  polygon_coordinates jsonb NOT NULL DEFAULT '[]'::jsonb,
  priority integer NOT NULL DEFAULT 0,
  is_active boolean NOT NULL DEFAULT true,
  changed_by uuid NULL REFERENCES auth.users(id),
  change_summary text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, work_location_id, version)
);

CREATE INDEX IF NOT EXISTS idx_geofence_versions_loc
  ON public.geofence_versions (tenant_id, work_location_id, version DESC);

-- 8. Geofence Immutable Audit Logs
CREATE TABLE IF NOT EXISTS public.geofence_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  action text NOT NULL,
  entity_type text NOT NULL,
  entity_id text NOT NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  actor_role text NOT NULL DEFAULT 'UNKNOWN',
  summary text NOT NULL DEFAULT '',
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_geofence_audit_logs_tenant_time
  ON public.geofence_audit_logs (tenant_id, created_at DESC);

-- 9. Geofence Fraud / Risk Events Table (HR Review Workflow)
CREATE TABLE IF NOT EXISTS public.geofence_fraud_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  location_event_id uuid NULL REFERENCES public.attendance_location_events(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  work_location_id uuid NULL REFERENCES public.work_locations(id) ON DELETE SET NULL,
  risk_score integer NOT NULL CHECK (risk_score BETWEEN 0 AND 100),
  risk_level text NOT NULL CHECK (risk_level IN ('LOW_RISK', 'MEDIUM_RISK', 'HIGH_RISK', 'CRITICAL_RISK')),
  signals jsonb NOT NULL DEFAULT '[]'::jsonb,
  evidence_details jsonb NOT NULL DEFAULT '[]'::jsonb,
  device_ref_hash text NULL,
  review_status text NOT NULL DEFAULT 'PENDING_REVIEW'
    CHECK (review_status IN ('NOT_REQUIRED', 'PENDING_REVIEW', 'APPROVED', 'REJECTED')),
  reviewed_by uuid NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NULL,
  review_note text NULL,
  server_recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_geofence_fraud_events_review
  ON public.geofence_fraud_events (tenant_id, review_status, server_recorded_at DESC);

-- 10. Offline Geofence Submissions Tracking (Idempotency + Server Receipt Time)
CREATE TABLE IF NOT EXISTS public.geofence_offline_submissions (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  idempotency_key text NOT NULL,
  event_type text NOT NULL CHECK (event_type IN ('CHECK_IN', 'CHECK_OUT', 'CORRECTION')),
  status text NOT NULL DEFAULT 'PENDING_VERIFICATION'
    CHECK (status IN ('PENDING_SYNC', 'PENDING_VERIFICATION', 'VERIFIED', 'REJECTED', 'REQUIRES_HR_REVIEW')),
  location_captured_at timestamptz NOT NULL,
  device_submitted_at timestamptz NOT NULL,
  server_received_at timestamptz NOT NULL DEFAULT now(),
  rejection_reason text NULL,
  UNIQUE (tenant_id, idempotency_key)
);

-- 11. Zero-Trust RLS on all new tables (ZERO to anon; direct writes blocked)
ALTER TABLE public.geofence_versions ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.geofence_audit_logs ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.geofence_fraud_events ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.geofence_offline_submissions ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS geofence_versions_admin_read ON public.geofence_versions;
CREATE POLICY geofence_versions_admin_read ON public.geofence_versions
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = geofence_versions.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
    AND public.rpc_check_tenant_permission_v2(geofence_versions.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
  );

DROP POLICY IF EXISTS geofence_versions_no_direct_write ON public.geofence_versions;
CREATE POLICY geofence_versions_no_direct_write ON public.geofence_versions
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS geofence_audit_logs_admin_read ON public.geofence_audit_logs;
CREATE POLICY geofence_audit_logs_admin_read ON public.geofence_audit_logs
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = geofence_audit_logs.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
    AND public.rpc_check_tenant_permission_v2(geofence_audit_logs.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
  );

DROP POLICY IF EXISTS geofence_audit_logs_no_direct_write ON public.geofence_audit_logs;
CREATE POLICY geofence_audit_logs_no_direct_write ON public.geofence_audit_logs
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS geofence_fraud_events_admin_read ON public.geofence_fraud_events;
CREATE POLICY geofence_fraud_events_admin_read ON public.geofence_fraud_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = geofence_fraud_events.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
    AND (
      public.rpc_check_tenant_permission_v2(geofence_fraud_events.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
      OR public.rpc_check_tenant_permission_v2(geofence_fraud_events.tenant_id, 'attendance.location.view_sensitive', NULL, NULL, NULL)
    )
  );

DROP POLICY IF EXISTS geofence_fraud_events_no_direct_write ON public.geofence_fraud_events;
CREATE POLICY geofence_fraud_events_no_direct_write ON public.geofence_fraud_events
  FOR INSERT TO authenticated WITH CHECK (false);

DROP POLICY IF EXISTS geofence_offline_subs_read ON public.geofence_offline_submissions;
CREATE POLICY geofence_offline_subs_read ON public.geofence_offline_submissions
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = geofence_offline_submissions.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = geofence_offline_submissions.employee_id
          OR public.rpc_check_tenant_permission_v2(geofence_offline_submissions.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS geofence_offline_subs_no_direct_write ON public.geofence_offline_submissions;
CREATE POLICY geofence_offline_subs_no_direct_write ON public.geofence_offline_submissions
  FOR INSERT TO authenticated WITH CHECK (false);

-- 12. Server-Side Enterprise RPCs (strict auth + tenant isolation + zero anon)
CREATE OR REPLACE FUNCTION public.rpc_list_geofence_versions(
  p_tenant_id uuid,
  p_work_location_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_rows jsonb;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin histori versi geofence diperlukan.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(v) ORDER BY v.created_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT * FROM public.geofence_versions
    WHERE tenant_id = p_tenant_id
      AND (p_work_location_id IS NULL OR work_location_id = p_work_location_id)
    ORDER BY created_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 50), 1), 200)
  ) v;

  RETURN jsonb_build_object('versions', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_geofence_versions(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_geofence_versions(uuid, uuid, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_list_geofence_audit_logs(
  p_tenant_id uuid,
  p_limit integer DEFAULT 100
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_rows jsonb;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin audit log geofence diperlukan.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(a) ORDER BY a.created_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT * FROM public.geofence_audit_logs
    WHERE tenant_id = p_tenant_id
    ORDER BY created_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 100), 1), 200)
  ) a;

  RETURN jsonb_build_object('audit_logs', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_geofence_audit_logs(uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_geofence_audit_logs(uuid, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_list_geofence_fraud_events(
  p_tenant_id uuid,
  p_only_pending boolean DEFAULT false,
  p_limit integer DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_rows jsonb;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.view_sensitive', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pemantauan risiko lokasi diperlukan.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(f) ORDER BY f.server_recorded_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT * FROM public.geofence_fraud_events
    WHERE tenant_id = p_tenant_id
      AND (NOT COALESCE(p_only_pending, false) OR review_status = 'PENDING_REVIEW')
    ORDER BY server_recorded_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 50), 1), 200)
  ) f;

  RETURN jsonb_build_object('fraud_events', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_geofence_fraud_events(uuid, boolean, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_geofence_fraud_events(uuid, boolean, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_review_geofence_fraud_event(
  p_tenant_id uuid,
  p_fraud_event_id uuid,
  p_review_decision text,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row record;
BEGIN
  IF NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: izin tinjauan risiko lokasi diperlukan.';
  END IF;
  IF p_review_decision NOT IN ('APPROVED', 'REJECTED') THEN
    RAISE EXCEPTION 'Keputusan tinjauan harus APPROVED atau REJECTED.';
  END IF;

  UPDATE public.geofence_fraud_events SET
    review_status = p_review_decision,
    reviewed_by = v_uid,
    reviewed_at = now(),
    review_note = NULLIF(trim(COALESCE(p_note, '')), '')
  WHERE id = p_fraud_event_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_row;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Peristiwa risiko tidak ditemukan pada tenant ini.';
  END IF;

  INSERT INTO public.geofence_audit_logs (
    tenant_id, action, entity_type, entity_id, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id, 'FRAUD_EVENT_REVIEWED', 'FRAUD_EVENT', p_fraud_event_id::text, v_uid, 'AUTHORIZED_REVIEWER',
    format('Event risiko %s diputuskan %s.', v_row.risk_level, p_review_decision)
  );

  RETURN jsonb_build_object('fraud_event', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_review_geofence_fraud_event(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_review_geofence_fraud_event(uuid, uuid, text, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_sync_offline_geofence_submission(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_event_type text DEFAULT 'CHECK_IN',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_captured_at timestamptz DEFAULT NULL,
  p_device_submitted_at timestamptz DEFAULT NULL,
  p_sample_count integer DEFAULT 1,
  p_sample_spread_meters double precision DEFAULT NULL,
  p_device_ref_hash text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_policy record;
  v_existing record;
  v_eval jsonb;
  v_status text := 'PENDING_VERIFICATION';
BEGIN
  IF NULLIF(trim(COALESCE(p_idempotency_key, '')), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan tenant tidak valid untuk sinkronisasi offline.';
  END IF;

  SELECT * INTO v_existing
  FROM public.geofence_offline_submissions
  WHERE tenant_id = p_tenant_id AND idempotency_key = p_idempotency_key
  LIMIT 1;
  IF FOUND THEN
    RETURN jsonb_build_object('idempotent_replay', true, 'submission', to_jsonb(v_existing));
  END IF;

  SELECT p.* INTO v_policy
  FROM public.geofence_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
  ORDER BY (p.branch_id IS NULL) ASC, p.updated_at DESC
  LIMIT 1;

  IF NOT COALESCE(v_policy.allow_offline_attendance, false) THEN
    RAISE EXCEPTION 'Kebijakan perusahaan tidak mengizinkan absensi offline.';
  END IF;

  v_eval := public.rpc_evaluate_attendance_location(
    p_tenant_id, p_event_type, p_latitude, p_longitude, p_accuracy_meters,
    p_provider, p_client_mock_indicator,
    GREATEST(0, EXTRACT(EPOCH FROM (now() - COALESCE(p_location_captured_at, now())))::integer)
  );

  v_status := CASE
    WHEN COALESCE((v_eval->>'requires_review')::boolean, false) THEN 'REQUIRES_HR_REVIEW'
    WHEN COALESCE((v_eval->>'accepted')::boolean, false) THEN 'VERIFIED'
    ELSE 'REJECTED'
  END;

  INSERT INTO public.geofence_offline_submissions (
    tenant_id, employee_id, idempotency_key, event_type, status,
    location_captured_at, device_submitted_at, server_received_at, rejection_reason
  ) VALUES (
    p_tenant_id, v_membership.employee_id, p_idempotency_key,
    CASE WHEN p_event_type IN ('CHECK_IN', 'CHECK_OUT', 'CORRECTION') THEN p_event_type ELSE 'CHECK_IN' END,
    v_status,
    COALESCE(p_location_captured_at, now()),
    COALESCE(p_device_submitted_at, now()),
    now(),
    CASE WHEN v_status = 'REJECTED' THEN v_eval->>'reason' ELSE NULL END
  ) RETURNING * INTO v_existing;

  RETURN jsonb_build_object(
    'idempotent_replay', false,
    'submission', to_jsonb(v_existing),
    'location_evaluation', v_eval
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_sync_offline_geofence_submission(uuid, text, text, double precision, double precision, double precision, text, boolean, timestamptz, timestamptz, integer, double precision, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_sync_offline_geofence_submission(uuid, text, text, double precision, double precision, double precision, text, boolean, timestamptz, timestamptz, integer, double precision, text) TO authenticated;

-- 13. Additive Enterprise RPC v2: Upsert Work Location with Polygon, Priority, Cycle Guard, Versioning & Audit Log
CREATE OR REPLACE FUNCTION public.rpc_upsert_work_location_v2(
  p_tenant_id uuid,
  p_location_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_location_type text DEFAULT 'BRANCH',
  p_address text DEFAULT '',
  p_description text DEFAULT NULL,
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_geofence_radius_meters integer DEFAULT 100,
  p_max_accuracy_meters integer DEFAULT 50,
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_date date DEFAULT CURRENT_DATE,
  p_effective_until date DEFAULT NULL,
  p_is_active boolean DEFAULT true,
  p_code text DEFAULT NULL,
  p_geometry_type text DEFAULT 'CIRCLE',
  p_polygon_coordinates jsonb DEFAULT '[]'::jsonb,
  p_priority integer DEFAULT 0,
  p_nested_parent_id uuid DEFAULT NULL,
  p_allowed_departments jsonb DEFAULT '[]'::jsonb,
  p_allowed_employee_groups jsonb DEFAULT '[]'::jsonb,
  p_allowed_shift_ids jsonb DEFAULT '[]'::jsonb,
  p_is_temporary boolean DEFAULT false,
  p_change_summary text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_saved record;
  v_next_ver integer := 1;
  v_cursor uuid;
  v_steps integer := 0;
  v_geom text := COALESCE(NULLIF(upper(trim(p_geometry_type)), ''), 'CIRCLE');
  v_poly jsonb := COALESCE(p_polygon_coordinates, '[]'::jsonb);
  v_summary text;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan lokasi kerja diperlukan.';
  END IF;

  IF p_name IS NULL OR length(trim(p_name)) < 2 THEN
    RAISE EXCEPTION 'Nama lokasi kerja minimal 2 karakter.';
  END IF;
  IF p_latitude IS NULL OR p_latitude < -90 OR p_latitude > 90 THEN
    RAISE EXCEPTION 'Latitude tidak valid (-90 sampai 90).';
  END IF;
  IF p_longitude IS NULL OR p_longitude < -180 OR p_longitude > 180 THEN
    RAISE EXCEPTION 'Longitude tidak valid (-180 sampai 180).';
  END IF;
  IF COALESCE(p_geofence_radius_meters, 0) < 20 OR p_geofence_radius_meters > 5000 THEN
    RAISE EXCEPTION 'Radius geofence harus antara 20 dan 5000 meter.';
  END IF;
  IF COALESCE(p_max_accuracy_meters, 0) < 5 OR p_max_accuracy_meters > 500 THEN
    RAISE EXCEPTION 'Batas akurasi GPS harus antara 5 dan 500 meter.';
  END IF;
  IF v_geom NOT IN ('CIRCLE', 'POLYGON', 'HYBRID') THEN
    RAISE EXCEPTION 'geometry_type harus CIRCLE, POLYGON, atau HYBRID.';
  END IF;
  IF (v_geom = 'POLYGON' OR (v_geom = 'HYBRID' AND jsonb_array_length(v_poly) > 0))
     AND NOT public.fn_is_valid_polygon(v_poly) THEN
    RAISE EXCEPTION 'Koordinat poligon geofence tidak valid.';
  END IF;
  IF p_effective_until IS NOT NULL AND p_effective_date IS NOT NULL AND p_effective_until < p_effective_date THEN
    RAISE EXCEPTION 'Tanggal berakhir tidak boleh sebelum tanggal efektif.';
  END IF;

  IF p_nested_parent_id IS NOT NULL THEN
    IF p_location_id IS NOT NULL AND p_nested_parent_id = p_location_id THEN
      RAISE EXCEPTION 'Lokasi tidak boleh menjadi induk bagi dirinya sendiri.';
    END IF;
    v_cursor := p_nested_parent_id;
    WHILE v_cursor IS NOT NULL AND v_steps < 20 LOOP
      IF p_location_id IS NOT NULL AND v_cursor = p_location_id THEN
        RAISE EXCEPTION 'Hierarki nested parent membentuk siklus melingkar.';
      END IF;
      SELECT nested_parent_id INTO v_cursor
      FROM public.work_locations
      WHERE id = v_cursor AND tenant_id = p_tenant_id;
      v_steps := v_steps + 1;
    END LOOP;
  END IF;

  IF p_location_id IS NOT NULL THEN
    SELECT COALESCE(version, 0) + 1 INTO v_next_ver
    FROM public.work_locations
    WHERE id = p_location_id AND tenant_id = p_tenant_id;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Lokasi kerja tidak ditemukan pada tenant ini.';
    END IF;

    UPDATE public.work_locations SET
      branch_id = p_branch_id,
      code = NULLIF(trim(COALESCE(p_code, '')), ''),
      name = trim(p_name),
      location_type = COALESCE(p_location_type, 'BRANCH'),
      address = COALESCE(trim(p_address), ''),
      description = p_description,
      latitude = round(p_latitude::numeric, 6),
      longitude = round(p_longitude::numeric, 6),
      geofence_radius_meters = p_geofence_radius_meters,
      max_accuracy_meters = p_max_accuracy_meters,
      timezone_id = COALESCE(p_timezone_id, 'Asia/Jakarta'),
      effective_date = COALESCE(p_effective_date, CURRENT_DATE),
      effective_until = p_effective_until,
      is_active = COALESCE(p_is_active, true),
      geometry_type = v_geom,
      polygon_coordinates = v_poly,
      priority = COALESCE(p_priority, 0),
      nested_parent_id = p_nested_parent_id,
      allowed_departments = COALESCE(p_allowed_departments, '[]'::jsonb),
      allowed_employee_groups = COALESCE(p_allowed_employee_groups, '[]'::jsonb),
      allowed_shift_ids = COALESCE(p_allowed_shift_ids, '[]'::jsonb),
      is_temporary = COALESCE(p_is_temporary, false),
      version = v_next_ver,
      updated_at = now()
    WHERE id = p_location_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_saved;
  ELSE
    INSERT INTO public.work_locations (
      tenant_id, branch_id, code, name, location_type, address, description,
      latitude, longitude, geofence_radius_meters, max_accuracy_meters, timezone_id,
      effective_date, effective_until, is_active, geometry_type, polygon_coordinates,
      priority, nested_parent_id, allowed_departments, allowed_employee_groups,
      allowed_shift_ids, is_temporary, version, created_by
    ) VALUES (
      p_tenant_id, p_branch_id, NULLIF(trim(COALESCE(p_code, '')), ''), trim(p_name),
      COALESCE(p_location_type, 'BRANCH'), COALESCE(trim(p_address), ''), p_description,
      round(p_latitude::numeric, 6), round(p_longitude::numeric, 6),
      p_geofence_radius_meters, p_max_accuracy_meters, COALESCE(p_timezone_id, 'Asia/Jakarta'),
      COALESCE(p_effective_date, CURRENT_DATE), p_effective_until, COALESCE(p_is_active, true),
      v_geom, v_poly, COALESCE(p_priority, 0), p_nested_parent_id,
      COALESCE(p_allowed_departments, '[]'::jsonb), COALESCE(p_allowed_employee_groups, '[]'::jsonb),
      COALESCE(p_allowed_shift_ids, '[]'::jsonb), COALESCE(p_is_temporary, false), 1, v_uid
    ) RETURNING * INTO v_saved;
  END IF;

  v_summary := COALESCE(
    NULLIF(trim(COALESCE(p_change_summary, '')), ''),
    format('Lokasi %s (%s, v%s, prioritas %s) disimpan.', v_saved.name, v_saved.geometry_type, v_saved.version, v_saved.priority)
  );

  INSERT INTO public.geofence_versions (
    tenant_id, work_location_id, version, snapshot_name, geometry_type,
    latitude, longitude, radius_meters, polygon_coordinates, priority,
    is_active, changed_by, change_summary
  ) VALUES (
    p_tenant_id, v_saved.id, v_saved.version, v_saved.name, v_saved.geometry_type,
    v_saved.latitude, v_saved.longitude, v_saved.geofence_radius_meters, v_saved.polygon_coordinates,
    v_saved.priority, v_saved.is_active, v_uid, v_summary
  )
  ON CONFLICT (tenant_id, work_location_id, version) DO NOTHING;

  INSERT INTO public.geofence_audit_logs (
    tenant_id, action, entity_type, entity_id, actor_user_id, actor_role, summary
  ) VALUES (
    p_tenant_id,
    CASE WHEN p_location_id IS NULL THEN 'LOCATION_CREATED' ELSE 'LOCATION_UPDATED' END,
    'WORK_LOCATION',
    v_saved.id::text,
    v_uid,
    'AUTHORIZED_MANAGER',
    v_summary
  );

  RETURN jsonb_build_object('location', to_jsonb(v_saved));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_work_location_v2(uuid, uuid, uuid, text, text, text, text, double precision, double precision, integer, integer, text, date, date, boolean, text, text, jsonb, integer, uuid, jsonb, jsonb, jsonb, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_work_location_v2(uuid, uuid, uuid, text, text, text, text, double precision, double precision, integer, integer, text, date, date, boolean, text, text, jsonb, integer, uuid, jsonb, jsonb, jsonb, boolean, text) TO authenticated;

-- 14. Performance Indexes (non-destructive, idempotent)
CREATE INDEX IF NOT EXISTS idx_work_locations_tenant_active
  ON public.work_locations (tenant_id, is_active, priority DESC);

CREATE INDEX IF NOT EXISTS idx_attendance_location_events_emp_time
  ON public.attendance_location_events (tenant_id, employee_id, server_recorded_at DESC);

CREATE INDEX IF NOT EXISTS idx_emp_work_locations_lookup
  ON public.employee_work_locations (tenant_id, employee_id, is_active);

-- 15. Authoritative Enterprise RPC v2: Server-Side Smart Evaluation + Dept/Group Scope + Fraud Logging
-- Drop legacy 13-arg signature if it existed from an earlier revision to avoid PostgreSQL overload ambiguity (42725).
DROP FUNCTION IF EXISTS public.rpc_evaluate_attendance_location_v2(
  uuid, text, double precision, double precision, double precision, text, boolean, integer, integer, double precision, text, text, date
);

CREATE OR REPLACE FUNCTION public.rpc_evaluate_attendance_location_v2(
  p_tenant_id uuid,
  p_event_type text DEFAULT 'EVALUATION',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_age_seconds integer DEFAULT NULL,
  p_sample_count integer DEFAULT 1,
  p_sample_spread_meters double precision DEFAULT NULL,
  p_device_ref_hash text DEFAULT NULL,
  p_shift_id text DEFAULT NULL,
  p_work_date date DEFAULT CURRENT_DATE,
  p_department_id text DEFAULT NULL,
  p_employee_group text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_policy record;
  v_base jsonb;
  v_best_id uuid := NULL;
  v_risk_score integer := 0;
  v_risk_level text := 'LOW_RISK';
  v_signals jsonb := '[]'::jsonb;
  v_smart_result text := 'VERIFIED_INSIDE';
  v_confidence text := 'HIGH_CONFIDENCE';
  v_accepted boolean := false;
  v_requires_review boolean := false;
  v_prov_lower text := lower(COALESCE(p_provider, ''));
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Keanggotaan tenant tidak valid.';
  END IF;

  SELECT p.* INTO v_policy
  FROM public.geofence_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
  ORDER BY (p.branch_id IS NULL) ASC, p.updated_at DESC
  LIMIT 1;

  v_base := public.rpc_evaluate_attendance_location(
    p_tenant_id, p_event_type, p_latitude, p_longitude, p_accuracy_meters,
    p_provider, p_client_mock_indicator, p_location_age_seconds
  );

  IF COALESCE(p_client_mock_indicator, false) THEN
    v_risk_score := v_risk_score + 45;
    v_signals := v_signals || to_jsonb('MOCK_LOCATION_FLAG'::text);
  END IF;
  IF v_prov_lower LIKE '%mock%' OR v_prov_lower LIKE '%fake%' OR v_prov_lower LIKE '%spoof%' THEN
    v_risk_score := v_risk_score + 40;
    v_signals := v_signals || to_jsonb('MOCK_PROVIDER_NAME'::text);
  END IF;
  IF p_accuracy_meters IS NOT NULL AND p_accuracy_meters = 0 THEN
    v_risk_score := v_risk_score + 25;
    v_signals := v_signals || to_jsonb('ZERO_REPORTED_ACCURACY'::text);
  END IF;
  IF p_location_age_seconds IS NOT NULL AND p_location_age_seconds < -30 THEN
    v_risk_score := v_risk_score + 25;
    v_signals := v_signals || to_jsonb('TIMESTAMP_INCONSISTENCY'::text);
  END IF;
  v_risk_score := LEAST(GREATEST(v_risk_score, 0), 100);
  v_risk_level := CASE
    WHEN v_risk_score >= COALESCE(v_policy.critical_risk_threshold, 80) THEN 'CRITICAL_RISK'
    WHEN v_risk_score >= COALESCE(v_policy.high_risk_threshold, 55) THEN 'HIGH_RISK'
    WHEN v_risk_score >= COALESCE(v_policy.medium_risk_threshold, 25) THEN 'MEDIUM_RISK'
    ELSE 'LOW_RISK'
  END;

  IF p_latitude IS NOT NULL AND p_longitude IS NOT NULL THEN
    SELECT wl.id INTO v_best_id
    FROM public.work_locations wl
    WHERE wl.tenant_id = p_tenant_id
      AND wl.is_active = true
      AND (wl.effective_date IS NULL OR p_work_date >= wl.effective_date)
      AND (wl.effective_until IS NULL OR p_work_date <= wl.effective_until)
      AND (jsonb_array_length(wl.allowed_shift_ids) = 0 OR p_shift_id IS NULL OR wl.allowed_shift_ids ? p_shift_id)
      AND (jsonb_array_length(wl.allowed_departments) = 0 OR (p_department_id IS NOT NULL AND wl.allowed_departments ? p_department_id))
      AND (jsonb_array_length(wl.allowed_employee_groups) = 0 OR (p_employee_group IS NOT NULL AND wl.allowed_employee_groups ? p_employee_group))
      AND (
        (wl.geometry_type IN ('POLYGON', 'HYBRID') AND public.fn_is_valid_polygon(wl.polygon_coordinates)
          AND public.fn_point_in_polygon(p_latitude, p_longitude, wl.polygon_coordinates))
      )
    ORDER BY wl.priority DESC, (wl.nested_parent_id IS NOT NULL) DESC, wl.geofence_radius_meters ASC
    LIMIT 1;
  END IF;

  v_accepted := COALESCE((v_base->>'accepted')::boolean, false) OR (v_best_id IS NOT NULL);
  v_requires_review := COALESCE((v_base->>'requires_review')::boolean, false)
    OR (v_risk_score >= COALESCE(v_policy.spoofing_review_threshold, 40));

  v_confidence := CASE
    WHEN p_latitude IS NULL OR p_longitude IS NULL OR p_accuracy_meters IS NULL THEN 'LOCATION_UNAVAILABLE'
    WHEN p_accuracy_meters > COALESCE(v_policy.max_accuracy_meters, 50) THEN 'LOW_ACCURACY'
    WHEN p_sample_spread_meters IS NOT NULL AND p_sample_spread_meters > COALESCE(v_policy.max_sample_spread_meters, 35) THEN 'LOCATION_UNCERTAIN'
    WHEN p_accuracy_meters <= COALESCE(v_policy.high_confidence_accuracy_meters, 20) THEN 'HIGH_CONFIDENCE'
    ELSE 'ACCEPTABLE_CONFIDENCE'
  END;

  IF v_confidence = 'LOCATION_UNAVAILABLE' THEN
    v_smart_result := 'LOCATION_UNAVAILABLE';
  ELSIF v_confidence = 'LOW_ACCURACY' THEN
    v_smart_result := 'LOW_GPS_ACCURACY';
  ELSIF v_confidence = 'LOCATION_UNCERTAIN' THEN
    v_smart_result := 'LOCATION_UNCERTAIN';
    v_requires_review := true;
  ELSIF v_requires_review THEN
    v_smart_result := 'REQUIRES_REVIEW';
  ELSIF v_accepted THEN
    v_smart_result := 'VERIFIED_INSIDE';
  ELSE
    v_smart_result := 'VERIFIED_OUTSIDE';
  END IF;

  IF v_membership.employee_id IS NOT NULL AND v_risk_level <> 'LOW_RISK' AND jsonb_array_length(v_signals) > 0 THEN
    INSERT INTO public.geofence_fraud_events (
      tenant_id, employee_id, work_location_id, risk_score, risk_level,
      signals, device_ref_hash, review_status, server_recorded_at
    ) VALUES (
      p_tenant_id,
      v_membership.employee_id,
      v_best_id,
      v_risk_score,
      v_risk_level,
      v_signals,
      NULLIF(trim(COALESCE(p_device_ref_hash, '')), ''),
      CASE WHEN v_requires_review THEN 'PENDING_REVIEW' ELSE 'NOT_REQUIRED' END,
      now()
    );
  END IF;

  RETURN v_base || jsonb_build_object(
    'accepted', v_accepted,
    'requires_review', v_requires_review,
    'smart_result', v_smart_result,
    'confidence_level', v_confidence,
    'risk_score', v_risk_score,
    'risk_level', v_risk_level,
    'risk_signals', v_signals,
    'sample_count', GREATEST(COALESCE(p_sample_count, 1), 1),
    'server_recorded_at', now(),
    'matched_polygon_location_id', v_best_id
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_evaluate_attendance_location_v2(uuid, text, double precision, double precision, double precision, text, boolean, integer, integer, double precision, text, text, date, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_evaluate_attendance_location_v2(uuid, text, double precision, double precision, double precision, text, boolean, integer, integer, double precision, text, text, date, text, text) TO authenticated;

