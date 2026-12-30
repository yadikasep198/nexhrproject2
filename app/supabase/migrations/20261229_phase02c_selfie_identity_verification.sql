-- =============================================================================
-- NexHR Migration: Phase 02C — Selfie Attendance & Identity Verification
-- Date: 2026-12-29
-- Strictly additive & idempotent extension on top of:
--   Phase 00/01 (tenants, branches, departments, employees),
--   Phase 01A/01B (memberships.user_id, is_active, lifecycle_state, status, scope_type, expires_at),
--   Phase 02A (attendance_records, rpc_validate_attendance_eligibility),
--   Phase 02B (rpc_check_in_with_location, attendance_location_events).
--
-- Security & Privacy Guarantees:
--   - Private Supabase Storage bucket `attendance-selfies` (public = false, 1 MB cap, JPEG/WebP only)
--   - Metadata-only PostgreSQL tables (NO binary image blobs, biometric_storage_enabled = false)
--   - storage.objects RLS declared strictly AFTER attendance_selfie_evidence table creation
--   - Strict table RLS: zero policies granted to anon; direct client INSERT/UPDATE/DELETE blocked
--   - Every SECURITY DEFINER pins SET search_path = public, auth & revokes PUBLIC/anon
--   - Verified live schema columns: m.user_id, m.is_active, m.lifecycle_state, m.status, m.scope_type
--   - Verified 5-arg signature: public.rpc_check_tenant_permission_v2(p_tenant_id, p_perm, branch, dept, emp)
--   - Honest identity capability separation: CAPTURE_ONLY / MANUAL_VISUAL_REVIEW active;
--     FACE_MATCHING / LIVENESS_DETECTION rejected unless configured & audited server-side.
-- =============================================================================

-- 1. Seed canonical Phase 02C selfie permissions (idempotent)
INSERT INTO public.permissions (code, module, description, is_sensitive) VALUES
  ('attendance.selfie.capture', 'attendance', 'Unggah bukti foto selfie kehadiran pribadi', FALSE),
  ('attendance.selfie.view_own', 'attendance', 'Lihat bukti foto selfie kehadiran pribadi', FALSE),
  ('attendance.selfie.view_team', 'attendance', 'Lihat bukti foto selfie tim sesuai cakupan', TRUE),
  ('attendance.selfie.review', 'attendance', 'Tinjau visual bukti foto selfie karyawan', TRUE),
  ('attendance.selfie.delete', 'attendance', 'Hapus bukti foto selfie sesuai retensi/UU PDP', TRUE),
  ('attendance.selfie.policy.manage', 'attendance', 'Kelola kebijakan selfie & verifikasi identitas', TRUE)
ON CONFLICT (code) DO NOTHING;

-- 2. Private Supabase Storage bucket (never public, 1 MB hard cap, JPEG/WebP only)
INSERT INTO storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
VALUES (
  'attendance-selfies',
  'attendance-selfies',
  false,
  1048576,
  ARRAY['image/jpeg', 'image/webp']
)
ON CONFLICT (id) DO UPDATE SET
  public = false,
  file_size_limit = 1048576,
  allowed_mime_types = ARRAY['image/jpeg', 'image/webp'];

-- 3. Tenant / Branch Selfie & Identity Verification Policies
CREATE TABLE IF NOT EXISTS public.attendance_selfie_policies (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  branch_id uuid NULL REFERENCES public.branches(id) ON DELETE SET NULL,
  policy_name text NOT NULL DEFAULT 'Kebijakan Selfie Standar',
  require_selfie_for_check_in boolean NOT NULL DEFAULT true,
  require_selfie_for_check_out boolean NOT NULL DEFAULT false,
  identity_mode text NOT NULL DEFAULT 'MANUAL_VISUAL_REVIEW'
    CHECK (identity_mode IN ('CAPTURE_ONLY', 'MANUAL_VISUAL_REVIEW', 'FACE_MATCHING', 'LIVENESS_DETECTION')),
  max_file_size_bytes integer NOT NULL DEFAULT 1048576
    CHECK (max_file_size_bytes BETWEEN 65536 AND 2097152),
  allowed_mime_types text[] NOT NULL DEFAULT ARRAY['image/jpeg', 'image/webp'],
  retention_days integer NOT NULL DEFAULT 90
    CHECK (retention_days BETWEEN 30 AND 1825),
  signed_url_ttl_seconds integer NOT NULL DEFAULT 120
    CHECK (signed_url_ttl_seconds BETWEEN 30 AND 300),
  require_consent_notice boolean NOT NULL DEFAULT true,
  consent_version text NOT NULL DEFAULT 'uupdp-selfie-v1',
  privacy_purpose text NOT NULL DEFAULT
    'Verifikasi visual kehadiran kerja di penyimpanan privat perusahaan (UU PDP). Tidak menyimpan templat biometrik.',
  biometric_storage_enabled boolean NOT NULL DEFAULT false
    CHECK (biometric_storage_enabled = false),
  is_face_matching_configured boolean NOT NULL DEFAULT false,
  is_liveness_configured boolean NOT NULL DEFAULT false,
  is_active boolean NOT NULL DEFAULT true,
  updated_by uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_selfie_policies_tenant_active
  ON public.attendance_selfie_policies (tenant_id, branch_id, is_active);

-- 4. Metadata-Only Selfie Evidence Table (NO binary image blobs)
CREATE TABLE IF NOT EXISTS public.attendance_selfie_evidence (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  employee_id uuid NOT NULL REFERENCES public.employees(id) ON DELETE RESTRICT,
  attendance_record_id uuid NULL REFERENCES public.attendance_records(id) ON DELETE SET NULL,
  idempotency_key text NOT NULL,
  event_type text NOT NULL CHECK (event_type IN ('CHECK_IN', 'CHECK_OUT')),
  storage_bucket text NOT NULL DEFAULT 'attendance-selfies' CHECK (storage_bucket = 'attendance-selfies'),
  storage_object_path text NOT NULL UNIQUE,
  sha256_hex text NOT NULL CHECK (sha256_hex ~ '^[0-9a-f]{64}$'),
  mime_type text NOT NULL CHECK (mime_type IN ('image/jpeg', 'image/webp')),
  file_size_bytes integer NOT NULL CHECK (file_size_bytes BETWEEN 1024 AND 2097152),
  width_px integer NOT NULL DEFAULT 0 CHECK (width_px >= 0),
  height_px integer NOT NULL DEFAULT 0 CHECK (height_px >= 0),
  rotation_degrees integer NOT NULL DEFAULT 0 CHECK (rotation_degrees IN (0, 90, 180, 270)),
  capture_surface text NOT NULL DEFAULT 'ANDROID' CHECK (capture_surface IN ('ANDROID', 'WEB_TENANT')),
  client_captured_at timestamptz NULL,
  uploaded_at timestamptz NULL,
  server_verified_at timestamptz NULL,
  evidence_status text NOT NULL DEFAULT 'UPLOAD_AUTHORIZED'
    CHECK (evidence_status IN (
      'UPLOAD_AUTHORIZED', 'UPLOADED', 'LINKED', 'MISSING_EVIDENCE',
      'ORPHANED_CLEANUP_PENDING', 'DELETED', 'REJECTED'
    )),
  verification_status text NOT NULL DEFAULT 'PENDING_MANUAL_REVIEW'
    CHECK (verification_status IN (
      'NOT_REQUIRED', 'CAPTURE_ONLY', 'PENDING_MANUAL_REVIEW',
      'VERIFIED_MANUAL', 'REJECTED_MANUAL',
      'FACE_MATCH_UNCONFIGURED', 'LIVENESS_UNCONFIGURED'
    )),
  identity_mode text NOT NULL DEFAULT 'MANUAL_VISUAL_REVIEW'
    CHECK (identity_mode IN ('CAPTURE_ONLY', 'MANUAL_VISUAL_REVIEW', 'FACE_MATCHING', 'LIVENESS_DETECTION')),
  consent_version text NULL,
  consent_accepted_at timestamptz NULL,
  retention_until timestamptz NULL,
  reviewed_by_user_id uuid NULL REFERENCES auth.users(id),
  reviewed_at timestamptz NULL,
  review_note text NULL,
  deleted_by_user_id uuid NULL REFERENCES auth.users(id),
  deleted_at timestamptz NULL,
  deletion_reason text NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (tenant_id, idempotency_key)
);

CREATE INDEX IF NOT EXISTS idx_selfie_evidence_emp_time
  ON public.attendance_selfie_evidence (tenant_id, employee_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_selfie_evidence_record
  ON public.attendance_selfie_evidence (tenant_id, attendance_record_id);

CREATE INDEX IF NOT EXISTS idx_selfie_evidence_hash
  ON public.attendance_selfie_evidence (tenant_id, sha256_hex);

-- 5. Immutable Selfie Audit Logs
CREATE TABLE IF NOT EXISTS public.attendance_selfie_audit_logs (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  tenant_id uuid NOT NULL REFERENCES public.tenants(id) ON DELETE RESTRICT,
  evidence_id uuid NULL REFERENCES public.attendance_selfie_evidence(id) ON DELETE SET NULL,
  actor_user_id uuid NULL REFERENCES auth.users(id),
  action text NOT NULL,
  outcome text NOT NULL CHECK (outcome IN ('SUCCESS', 'DENIED', 'CONFLICT', 'ERROR')),
  reason text NOT NULL DEFAULT '',
  server_recorded_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_selfie_audit_tenant_time
  ON public.attendance_selfie_audit_logs (tenant_id, server_recorded_at DESC);

-- 6. Storage Object RLS (declared strictly AFTER attendance_selfie_evidence exists)
DO $$
BEGIN
  IF EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'storage' AND table_name = 'objects'
  ) THEN
    EXECUTE 'DROP POLICY IF EXISTS selfie_storage_select_authorized ON storage.objects';
    EXECUTE $pol$
      CREATE POLICY selfie_storage_select_authorized ON storage.objects
        FOR SELECT TO authenticated
        USING (
          bucket_id = 'attendance-selfies'
          AND EXISTS (
            SELECT 1
            FROM public.attendance_selfie_evidence ev
            JOIN public.memberships m
              ON m.tenant_id = ev.tenant_id
             AND m.user_id = auth.uid()
             AND m.is_active = true
             AND m.lifecycle_state = 'ACTIVE'
             AND m.status = 'ACTIVE'
             AND (m.expires_at IS NULL OR m.expires_at > now())
            JOIN public.employees target_emp
              ON target_emp.id = ev.employee_id
             AND target_emp.tenant_id = ev.tenant_id
            WHERE ev.storage_object_path = storage.objects.name
              AND ev.evidence_status <> 'DELETED'
              AND (
                (m.employee_id IS NOT NULL AND m.employee_id = ev.employee_id)
                OR public.rpc_check_tenant_permission_v2(
                     ev.tenant_id, 'attendance.selfie.review',
                     target_emp.branch_id, target_emp.department_id, target_emp.id
                   )
                OR public.rpc_check_tenant_permission_v2(
                     ev.tenant_id, 'attendance.selfie.view_team',
                     target_emp.branch_id, target_emp.department_id, target_emp.id
                   )
              )
          )
        )
    $pol$;

    EXECUTE 'DROP POLICY IF EXISTS selfie_storage_no_direct_insert ON storage.objects';
    EXECUTE $pol$
      CREATE POLICY selfie_storage_no_direct_insert ON storage.objects
        FOR INSERT TO authenticated
        WITH CHECK (bucket_id <> 'attendance-selfies')
    $pol$;

    EXECUTE 'DROP POLICY IF EXISTS selfie_storage_no_direct_update ON storage.objects';
    EXECUTE $pol$
      CREATE POLICY selfie_storage_no_direct_update ON storage.objects
        FOR UPDATE TO authenticated
        USING (bucket_id <> 'attendance-selfies')
        WITH CHECK (bucket_id <> 'attendance-selfies')
    $pol$;

    EXECUTE 'DROP POLICY IF EXISTS selfie_storage_no_direct_delete ON storage.objects';
    EXECUTE $pol$
      CREATE POLICY selfie_storage_no_direct_delete ON storage.objects
        FOR DELETE TO authenticated
        USING (bucket_id <> 'attendance-selfies')
    $pol$;
  END IF;
END $$;

-- 7. Table RLS (Zero anon access; all mutations go through SECURITY DEFINER RPCs)
ALTER TABLE public.attendance_selfie_policies ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_selfie_evidence ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.attendance_selfie_audit_logs ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS selfie_policies_tenant_read ON public.attendance_selfie_policies;
CREATE POLICY selfie_policies_tenant_read ON public.attendance_selfie_policies
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1 FROM public.memberships m
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_selfie_policies.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
    )
  );

DROP POLICY IF EXISTS selfie_policies_no_direct_write ON public.attendance_selfie_policies;
CREATE POLICY selfie_policies_no_direct_write ON public.attendance_selfie_policies
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS selfie_evidence_authorized_read ON public.attendance_selfie_evidence;
CREATE POLICY selfie_evidence_authorized_read ON public.attendance_selfie_evidence
  FOR SELECT TO authenticated
  USING (
    EXISTS (
      SELECT 1
      FROM public.memberships m
      JOIN public.employees te
        ON te.id = attendance_selfie_evidence.employee_id
       AND te.tenant_id = attendance_selfie_evidence.tenant_id
      WHERE m.user_id = auth.uid()
        AND m.tenant_id = attendance_selfie_evidence.tenant_id
        AND m.is_active = true
        AND m.lifecycle_state = 'ACTIVE'
        AND m.status = 'ACTIVE'
        AND (m.expires_at IS NULL OR m.expires_at > now())
        AND (
          (m.employee_id IS NOT NULL AND m.employee_id = attendance_selfie_evidence.employee_id)
          OR public.rpc_check_tenant_permission_v2(
               attendance_selfie_evidence.tenant_id, 'attendance.selfie.review',
               te.branch_id, te.department_id, te.id
             )
          OR public.rpc_check_tenant_permission_v2(
               attendance_selfie_evidence.tenant_id, 'attendance.selfie.view_team',
               te.branch_id, te.department_id, te.id
             )
        )
    )
  );

DROP POLICY IF EXISTS selfie_evidence_no_direct_write ON public.attendance_selfie_evidence;
CREATE POLICY selfie_evidence_no_direct_write ON public.attendance_selfie_evidence
  FOR INSERT TO authenticated
  WITH CHECK (false);

DROP POLICY IF EXISTS selfie_audit_admin_read ON public.attendance_selfie_audit_logs;
CREATE POLICY selfie_audit_admin_read ON public.attendance_selfie_audit_logs
  FOR SELECT TO authenticated
  USING (
    public.rpc_check_tenant_permission_v2(attendance_selfie_audit_logs.tenant_id, 'attendance.selfie.review', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(attendance_selfie_audit_logs.tenant_id, 'attendance.selfie.policy.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(attendance_selfie_audit_logs.tenant_id, 'tenant.manage', NULL, NULL, NULL)
  );

DROP POLICY IF EXISTS selfie_audit_no_direct_write ON public.attendance_selfie_audit_logs;
CREATE POLICY selfie_audit_no_direct_write ON public.attendance_selfie_audit_logs
  FOR INSERT TO authenticated
  WITH CHECK (false);

-- 8. Server-Authoritative Phase 02C RPCs (8 total, matching nexhr-attendance-gateway)

-- 8a. Authorize selfie upload & issue unguessable tenant/employee storage path
CREATE OR REPLACE FUNCTION public.rpc_authorize_selfie_upload(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_event_type text,
  p_mime_type text,
  p_file_size_bytes integer,
  p_sha256_hex text,
  p_width_px integer DEFAULT 0,
  p_height_px integer DEFAULT 0,
  p_rotation_degrees integer DEFAULT 0,
  p_consent_accepted boolean DEFAULT false,
  p_consent_version text DEFAULT 'uupdp-selfie-v1',
  p_client_captured_at timestamptz DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_elig jsonb;
  v_emp_id uuid;
  v_branch_id uuid;
  v_existing record;
  v_policy record;
  v_norm_mime text := lower(trim(COALESCE(p_mime_type, '')));
  v_norm_hash text := lower(trim(COALESCE(p_sha256_hex, '')));
  v_max_bytes integer := 1048576;
  v_retention_days integer := 90;
  v_ttl_sec integer := 120;
  v_identity_mode text := 'MANUAL_VISUAL_REVIEW';
  v_require_consent boolean := true;
  v_verification_status text := 'PENDING_MANUAL_REVIEW';
  v_ext text;
  v_path text;
  v_new record;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Sesi autentikasi tidak valid.';
  END IF;
  IF NULLIF(trim(p_idempotency_key), '') IS NULL THEN
    RAISE EXCEPTION 'idempotency_key wajib diisi.';
  END IF;
  IF p_event_type NOT IN ('CHECK_IN', 'CHECK_OUT') THEN
    RAISE EXCEPTION 'Tipe peristiwa selfie harus CHECK_IN atau CHECK_OUT.';
  END IF;

  v_elig := public.rpc_validate_attendance_eligibility(p_tenant_id, NULL);
  IF NOT COALESCE((v_elig->>'eligible')::boolean, false) THEN
    RAISE EXCEPTION '%', COALESCE(v_elig->>'message', 'Akun tidak memenuhi syarat absensi selfie.');
  END IF;

  v_emp_id := (v_elig->>'employee_id')::uuid;
  v_branch_id := NULLIF(v_elig->>'branch_id', '')::uuid;

  -- Idempotent replay scoped to employee
  SELECT * INTO v_existing
  FROM public.attendance_selfie_evidence
  WHERE tenant_id = p_tenant_id
    AND idempotency_key = p_idempotency_key
    AND employee_id = v_emp_id
  LIMIT 1;

  IF FOUND THEN
    RETURN jsonb_build_object(
      'idempotent_replay', true,
      'evidence_id', v_existing.id,
      'storage_bucket', v_existing.storage_bucket,
      'storage_object_path', v_existing.storage_object_path,
      'max_file_size_bytes', v_max_bytes,
      'expires_in_seconds', v_ttl_sec,
      'verification_status', v_existing.verification_status
    );
  END IF;

  SELECT * INTO v_policy
  FROM public.attendance_selfie_policies
  WHERE tenant_id = p_tenant_id
    AND is_active = true
    AND (branch_id = v_branch_id OR branch_id IS NULL)
  ORDER BY (branch_id IS NOT NULL) DESC, updated_at DESC
  LIMIT 1;

  IF FOUND THEN
    v_max_bytes := v_policy.max_file_size_bytes;
    v_retention_days := v_policy.retention_days;
    v_ttl_sec := v_policy.signed_url_ttl_seconds;
    v_identity_mode := v_policy.identity_mode;
    v_require_consent := v_policy.require_consent_notice;
  END IF;

  IF v_norm_mime NOT IN ('image/jpeg', 'image/webp') THEN
    RAISE EXCEPTION 'Tipe file tidak diizinkan (hanya image/jpeg atau image/webp).';
  END IF;
  IF COALESCE(p_file_size_bytes, 0) < 1024 OR p_file_size_bytes > v_max_bytes THEN
    RAISE EXCEPTION 'Ukuran file selfie harus antara 1024 dan % byte.', v_max_bytes;
  END IF;
  IF v_norm_hash !~ '^[0-9a-f]{64}$' THEN
    RAISE EXCEPTION 'Digest SHA-256 tidak valid.';
  END IF;
  IF v_require_consent AND NOT COALESCE(p_consent_accepted, false) THEN
    RAISE EXCEPTION 'Persetujuan pemberitahuan privasi UU PDP wajib dikonfirmasi.';
  END IF;

  -- Anti-tampering: block duplicate SHA-256 hash reuse across distinct transactions
  IF EXISTS (
    SELECT 1 FROM public.attendance_selfie_evidence
    WHERE tenant_id = p_tenant_id
      AND sha256_hex = v_norm_hash
      AND evidence_status IN ('UPLOADED', 'LINKED')
      AND idempotency_key <> p_idempotency_key
  ) THEN
    INSERT INTO public.attendance_selfie_audit_logs (tenant_id, actor_user_id, action, outcome, reason)
    VALUES (p_tenant_id, v_uid, 'AUTHORIZE_UPLOAD', 'CONFLICT', 'Duplikasi hash SHA-256 terdeteksi');
    RAISE EXCEPTION 'Foto selfie yang sama sudah pernah digunakan pada transaksi absensi lain.';
  END IF;

  v_verification_status :=
    CASE v_identity_mode
      WHEN 'CAPTURE_ONLY' THEN 'CAPTURE_ONLY'
      WHEN 'MANUAL_VISUAL_REVIEW' THEN 'PENDING_MANUAL_REVIEW'
      WHEN 'FACE_MATCHING' THEN
        CASE WHEN COALESCE(v_policy.is_face_matching_configured, false) THEN 'PENDING_MANUAL_REVIEW'
             ELSE 'FACE_MATCH_UNCONFIGURED' END
      WHEN 'LIVENESS_DETECTION' THEN
        CASE WHEN COALESCE(v_policy.is_liveness_configured, false) THEN 'PENDING_MANUAL_REVIEW'
             ELSE 'LIVENESS_UNCONFIGURED' END
      ELSE 'PENDING_MANUAL_REVIEW'
    END;

  v_ext := CASE WHEN v_norm_mime = 'image/webp' THEN 'webp' ELSE 'jpg' END;
  v_path := p_tenant_id::text || '/' || v_emp_id::text || '/' ||
            to_char(v_now AT TIME ZONE 'Asia/Jakarta', 'YYYY-MM') || '/' ||
            gen_random_uuid()::text || '.' || v_ext;

  INSERT INTO public.attendance_selfie_evidence (
    tenant_id, employee_id, idempotency_key, event_type,
    storage_bucket, storage_object_path, sha256_hex, mime_type,
    file_size_bytes, width_px, height_px, rotation_degrees,
    client_captured_at, evidence_status, verification_status, identity_mode,
    consent_version, consent_accepted_at, retention_until,
    actor_user_id, created_at, updated_at
  ) VALUES (
    p_tenant_id, v_emp_id, p_idempotency_key, p_event_type,
    'attendance-selfies', v_path, v_norm_hash, v_norm_mime,
    p_file_size_bytes, GREATEST(COALESCE(p_width_px, 0), 0), GREATEST(COALESCE(p_height_px, 0), 0),
    CASE WHEN p_rotation_degrees IN (0, 90, 180, 270) THEN p_rotation_degrees ELSE 0 END,
    p_client_captured_at, 'UPLOAD_AUTHORIZED', v_verification_status, v_identity_mode,
    COALESCE(NULLIF(trim(p_consent_version), ''), 'uupdp-selfie-v1'),
    CASE WHEN p_consent_accepted THEN v_now ELSE NULL END,
    v_now + make_interval(days => v_retention_days),
    v_uid, v_now, v_now
  ) RETURNING * INTO v_new;

  INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
  VALUES (p_tenant_id, v_new.id, v_uid, 'AUTHORIZE_UPLOAD', 'SUCCESS', 'Path storage privat diterbitkan');

  RETURN jsonb_build_object(
    'idempotent_replay', false,
    'evidence_id', v_new.id,
    'storage_bucket', v_new.storage_bucket,
    'storage_object_path', v_new.storage_object_path,
    'max_file_size_bytes', v_max_bytes,
    'expires_in_seconds', v_ttl_sec,
    'verification_status', v_new.verification_status
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_authorize_selfie_upload(uuid, text, text, text, integer, text, integer, integer, integer, boolean, text, timestamptz) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_authorize_selfie_upload(uuid, text, text, text, integer, text, integer, integer, integer, boolean, text, timestamptz) TO authenticated;

-- 8b. Confirm private storage upload & verify integrity against authorized metadata
CREATE OR REPLACE FUNCTION public.rpc_confirm_selfie_upload(
  p_tenant_id uuid,
  p_evidence_id uuid,
  p_idempotency_key text,
  p_attendance_record_id uuid DEFAULT NULL,
  p_storage_object_path text DEFAULT NULL,
  p_sha256_hex text DEFAULT NULL,
  p_file_size_bytes integer DEFAULT NULL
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
  v_ev record;
  v_next_status text;
  v_updated record;
BEGIN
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
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid.';
  END IF;

  SELECT * INTO v_ev
  FROM public.attendance_selfie_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Metadata bukti selfie tidak ditemukan.';
  END IF;
  IF v_ev.employee_id <> v_membership.employee_id OR v_ev.idempotency_key <> p_idempotency_key THEN
    RAISE EXCEPTION 'Kepemilikan bukti selfie tidak valid atau idempotency_key tidak cocok.';
  END IF;
  IF p_storage_object_path IS NOT NULL AND p_storage_object_path <> v_ev.storage_object_path THEN
    RAISE EXCEPTION 'Path objek storage tidak sesuai dengan otorisasi server.';
  END IF;
  IF p_sha256_hex IS NOT NULL AND lower(trim(p_sha256_hex)) <> v_ev.sha256_hex THEN
    RAISE EXCEPTION 'Integritas file gagal: SHA-256 tidak cocok dengan otorisasi.';
  END IF;
  IF p_file_size_bytes IS NOT NULL AND p_file_size_bytes <> v_ev.file_size_bytes THEN
    RAISE EXCEPTION 'Integritas file gagal: ukuran file tidak cocok dengan otorisasi.';
  END IF;

  -- Confirm object exists in storage.objects when Storage schema is mounted
  IF EXISTS (
    SELECT 1 FROM information_schema.tables
    WHERE table_schema = 'storage' AND table_name = 'objects'
  ) THEN
    IF NOT EXISTS (
      SELECT 1 FROM storage.objects
      WHERE bucket_id = 'attendance-selfies' AND name = v_ev.storage_object_path
    ) THEN
      INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
      VALUES (p_tenant_id, v_ev.id, v_uid, 'CONFIRM_UPLOAD', 'ERROR', 'Objek storage tidak ditemukan');
      RAISE EXCEPTION 'File selfie belum ditemukan di private storage.';
    END IF;
  END IF;

  IF p_attendance_record_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.attendance_records ar
    WHERE ar.id = p_attendance_record_id
      AND ar.tenant_id = p_tenant_id
      AND ar.employee_id = v_ev.employee_id
  ) THEN
    RAISE EXCEPTION 'Transaksi absensi tidak valid untuk bukti selfie ini.';
  END IF;

  v_next_status := CASE WHEN p_attendance_record_id IS NOT NULL THEN 'LINKED' ELSE 'UPLOADED' END;

  UPDATE public.attendance_selfie_evidence SET
    attendance_record_id = COALESCE(p_attendance_record_id, attendance_record_id),
    uploaded_at = COALESCE(uploaded_at, v_now),
    server_verified_at = v_now,
    evidence_status = v_next_status,
    updated_at = v_now
  WHERE id = v_ev.id
  RETURNING * INTO v_updated;

  INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
  VALUES (p_tenant_id, v_updated.id, v_uid, 'CONFIRM_UPLOAD', 'SUCCESS', format('Terverifikasi (%s)', v_next_status));

  RETURN jsonb_build_object('evidence', to_jsonb(v_updated));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_confirm_selfie_upload(uuid, uuid, text, uuid, text, text, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_confirm_selfie_upload(uuid, uuid, text, uuid, text, text, integer) TO authenticated;

-- 8c. Atomic Check-In linking Phase 02A + 02B + 02C (blocks if required selfie missing)
CREATE OR REPLACE FUNCTION public.rpc_check_in_with_selfie_and_location(
  p_tenant_id uuid,
  p_idempotency_key text,
  p_source_surface text DEFAULT 'ANDROID',
  p_latitude double precision DEFAULT NULL,
  p_longitude double precision DEFAULT NULL,
  p_accuracy_meters double precision DEFAULT NULL,
  p_provider text DEFAULT NULL,
  p_client_mock_indicator boolean DEFAULT false,
  p_location_age_seconds integer DEFAULT NULL,
  p_selfie_evidence_id uuid DEFAULT NULL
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
  v_emp record;
  v_require_selfie boolean := true;
  v_ev record;
  v_att_res jsonb;
  v_record_id uuid;
  v_updated_ev record;
BEGIN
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
    RAISE EXCEPTION 'Keanggotaan atau identitas karyawan tidak valid untuk check-in selfie.';
  END IF;

  SELECT * INTO v_emp FROM public.employees
  WHERE id = v_membership.employee_id AND tenant_id = p_tenant_id LIMIT 1;

  SELECT COALESCE(p.require_selfie_for_check_in, true) INTO v_require_selfie
  FROM public.attendance_selfie_policies p
  WHERE p.tenant_id = p_tenant_id
    AND p.is_active = true
    AND (p.branch_id = v_emp.branch_id OR p.branch_id IS NULL)
  ORDER BY (p.branch_id IS NOT NULL) DESC, p.updated_at DESC
  LIMIT 1;

  v_require_selfie := COALESCE(v_require_selfie, true);

  IF v_require_selfie THEN
    IF p_selfie_evidence_id IS NULL THEN
      RAISE EXCEPTION 'Kebijakan perusahaan mewajibkan bukti selfie yang telah terunggah.';
    END IF;
    SELECT * INTO v_ev
    FROM public.attendance_selfie_evidence
    WHERE id = p_selfie_evidence_id
      AND tenant_id = p_tenant_id
      AND employee_id = v_membership.employee_id
    FOR UPDATE;
    IF NOT FOUND THEN
      RAISE EXCEPTION 'Bukti selfie tidak ditemukan atau milik karyawan/tenant lain.';
    END IF;
    IF v_ev.evidence_status NOT IN ('UPLOADED', 'LINKED') THEN
      RAISE EXCEPTION 'Bukti selfie belum selesai terunggah ke private storage.';
    END IF;
  ELSIF p_selfie_evidence_id IS NOT NULL THEN
    SELECT * INTO v_ev
    FROM public.attendance_selfie_evidence
    WHERE id = p_selfie_evidence_id
      AND tenant_id = p_tenant_id
      AND employee_id = v_membership.employee_id
    FOR UPDATE;
  END IF;

  -- Delegate atomic attendance + geofence check-in to Phase 02B RPC
  v_att_res := public.rpc_check_in_with_location(
    p_tenant_id,
    p_idempotency_key,
    p_source_surface,
    p_latitude,
    p_longitude,
    p_accuracy_meters,
    p_provider,
    p_client_mock_indicator,
    p_location_age_seconds
  );

  v_record_id := NULLIF(v_att_res->'record'->>'id', '')::uuid;

  IF v_ev.id IS NOT NULL AND v_record_id IS NOT NULL THEN
    UPDATE public.attendance_selfie_evidence SET
      attendance_record_id = v_record_id,
      evidence_status = 'LINKED',
      server_verified_at = COALESCE(server_verified_at, v_now),
      updated_at = v_now
    WHERE id = v_ev.id
    RETURNING * INTO v_updated_ev;

    INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
    VALUES (p_tenant_id, v_ev.id, v_uid, 'LINK_ATTENDANCE', 'SUCCESS', format('Terkait record %s', v_record_id));
  END IF;

  RETURN v_att_res || jsonb_build_object(
    'selfie_evidence', CASE WHEN v_updated_ev.id IS NOT NULL THEN to_jsonb(v_updated_ev) ELSE NULL END
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_check_in_with_selfie_and_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer, uuid) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_check_in_with_selfie_and_location(uuid, text, text, double precision, double precision, double precision, text, boolean, integer, uuid) TO authenticated;

-- 8d. Authorize short-lived signed URL read access (Edge Function mints actual signed URL)
CREATE OR REPLACE FUNCTION public.rpc_get_selfie_evidence_access(
  p_tenant_id uuid,
  p_evidence_id uuid,
  p_ttl_seconds integer DEFAULT 120
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_ev record;
  v_target_emp record;
  v_is_self boolean := false;
  v_allowed boolean := false;
  v_ttl integer := LEAST(GREATEST(COALESCE(p_ttl_seconds, 120), 30), 300);
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  SELECT * INTO v_ev
  FROM public.attendance_selfie_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Bukti selfie tidak ditemukan atau lintas-tenant.';
  END IF;
  IF v_ev.evidence_status = 'DELETED' THEN
    RAISE EXCEPTION 'Bukti selfie telah dihapus sesuai kebijakan retensi/privasi.';
  END IF;

  SELECT * INTO v_target_emp FROM public.employees
  WHERE id = v_ev.employee_id AND tenant_id = p_tenant_id LIMIT 1;

  v_is_self := (v_membership.employee_id IS NOT NULL AND v_membership.employee_id = v_ev.employee_id);
  v_allowed := v_is_self
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.review', v_target_emp.branch_id, v_target_emp.department_id, v_target_emp.id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.view_team', v_target_emp.branch_id, v_target_emp.department_id, v_target_emp.id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  IF NOT v_allowed THEN
    INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
    VALUES (p_tenant_id, v_ev.id, v_uid, 'REQUEST_SIGNED_URL', 'DENIED', 'Izin tidak memadai');
    RAISE EXCEPTION 'Akses ditolak: Anda tidak berwenang melihat bukti selfie ini.';
  END IF;

  INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
  VALUES (p_tenant_id, v_ev.id, v_uid, 'REQUEST_SIGNED_URL', 'SUCCESS', format('Signed URL TTL %ss', v_ttl));

  RETURN jsonb_build_object(
    'evidence_id', v_ev.id,
    'storage_bucket', v_ev.storage_bucket,
    'storage_object_path', v_ev.storage_object_path,
    'ttl_seconds', v_ttl,
    'verification_status', v_ev.verification_status
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_get_selfie_evidence_access(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_get_selfie_evidence_access(uuid, uuid, integer) TO authenticated;

-- 8e. Manual visual HR review (distinct from automated face match / liveness)
CREATE OR REPLACE FUNCTION public.rpc_review_selfie_evidence(
  p_tenant_id uuid,
  p_evidence_id uuid,
  p_decision text,
  p_note text DEFAULT ''
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_ev record;
  v_target_emp record;
  v_updated record;
BEGIN
  IF p_decision NOT IN ('VERIFIED_MANUAL', 'REJECTED_MANUAL') THEN
    RAISE EXCEPTION 'Keputusan tinjauan harus VERIFIED_MANUAL atau REJECTED_MANUAL.';
  END IF;

  SELECT * INTO v_ev
  FROM public.attendance_selfie_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Bukti selfie tidak ditemukan.';
  END IF;

  SELECT * INTO v_target_emp FROM public.employees
  WHERE id = v_ev.employee_id AND tenant_id = p_tenant_id LIMIT 1;

  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.review', v_target_emp.branch_id, v_target_emp.department_id, v_target_emp.id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin tinjauan visual selfie diperlukan.';
  END IF;

  IF v_ev.verification_status <> 'PENDING_MANUAL_REVIEW' THEN
    RAISE EXCEPTION 'Hanya bukti berstatus PENDING_MANUAL_REVIEW yang dapat ditinjau.';
  END IF;

  UPDATE public.attendance_selfie_evidence SET
    verification_status = p_decision,
    reviewed_by_user_id = v_uid,
    reviewed_at = v_now,
    review_note = NULLIF(trim(COALESCE(p_note, '')), ''),
    updated_at = v_now
  WHERE id = v_ev.id
  RETURNING * INTO v_updated;

  INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
  VALUES (p_tenant_id, v_ev.id, v_uid, 'MANUAL_REVIEW', 'SUCCESS', format('Keputusan: %s', p_decision));

  RETURN jsonb_build_object('evidence', to_jsonb(v_updated));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_review_selfie_evidence(uuid, uuid, text, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_review_selfie_evidence(uuid, uuid, text, text) TO authenticated;

-- 8f. Mark selfie deleted for UU PDP retention / privacy deletion (Edge removes storage object)
CREATE OR REPLACE FUNCTION public.rpc_mark_selfie_deleted(
  p_tenant_id uuid,
  p_evidence_id uuid,
  p_reason text DEFAULT 'RETENTION_POLICY'
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_ev record;
  v_updated record;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.delete', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin penghapusan bukti selfie diperlukan.';
  END IF;

  SELECT * INTO v_ev
  FROM public.attendance_selfie_evidence
  WHERE id = p_evidence_id AND tenant_id = p_tenant_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Bukti selfie tidak ditemukan.';
  END IF;

  UPDATE public.attendance_selfie_evidence SET
    evidence_status = 'DELETED',
    deleted_by_user_id = v_uid,
    deleted_at = v_now,
    deletion_reason = COALESCE(NULLIF(trim(p_reason), ''), 'RETENTION_POLICY'),
    updated_at = v_now
  WHERE id = v_ev.id
  RETURNING * INTO v_updated;

  INSERT INTO public.attendance_selfie_audit_logs (tenant_id, evidence_id, actor_user_id, action, outcome, reason)
  VALUES (p_tenant_id, v_ev.id, v_uid, 'DELETE_EVIDENCE', 'SUCCESS', v_updated.deletion_reason);

  RETURN jsonb_build_object(
    'evidence_id', v_updated.id,
    'storage_bucket', v_updated.storage_bucket,
    'storage_object_path', v_updated.storage_object_path,
    'evidence_status', v_updated.evidence_status
  );
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_mark_selfie_deleted(uuid, uuid, text) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_mark_selfie_deleted(uuid, uuid, text) TO authenticated;

-- 8g. List selfie metadata (strictly self or authorized scope)
CREATE OR REPLACE FUNCTION public.rpc_list_selfie_evidence(
  p_tenant_id uuid,
  p_employee_id uuid DEFAULT NULL,
  p_limit integer DEFAULT 30
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_membership record;
  v_target_emp_id uuid;
  v_target_emp record;
  v_allowed boolean := false;
  v_rows jsonb;
BEGIN
  SELECT m.* INTO v_membership
  FROM public.memberships m
  WHERE m.user_id = v_uid
    AND m.tenant_id = p_tenant_id
    AND m.is_active = true
    AND m.lifecycle_state = 'ACTIVE'
    AND m.status = 'ACTIVE'
    AND (m.expires_at IS NULL OR m.expires_at > now())
  LIMIT 1;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'Akses ditolak: keanggotaan tenant tidak aktif.';
  END IF;

  v_target_emp_id := COALESCE(p_employee_id, v_membership.employee_id);
  IF v_target_emp_id IS NULL THEN
    RETURN jsonb_build_object('evidence', '[]'::jsonb);
  END IF;

  SELECT * INTO v_target_emp FROM public.employees
  WHERE id = v_target_emp_id AND tenant_id = p_tenant_id LIMIT 1;

  v_allowed := (v_membership.employee_id IS NOT NULL AND v_target_emp_id = v_membership.employee_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.review', v_target_emp.branch_id, v_target_emp.department_id, v_target_emp_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.view_team', v_target_emp.branch_id, v_target_emp.department_id, v_target_emp_id)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL);

  IF NOT v_allowed THEN
    RAISE EXCEPTION 'Akses ditolak: tidak berwenang melihat daftar bukti selfie karyawan ini.';
  END IF;

  SELECT COALESCE(jsonb_agg(to_jsonb(ev) ORDER BY ev.created_at DESC), '[]'::jsonb)
  INTO v_rows
  FROM (
    SELECT *
    FROM public.attendance_selfie_evidence
    WHERE tenant_id = p_tenant_id
      AND employee_id = v_target_emp_id
    ORDER BY created_at DESC
    LIMIT LEAST(GREATEST(COALESCE(p_limit, 30), 1), 100)
  ) ev;

  RETURN jsonb_build_object('evidence', v_rows);
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_list_selfie_evidence(uuid, uuid, integer) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_list_selfie_evidence(uuid, uuid, integer) TO authenticated;

-- 8h. Upsert selfie policy (rejects unconfigured biometrics & enforces biometric_storage_enabled = false)
CREATE OR REPLACE FUNCTION public.rpc_upsert_selfie_policy(
  p_tenant_id uuid,
  p_policy_id uuid DEFAULT NULL,
  p_branch_id uuid DEFAULT NULL,
  p_policy_name text DEFAULT 'Kebijakan Selfie Standar',
  p_require_selfie_for_check_in boolean DEFAULT true,
  p_require_selfie_for_check_out boolean DEFAULT false,
  p_identity_mode text DEFAULT 'MANUAL_VISUAL_REVIEW',
  p_max_file_size_bytes integer DEFAULT 1048576,
  p_retention_days integer DEFAULT 90,
  p_signed_url_ttl_seconds integer DEFAULT 120,
  p_require_consent_notice boolean DEFAULT true,
  p_consent_version text DEFAULT 'uupdp-selfie-v1',
  p_is_active boolean DEFAULT true
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public, auth
AS $$
DECLARE
  v_uid uuid := auth.uid();
  v_now timestamptz := now();
  v_row record;
BEGIN
  IF NOT (
    public.rpc_check_tenant_permission_v2(p_tenant_id, 'attendance.selfie.policy.manage', NULL, NULL, NULL)
    OR public.rpc_check_tenant_permission_v2(p_tenant_id, 'tenant.manage', NULL, NULL, NULL)
  ) THEN
    RAISE EXCEPTION 'Akses ditolak: izin kebijakan selfie diperlukan.';
  END IF;

  IF p_identity_mode IN ('FACE_MATCHING', 'LIVENESS_DETECTION') THEN
    RAISE EXCEPTION 'Mode % belum dikonfigurasi dan memerlukan evaluasi akurasi serta persetujuan legal UU PDP.', p_identity_mode;
  END IF;
  IF p_identity_mode NOT IN ('CAPTURE_ONLY', 'MANUAL_VISUAL_REVIEW') THEN
    RAISE EXCEPTION 'Mode verifikasi identitas tidak valid.';
  END IF;
  IF p_max_file_size_bytes NOT BETWEEN 65536 AND 2097152 THEN
    RAISE EXCEPTION 'Batas ukuran file harus antara 64 KB dan 2 MB.';
  END IF;
  IF p_retention_days NOT BETWEEN 30 AND 1825 THEN
    RAISE EXCEPTION 'Masa retensi foto selfie harus antara 30 dan 1825 hari.';
  END IF;
  IF p_signed_url_ttl_seconds NOT BETWEEN 30 AND 300 THEN
    RAISE EXCEPTION 'Masa berlaku signed URL harus antara 30 dan 300 detik.';
  END IF;

  IF p_branch_id IS NOT NULL AND NOT EXISTS (
    SELECT 1 FROM public.branches b WHERE b.id = p_branch_id AND b.tenant_id = p_tenant_id
  ) THEN
    RAISE EXCEPTION 'Cabang tidak ditemukan dalam tenant aktif.';
  END IF;

  IF p_policy_id IS NOT NULL THEN
    UPDATE public.attendance_selfie_policies SET
      branch_id = p_branch_id,
      policy_name = COALESCE(NULLIF(trim(p_policy_name), ''), policy_name),
      require_selfie_for_check_in = COALESCE(p_require_selfie_for_check_in, require_selfie_for_check_in),
      require_selfie_for_check_out = COALESCE(p_require_selfie_for_check_out, require_selfie_for_check_out),
      identity_mode = p_identity_mode,
      max_file_size_bytes = p_max_file_size_bytes,
      retention_days = p_retention_days,
      signed_url_ttl_seconds = p_signed_url_ttl_seconds,
      require_consent_notice = COALESCE(p_require_consent_notice, require_consent_notice),
      consent_version = COALESCE(NULLIF(trim(p_consent_version), ''), consent_version),
      biometric_storage_enabled = false,
      is_active = COALESCE(p_is_active, is_active),
      updated_by = v_uid,
      updated_at = v_now
    WHERE id = p_policy_id AND tenant_id = p_tenant_id
    RETURNING * INTO v_row;
  END IF;

  IF v_row.id IS NULL THEN
    INSERT INTO public.attendance_selfie_policies (
      tenant_id, branch_id, policy_name,
      require_selfie_for_check_in, require_selfie_for_check_out,
      identity_mode, max_file_size_bytes, retention_days, signed_url_ttl_seconds,
      require_consent_notice, consent_version, biometric_storage_enabled,
      is_active, updated_by, created_at, updated_at
    ) VALUES (
      p_tenant_id, p_branch_id, COALESCE(NULLIF(trim(p_policy_name), ''), 'Kebijakan Selfie Standar'),
      COALESCE(p_require_selfie_for_check_in, true), COALESCE(p_require_selfie_for_check_out, false),
      p_identity_mode, p_max_file_size_bytes, p_retention_days, p_signed_url_ttl_seconds,
      COALESCE(p_require_consent_notice, true), COALESCE(NULLIF(trim(p_consent_version), ''), 'uupdp-selfie-v1'),
      false, COALESCE(p_is_active, true), v_uid, v_now, v_now
    ) RETURNING * INTO v_row;
  END IF;

  RETURN jsonb_build_object('policy', to_jsonb(v_row));
END;
$$;

REVOKE ALL ON FUNCTION public.rpc_upsert_selfie_policy(uuid, uuid, uuid, text, boolean, boolean, text, integer, integer, integer, boolean, text, boolean) FROM PUBLIC, anon;
GRANT EXECUTE ON FUNCTION public.rpc_upsert_selfie_policy(uuid, uuid, uuid, text, boolean, boolean, text, integer, integer, integer, boolean, text, boolean) TO authenticated;
