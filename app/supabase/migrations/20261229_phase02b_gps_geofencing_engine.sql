-- =============================================================================
-- NexHR Migration: Phase 02B — GPS & Geofencing Engine
-- Date: 2026-12-29
-- Strictly additive & idempotent extension on top of Phase 02A Attendance Core.
-- Dependencies: public.tenants, public.branches, public.employees,
--   public.memberships, public.permissions, public.attendance_records,
--   public.rpc_check_tenant_permission_v2, public.rpc_check_in, public.rpc_check_out.
--
-- Geospatial strategy:
--   Uses pure PostgreSQL Haversine distance (fn_haversine_distance_meters) in meters
--   so PostGIS is NOT a mandatory dependency on standard Supabase instances.
-- Security & privacy guarantees:
--   - RLS enabled on every table; zero policies granted to anon.
--   - DROP POLICY IF EXISTS before every CREATE POLICY.
--   - Immutable attendance_location_events denies direct client INSERT/UPDATE/DELETE.
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon.
--   - Never trusts client-supplied is_inside_geofence or client timestamps.
--   - Recomputes distance, accuracy threshold, assignment eligibility & spoofing risk score server-side.
--   - No background tracking; coordinates collected strictly for attendance verification.
-- =============================================================================

-- 1. Seed canonical location & geofence permissions idempotently
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('attendance.location.manage', 'attendance', 'Kelola lokasi kerja dan radius geofence tenant', TRUE),
  ('attendance.location.view_sensitive', 'attendance', 'Lihat koordinat detail dan sinyal risiko lokasi absensi', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Pure PostgreSQL Haversine distance helper (returns meters, WGS-84 mean radius)
CREATE OR REPLACE FUNCTION public.fn_haversine_distance_meters(
  p_lat1 double precision,
  p_lon1 double precision,
  p_lat2 double precision,
  p_lon2 double precision
)
RETURNS double precision
LANGUAGE sql
IMMUTABLE
PARALLEL SAFE
AS $$
  SELECT
    6371000.0 * 2.0 * atan2(
      sqrt(
        LEAST(1.0,
          power(sin(radians(p_lat2 - p_lat1) / 2.0), 2)
          + cos(radians(p_lat1)) * cos(radians(p_lat2))
            * power(sin(radians(p_lon2 - p_lon1) / 2.0), 2)
        )
      ),
      sqrt(
        GREATEST(0.0,
          1.0 - LEAST(1.0,
            power(sin(radians(p_lat2 - p_lat1) / 2.0), 2)
            + cos(radians(p_lat1)) * cos(radians(p_lat2))
              * power(sin(radians(p_lon2 - p_lon1) / 2.0), 2)
          )
        )
      )
    );
$$;

-- 3. Tenant-configurable Work Locations (Head Office, Factory, Branch, Warehouse, Additional)
CREATE TABLE IF NOT EXISTS public.work_locations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  code text NULL,
  name text NOT NULL CHECK (length(trim(name)) >= 2),
  location_type text NOT NULL DEFAULT 'BRANCH'
    CHECK (location_type IN ('HEAD_OFFICE', 'FACTORY', 'BRANCH', 'WAREHOUSE', 'FIELD_SITE', 'OTHER')),
  address text NOT NULL DEFAULT '',
  description text NULL,
  latitude numeric(9,6) NOT NULL CHECK (latitude BETWEEN -90 AND 90),
  longitude numeric(9,6) NOT NULL CHECK (longitude BETWEEN -180 AND 180),
  geofence_radius_meters integer NOT NULL DEFAULT 100
    CHECK (geofence_radius_meters BETWEEN 20 AND 5000),
  max_accuracy_meters integer NOT NULL DEFAULT 50
    CHECK (max_accuracy_meters BETWEEN 5 AND 500),
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta'
    CHECK (timezone_id IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura')),
  effective_date date NOT NULL DEFAULT current_date,
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_work_locations_tenant_active
  ON public.work_locations (tenant_id, is_active, branch_id);

CREATE UNIQUE INDEX IF NOT EXISTS uq_work_locations_tenant_code
  ON public.work_locations (tenant_id, lower(code))
  WHERE code IS NOT NULL AND length(trim(code)) > 0;

-- 4. Configurable Geofence & Location Privacy Policies (per tenant, optional per branch)
CREATE TABLE IF NOT EXISTS public.geofence_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE CASCADE,
  policy_name text NOT NULL DEFAULT 'Kebijakan Geofence Standar',
  require_gps_for_check_in boolean NOT NULL DEFAULT true,
  require_gps_for_check_out boolean NOT NULL DEFAULT false,
  require_same_location_on_check_out boolean NOT NULL DEFAULT false,
  restrict_to_assigned_locations boolean NOT NULL DEFAULT true,
  allow_branch_fallback boolean NOT NULL DEFAULT true,
  max_accuracy_meters integer NOT NULL DEFAULT 50
    CHECK (max_accuracy_meters BETWEEN 5 AND 500),
  max_location_age_seconds integer NOT NULL DEFAULT 120
    CHECK (max_location_age_seconds BETWEEN 15 AND 600),
  outside_geofence_action text NOT NULL DEFAULT 'REJECT'
    CHECK (outside_geofence_action IN ('REJECT', 'FLAG_FOR_REVIEW', 'ALLOW')),
  inaccurate_gps_action text NOT NULL DEFAULT 'REJECT'
    CHECK (inaccurate_gps_action IN ('REJECT', 'FLAG_FOR_REVIEW')),
  unavailable_gps_action text NOT NULL DEFAULT 'REJECT'
    CHECK (unavailable_gps_action IN ('REJECT', 'FLAG_FOR_REVIEW')),
  spoofing_review_threshold integer NOT NULL DEFAULT 40
    CHECK (spoofing_review_threshold BETWEEN 10 AND 100),
  max_travel_speed_kmh integer NOT NULL DEFAULT 180
    CHECK (max_travel_speed_kmh BETWEEN 20 AND 1200),
  retention_days integer NOT NULL DEFAULT 180
    CHECK (retention_days BETWEEN 30 AND 1825),
  privacy_purpose text NOT NULL DEFAULT 'Verifikasi kehadiran kerja karyawan sesuai kebijakan perusahaan (UU PDP).',
  is_active boolean NOT NULL DEFAULT true,
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_geofence_policies_tenant_active
  ON public.geofence_policies (tenant_id, is_active, branch_id);

-- 5. Employee ↔ Work Location Assignments (supports multi-site / multi-branch staff)
CREATE TABLE IF NOT EXISTS public.employee_work_locations (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE CASCADE,
  work_location_id uuid NOT NULL REFERENCES public.work_locations(id) ON DELETE RESTRICT,
  is_primary boolean NOT NULL DEFAULT false,
  effective_from date NOT NULL DEFAULT current_date,
  effective_until date NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  CHECK (effective_until IS NULL OR effective_until >= effective_from),
  UNIQUE (tenant_id, employee_id, work_location_id)
);

CREATE INDEX IF NOT EXISTS idx_emp_work_locations_lookup
  ON public.employee_work_locations (tenant_id, employee_id, is_active);

-- 6. Immutable Attendance Location Events Ledger (server-recomputed evidence & risk score)
CREATE TABLE IF NOT EXISTS public.attendance_location_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  work_location_id uuid NULL REFERENCES public.work_locations(id) ON DELETE SET NULL,
  event_type text NOT NULL CHECK (event_type IN ('CHECK_IN', 'CHECK_OUT', 'EVALUATION')),
  latitude numeric(9,6) NULL CHECK (latitude IS NULL OR (latitude BETWEEN -90 AND 90)),
  longitude numeric(9,6) NULL CHECK (longitude IS NULL OR (longitude BETWEEN -180 AND 180)),
  accuracy_meters numeric(8,2) NULL CHECK (accuracy_meters IS NULL OR accuracy_meters >= 0),
  distance_meters numeric(10,2) NULL CHECK (distance_meters IS NULL OR distance_meters >= 0),
  configured_radius_meters integer NULL,
  location_provider text NULL,
  client_mock_indicator boolean NOT NULL DEFAULT false,
  location_age_seconds integer NULL,
  decision text NOT NULL
    CHECK (decision IN (
      'INSIDE_GEOFENCE', 'OUTSIDE_GEOFENCE', 'LOCATION_INACCURATE',
      'LOCATION_UNAVAILABLE', 'LOCATION_NOT_ALLOWED', 'LOCATION_REQUIRES_REVIEW'
    )),
  decision_reason text NOT NULL DEFAULT '',
  spoofing_risk_score integer NOT NULL DEFAULT 0 CHECK (spoofing_risk_score BETWEEN 0 AND 100),
  risk_signals jsonb NOT NULL DEFAULT '[]'::jsonb,
  review_status text NOT NULL DEFAULT 'NOT_REQUIRED'
    CHECK (review_status IN ('NOT_REQUIRED', 'PENDING_REVIEW', 'APPROVED', 'REJECTED')),
  reviewed_by uuid NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NULL,
  review_note text NULL,
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta',
  server_recorded_at timestamptz NOT NULL DEFAULT now(),
  actor_user_id uuid NULL REFERENCES auth.users(id)
);

-- Ensure review audit columns exist on databases created before this revision
ALTER TABLE IF EXISTS public.attendance_location_events
  ADD COLUMN IF NOT EXISTS reviewed_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS reviewed_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS review_note text NULL;

CREATE INDEX IF NOT EXISTS idx_att_location_events_emp_time
  ON public.attendance_location_events (tenant_id, employee_id, server_recorded_at DESC);

CREATE INDEX IF NOT EXISTS idx_att_location_events_record
  ON public.attendance_location_events (tenant_id, attendance_record_id);

-- 7. Enable RLS & Enforce Zero-Trust Tenant Isolation (ZERO TO anon)
ALTER TABLE public.work_locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.geofence_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_work_locations ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_location_events ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS work_locations_tenant_read ON public.work_locations;
CREATE POLICY work_locations_tenant_read ON public.work_locations
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = work_locations.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS work_locations_no_direct_write ON public.work_locations;
CREATE POLICY work_locations_no_direct_write ON public.work_locations
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS geofence_policies_tenant_read ON public.geofence_policies;
CREATE POLICY geofence_policies_tenant_read ON public.geofence_policies
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = geofence_policies.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS geofence_policies_no_direct_write ON public.geofence_policies;
CREATE POLICY geofence_policies_no_direct_write ON public.geofence_policies
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS emp_work_locations_read ON public.employee_work_locations;
CREATE POLICY emp_work_locations_read ON public.employee_work_locations
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = employee_work_locations.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = employee_work_locations.employee_id
          OR public.rpc_check_tenant_permission_v2(employee_work_locations.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(employee_work_locations.tenant_id, 'attendance.read.team', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS emp_work_locations_no_direct_write ON public.employee_work_locations;
CREATE POLICY emp_work_locations_no_direct_write ON public.employee_work_locations
  FOR INSERT TO authenticated
  WITH CHECK (false);

-- Privacy: raw GPS coordinates only visible to self or explicitly permitted HR/admin reviewers
DROP POLICY IF EXISTS att_location_events_restricted_read ON public.attendance_location_events;
CREATE POLICY att_location_events_restricted_read ON public.attendance_location_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_location_events.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = attendance_location_events.employee_id
          OR public.rpc_check_tenant_permission_v2(attendance_location_events.tenant_id, 'attendance.location.view_sensitive', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(attendance_location_events.tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
        )
    )
  );

DROP POLICY IF EXISTS att_location_events_no_direct_write ON public.attendance_location_events;
CREATE POLICY att_location_events_no_direct_write ON public.attendance_location_events
  FOR INSERT TO authenticated
  WITH CHECK (false);

-- 8. Workplace Management RPCs (strict permission + tenant/branch isolation)
CREATE OR REPLACE FUNCTION public.rpc_list_work_locations(
  p_tenant_id uuid,
  p_include_inactive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_can_manage boolean := false;
  v_rows jsonb;
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM public.memberships m
    WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
      AND (m.expires_at IS NULL OR m.expires_at > now())
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  SELECT COALESCE(jsonb_agg(to_jsonb(w) ORDER BY w.is_active DESC, w.name ASC), '[]'::jsonb)
  INTO v_rows
  FROM public.work_locations w
  WHERE w.tenant_id = p_tenant_id
    AND (w.is_active = true OR (p_include_inactive AND v_can_manage));

  RETURN jsonb_build_object('locations', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_work_locations(uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_work_locations(uuid, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_upsert_work_location(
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
  p_effective_date date DEFAULT NULL,
  p_is_active boolean DEFAULT true,
  p_code text DEFAULT NULL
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
    RAISE EXCEPTION 'Latitude tidak valid (harus antara -90 dan 90).';
  END IF;
  IF p_longitude IS NULL OR p_longitude < -180 OR p_longitude > 180 THEN
    RAISE EXCEPTION 'Longitude tidak valid (harus antara -180 dan 180).';
  END IF;
  IF p_geofence_radius_meters < 20 OR p_geofence_radius_meters > 5000 THEN
    RAISE EXCEPTION 'Radius geofence harus antara 20 dan 5000 meter.';
  END IF;
  IF p_max_accuracy_meters < 5 OR p_max_accuracy_meters > 500 THEN
    RAISE EXCEPTION 'Batas akurasi GPS harus antara 5 dan 500 meter.';
  END IF;
  IF p_timezone_id NOT IN ('Asia/Jakarta', 'Asia/Makassar', 'Asia/Jayapura') THEN
    RAISE EXCEPTION 'Zona waktu harus Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura.';
  END IF;
  IF p_branch_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.branches b WHERE b.id = p_branch_id AND b.tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Cabang tidak ditemukan dalam tenant aktif.';
  END IF;

  IF p_location_id IS NULL THEN
    INSERT INTO public.work_locations (
      tenant_id, branch_id, code, name, location_type, address, description,
      latitude, longitude, geofence_radius_meters, max_accuracy_meters, timezone_id,
      effective_date, is_active, created_by, updated_by, updated_at
    ) VALUES (
      p_tenant_id, p_branch_id, NULLIF(trim(COALESCE(p_code, '')), ''), trim(p_name),
      CASE WHEN p_location_type IN ('HEAD_OFFICE', 'FACTORY', 'BRANCH', 'WAREHOUSE', 'FIELD_SITE', 'OTHER') THEN p_location_type ELSE 'BRANCH' END,
      COALESCE(trim(p_address), ''), p_description,
      round(p_latitude::numeric, 6), round(p_longitude::numeric, 6),
      p_geofence_radius_meters, p_max_accuracy_meters, p_timezone_id,
      COALESCE(p_effective_date, current_date), COALESCE(p_is_active, true), v_uid, v_uid, now()
    ) RETURNING * INTO v_row;
  ELSE
    UPDATE public.work_locations SET
      branch_id = p_branch_id,
      code = NULLIF(trim(COALESCE(p_code, '')), ''),
      name = trim(p_name),
      location_type = CASE WHEN p_location_type IN ('HEAD_OFFICE', 'FACTORY', 'BRANCH', 'WAREHOUSE', 'FIELD_SITE', 'OTHER') THEN p_location_type ELSE location_type END,
      address = COALESCE(trim(p_address), ''),
      description = p_description,
      latitude = round(p_latitude::numeric, 6),
      longitude = round(p_longitude::numeric, 6),
      geofence_radius_meters = p_geofence_radius_meters,
      max_accuracy_meters = p_max_accuracy_meters,
      timezone_id = p_timezone_id,
      effective_date = COALESCE(p_effective_date, effective_date),
      is_active = COALESCE(p_is_active, is_active),
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_location_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;

    IF NOT FOUND THEN
      RAISE EXCEPTION 'Lokasi kerja tidak ditemukan atau milik tenant lain.';
    END IF;
  END IF;

  RETURN jsonb_build_object('location', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_work_location(uuid, uuid, uuid, text, text, text, text, double precision, double precision, integer, integer, text, date, boolean, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_work_location(uuid, uuid, uuid, text, text, text, text, double precision, double precision, integer, integer, text, date, boolean, text) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_assign_employee_work_location(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_work_location_id uuid,
  p_is_primary boolean DEFAULT false,
  p_is_active boolean DEFAULT true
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
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan lokasi kerja diperlukan.';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM public.employees e WHERE e.id = p_employee_id AND e.tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.work_locations w WHERE w.id = p_work_location_id AND w.tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Lokasi kerja tidak ditemukan pada tenant ini.';
  END IF;

  IF p_is_primary THEN
    UPDATE public.employee_work_locations
    SET is_primary = false
    WHERE tenant_id = p_tenant_id AND employee_id = p_employee_id;
  END IF;

  INSERT INTO public.employee_work_locations (
    tenant_id, employee_id, work_location_id, is_primary, is_active, created_by
  ) VALUES (
    p_tenant_id, p_employee_id, p_work_location_id, COALESCE(p_is_primary, false), COALESCE(p_is_active, true), v_uid
  )
  ON CONFLICT (tenant_id, employee_id, work_location_id) DO UPDATE SET
    is_primary = EXCLUDED.is_primary,
    is_active = EXCLUDED.is_active
  RETURNING * INTO v_row;

  RETURN jsonb_build_object('assignment', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_assign_employee_work_location(uuid, uuid, uuid, boolean, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_assign_employee_work_location(uuid, uuid, uuid, boolean, boolean) TO authenticated;

-- 9. Server-Authoritative Geofence Evaluation + Spoofing Risk Scoring RPC
-- Intentionally does NOT accept any client-claimed is_inside_geofence flag.
CREATE OR REPLACE FUNCTION public.rpc_evaluate_attendance_location(
  p_tenant_id uuid,
  p_event_type text DEFAULT 'EVALUATION',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_age_seconds integer DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_membership record;
  v_employee record;
  v_policy record;
  v_best record;
  v_prev_event record;
  v_decision text := 'LOCATION_UNAVAILABLE';
  v_reason text := '';
  v_risk integer := 0;
  v_signals jsonb := '[]'::jsonb;
  v_has_allowed boolean := false;
  v_max_accuracy integer := 50;
  v_max_age integer := 120;
  v_speed_kmh double precision := 0;
  v_jump_meters double precision := 0;
  v_elapsed_sec double precision := 0;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk evaluasi lokasi.';
  END IF;

  SELECT e.* INTO v_employee
  FROM public.employees e
  WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id
  LIMIT 1;

  SELECT p.* INTO v_policy
  FROM public.geofence_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
    AND (p.branch_id IS NULL OR p.branch_id = v_employee.branch_id)
  ORDER BY (p.branch_id = v_employee.branch_id) DESC NULLS LAST, p.updated_at DESC
  LIMIT 1;

  v_max_accuracy := COALESCE(v_policy.max_accuracy_meters, 50);
  v_max_age := COALESCE(v_policy.max_location_age_seconds, 120);

  -- Evaluate Spoofing Risk Signals (non-accusatory scoring 0..100)
  IF COALESCE(p_client_mock_indicator, false) THEN
    v_risk := v_risk + 50;
    v_signals := v_signals || jsonb_build_array('MOCK_LOCATION_FLAG');
  END IF;

  IF p_latitude IS NOT NULL AND p_longitude IS NOT NULL THEN
    IF p_latitude < -90 OR p_latitude > 90 OR p_longitude < -180 OR p_longitude > 180 THEN
      RETURN jsonb_build_object(
        'decision', 'LOCATION_UNAVAILABLE',
        'accepted', false,
        'reason', 'Koordinat GPS di luar rentang geografis valid.',
        'spoofing_risk_score', 100,
        'risk_signals', jsonb_build_array('INVALID_COORDINATE_RANGE')
      );
    END IF;

    IF p_accuracy_meters IS NOT NULL AND p_accuracy_meters = 0 THEN
      v_risk := v_risk + 15;
      v_signals := v_signals || jsonb_build_array('ZERO_REPORTED_ACCURACY');
    END IF;

    SELECT ev.* INTO v_prev_event
    FROM public.attendance_location_events ev
    WHERE ev.tenant_id = p_tenant_id
      AND ev.employee_id = v_membership.employee_id
      AND ev.latitude IS NOT NULL
      AND ev.longitude IS NOT NULL
      AND ev.server_recorded_at >= (v_now - interval '24 hours')
    ORDER BY ev.server_recorded_at DESC
    LIMIT 1;

    IF FOUND THEN
      v_jump_meters := public.fn_haversine_distance_meters(
        v_prev_event.latitude::double precision,
        v_prev_event.longitude::double precision,
        p_latitude,
        p_longitude
      );
      v_elapsed_sec := GREATEST(1.0, EXTRACT(EPOCH FROM (v_now - v_prev_event.server_recorded_at)));
      v_speed_kmh := (v_jump_meters / 1000.0) / (v_elapsed_sec / 3600.0);

      IF v_jump_meters > 500 AND v_speed_kmh > COALESCE(v_policy.max_travel_speed_kmh, 180) THEN
        v_risk := v_risk + 40;
        v_signals := v_signals || jsonb_build_array('IMPOSSIBLE_MOVEMENT_SPEED');
      ELSIF v_jump_meters > 25000 AND v_elapsed_sec < 1800 THEN
        v_risk := v_risk + 25;
        v_signals := v_signals || jsonb_build_array('ABNORMAL_DISTANCE_JUMP');
      END IF;

      IF abs(v_prev_event.latitude::double precision - p_latitude) < 0.000001
         AND abs(v_prev_event.longitude::double precision - p_longitude) < 0.000001
         AND v_elapsed_sec > 300 THEN
        v_risk := v_risk + 15;
        v_signals := v_signals || jsonb_build_array('IDENTICAL_REPEATED_COORDINATES');
      END IF;
    END IF;
  END IF;
  v_risk := LEAST(100, v_risk);

  -- Check GPS availability, clock-skew, & freshness
  IF p_latitude IS NULL OR p_longitude IS NULL THEN
    v_decision := CASE WHEN COALESCE(v_policy.unavailable_gps_action, 'REJECT') = 'FLAG_FOR_REVIEW'
      THEN 'LOCATION_REQUIRES_REVIEW' ELSE 'LOCATION_UNAVAILABLE' END;
    v_reason := 'Koordinat GPS tidak tersedia pada perangkat.';
  ELSIF p_location_age_seconds IS NOT NULL AND (p_location_age_seconds > v_max_age OR p_location_age_seconds < -30) THEN
    v_decision := 'LOCATION_UNAVAILABLE';
    v_reason := CASE
      WHEN p_location_age_seconds < -30 THEN format('Timestamp lokasi tidak wajar (selisih %ss di masa depan).', abs(p_location_age_seconds))
      ELSE format('Data lokasi kedaluwarsa (%ss, maks %ss).', p_location_age_seconds, v_max_age)
    END;
  ELSE
    -- Find closest ALLOWED active work location for this employee strictly within caller tenant
    SELECT
      w.id, w.name, w.geofence_radius_meters, w.max_accuracy_meters, w.timezone_id,
      public.fn_haversine_distance_meters(p_latitude, p_longitude, w.latitude::double precision, w.longitude::double precision) AS dist_m
    INTO v_best
    FROM public.work_locations w
    WHERE w.tenant_id = p_tenant_id
      AND w.is_active = true
      AND (
        EXISTS (
          SELECT 1 FROM public.employee_work_locations ewl
          WHERE ewl.tenant_id = p_tenant_id
            AND ewl.employee_id = v_membership.employee_id
            AND ewl.work_location_id = w.id
            AND ewl.is_active = true
            AND ewl.effective_from <= current_date
            AND (ewl.effective_until IS NULL OR ewl.effective_until >= current_date)
        )
        OR (
          COALESCE(v_policy.allow_branch_fallback, true) = true
          AND v_employee.branch_id IS NOT NULL
          AND w.branch_id = v_employee.branch_id
          AND NOT EXISTS (
            SELECT 1 FROM public.employee_work_locations ewl2
            WHERE ewl2.tenant_id = p_tenant_id AND ewl2.employee_id = v_membership.employee_id AND ewl2.is_active = true
          )
        )
        OR COALESCE(v_policy.restrict_to_assigned_locations, true) = false
      )
    ORDER BY dist_m ASC
    LIMIT 1;

    v_has_allowed := FOUND;

    IF NOT v_has_allowed THEN
      v_decision := 'LOCATION_NOT_ALLOWED';
      v_reason := 'Tidak ada lokasi kerja aktif yang ditetapkan untuk akun Anda.';
    ELSIF p_accuracy_meters IS NULL OR p_accuracy_meters < 0 OR p_accuracy_meters > LEAST(v_max_accuracy, v_best.max_accuracy_meters) THEN
      v_decision := CASE WHEN COALESCE(v_policy.inaccurate_gps_action, 'REJECT') = 'FLAG_FOR_REVIEW'
        THEN 'LOCATION_REQUIRES_REVIEW' ELSE 'LOCATION_INACCURATE' END;
      v_reason := CASE
        WHEN p_accuracy_meters < 0 THEN format('Nilai akurasi GPS tidak valid (%sm).', round(p_accuracy_meters))
        ELSE format('Akurasi GPS rendah (±%sm, maks %sm).', COALESCE(round(p_accuracy_meters), 0), LEAST(v_max_accuracy, v_best.max_accuracy_meters))
      END;
    ELSIF v_best.dist_m > v_best.geofence_radius_meters THEN
      v_decision := CASE WHEN COALESCE(v_policy.outside_geofence_action, 'REJECT') = 'FLAG_FOR_REVIEW'
        THEN 'LOCATION_REQUIRES_REVIEW'
        WHEN COALESCE(v_policy.outside_geofence_action, 'REJECT') = 'ALLOW'
        THEN 'INSIDE_GEOFENCE'
        ELSE 'OUTSIDE_GEOFENCE' END;
      v_reason := format('Di luar radius %s (%sm dari batas %sm).', v_best.name, round(v_best.dist_m), v_best.geofence_radius_meters);
    ELSIF v_risk >= COALESCE(v_policy.spoofing_review_threshold, 40) THEN
      v_decision := 'LOCATION_REQUIRES_REVIEW';
      v_reason := format('Lokasi memerlukan tinjauan tambahan (skor risiko %s/100).', v_risk);
    ELSE
      v_decision := 'INSIDE_GEOFENCE';
      v_reason := format('Dalam radius %s (%sm, akurasi ±%sm).', v_best.name, round(v_best.dist_m), round(p_accuracy_meters));
    END IF;
  END IF;

  RETURN jsonb_build_object(
    'decision', v_decision,
    'accepted', v_decision IN ('INSIDE_GEOFENCE', 'LOCATION_REQUIRES_REVIEW'),
    'requires_review', v_decision = 'LOCATION_REQUIRES_REVIEW',
    'reason', v_reason,
    'work_location_id', CASE WHEN v_has_allowed THEN v_best.id ELSE NULL END,
    'work_location_name', CASE WHEN v_has_allowed THEN v_best.name ELSE NULL END,
    'distance_meters', CASE WHEN v_has_allowed THEN round(v_best.dist_m)::integer ELSE NULL END,
    'configured_radius_meters', CASE WHEN v_has_allowed THEN v_best.geofence_radius_meters ELSE NULL END,
    'timezone_id', CASE WHEN v_has_allowed THEN v_best.timezone_id ELSE 'Asia/Jakarta' END,
    'spoofing_risk_score', v_risk,
    'risk_signals', v_signals,
    'server_recorded_at', v_now
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_evaluate_attendance_location(uuid, text, double precision, double precision, double precision, text, boolean, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_evaluate_attendance_location(uuid, text, double precision, double precision, double precision, text, boolean, integer) TO authenticated;

-- 10. Atomic Check-In / Check-Out with Server-Verified Geofence & Location Event Ledger
CREATE OR REPLACE FUNCTION public.rpc_check_in_with_location(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_age_seconds integer DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_employee record;
  v_policy record;
  v_existing_evt record;
  v_existing_rec record;
  v_eval jsonb;
  v_decision text;
  v_check_in jsonb;
  v_record_id uuid;
  v_loc_event_id uuid;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-in.';
  END IF;

  -- Idempotency replay guard BEFORE evaluating/inserting location event (prevents duplicate ledger rows)
  SELECT ev.* INTO v_existing_evt
  FROM public.attendance_events ev
  WHERE ev.tenant_id = p_tenant_id
    AND ev.idempotency_key = p_idempotency_key
    AND ev.employee_id = v_membership.employee_id
  LIMIT 1;

  IF FOUND THEN
    SELECT ar.* INTO v_existing_rec
    FROM public.attendance_records ar
    WHERE ar.id = v_existing_evt.attendance_record_id AND ar.tenant_id = p_tenant_id;
    RETURN jsonb_build_object(
      'check_in', jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_existing_rec)),
      'idempotent_replay', true,
      'location_evaluation', jsonb_build_object('decision', 'INSIDE_GEOFENCE', 'accepted', true, 'reason', 'Replay idempoten check-in sebelumnya.'),
      'location_event_id', NULL
    );
  END IF;

  SELECT e.* INTO v_employee
  FROM public.employees e
  WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id
  LIMIT 1;

  SELECT p.* INTO v_policy
  FROM public.geofence_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
    AND (p.branch_id IS NULL OR p.branch_id = v_employee.branch_id)
  ORDER BY (p.branch_id = v_employee.branch_id) DESC NULLS LAST, p.updated_at DESC
  LIMIT 1;

  IF COALESCE(v_policy.require_gps_for_check_in, true) = true THEN
    v_eval := public.rpc_evaluate_attendance_location(
      p_tenant_id, 'CHECK_IN', p_latitude, p_longitude, p_accuracy_meters,
      p_provider, p_client_mock_indicator, p_location_age_seconds
    );
  ELSE
    v_eval := jsonb_build_object(
      'decision', 'INSIDE_GEOFENCE',
      'accepted', true,
      'requires_review', false,
      'reason', 'Validasi GPS check-in tidak diwajibkan kebijakan.',
      'spoofing_risk_score', 0,
      'risk_signals', '[]'::jsonb,
      'timezone_id', 'Asia/Jakarta',
      'server_recorded_at', now()
    );
  END IF;
  v_decision := v_eval->>'decision';

  IF NOT COALESCE((v_eval->>'accepted')::boolean, false) THEN
    INSERT INTO public.attendance_location_events (
      tenant_id, employee_id, work_location_id, event_type,
      latitude, longitude, accuracy_meters, distance_meters, configured_radius_meters,
      location_provider, client_mock_indicator, location_age_seconds,
      decision, decision_reason, spoofing_risk_score, risk_signals, review_status, timezone_id, actor_user_id
    ) VALUES (
      p_tenant_id, v_membership.employee_id,
      NULLIF(v_eval->>'work_location_id', '')::uuid, 'CHECK_IN',
      CASE WHEN p_latitude BETWEEN -90 AND 90 THEN round(p_latitude::numeric, 6) ELSE NULL END,
      CASE WHEN p_longitude BETWEEN -180 AND 180 THEN round(p_longitude::numeric, 6) ELSE NULL END,
      CASE WHEN p_accuracy_meters >= 0 THEN round(p_accuracy_meters::numeric, 2) ELSE NULL END,
      NULLIF(v_eval->>'distance_meters', '')::numeric,
      NULLIF(v_eval->>'configured_radius_meters', '')::integer,
      p_provider, COALESCE(p_client_mock_indicator, false), p_location_age_seconds,
      v_decision, COALESCE(v_eval->>'reason', ''),
      COALESCE((v_eval->>'spoofing_risk_score')::integer, 0),
      COALESCE(v_eval->'risk_signals', '[]'::jsonb),
      'REJECTED', COALESCE(v_eval->>'timezone_id', 'Asia/Jakarta'), v_uid
    );
    RAISE EXCEPTION '%', COALESCE(v_eval->>'reason', 'Check-in ditolak oleh validasi geofence.');
  END IF;

  v_check_in := public.rpc_check_in(
    p_tenant_id, p_idempotency_key, p_source_surface,
    COALESCE(v_eval->>'work_location_name', '')
  );
  v_record_id := NULLIF((v_check_in->'record'->>'id'), '')::uuid;

  INSERT INTO public.attendance_location_events (
    tenant_id, attendance_record_id, employee_id, work_location_id, event_type,
    latitude, longitude, accuracy_meters, distance_meters, configured_radius_meters,
    location_provider, client_mock_indicator, location_age_seconds,
    decision, decision_reason, spoofing_risk_score, risk_signals, review_status, timezone_id, actor_user_id
  ) VALUES (
    p_tenant_id, v_record_id, v_membership.employee_id,
    NULLIF(v_eval->>'work_location_id', '')::uuid, 'CHECK_IN',
    CASE WHEN p_latitude BETWEEN -90 AND 90 THEN round(p_latitude::numeric, 6) ELSE NULL END,
    CASE WHEN p_longitude BETWEEN -180 AND 180 THEN round(p_longitude::numeric, 6) ELSE NULL END,
    CASE WHEN p_accuracy_meters >= 0 THEN round(p_accuracy_meters::numeric, 2) ELSE NULL END,
    NULLIF(v_eval->>'distance_meters', '')::numeric,
    NULLIF(v_eval->>'configured_radius_meters', '')::integer,
    p_provider, COALESCE(p_client_mock_indicator, false), p_location_age_seconds,
    v_decision, COALESCE(v_eval->>'reason', ''),
    COALESCE((v_eval->>'spoofing_risk_score')::integer, 0),
    COALESCE(v_eval->'risk_signals', '[]'::jsonb),
    CASE WHEN v_decision = 'LOCATION_REQUIRES_REVIEW' THEN 'PENDING_REVIEW' ELSE 'NOT_REQUIRED' END,
    COALESCE(v_eval->>'timezone_id', 'Asia/Jakarta'), v_uid
  ) RETURNING id INTO v_loc_event_id;

  RETURN jsonb_build_object(
    'check_in', v_check_in,
    'idempotent_replay', false,
    'location_evaluation', v_eval,
    'location_event_id', v_loc_event_id
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_in_with_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_in_with_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_check_out_with_location(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_age_seconds integer DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_employee record;
  v_existing_evt record;
  v_existing_rec record;
  v_check_in_loc_id uuid;
  v_policy record;
  v_eval jsonb := jsonb_build_object('decision', 'INSIDE_GEOFENCE', 'accepted', true, 'reason', 'Validasi GPS check-out tidak diwajibkan kebijakan.');
  v_check_out jsonb;
  v_record_id uuid;
BEGIN
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;

  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND OR v_membership.employee_id IS NULL THEN
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-out.';
  END IF;

  -- Idempotency replay guard BEFORE evaluating/inserting location event
  SELECT ev.* INTO v_existing_evt
  FROM public.attendance_events ev
  WHERE ev.tenant_id = p_tenant_id
    AND ev.idempotency_key = p_idempotency_key
    AND ev.employee_id = v_membership.employee_id
  LIMIT 1;

  IF FOUND THEN
    SELECT ar.* INTO v_existing_rec
    FROM public.attendance_records ar
    WHERE ar.id = v_existing_evt.attendance_record_id AND ar.tenant_id = p_tenant_id;
    RETURN jsonb_build_object(
      'check_out', jsonb_build_object('idempotent_replay', true, 'record', to_jsonb(v_existing_rec)),
      'idempotent_replay', true,
      'location_evaluation', jsonb_build_object('decision', 'INSIDE_GEOFENCE', 'accepted', true, 'reason', 'Replay idempoten check-out sebelumnya.')
    );
  END IF;

  SELECT e.* INTO v_employee
  FROM public.employees e
  WHERE e.id = v_membership.employee_id AND e.tenant_id = p_tenant_id
  LIMIT 1;

  SELECT p.* INTO v_policy
  FROM public.geofence_policies p
  WHERE p.tenant_id = p_tenant_id AND p.is_active = true
    AND (p.branch_id IS NULL OR p.branch_id = v_employee.branch_id)
  ORDER BY (p.branch_id = v_employee.branch_id) DESC NULLS LAST, p.updated_at DESC
  LIMIT 1;

  IF COALESCE(v_policy.require_gps_for_check_out, false) = true THEN
    v_eval := public.rpc_evaluate_attendance_location(
      p_tenant_id, 'CHECK_OUT', p_latitude, p_longitude, p_accuracy_meters,
      p_provider, p_client_mock_indicator, p_location_age_seconds
    );
    IF NOT COALESCE((v_eval->>'accepted')::boolean, false) THEN
      RAISE EXCEPTION '%', COALESCE(v_eval->>'reason', 'Check-out ditolak oleh kebijakan geofence.');
    END IF;
    IF COALESCE(v_policy.require_same_location_on_check_out, false) = true THEN
      SELECT ev.work_location_id INTO v_check_in_loc_id
      FROM public.attendance_location_events ev
      JOIN public.attendance_records ar ON ar.id = ev.attendance_record_id
      WHERE ev.tenant_id = p_tenant_id
        AND ev.employee_id = v_membership.employee_id
        AND ev.event_type = 'CHECK_IN'
        AND ar.is_active_session = true
      ORDER BY ev.server_recorded_at DESC
      LIMIT 1;
      IF v_check_in_loc_id IS NOT NULL
         AND NULLIF(v_eval->>'work_location_id', '')::uuid IS DISTINCT FROM v_check_in_loc_id THEN
        RAISE EXCEPTION 'Kebijakan perusahaan mewajibkan check-out di lokasi kerja yang sama dengan check-in.';
      END IF;
    END IF;
  END IF;

  v_check_out := public.rpc_check_out(p_tenant_id, p_idempotency_key, p_source_surface);
  v_record_id := NULLIF((v_check_out->'record'->>'id'), '')::uuid;

  IF p_latitude IS NOT NULL AND p_longitude IS NOT NULL THEN
    INSERT INTO public.attendance_location_events (
      tenant_id, attendance_record_id, employee_id, work_location_id, event_type,
      latitude, longitude, accuracy_meters, distance_meters, configured_radius_meters,
      location_provider, client_mock_indicator, location_age_seconds,
      decision, decision_reason, spoofing_risk_score, risk_signals, review_status, timezone_id, actor_user_id
    ) VALUES (
      p_tenant_id, v_record_id, v_membership.employee_id,
      NULLIF(v_eval->>'work_location_id', '')::uuid, 'CHECK_OUT',
      CASE WHEN p_latitude BETWEEN -90 AND 90 THEN round(p_latitude::numeric, 6) ELSE NULL END,
      CASE WHEN p_longitude BETWEEN -180 AND 180 THEN round(p_longitude::numeric, 6) ELSE NULL END,
      CASE WHEN p_accuracy_meters >= 0 THEN round(p_accuracy_meters::numeric, 2) ELSE NULL END,
      NULLIF(v_eval->>'distance_meters', '')::numeric,
      NULLIF(v_eval->>'configured_radius_meters', '')::integer,
      p_provider, COALESCE(p_client_mock_indicator, false), p_location_age_seconds,
      COALESCE(v_eval->>'decision', 'INSIDE_GEOFENCE'), COALESCE(v_eval->>'reason', ''),
      COALESCE((v_eval->>'spoofing_risk_score')::integer, 0),
      COALESCE(v_eval->'risk_signals', '[]'::jsonb),
      CASE WHEN COALESCE(v_eval->>'decision', '') = 'LOCATION_REQUIRES_REVIEW' THEN 'PENDING_REVIEW' ELSE 'NOT_REQUIRED' END,
      COALESCE(v_eval->>'timezone_id', 'Asia/Jakarta'), v_uid
    );
  END IF;

  RETURN jsonb_build_object(
    'check_out', v_check_out,
    'idempotent_replay', false,
    'location_evaluation', v_eval
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_out_with_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_out_with_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer) TO authenticated;

-- 11. Activation, Policy Management, Privacy-Gated Event Listing & Review RPCs
CREATE OR REPLACE FUNCTION public.rpc_set_work_location_active(
  p_tenant_id uuid,
  p_location_id uuid,
  p_is_active boolean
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
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan lokasi kerja diperlukan.';
  END IF;

  UPDATE public.work_locations SET
    is_active = COALESCE(p_is_active, is_active),
    updated_by = v_uid,
    updated_at = now()
  WHERE id = p_location_id AND tenant_id = p_tenant_id
  RETURNING * INTO v_row;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Lokasi kerja tidak ditemukan atau milik tenant lain.';
  END IF;

  RETURN jsonb_build_object('location', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_set_work_location_active(uuid, uuid, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_set_work_location_active(uuid, uuid, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_upsert_geofence_policy(
  p_tenant_id uuid,
  p_policy_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_policy_name text DEFAULT 'Kebijakan Geofence Standar',
  p_require_gps_for_check_in boolean DEFAULT true,
  p_require_gps_for_check_out boolean DEFAULT false,
  p_require_same_location_on_check_out boolean DEFAULT false,
  p_restrict_to_assigned_locations boolean DEFAULT true,
  p_allow_branch_fallback boolean DEFAULT true,
  p_max_accuracy_meters integer DEFAULT 50,
  p_max_location_age_seconds integer DEFAULT 120,
  p_outside_geofence_action text DEFAULT 'REJECT',
  p_inaccurate_gps_action text DEFAULT 'REJECT',
  p_unavailable_gps_action text DEFAULT 'REJECT',
  p_spoofing_review_threshold integer DEFAULT 40,
  p_max_travel_speed_kmh integer DEFAULT 180,
  p_retention_days integer DEFAULT 180,
  p_is_active boolean DEFAULT true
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
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin kebijakan geofence diperlukan.';
  END IF;

  IF p_branch_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.branches b WHERE b.id = p_branch_id AND b.tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Cabang tidak ditemukan dalam tenant aktif.';
  END IF;

  IF p_max_accuracy_meters < 5 OR p_max_accuracy_meters > 500 THEN
    RAISE EXCEPTION 'Batas akurasi GPS harus antara 5 dan 500 meter.';
  END IF;
  IF p_max_location_age_seconds < 15 OR p_max_location_age_seconds > 600 THEN
    RAISE EXCEPTION 'Batas usia lokasi harus antara 15 dan 600 detik.';
  END IF;
  IF p_outside_geofence_action NOT IN ('REJECT', 'FLAG_FOR_REVIEW', 'ALLOW') THEN
    RAISE EXCEPTION 'Aksi luar geofence tidak valid.';
  END IF;
  IF p_inaccurate_gps_action NOT IN ('REJECT', 'FLAG_FOR_REVIEW') THEN
    RAISE EXCEPTION 'Aksi akurasi rendah tidak valid.';
  END IF;
  IF p_unavailable_gps_action NOT IN ('REJECT', 'FLAG_FOR_REVIEW') THEN
    RAISE EXCEPTION 'Aksi GPS tidak tersedia tidak valid.';
  END IF;
  IF p_spoofing_review_threshold < 10 OR p_spoofing_review_threshold > 100 THEN
    RAISE EXCEPTION 'Ambang tinjauan spoofing harus antara 10 dan 100.';
  END IF;
  IF p_max_travel_speed_kmh < 20 OR p_max_travel_speed_kmh > 1200 THEN
    RAISE EXCEPTION 'Batas kecepatan perpindahan harus antara 20 dan 1200 km/jam.';
  END IF;
  IF p_retention_days < 30 OR p_retention_days > 1825 THEN
    RAISE EXCEPTION 'Masa retensi lokasi harus antara 30 dan 1825 hari.';
  END IF;

  IF p_policy_id IS NULL THEN
    INSERT INTO public.geofence_policies (
      tenant_id, branch_id, policy_name,
      require_gps_for_check_in, require_gps_for_check_out, require_same_location_on_check_out,
      restrict_to_assigned_locations, allow_branch_fallback,
      max_accuracy_meters, max_location_age_seconds,
      outside_geofence_action, inaccurate_gps_action, unavailable_gps_action,
      spoofing_review_threshold, max_travel_speed_kmh, retention_days,
      is_active, updated_by, updated_at
    ) VALUES (
      p_tenant_id, p_branch_id, COALESCE(NULLIF(trim(p_policy_name), ''), 'Kebijakan Geofence Standar'),
      COALESCE(p_require_gps_for_check_in, true), COALESCE(p_require_gps_for_check_out, false),
      COALESCE(p_require_same_location_on_check_out, false),
      COALESCE(p_restrict_to_assigned_locations, true), COALESCE(p_allow_branch_fallback, true),
      p_max_accuracy_meters, p_max_location_age_seconds,
      p_outside_geofence_action, p_inaccurate_gps_action, p_unavailable_gps_action,
      p_spoofing_review_threshold, p_max_travel_speed_kmh, p_retention_days,
      COALESCE(p_is_active, true), v_uid, now()
    ) RETURNING * INTO v_row;
  ELSE
    UPDATE public.geofence_policies SET
      branch_id = p_branch_id,
      policy_name = COALESCE(NULLIF(trim(p_policy_name), ''), policy_name),
      require_gps_for_check_in = COALESCE(p_require_gps_for_check_in, require_gps_for_check_in),
      require_gps_for_check_out = COALESCE(p_require_gps_for_check_out, require_gps_for_check_out),
      require_same_location_on_check_out = COALESCE(p_require_same_location_on_check_out, require_same_location_on_check_out),
      restrict_to_assigned_locations = COALESCE(p_restrict_to_assigned_locations, restrict_to_assigned_locations),
      allow_branch_fallback = COALESCE(p_allow_branch_fallback, allow_branch_fallback),
      max_accuracy_meters = p_max_accuracy_meters,
      max_location_age_seconds = p_max_location_age_seconds,
      outside_geofence_action = p_outside_geofence_action,
      inaccurate_gps_action = p_inaccurate_gps_action,
      unavailable_gps_action = p_unavailable_gps_action,
      spoofing_review_threshold = p_spoofing_review_threshold,
      max_travel_speed_kmh = p_max_travel_speed_kmh,
      retention_days = p_retention_days,
      is_active = COALESCE(p_is_active, is_active),
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_policy_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;

    IF NOT FOUND THEN
      RAISE EXCEPTION 'Kebijakan geofence tidak ditemukan atau milik tenant lain.';
    END IF;
  END IF;

  RETURN jsonb_build_object('policy', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_geofence_policy(uuid, uuid, uuid, text, boolean, boolean, boolean, boolean, boolean, integer, integer, text, text, text, integer, integer, integer, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_geofence_policy(uuid, uuid, uuid, text, boolean, boolean, boolean, boolean, boolean, integer, integer, text, text, text, integer, integer, integer, boolean) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_list_location_events(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 50
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_can_view_all boolean := false;
  v_target_emp_id uuid;
  v_rows jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid AND m.tenant_id = p_tenant_id AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_can_view_all := public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.view_sensitive', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  v_target_emp_id := COALESCE(p_employee_id, v_membership.employee_id);
  IF NOT v_can_view_all AND (v_membership.employee_id IS NULL OR v_target_emp_id IS DISTINCT FROM v_membership.employee_id) THEN
    RAISE EXCEPTION 'Privasi lokasi: Anda tidak berwenang melihat koordinat karyawan lain.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.server_recorded_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT *
    FROM public.attendance_location_events
    WHERE tenant_id = p_tenant_id
      AND (v_target_emp_id IS NULL OR employee_id = v_target_emp_id)
    ORDER BY server_recorded_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 50), 1), 200)
  ) ev;

  RETURN jsonb_build_object('events', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_location_events(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_location_events(uuid, uuid, integer) TO authenticated;

CREATE OR REPLACE FUNCTION public.rpc_review_location_event(
  p_tenant_id uuid,
  p_event_id uuid,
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
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.location.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin peninjauan lokasi diperlukan.';
  END IF;

  IF p_review_decision NOT IN ('APPROVED', 'REJECTED') THEN
    RAISE EXCEPTION 'Keputusan tinjauan harus APPROVED atau REJECTED.';
  END IF;

  UPDATE public.attendance_location_events SET
    review_status = p_review_decision,
    reviewed_by = v_uid,
    reviewed_at = now(),
    review_note = NULLIF(trim(COALESCE(p_note, '')), '')
  WHERE id = p_event_id
    AND tenant_id = p_tenant_id
    AND review_status = 'PENDING_REVIEW'
  RETURNING * INTO v_row;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Peristiwa lokasi tidak ditemukan dalam status PENDING_REVIEW pada tenant ini.';
  END IF;

  RETURN jsonb_build_object('event', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_review_location_event(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_review_location_event(uuid, uuid, text, text) TO authenticated;
