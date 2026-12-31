-- =============================================================================
-- NexHR Migration: Phase 03D — Holiday Calendar & Workforce Availability Engine
-- Date: 2026-12-31
-- Strictly additive & idempotent extension on top of:
--   UI-01E / Phase 03A / Phase 03B (holiday_calendars, leave_requests, leave_types)
--   Phase 02D / Phase 03C (shifts, work_schedules, schedule_assignments, schedule_events)
--   Phase 01 / 01A / 01B (tenants, branches, departments, employees, memberships)
--
-- Security, Privacy & Regulatory Guarantees:
--   - ZERO hardcoded national or company holiday seed rows (HR-managed & source-verified).
--   - RLS enabled on every new table; ZERO policies granted to anon; direct client writes blocked.
--   - Every SECURITY DEFINER pins search_path = pg_catalog, public, auth, extensions, pg_temp.
--   - ZERO PUBLIC / anon EXECUTE on every RPC.
--   - Medical/sick leave details are strictly masked to 'ON_LEAVE' for unauthorized viewers.
--   - Distinguishes statutory national holidays vs cuti bersama vs regional vs company closures.
--   - REPLICA IDENTITY FULL + supabase_realtime enrollment for tenant-aware live updates.
-- =============================================================================

-- 1. Seed canonical Phase 03D permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('calendar.view.own', 'calendar', 'Lihat kalender hari libur dan ketersediaan pribadi', FALSE),
  ('calendar.view.team', 'calendar', 'Lihat ketersediaan dan kalender tim sesuai cakupan', FALSE),
  ('calendar.holiday.manage', 'calendar', 'Kelola hari libur nasional, cuti bersama, regional, dan perusahaan', TRUE),
  ('calendar.workday.manage', 'calendar', 'Kelola konfigurasi hari kerja dan istirahat mingguan tenant', TRUE),
  ('calendar.publish', 'calendar', 'Setujui dan publikasikan versi kalender perusahaan', TRUE),
  ('calendar.availability.override', 'calendar', 'Catat pengecualian ketersediaan sementara karyawan', TRUE),
  ('calendar.medical.view', 'calendar', 'Lihat kategori cuti sakit pada monitoring ketersediaan (terbatas HR)', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Additive extensions to existing public.holiday_calendars (ZERO duplicate holiday tables)
ALTER TABLE IF EXISTS public.holiday_calendars
  ADD COLUMN IF NOT EXISTS calendar_year integer NOT NULL DEFAULT EXTRACT(YEAR FROM current_date)::int,
  ADD COLUMN IF NOT EXISTS holiday_category text NOT NULL DEFAULT 'NATIONAL'
    CHECK (holiday_category IN ('NATIONAL', 'JOINT_LEAVE', 'COMPANY', 'REGIONAL', 'COMPANY_CLOSURE', 'PARTIAL_CLOSURE')),
  ADD COLUMN IF NOT EXISTS scope_type text NOT NULL DEFAULT 'NATIONAL'
    CHECK (scope_type IN ('NATIONAL', 'COMPANY', 'BRANCH', 'DEPARTMENT', 'REGIONAL', 'EMPLOYEE_GROUP')),
  ADD COLUMN IF NOT EXISTS branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  ADD COLUMN IF NOT EXISTS employee_group_code text NULL,
  ADD COLUMN IF NOT EXISTS province_code text NULL,
  ADD COLUMN IF NOT EXISTS city_name text NULL,
  ADD COLUMN IF NOT EXISTS description text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS partial_start_time time NULL,
  ADD COLUMN IF NOT EXISTS partial_end_time time NULL,
  ADD COLUMN IF NOT EXISTS source_reference text NOT NULL DEFAULT '',
  ADD COLUMN IF NOT EXISTS verified_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS verified_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS validation_status text NOT NULL DEFAULT 'NEEDS_VERIFICATION'
    CHECK (validation_status IN ('DRAFT', 'NEEDS_VERIFICATION', 'VERIFIED', 'PUBLISHED', 'ARCHIVED')),
  ADD COLUMN IF NOT EXISTS version integer NOT NULL DEFAULT 1 CHECK (version >= 1),
  ADD COLUMN IF NOT EXISTS effective_date date NULL,
  ADD COLUMN IF NOT EXISTS is_active boolean NOT NULL DEFAULT true,
  ADD COLUMN IF NOT EXISTS is_archived boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS archived_at timestamptz NULL,
  ADD COLUMN IF NOT EXISTS updated_by uuid NULL REFERENCES auth.users(id),
  ADD COLUMN IF NOT EXISTS updated_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX IF NOT EXISTS idx_holiday_calendars_lookup
  ON public.holiday_calendars (tenant_id, holiday_date, holiday_category, is_active, is_archived);

CREATE UNIQUE INDEX IF NOT EXISTS idx_holiday_calendars_dedup_active
  ON public.holiday_calendars (
    COALESCE(tenant_id, '00000000-0000-0000-0000-000000000000'::uuid),
    holiday_date,
    holiday_category,
    scope_type,
    COALESCE(branch_id, '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(department_id, '00000000-0000-0000-0000-000000000000'::uuid),
    COALESCE(province_code, ''),
    COALESCE(city_name, '')
  )
  WHERE is_archived = false;

-- 3. New Phase 03D Tables

-- 3a. Configurable Working Day Policies
CREATE TABLE IF NOT EXISTS public.working_day_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  code text NOT NULL,
  name text NOT NULL,
  workweek_type text NOT NULL CHECK (workweek_type IN ('FIVE_DAY', 'SIX_DAY', 'CUSTOM', 'FLEXIBLE')),
  scope_type text NOT NULL DEFAULT 'COMPANY'
    CHECK (scope_type IN ('COMPANY', 'BRANCH', 'DEPARTMENT', 'EMPLOYEE_GROUP')),
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  employee_group_code text NULL,
  working_days integer[] NOT NULL DEFAULT ARRAY[1,2,3,4,5],
  weekly_rest_days integer[] NOT NULL DEFAULT ARRAY[6,7],
  special_operating_dates date[] NOT NULL DEFAULT ARRAY[]::date[],
  timezone_id text NOT NULL DEFAULT 'Asia/Jakarta',
  legal_basis text NOT NULL DEFAULT 'Konfigurasi tenant (rujukan waktu kerja PP 35/2021 — perlu verifikasi HR)',
  legal_verification_status text NOT NULL DEFAULT 'NEEDS_CONFIGURATION'
    CHECK (legal_verification_status IN ('VERIFIED', 'NEEDS_CONFIGURATION')),
  version integer NOT NULL DEFAULT 1 CHECK (version >= 1),
  effective_from date NOT NULL DEFAULT current_date,
  effective_to date NULL,
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, code, version),
  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

CREATE INDEX IF NOT EXISTS idx_working_day_policies_lookup
  ON public.working_day_policies (tenant_id, is_active, scope_type, effective_from DESC);

-- 3b. Privacy-Safe Employee Availability Overrides
CREATE TABLE IF NOT EXISTS public.employee_availability_overrides (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  start_date date NOT NULL,
  end_date date NOT NULL,
  availability_status text NOT NULL CHECK (availability_status IN (
    'AVAILABLE', 'UNAVAILABLE', 'TEMPORARY_UNAVAILABILITY'
  )),
  public_label text NOT NULL DEFAULT 'Tidak Tersedia Sementara',
  internal_reason text NOT NULL DEFAULT '',
  is_sensitive boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  created_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  CHECK (end_date >= start_date)
);

CREATE INDEX IF NOT EXISTS idx_emp_avail_overrides_lookup
  ON public.employee_availability_overrides (tenant_id, employee_id, start_date, end_date)
  WHERE is_active = true;

-- 3c. Versioned Calendar Publications (Approval & Publication Workflow)
CREATE TABLE IF NOT EXISTS public.calendar_publications (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  calendar_year integer NOT NULL CHECK (calendar_year BETWEEN 2000 AND 2100),
  scope_type text NOT NULL DEFAULT 'COMPANY'
    CHECK (scope_type IN ('NATIONAL', 'COMPANY', 'BRANCH', 'DEPARTMENT', 'REGIONAL')),
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  department_id uuid NULL REFERENCES public.departments(id) ON DELETE SET NULL,
  version integer NOT NULL DEFAULT 1 CHECK (version >= 1),
  status text NOT NULL DEFAULT 'DRAFT'
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'PUBLISHED', 'ARCHIVED')),
  holiday_count integer NOT NULL DEFAULT 0 CHECK (holiday_count >= 0),
  note text NOT NULL DEFAULT '',
  requested_by uuid NULL REFERENCES auth.users(id),
  published_by uuid NULL REFERENCES auth.users(id),
  published_at timestamptz NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_calendar_publications_tenant
  ON public.calendar_publications (tenant_id, calendar_year DESC, status);

-- 3d. Immutable Calendar Audit & Realtime Event Log
CREATE TABLE IF NOT EXISTS public.calendar_events (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  event_type text NOT NULL,
  entity_type text NOT NULL,
  entity_id uuid NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  payload jsonb NOT NULL DEFAULT '{}'::jsonb,
  recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_calendar_events_tenant_time
  ON public.calendar_events (tenant_id, recorded_at DESC);

CREATE OR REPLACE FUNCTION public.fn_block_calendar_events_mutation()
RETURNS trigger
LANGUAGE plpgsql
SET search_path = pg_catalog, public, pg_temp
AS $$
BEGIN
  RAISE EXCEPTION 'calendar_events bersifat immutable dan tidak dapat diubah atau dihapus.';
END;
$$;

DROP TRIGGER IF EXISTS trg_block_calendar_events_mutation ON public.calendar_events;
CREATE TRIGGER trg_block_calendar_events_mutation
  BEFORE UPDATE OR DELETE ON public.calendar_events
  FOR EACH ROW EXECUTE FUNCTION public.fn_block_calendar_events_mutation();

-- 4. Enable RLS & Enforce Zero-Trust Isolation (ZERO TO anon)
ALTER TABLE public.holiday_calendars ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.working_day_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.employee_availability_overrides ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.calendar_publications ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.calendar_events ENABLE ROW LEVEL SECURITY;

-- Holiday calendars: published national holidays (tenant_id IS NULL) + active tenant holidays
DROP POLICY IF EXISTS hc_scoped_read ON public.holiday_calendars;
CREATE POLICY hc_scoped_read ON public.holiday_calendars
  FOR SELECT TO authenticated
  USING (
    (holiday_calendars.tenant_id IS NULL AND holiday_calendars.is_active = true AND holiday_calendars.is_archived = false AND holiday_calendars.validation_status IN ('VERIFIED', 'PUBLISHED'))
    OR EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND (holiday_calendars.tenant_id IS NULL OR m.tenant_id = holiday_calendars.tenant_id)
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          holiday_calendars.validation_status IN ('VERIFIED', 'PUBLISHED')
          OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'calendar.holiday.manage', holiday_calendars.branch_id, holiday_calendars.department_id, NULL)
          OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'calendar.publish', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(m.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS hc_no_direct_write ON public.holiday_calendars;
CREATE POLICY hc_no_direct_write ON public.holiday_calendars
  FOR INSERT TO authenticated WITH CHECK (false);

-- Working day policies
DROP POLICY IF EXISTS wdp_tenant_read ON public.working_day_policies;
CREATE POLICY wdp_tenant_read ON public.working_day_policies
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = working_day_policies.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );
DROP POLICY IF EXISTS wdp_no_direct_write ON public.working_day_policies;
CREATE POLICY wdp_no_direct_write ON public.working_day_policies
  FOR INSERT TO authenticated WITH CHECK (false);

-- Availability overrides (own OR authorized team/HR)
DROP POLICY IF EXISTS eao_scoped_read ON public.employee_availability_overrides;
CREATE POLICY eao_scoped_read ON public.employee_availability_overrides
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = employee_availability_overrides.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          m.employee_id = employee_availability_overrides.employee_id
          OR public.rpc_check_tenant_permission_v2(employee_availability_overrides.tenant_id, 'calendar.availability.override', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(employee_availability_overrides.tenant_id, 'calendar.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(employee_availability_overrides.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS eao_no_direct_write ON public.employee_availability_overrides;
CREATE POLICY eao_no_direct_write ON public.employee_availability_overrides
  FOR INSERT TO authenticated WITH CHECK (false);

-- Calendar publications
DROP POLICY IF EXISTS cpub_tenant_read ON public.calendar_publications;
CREATE POLICY cpub_tenant_read ON public.calendar_publications
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = calendar_publications.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          calendar_publications.status = 'PUBLISHED'
          OR public.rpc_check_tenant_permission_v2(calendar_publications.tenant_id, 'calendar.holiday.manage', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(calendar_publications.tenant_id, 'calendar.publish', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(calendar_publications.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS cpub_no_direct_write ON public.calendar_publications;
CREATE POLICY cpub_no_direct_write ON public.calendar_publications
  FOR INSERT TO authenticated WITH CHECK (false);

-- Calendar events
DROP POLICY IF EXISTS cevt_admin_read ON public.calendar_events;
CREATE POLICY cevt_admin_read ON public.calendar_events
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid() AND m.tenant_id = calendar_events.tenant_id
        AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          public.rpc_check_tenant_permission_v2(calendar_events.tenant_id, 'calendar.holiday.manage', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(calendar_events.tenant_id, 'calendar.view.team', NULL, NULL, NULL)
          OR public.rpc_check_tenant_permission_v2(calendar_events.tenant_id, 'tenant.manage', NULL, NULL, NULL)
        )
    )
  );
DROP POLICY IF EXISTS cevt_no_direct_write ON public.calendar_events;
CREATE POLICY cevt_no_direct_write ON public.calendar_events
  FOR INSERT TO authenticated WITH CHECK (false);

-- 5. Helper: Active membership check
CREATE OR REPLACE FUNCTION public.fn_cal_has_active_membership(p_tenant_id uuid)
RETURNS uuid
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp_id uuid;
BEGIN
  SELECT m.employee_id INTO v_emp_id
  FROM public.memberships m
  WHERE m.user_id = auth.uid()
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true AND m.lifecycle_state = 'ACTIVE' AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;
  RETURN v_emp_id;
END;
$$;

REVOKE ALL ON FUNCTION public.fn_cal_has_active_membership(uuid) FROM PUBLIC, anon;

-- 6. RPC: Upsert / Verify / Publish / Archive Holiday
CREATE OR REPLACE FUNCTION public.rpc_upsert_holiday_v2(
  p_tenant_id uuid,
  p_holiday_id uuid DEFAULT NULL,
  p_holiday_date date DEFAULT NULL,
  p_name text DEFAULT NULL,
  p_description text DEFAULT '',
  p_holiday_category text DEFAULT 'COMPANY',
  p_scope_type text DEFAULT 'COMPANY',
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_employee_group_code text DEFAULT NULL,
  p_province_code text DEFAULT NULL,
  p_city_name text DEFAULT NULL,
  p_partial_start_time time DEFAULT NULL,
  p_partial_end_time time DEFAULT NULL,
  p_source_reference text DEFAULT '',
  p_validation_status text DEFAULT 'DRAFT',
  p_archive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.holiday_calendars%ROWTYPE;
  v_is_national boolean;
  v_year integer;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.holiday.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'leave.types.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin pengelolaan kalender hari libur diperlukan.';
  END IF;

  IF p_archive THEN
    IF p_holiday_id IS NULL THEN RAISE EXCEPTION 'holiday_id wajib diisi untuk mengarsipkan.'; END IF;
    UPDATE public.holiday_calendars SET
      is_active = false, is_archived = true, validation_status = 'ARCHIVED',
      archived_at = now(), updated_by = v_uid, updated_at = now()
    WHERE id = p_holiday_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
    IF NOT FOUND THEN RAISE EXCEPTION 'Hari libur tidak ditemukan pada tenant ini.'; END IF;
    INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
    VALUES (p_tenant_id, 'HOLIDAY_ARCHIVED', 'HOLIDAY', v_row.id, v_uid, jsonb_build_object('name', v_row.name, 'date', v_row.holiday_date));
    RETURN jsonb_build_object('holiday', to_jsonb(v_row));
  END IF;

  IF p_holiday_date IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Tanggal dan nama hari libur wajib diisi.';
  END IF;
  IF p_holiday_category NOT IN ('NATIONAL', 'JOINT_LEAVE', 'COMPANY', 'REGIONAL', 'COMPANY_CLOSURE', 'PARTIAL_CLOSURE') THEN
    RAISE EXCEPTION 'Kategori hari libur tidak valid.';
  END IF;
  IF p_scope_type NOT IN ('NATIONAL', 'COMPANY', 'BRANCH', 'DEPARTMENT', 'REGIONAL', 'EMPLOYEE_GROUP') THEN
    RAISE EXCEPTION 'Cakupan hari libur tidak valid.';
  END IF;
  IF p_validation_status NOT IN ('DRAFT', 'NEEDS_VERIFICATION', 'VERIFIED', 'PUBLISHED') THEN
    RAISE EXCEPTION 'Status validasi tidak valid.';
  END IF;
  IF p_holiday_category = 'PARTIAL_CLOSURE' AND (p_partial_start_time IS NULL OR p_partial_end_time IS NULL OR p_partial_end_time <= p_partial_start_time) THEN
    RAISE EXCEPTION 'Penutupan parsial wajib memiliki rentang waktu mulai dan selesai yang valid.';
  END IF;
  IF p_validation_status IN ('VERIFIED', 'PUBLISHED') AND NULLIF(trim(COALESCE(p_source_reference, '')), '') IS NULL AND p_holiday_category IN ('NATIONAL', 'JOINT_LEAVE', 'REGIONAL') THEN
    RAISE EXCEPTION 'Hari libur nasional/cuti bersama/regional wajib menyertakan sumber referensi sebelum diverifikasi atau dipublikasikan.';
  END IF;
  IF p_branch_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.branches WHERE id = p_branch_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Cabang tidak valid pada tenant ini.';
  END IF;
  IF p_department_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM public.departments WHERE id = p_department_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Departemen tidak valid pada tenant ini.';
  END IF;

  v_is_national := (p_holiday_category IN ('NATIONAL', 'JOINT_LEAVE'));
  v_year := EXTRACT(YEAR FROM p_holiday_date)::int;

  IF p_holiday_id IS NOT NULL THEN
    UPDATE public.holiday_calendars SET
      holiday_date = p_holiday_date,
      calendar_year = v_year,
      name = trim(p_name),
      description = COALESCE(p_description, ''),
      is_national = v_is_national,
      holiday_category = p_holiday_category,
      scope_type = p_scope_type,
      branch_id = p_branch_id,
      department_id = p_department_id,
      employee_group_code = NULLIF(trim(COALESCE(p_employee_group_code, '')), ''),
      province_code = NULLIF(upper(trim(COALESCE(p_province_code, ''))), ''),
      city_name = NULLIF(trim(COALESCE(p_city_name, '')), ''),
      partial_start_time = p_partial_start_time,
      partial_end_time = p_partial_end_time,
      source_reference = COALESCE(p_source_reference, ''),
      validation_status = p_validation_status,
      verified_at = CASE WHEN p_validation_status IN ('VERIFIED', 'PUBLISHED') THEN COALESCE(verified_at, now()) ELSE verified_at END,
      verified_by = CASE WHEN p_validation_status IN ('VERIFIED', 'PUBLISHED') THEN COALESCE(verified_by, v_uid) ELSE verified_by END,
      version = version + 1,
      effective_date = p_holiday_date,
      updated_by = v_uid,
      updated_at = now()
    WHERE id = p_holiday_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
  END IF;

  IF v_row.id IS NULL THEN
    INSERT INTO public.holiday_calendars (
      tenant_id, holiday_date, calendar_year, name, description, is_national,
      holiday_category, scope_type, branch_id, department_id, employee_group_code,
      province_code, city_name, partial_start_time, partial_end_time,
      source_reference, validation_status, verified_at, verified_by,
      version, effective_date, is_active, is_archived, updated_by, updated_at
    ) VALUES (
      p_tenant_id, p_holiday_date, v_year, trim(p_name), COALESCE(p_description, ''), v_is_national,
      p_holiday_category, p_scope_type, p_branch_id, p_department_id,
      NULLIF(trim(COALESCE(p_employee_group_code, '')), ''),
      NULLIF(upper(trim(COALESCE(p_province_code, ''))), ''),
      NULLIF(trim(COALESCE(p_city_name, '')), ''),
      p_partial_start_time, p_partial_end_time, COALESCE(p_source_reference, ''),
      p_validation_status,
      CASE WHEN p_validation_status IN ('VERIFIED', 'PUBLISHED') THEN now() ELSE NULL END,
      CASE WHEN p_validation_status IN ('VERIFIED', 'PUBLISHED') THEN v_uid ELSE NULL END,
      1, p_holiday_date, true, false, v_uid, now()
    )
    RETURNING * INTO v_row;
  END IF;

  INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id,
    CASE WHEN p_holiday_id IS NULL THEN 'HOLIDAY_CREATED' ELSE 'HOLIDAY_UPDATED' END,
    'HOLIDAY', v_row.id, v_uid,
    jsonb_build_object('date', v_row.holiday_date, 'category', v_row.holiday_category, 'status', v_row.validation_status));

  RETURN jsonb_build_object('holiday', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_holiday_v2(uuid, uuid, date, text, text, text, text, uuid, uuid, text, text, text, time, time, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_holiday_v2(uuid, uuid, date, text, text, text, text, uuid, uuid, text, text, text, time, time, text, text, boolean) TO authenticated;

-- 7. RPC: Verified Batch Import of Holidays (HR-authorized, NEVER fabricates data)
CREATE OR REPLACE FUNCTION public.rpc_import_holidays_batch_v2(
  p_tenant_id uuid,
  p_holidays jsonb,
  p_source_reference text
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_item jsonb;
  v_imported integer := 0;
  v_skipped integer := 0;
  v_date date;
  v_name text;
  v_cat text;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.holiday.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin impor hari libur diperlukan.';
  END IF;
  IF NULLIF(trim(COALESCE(p_source_reference, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Sumber referensi resmi wajib diisi untuk impor massal hari libur.';
  END IF;
  IF jsonb_typeof(p_holidays) <> 'array' OR jsonb_array_length(p_holidays) = 0 OR jsonb_array_length(p_holidays) > 100 THEN
    RAISE EXCEPTION 'Daftar impor harus array berisi 1–100 hari libur.';
  END IF;

  FOR v_item IN SELECT * FROM jsonb_array_elements(p_holidays) LOOP
    v_date := NULLIF(v_item->>'holiday_date', '')::date;
    v_name := NULLIF(trim(COALESCE(v_item->>'name', '')), '');
    v_cat := COALESCE(NULLIF(upper(v_item->>'holiday_category'), ''), 'NATIONAL');
    IF v_date IS NULL OR v_name IS NULL OR v_cat NOT IN ('NATIONAL', 'JOINT_LEAVE', 'COMPANY', 'REGIONAL', 'COMPANY_CLOSURE') THEN
      v_skipped := v_skipped + 1;
      CONTINUE;
    END IF;
    BEGIN
      INSERT INTO public.holiday_calendars (
        tenant_id, holiday_date, calendar_year, name, description, is_national,
        holiday_category, scope_type, source_reference, validation_status,
        verified_at, verified_by, effective_date, is_active, is_archived, updated_by
      ) VALUES (
        p_tenant_id, v_date, EXTRACT(YEAR FROM v_date)::int, v_name,
        COALESCE(v_item->>'description', ''), v_cat IN ('NATIONAL', 'JOINT_LEAVE'),
        v_cat, CASE WHEN v_cat IN ('NATIONAL', 'JOINT_LEAVE') THEN 'NATIONAL' ELSE 'COMPANY' END,
        trim(p_source_reference), 'VERIFIED', now(), v_uid, v_date, true, false, v_uid
      );
      v_imported := v_imported + 1;
    EXCEPTION WHEN unique_violation THEN
      v_skipped := v_skipped + 1;
    END;
  END LOOP;

  INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, actor_user_id, payload)
  VALUES (p_tenant_id, 'HOLIDAY_BATCH_IMPORTED', 'HOLIDAY', v_uid,
    jsonb_build_object('imported', v_imported, 'skipped', v_skipped, 'source', trim(p_source_reference)));

  RETURN jsonb_build_object('imported', v_imported, 'skipped', v_skipped);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_import_holidays_batch_v2(uuid, jsonb, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_import_holidays_batch_v2(uuid, jsonb, text) TO authenticated;

-- 8. RPC: Upsert Working Day Policy (5-day / 6-day / Custom / Flexible)
CREATE OR REPLACE FUNCTION public.rpc_upsert_working_day_policy_v2(
  p_tenant_id uuid,
  p_code text,
  p_name text,
  p_workweek_type text DEFAULT 'FIVE_DAY',
  p_scope_type text DEFAULT 'COMPANY',
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_employee_group_code text DEFAULT NULL,
  p_working_days integer[] DEFAULT ARRAY[1,2,3,4,5],
  p_weekly_rest_days integer[] DEFAULT ARRAY[6,7],
  p_special_operating_dates date[] DEFAULT ARRAY[]::date[],
  p_timezone_id text DEFAULT 'Asia/Jakarta',
  p_effective_from date DEFAULT current_date,
  p_effective_to date DEFAULT NULL,
  p_legal_basis text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_next_ver integer;
  v_row public.working_day_policies%ROWTYPE;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.workday.manage', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin konfigurasi hari kerja diperlukan.';
  END IF;
  IF NULLIF(trim(COALESCE(p_code, '')), '') IS NULL OR NULLIF(trim(COALESCE(p_name, '')), '') IS NULL THEN
    RAISE EXCEPTION 'Kode dan nama kebijakan hari kerja wajib diisi.';
  END IF;
  IF p_workweek_type NOT IN ('FIVE_DAY', 'SIX_DAY', 'CUSTOM', 'FLEXIBLE') THEN
    RAISE EXCEPTION 'Tipe minggu kerja tidak valid.';
  END IF;
  IF p_effective_to IS NOT NULL AND p_effective_to < p_effective_from THEN
    RAISE EXCEPTION 'Tanggal berakhir tidak boleh sebelum tanggal efektif.';
  END IF;

  SELECT COALESCE(MAX(version), 0) + 1 INTO v_next_ver
  FROM public.working_day_policies
  WHERE tenant_id = p_tenant_id AND code = upper(trim(p_code));

  INSERT INTO public.working_day_policies (
    tenant_id, code, name, workweek_type, scope_type, branch_id, department_id,
    employee_group_code, working_days, weekly_rest_days, special_operating_dates,
    timezone_id, legal_basis, version, effective_from, effective_to, is_active, created_by, updated_by
  ) VALUES (
    p_tenant_id, upper(trim(p_code)), trim(p_name), p_workweek_type, p_scope_type,
    p_branch_id, p_department_id, NULLIF(trim(COALESCE(p_employee_group_code, '')), ''),
    COALESCE(p_working_days, ARRAY[1,2,3,4,5]), COALESCE(p_weekly_rest_days, ARRAY[6,7]),
    COALESCE(p_special_operating_dates, ARRAY[]::date[]),
    COALESCE(NULLIF(trim(p_timezone_id), ''), 'Asia/Jakarta'),
    COALESCE(NULLIF(trim(p_legal_basis), ''), 'Konfigurasi tenant (rujukan waktu kerja PP 35/2021 — perlu verifikasi HR)'),
    v_next_ver, p_effective_from, p_effective_to, true, v_uid, v_uid
  ) RETURNING * INTO v_row;

  INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'WORKDAY_POLICY_SAVED', 'WORKING_DAY_POLICY', v_row.id, v_uid,
    jsonb_build_object('code', v_row.code, 'version', v_row.version, 'workweek_type', v_row.workweek_type));

  RETURN jsonb_build_object('policy', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_working_day_policy_v2(uuid, text, text, text, text, uuid, uuid, text, integer[], integer[], date[], text, date, date, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_working_day_policy_v2(uuid, text, text, text, text, uuid, uuid, text, integer[], integer[], date[], text, date, date, text) TO authenticated;

-- 9. RPC: Upsert Employee Availability Override
CREATE OR REPLACE FUNCTION public.rpc_upsert_availability_override_v2(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_start_date date,
  p_end_date date,
  p_availability_status text,
  p_public_label text DEFAULT 'Tidak Tersedia Sementara',
  p_internal_reason text DEFAULT '',
  p_is_sensitive boolean DEFAULT false
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_row public.employee_availability_overrides%ROWTYPE;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.availability.override', NULL, NULL, p_employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin override ketersediaan diperlukan.';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id) THEN
    RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.';
  END IF;
  IF p_end_date < p_start_date THEN
    RAISE EXCEPTION 'Tanggal akhir tidak boleh sebelum tanggal mulai.';
  END IF;

  INSERT INTO public.employee_availability_overrides (
    tenant_id, employee_id, start_date, end_date, availability_status,
    public_label, internal_reason, is_sensitive, is_active, created_by
  ) VALUES (
    p_tenant_id, p_employee_id, p_start_date, p_end_date, p_availability_status,
    COALESCE(NULLIF(trim(p_public_label), ''), 'Tidak Tersedia Sementara'),
    COALESCE(p_internal_reason, ''), COALESCE(p_is_sensitive, false), true, v_uid
  ) RETURNING * INTO v_row;

  -- Never place internal_reason in realtime calendar_events payload (privacy by design)
  INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'AVAILABILITY_OVERRIDE_CREATED', 'AVAILABILITY_OVERRIDE', v_row.id, v_uid,
    jsonb_build_object('employee_id', p_employee_id, 'status', v_row.availability_status, 'start_date', p_start_date, 'end_date', p_end_date));

  RETURN jsonb_build_object('override', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_availability_override_v2(uuid, uuid, date, date, text, text, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_availability_override_v2(uuid, uuid, date, date, text, text, text, boolean) TO authenticated;

-- 10. RPC: Publish Calendar Version (Never silently deletes published schedules)
CREATE OR REPLACE FUNCTION public.rpc_publish_calendar_v2(
  p_tenant_id uuid,
  p_calendar_year integer,
  p_scope_type text DEFAULT 'COMPANY',
  p_branch_id uuid DEFAULT NULL,
  p_department_id uuid DEFAULT NULL,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_next_ver integer;
  v_count integer;
  v_pub public.calendar_publications%ROWTYPE;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.publish', p_branch_id, p_department_id, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin publikasi kalender diperlukan.';
  END IF;

  -- Mark verified holidays for this tenant/year/scope as PUBLISHED
  UPDATE public.holiday_calendars SET
    validation_status = 'PUBLISHED',
    verified_at = COALESCE(verified_at, now()),
    verified_by = COALESCE(verified_by, v_uid),
    updated_by = v_uid,
    updated_at = now()
  WHERE tenant_id = p_tenant_id
    AND calendar_year = p_calendar_year
    AND is_active = true AND is_archived = false
    AND validation_status IN ('VERIFIED', 'PUBLISHED')
    AND (p_branch_id IS NULL OR branch_id IS NULL OR branch_id = p_branch_id);

  GET DIAGNOSTICS v_count = ROW_COUNT;

  SELECT COALESCE(MAX(version), 0) + 1 INTO v_next_ver
  FROM public.calendar_publications
  WHERE tenant_id = p_tenant_id AND calendar_year = p_calendar_year AND scope_type = p_scope_type;

  INSERT INTO public.calendar_publications (
    tenant_id, calendar_year, scope_type, branch_id, department_id, version,
    status, holiday_count, note, requested_by, published_by, published_at
  ) VALUES (
    p_tenant_id, p_calendar_year, p_scope_type, p_branch_id, p_department_id, v_next_ver,
    'PUBLISHED', v_count, COALESCE(p_note, ''), v_uid, v_uid, now()
  ) RETURNING * INTO v_pub;

  INSERT INTO public.calendar_events (tenant_id, event_type, entity_type, entity_id, actor_user_id, payload)
  VALUES (p_tenant_id, 'CALENDAR_PUBLISHED', 'CALENDAR_PUBLICATION', v_pub.id, v_uid,
    jsonb_build_object('year', p_calendar_year, 'version', v_next_ver, 'holiday_count', v_count));

  RETURN jsonb_build_object('publication', to_jsonb(v_pub));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_publish_calendar_v2(uuid, integer, text, uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_publish_calendar_v2(uuid, integer, text, uuid, uuid, text) TO authenticated;

-- 11. RPC: Compute Employee Availability (Priority-based + Medical Privacy Masking)
CREATE OR REPLACE FUNCTION public.rpc_compute_employee_availability_v2(
  p_tenant_id uuid,
  p_start_date date,
  p_end_date date,
  p_employee_id uuid DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_self_emp uuid;
  v_target_emp uuid;
  v_emp public.employees%ROWTYPE;
  v_can_medical boolean;
  v_d date;
  v_dow integer;
  v_hol record;
  v_leave record;
  v_ov record;
  v_wdp record;
  v_assign record;
  v_status text;
  v_label text;
  v_days jsonb := '[]'::jsonb;
BEGIN
  v_self_emp := public.fn_cal_has_active_membership(p_tenant_id);
  v_target_emp := COALESCE(p_employee_id, v_self_emp);
  IF v_target_emp IS NULL THEN
    RETURN jsonb_build_object('days', '[]'::jsonb);
  END IF;
  IF v_target_emp IS DISTINCT FROM v_self_emp
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.view.team', NULL, NULL, v_target_emp)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.view.team', NULL, NULL, v_target_emp)
     AND NOT public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL) THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat ketersediaan karyawan ini.';
  END IF;
  IF p_end_date < p_start_date OR (p_end_date - p_start_date) > 62 THEN
    RAISE EXCEPTION 'Rentang ketersediaan harus 1–62 hari.';
  END IF;

  SELECT * INTO v_emp FROM public.employees WHERE id = v_target_emp AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  v_can_medical := (v_target_emp = v_self_emp)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.medical.view', v_emp.branch_id, v_emp.department_id, v_target_emp)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  FOR v_d IN SELECT gs::date FROM generate_series(p_start_date::timestamp, p_end_date::timestamp, interval '1 day') gs LOOP
    v_dow := EXTRACT(ISODOW FROM v_d)::int; -- 1=Mon .. 7=Sun
    v_status := 'AVAILABLE';
    v_label := 'Tersedia';

    -- Priority 1: Approved Leave (with strict medical masking)
    SELECT lr.id, lt.code AS type_code, lt.name AS type_name INTO v_leave
    FROM public.leave_requests lr
    JOIN public.leave_types lt ON lt.id = lr.leave_type_id
    WHERE lr.tenant_id = p_tenant_id AND lr.employee_id = v_target_emp
      AND lr.status = 'APPROVED' AND v_d BETWEEN lr.start_date AND lr.end_date
    LIMIT 1;

    IF FOUND THEN
      IF v_can_medical AND (upper(COALESCE(v_leave.type_code, '')) LIKE '%SICK%' OR upper(COALESCE(v_leave.type_code, '')) LIKE '%SAKIT%') THEN
        v_status := 'SICK_LEAVE';
        v_label := 'Cuti Sakit';
      ELSE
        v_status := 'ON_LEAVE';
        v_label := 'Cuti Disetujui';
      END IF;
    ELSE
      -- Priority 2: Public / Regional / Company Holiday / Closure
      SELECT id, name, holiday_category INTO v_hol
      FROM public.holiday_calendars hc
      WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
        AND hc.holiday_date = v_d AND hc.is_active = true AND hc.is_archived = false
        AND hc.validation_status IN ('VERIFIED', 'PUBLISHED')
        AND (hc.branch_id IS NULL OR hc.branch_id = v_emp.branch_id)
        AND (hc.department_id IS NULL OR hc.department_id = v_emp.department_id)
      ORDER BY (hc.tenant_id IS NOT NULL) DESC, (hc.branch_id IS NOT NULL) DESC
      LIMIT 1;

      IF FOUND THEN
        IF v_hol.holiday_category IN ('NATIONAL', 'JOINT_LEAVE', 'REGIONAL') THEN
          v_status := 'PUBLIC_HOLIDAY';
        ELSE
          v_status := 'COMPANY_HOLIDAY';
        END IF;
        v_label := v_hol.name;
      ELSE
        -- Priority 3: Privacy-safe override
        SELECT availability_status, public_label INTO v_ov
        FROM public.employee_availability_overrides
        WHERE tenant_id = p_tenant_id AND employee_id = v_target_emp
          AND is_active = true AND v_d BETWEEN start_date AND end_date
        ORDER BY created_at DESC LIMIT 1;

        IF FOUND THEN
          v_status := v_ov.availability_status;
          v_label := v_ov.public_label;
        ELSE
          -- Priority 4: Published shift assignment
          SELECT sa.id, s.code AS shift_code INTO v_assign
          FROM public.schedule_assignments sa
          JOIN public.shifts s ON s.id = sa.shift_id
          WHERE sa.tenant_id = p_tenant_id AND sa.is_active = true AND sa.status = 'PUBLISHED'
            AND sa.effective_from <= v_d AND (sa.effective_to IS NULL OR sa.effective_to >= v_d)
            AND ((sa.scope_type = 'EMPLOYEE' AND sa.scope_target_id = v_target_emp)
              OR (sa.scope_type = 'DEPARTMENT' AND sa.scope_target_id = v_emp.department_id)
              OR (sa.scope_type = 'BRANCH' AND sa.scope_target_id = v_emp.branch_id))
          ORDER BY CASE sa.scope_type WHEN 'EMPLOYEE' THEN 1 WHEN 'TEAM' THEN 2 WHEN 'DEPARTMENT' THEN 3 WHEN 'BRANCH' THEN 4 END ASC
          LIMIT 1;

          IF FOUND THEN
            v_status := 'SCHEDULED';
            v_label := 'Terjadwal: ' || v_assign.shift_code;
          ELSE
            -- Priority 5: Working day policy weekly rest day
            SELECT working_days, weekly_rest_days, special_operating_dates INTO v_wdp
            FROM public.working_day_policies
            WHERE tenant_id = p_tenant_id AND is_active = true
              AND effective_from <= v_d AND (effective_to IS NULL OR effective_to >= v_d)
              AND (scope_type = 'COMPANY'
                OR (scope_type = 'BRANCH' AND branch_id = v_emp.branch_id)
                OR (scope_type = 'DEPARTMENT' AND department_id = v_emp.department_id))
            ORDER BY CASE scope_type WHEN 'DEPARTMENT' THEN 1 WHEN 'BRANCH' THEN 2 ELSE 3 END ASC, version DESC
            LIMIT 1;

            IF FOUND AND (v_dow = ANY(v_wdp.weekly_rest_days)) AND NOT (v_d = ANY(v_wdp.special_operating_dates)) THEN
              v_status := 'WEEKLY_REST';
              v_label := 'Istirahat Mingguan';
            END IF;
          END IF;
        END IF;
      END IF;
    END IF;

    v_days := v_days || jsonb_build_array(jsonb_build_object(
      'date', v_d,
      'status', v_status,
      'label', v_label
    ));
  END LOOP;

  RETURN jsonb_build_object('employee_id', v_target_emp, 'days', v_days, 'synced_at', now());
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_compute_employee_availability_v2(uuid, date, date, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_compute_employee_availability_v2(uuid, date, date, uuid) TO authenticated;

-- 12. RPC: Validate Schedule Assignment Against Holiday, Leave, Rest Day & Closure
CREATE OR REPLACE FUNCTION public.rpc_validate_availability_assignment_v2(
  p_tenant_id uuid,
  p_employee_id uuid,
  p_target_date date
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_emp public.employees%ROWTYPE;
  v_issues jsonb := '[]'::jsonb;
  v_dow integer := EXTRACT(ISODOW FROM p_target_date)::int;
  v_hol record;
  v_wdp record;
BEGIN
  PERFORM public.fn_cal_has_active_membership(p_tenant_id);
  SELECT * INTO v_emp FROM public.employees WHERE id = p_employee_id AND tenant_id = p_tenant_id;
  IF NOT FOUND THEN RAISE EXCEPTION 'Karyawan tidak ditemukan pada tenant ini.'; END IF;

  IF EXISTS (
    SELECT 1 FROM public.leave_requests
    WHERE tenant_id = p_tenant_id AND employee_id = p_employee_id
      AND status = 'APPROVED' AND p_target_date BETWEEN start_date AND end_date
  ) THEN
    v_issues := v_issues || jsonb_build_array(jsonb_build_object(
      'level', 'HARD_CONFLICT', 'code', 'APPROVED_LEAVE',
      'message', 'Karyawan sedang dalam cuti yang telah disetujui.'
    ));
  END IF;

  SELECT name, holiday_category INTO v_hol
  FROM public.holiday_calendars
  WHERE (tenant_id IS NULL OR tenant_id = p_tenant_id)
    AND holiday_date = p_target_date AND is_active = true AND is_archived = false
    AND validation_status IN ('VERIFIED', 'PUBLISHED')
    AND (branch_id IS NULL OR branch_id = v_emp.branch_id)
    AND (department_id IS NULL OR department_id = v_emp.department_id)
  LIMIT 1;
  IF FOUND THEN
    v_issues := v_issues || jsonb_build_array(jsonb_build_object(
      'level', CASE WHEN v_hol.holiday_category = 'COMPANY_CLOSURE' THEN 'HARD_CONFLICT' ELSE 'SOFT_WARNING' END,
      'code', v_hol.holiday_category,
      'message', format('Tanggal bertepatan dengan %s (%s).', v_hol.name, v_hol.holiday_category)
    ));
  END IF;

  IF EXISTS (
    SELECT 1 FROM public.employee_availability_overrides
    WHERE tenant_id = p_tenant_id AND employee_id = p_employee_id
      AND is_active = true AND p_target_date BETWEEN start_date AND end_date
      AND availability_status IN ('UNAVAILABLE', 'TEMPORARY_UNAVAILABILITY')
  ) THEN
    v_issues := v_issues || jsonb_build_array(jsonb_build_object(
      'level', 'HARD_CONFLICT', 'code', 'EMPLOYEE_UNAVAILABLE',
      'message', 'Karyawan tercatat tidak tersedia sementara pada tanggal ini.'
    ));
  END IF;

  SELECT weekly_rest_days, special_operating_dates INTO v_wdp
  FROM public.working_day_policies
  WHERE tenant_id = p_tenant_id AND is_active = true
    AND effective_from <= p_target_date AND (effective_to IS NULL OR effective_to >= p_target_date)
    AND (scope_type = 'COMPANY'
      OR (scope_type = 'BRANCH' AND branch_id = v_emp.branch_id)
      OR (scope_type = 'DEPARTMENT' AND department_id = v_emp.department_id))
  ORDER BY version DESC LIMIT 1;
  IF FOUND AND (v_dow = ANY(v_wdp.weekly_rest_days)) AND NOT (p_target_date = ANY(v_wdp.special_operating_dates)) THEN
    v_issues := v_issues || jsonb_build_array(jsonb_build_object(
      'level', 'SOFT_WARNING', 'code', 'WEEKLY_REST_DAY',
      'message', 'Tanggal merupakan hari istirahat mingguan sesuai kebijakan hari kerja.'
    ));
  END IF;

  RETURN jsonb_build_object(
    'employee_id', p_employee_id,
    'target_date', p_target_date,
    'can_assign', NOT EXISTS (SELECT 1 FROM jsonb_array_elements(v_issues) e WHERE e->>'level' = 'HARD_CONFLICT'),
    'issues', v_issues
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_validate_availability_assignment_v2(uuid, uuid, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_validate_availability_assignment_v2(uuid, uuid, date) TO authenticated;

-- 13. RPC: Single Round-Trip Calendar & Availability Bootstrap
CREATE OR REPLACE FUNCTION public.rpc_get_calendar_availability_bootstrap_v2(
  p_tenant_id uuid,
  p_year integer DEFAULT EXTRACT(YEAR FROM current_date)::int,
  p_start_date date DEFAULT current_date,
  p_end_date date DEFAULT (current_date + 30)
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = pg_catalog, public, auth, extensions, pg_temp
AS $$
DECLARE
  v_self_emp uuid;
  v_can_manage boolean;
  v_can_team boolean;
  v_holidays jsonb;
  v_policies jsonb;
  v_publications jsonb;
  v_overrides jsonb;
  v_events jsonb;
  v_branches jsonb;
  v_avail jsonb;
BEGIN
  v_self_emp := public.fn_cal_has_active_membership(p_tenant_id);
  v_can_manage := public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.holiday.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.workday.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.publish', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);
  v_can_team := v_can_manage
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'calendar.view.team', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'scheduling.view.team', NULL, NULL, NULL);

  SELECT COALESCE(jsonb_agg(to_jsonb(hc) ORDER BY hc.holiday_date ASC), '[]'::jsonb) INTO v_holidays
  FROM public.holiday_calendars hc
  WHERE (hc.tenant_id IS NULL OR hc.tenant_id = p_tenant_id)
    AND hc.calendar_year = p_year
    AND hc.is_archived = false
    AND (v_can_manage OR hc.validation_status IN ('VERIFIED', 'PUBLISHED'));

  SELECT COALESCE(jsonb_agg(to_jsonb(wdp) ORDER BY wdp.code, wdp.version DESC), '[]'::jsonb) INTO v_policies
  FROM public.working_day_policies wdp
  WHERE wdp.tenant_id = p_tenant_id AND wdp.is_active = true;

  SELECT COALESCE(jsonb_agg(to_jsonb(cp) ORDER BY cp.published_at DESC NULLS LAST, cp.created_at DESC), '[]'::jsonb) INTO v_publications
  FROM public.calendar_publications cp
  WHERE cp.tenant_id = p_tenant_id AND cp.calendar_year = p_year
    AND (v_can_manage OR cp.status = 'PUBLISHED');

  SELECT COALESCE(jsonb_agg(jsonb_build_object(
    'id', ov.id, 'employee_id', ov.employee_id, 'start_date', ov.start_date,
    'end_date', ov.end_date, 'availability_status', ov.availability_status,
    'public_label', ov.public_label, 'is_sensitive', ov.is_sensitive,
    'internal_reason', CASE WHEN v_can_manage OR ov.employee_id = v_self_emp THEN ov.internal_reason ELSE '' END
  ) ORDER BY ov.start_date DESC), '[]'::jsonb) INTO v_overrides
  FROM public.employee_availability_overrides ov
  WHERE ov.tenant_id = p_tenant_id AND ov.is_active = true
    AND (v_can_team OR ov.employee_id = v_self_emp);

  SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.recorded_at DESC), '[]'::jsonb) INTO v_events
  FROM (
    SELECT * FROM public.calendar_events
    WHERE tenant_id = p_tenant_id AND v_can_team
    ORDER BY recorded_at DESC LIMIT 50
  ) ev;

  SELECT COALESCE(jsonb_agg(jsonb_build_object('id', b.id, 'code', b.code, 'name', b.name, 'city', b.city, 'timezone', b.timezone) ORDER BY b.name), '[]'::jsonb) INTO v_branches
  FROM public.branches b WHERE b.tenant_id = p_tenant_id;

  IF v_self_emp IS NOT NULL THEN
    v_avail := public.rpc_compute_employee_availability_v2(p_tenant_id, p_start_date, p_end_date, v_self_emp);
  ELSE
    v_avail := jsonb_build_object('days', '[]'::jsonb);
  END IF;

  RETURN jsonb_build_object(
    'synced_at', now(),
    'can_manage', v_can_manage,
    'can_team', v_can_team,
    'holidays', v_holidays,
    'working_day_policies', v_policies,
    'publications', v_publications,
    'availability_overrides', v_overrides,
    'events', v_events,
    'branches', v_branches,
    'personal_availability', COALESCE(v_avail->'days', '[]'::jsonb)
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_calendar_availability_bootstrap_v2(uuid, integer, date, date) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_calendar_availability_bootstrap_v2(uuid, integer, date, date) TO authenticated;

-- 14. Enroll Phase 03D tables in supabase_realtime & set REPLICA IDENTITY FULL
DO $$
DECLARE
  t text;
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_publication WHERE pubname = 'supabase_realtime') THEN
    CREATE PUBLICATION supabase_realtime;
  END IF;
  FOREACH t IN ARRAY ARRAY[
    'holiday_calendars',
    'working_day_policies',
    'employee_availability_overrides',
    'calendar_publications',
    'calendar_events'
  ] LOOP
    IF to_regclass(format('public.%I', t)) IS NOT NULL THEN
      EXECUTE format('ALTER TABLE public.%I REPLICA IDENTITY FULL', t);
      IF NOT EXISTS (
        SELECT 1 FROM pg_publication_tables
        WHERE pubname = 'supabase_realtime' AND schemaname = 'public' AND tablename = t
      ) THEN
        EXECUTE format('ALTER PUBLICATION supabase_realtime ADD TABLE public.%I', t);
      END IF;
    END IF;
  END LOOP;
END $$;
