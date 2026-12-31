// NexHR Phase 02A–02E — Attendance Core + Geofencing + Selfie + Shift + Late/Early/Absence Gateway (Supabase Edge Function)
// Security guarantees:
// - Strictly verifies caller Bearer JWT via Supabase Auth (never trusts client user/employee/role/timestamp).
// - Executes atomic PostgreSQL RPCs under the caller's JWT so RLS + SECURITY DEFINER guards apply.
// - Explicit CORS origin allowlist (no wildcard in production).
// - Never logs Authorization headers or sensitive tokens.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SUPABASE_ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const ALLOWED_ORIGINS = (Deno.env.get("ALLOWED_CORS_ORIGINS") ?? "")
  .split(",")
  .map((s) => s.trim())
  .filter(Boolean);

function corsHeaders(origin: string | null): Record<string, string> {
  const allowed = origin && ALLOWED_ORIGINS.includes(origin) ? origin : ALLOWED_ORIGINS[0] ?? "";
  return {
    "Access-Control-Allow-Origin": allowed,
    "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
    "Access-Control-Allow-Methods": "POST, OPTIONS",
    "Content-Type": "application/json",
  };
}

function jsonResponse(body: unknown, status: number, origin: string | null): Response {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders(origin) });
}

Deno.serve(async (req: Request) => {
  const origin = req.headers.get("origin");
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders(origin) });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "Method not allowed" }, 405, origin);
  }
  if (!SUPABASE_URL || !SUPABASE_ANON_KEY) {
    return jsonResponse({ error: "BLOCKED: Supabase environment is not configured." }, 503, origin);
  }

  const authHeader = req.headers.get("authorization") ?? "";
  if (!authHeader.startsWith("Bearer ")) {
    return jsonResponse({ error: "Unauthorized: missing Bearer token" }, 401, origin);
  }

  const supabase = createClient(SUPABASE_URL, SUPABASE_ANON_KEY, {
    global: { headers: { Authorization: authHeader } },
    auth: { persistSession: false, autoRefreshToken: false },
  });

  const { data: userData, error: userErr } = await supabase.auth.getUser();
  if (userErr || !userData?.user) {
    return jsonResponse({ error: "Unauthorized: invalid or expired session" }, 401, origin);
  }

  let payload: Record<string, unknown>;
  try {
    payload = await req.json();
  } catch {
    return jsonResponse({ error: "Invalid JSON payload" }, 400, origin);
  }

  const isUuid = (v: string): boolean =>
    /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
  const isIsoDate = (v: string): boolean => /^\d{4}-\d{2}-\d{2}$/.test(v);
  const action = String(payload.action ?? "").trim();
  const tenantId = String(payload.tenant_id ?? "").trim();
  if (!isUuid(tenantId)) {
    return jsonResponse({ error: "Valid UUID tenant_id is required" }, 400, origin);
  }

  try {
    switch (action) {
      case "validate_eligibility": {
        const { data, error } = await supabase.rpc("rpc_validate_attendance_eligibility", {
          p_tenant_id: tenantId,
          p_work_date: payload.work_date ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_today": {
        const { data, error } = await supabase.rpc("rpc_get_today_attendance", {
          p_tenant_id: tenantId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "check_in": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        // NOTE: Intentionally ignores any client-supplied timestamp!
        const { data, error } = await supabase.rpc("rpc_check_in", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_source_surface: String(payload.source_surface ?? "ANDROID"),
          p_workplace_name: String(payload.workplace_name ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "check_out": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_check_out", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_source_surface: String(payload.source_surface ?? "ANDROID"),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_history": {
        const { data, error } = await supabase.rpc("rpc_get_attendance_history", {
          p_tenant_id: tenantId,
          p_limit: Number(payload.limit ?? 30),
          p_offset: Number(payload.offset ?? 0),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_detail": {
        const recordId = String(payload.record_id ?? "").trim();
        if (!recordId) return jsonResponse({ error: "record_id is required" }, 400, origin);
        const { data, error } = await supabase.rpc("rpc_get_attendance_detail", {
          p_tenant_id: tenantId,
          p_record_id: recordId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_summary": {
        const { data, error } = await supabase.rpc("rpc_get_attendance_summary", {
          p_tenant_id: tenantId,
          p_employee_id: payload.employee_id ?? null,
          p_year: payload.year ?? null,
          p_month: payload.month ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_employee_attendance": {
        const employeeId = String(payload.employee_id ?? "").trim();
        if (!employeeId) return jsonResponse({ error: "employee_id is required" }, 400, origin);
        const { data, error } = await supabase.rpc("rpc_get_employee_attendance", {
          p_tenant_id: tenantId,
          p_employee_id: employeeId,
          p_from_date: payload.from_date ?? null,
          p_to_date: payload.to_date ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_team_attendance": {
        const { data, error } = await supabase.rpc("rpc_get_team_attendance", {
          p_tenant_id: tenantId,
          p_work_date: payload.work_date ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_work_locations": {
        const { data, error } = await supabase.rpc("rpc_list_work_locations", {
          p_tenant_id: tenantId,
          p_include_inactive: Boolean(payload.include_inactive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_work_location": {
        const { data, error } = await supabase.rpc("rpc_upsert_work_location_v2", {
          p_tenant_id: tenantId,
          p_location_id: payload.location_id ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_name: payload.name ?? null,
          p_location_type: payload.location_type ?? "BRANCH",
          p_address: payload.address ?? "",
          p_description: payload.description ?? null,
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_geofence_radius_meters: Number(payload.geofence_radius_meters ?? 100),
          p_max_accuracy_meters: Number(payload.max_accuracy_meters ?? 50),
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_date: payload.effective_date ?? null,
          p_effective_until: payload.effective_until ?? null,
          p_is_active: Boolean(payload.is_active ?? true),
          p_code: payload.code ?? null,
          p_geometry_type: String(payload.geometry_type ?? "CIRCLE"),
          p_polygon_coordinates: Array.isArray(payload.polygon_coordinates) ? payload.polygon_coordinates : [],
          p_priority: Number(payload.priority ?? 0),
          p_nested_parent_id: payload.nested_parent_id ?? null,
          p_allowed_departments: Array.isArray(payload.allowed_departments) ? payload.allowed_departments : [],
          p_allowed_employee_groups: Array.isArray(payload.allowed_employee_groups) ? payload.allowed_employee_groups : [],
          p_allowed_shift_ids: Array.isArray(payload.allowed_shift_ids) ? payload.allowed_shift_ids : [],
          p_is_temporary: Boolean(payload.is_temporary ?? false),
          p_change_summary: payload.change_summary ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "assign_work_location": {
        const employeeId = String(payload.employee_id ?? "").trim();
        const workLocationId = String(payload.work_location_id ?? "").trim();
        if (!employeeId || !workLocationId) {
          return jsonResponse({ error: "employee_id and work_location_id are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_assign_employee_work_location", {
          p_tenant_id: tenantId,
          p_employee_id: employeeId,
          p_work_location_id: workLocationId,
          p_is_primary: Boolean(payload.is_primary ?? false),
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "evaluate_location": {
        // Security: intentionally ignores any client-claimed `is_inside_geofence`, `risk_score`, or `server_recorded_at`!
        const { data, error } = await supabase.rpc("rpc_evaluate_attendance_location_v2", {
          p_tenant_id: tenantId,
          p_event_type: String(payload.event_type ?? "EVALUATION"),
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_accuracy_meters: payload.accuracy_meters ?? null,
          p_provider: payload.provider ?? null,
          p_client_mock_indicator: Boolean(payload.client_mock_indicator ?? false),
          p_location_age_seconds: payload.location_age_seconds ?? null,
          p_sample_count: Number(payload.sample_count ?? 1),
          p_sample_spread_meters: payload.sample_spread_meters ?? null,
          p_device_ref_hash: payload.device_ref_hash ?? null,
          p_shift_id: payload.shift_id ?? null,
          p_work_date: payload.work_date ?? null,
          p_department_id: payload.department_id ?? null,
          p_employee_group: payload.employee_group ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "check_in_with_location": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        // Security: ignores any client `is_inside_geofence` or `client_timestamp`.
        const { data, error } = await supabase.rpc("rpc_check_in_with_location", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_source_surface: String(payload.source_surface ?? "ANDROID"),
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_accuracy_meters: payload.accuracy_meters ?? null,
          p_provider: payload.provider ?? null,
          p_client_mock_indicator: Boolean(payload.client_mock_indicator ?? false),
          p_location_age_seconds: payload.location_age_seconds ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "check_out_with_location": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_check_out_with_location", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_source_surface: String(payload.source_surface ?? "ANDROID"),
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_accuracy_meters: payload.accuracy_meters ?? null,
          p_provider: payload.provider ?? null,
          p_client_mock_indicator: Boolean(payload.client_mock_indicator ?? false),
          p_location_age_seconds: payload.location_age_seconds ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "set_work_location_active": {
        const locationId = String(payload.location_id ?? "").trim();
        if (!locationId) {
          return jsonResponse({ error: "location_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_set_work_location_active", {
          p_tenant_id: tenantId,
          p_location_id: locationId,
          p_is_active: Boolean(payload.is_active ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_geofence_policy": {
        const { data, error } = await supabase.rpc("rpc_upsert_geofence_policy", {
          p_tenant_id: tenantId,
          p_policy_id: payload.policy_id ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_policy_name: String(payload.policy_name ?? "Kebijakan Geofence Standar"),
          p_require_gps_for_check_in: Boolean(payload.require_gps_for_check_in ?? true),
          p_require_gps_for_check_out: Boolean(payload.require_gps_for_check_out ?? false),
          p_require_same_location_on_check_out: Boolean(payload.require_same_location_on_check_out ?? false),
          p_restrict_to_assigned_locations: Boolean(payload.restrict_to_assigned_locations ?? true),
          p_allow_branch_fallback: Boolean(payload.allow_branch_fallback ?? true),
          p_max_accuracy_meters: Number(payload.max_accuracy_meters ?? 50),
          p_max_location_age_seconds: Number(payload.max_location_age_seconds ?? 120),
          p_outside_geofence_action: String(payload.outside_geofence_action ?? "REJECT"),
          p_inaccurate_gps_action: String(payload.inaccurate_gps_action ?? "REJECT"),
          p_unavailable_gps_action: String(payload.unavailable_gps_action ?? "REJECT"),
          p_spoofing_review_threshold: Number(payload.spoofing_review_threshold ?? 40),
          p_max_travel_speed_kmh: Number(payload.max_travel_speed_kmh ?? 180),
          p_retention_days: Number(payload.retention_days ?? 180),
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_location_events": {
        const { data, error } = await supabase.rpc("rpc_list_location_events", {
          p_tenant_id: tenantId,
          p_employee_id: payload.employee_id ?? null,
          p_limit: Number(payload.limit ?? 50),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "review_location_event": {
        const eventId = String(payload.event_id ?? "").trim();
        const decision = String(payload.review_decision ?? "").trim();
        if (!eventId || !decision) {
          return jsonResponse({ error: "event_id and review_decision are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_review_location_event", {
          p_tenant_id: tenantId,
          p_event_id: eventId,
          p_review_decision: decision,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_geofence_versions": {
        const { data, error } = await supabase.rpc("rpc_list_geofence_versions", {
          p_tenant_id: tenantId,
          p_work_location_id: payload.work_location_id ?? null,
          p_limit: Number(payload.limit ?? 50),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_geofence_audit_logs": {
        const { data, error } = await supabase.rpc("rpc_list_geofence_audit_logs", {
          p_tenant_id: tenantId,
          p_limit: Number(payload.limit ?? 100),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_geofence_fraud_events": {
        const { data, error } = await supabase.rpc("rpc_list_geofence_fraud_events", {
          p_tenant_id: tenantId,
          p_only_pending: Boolean(payload.only_pending ?? false),
          p_limit: Number(payload.limit ?? 50),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "review_geofence_fraud_event": {
        const fraudEventId = String(payload.fraud_event_id ?? "").trim();
        const decision = String(payload.review_decision ?? "").trim();
        if (!fraudEventId || !decision) {
          return jsonResponse({ error: "fraud_event_id and review_decision are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_review_geofence_fraud_event", {
          p_tenant_id: tenantId,
          p_fraud_event_id: fraudEventId,
          p_review_decision: decision,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sync_offline_geofence": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        // Security: ignores any client `is_inside_geofence`, `risk_score`, or `server_received_at`.
        const { data, error } = await supabase.rpc("rpc_sync_offline_geofence_submission", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_event_type: String(payload.event_type ?? "CHECK_IN"),
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_accuracy_meters: payload.accuracy_meters ?? null,
          p_provider: payload.provider ?? null,
          p_client_mock_indicator: Boolean(payload.client_mock_indicator ?? false),
          p_location_captured_at: payload.location_captured_at ?? null,
          p_device_submitted_at: payload.device_submitted_at ?? null,
          p_sample_count: Number(payload.sample_count ?? 1),
          p_sample_spread_meters: payload.sample_spread_meters ?? null,
          p_device_ref_hash: payload.device_ref_hash ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "authorize_selfie_upload": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        // Security: ignores any client-claimed face match, liveness, or storage path!
        const { data, error } = await supabase.rpc("rpc_authorize_selfie_upload", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_event_type: String(payload.event_type ?? "CHECK_IN"),
          p_mime_type: String(payload.mime_type ?? "image/jpeg"),
          p_file_size_bytes: Number(payload.file_size_bytes ?? 0),
          p_sha256_hex: String(payload.sha256_hex ?? ""),
          p_width_px: Number(payload.width_px ?? 0),
          p_height_px: Number(payload.height_px ?? 0),
          p_rotation_degrees: Number(payload.rotation_degrees ?? 0),
          p_consent_accepted: Boolean(payload.consent_accepted ?? false),
          p_consent_version: String(payload.consent_version ?? "uupdp-selfie-v1"),
          p_client_captured_at: payload.client_captured_at ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        const objectPath = String((data as Record<string, unknown>)?.storage_object_path ?? "");
        const bucket = String((data as Record<string, unknown>)?.storage_bucket ?? "attendance-selfies");
        let signedUploadUrl: string | null = null;
        if (objectPath && !(data as Record<string, unknown>)?.idempotent_replay) {
          const uploadRes = await supabase.storage.from(bucket).createSignedUploadUrl(objectPath);
          if (uploadRes.error) {
            return jsonResponse({ error: uploadRes.error.message }, 502, origin);
          }
          signedUploadUrl = uploadRes.data?.signedUrl ?? null;
        }
        return jsonResponse({ ...(data as Record<string, unknown>), signed_upload_url: signedUploadUrl }, 200, origin);
      }
      case "confirm_selfie_upload": {
        const evidenceId = String(payload.evidence_id ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!evidenceId || !idempotencyKey) {
          return jsonResponse({ error: "evidence_id and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_confirm_selfie_upload", {
          p_tenant_id: tenantId,
          p_evidence_id: evidenceId,
          p_idempotency_key: idempotencyKey,
          p_attendance_record_id: payload.attendance_record_id ?? null,
          p_storage_object_path: payload.storage_object_path ?? null,
          p_sha256_hex: payload.sha256_hex ?? null,
          p_file_size_bytes: payload.file_size_bytes ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "check_in_with_selfie": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        // Security: ignores any client `is_inside_geofence`, `is_face_matched`, `liveness_passed`, or `client_timestamp`.
        const { data, error } = await supabase.rpc("rpc_check_in_with_selfie_and_location", {
          p_tenant_id: tenantId,
          p_idempotency_key: idempotencyKey,
          p_source_surface: String(payload.source_surface ?? "ANDROID"),
          p_latitude: payload.latitude ?? null,
          p_longitude: payload.longitude ?? null,
          p_accuracy_meters: payload.accuracy_meters ?? null,
          p_provider: payload.provider ?? null,
          p_client_mock_indicator: Boolean(payload.client_mock_indicator ?? false),
          p_location_age_seconds: payload.location_age_seconds ?? null,
          p_selfie_evidence_id: payload.selfie_evidence_id ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_selfie_signed_url": {
        const evidenceId = String(payload.evidence_id ?? "").trim();
        if (!evidenceId) {
          return jsonResponse({ error: "evidence_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_selfie_evidence_access", {
          p_tenant_id: tenantId,
          p_evidence_id: evidenceId,
          p_ttl_seconds: Number(payload.ttl_seconds ?? 120),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        const rec = data as Record<string, unknown>;
        const bucket = String(rec.storage_bucket ?? "attendance-selfies");
        const path = String(rec.storage_object_path ?? "");
        const ttl = Number(rec.ttl_seconds ?? 120);
        const signed = await supabase.storage.from(bucket).createSignedUrl(path, ttl);
        if (signed.error) {
          return jsonResponse({ error: signed.error.message }, 502, origin);
        }
        return jsonResponse({ ...rec, signed_url: signed.data?.signedUrl ?? null }, 200, origin);
      }
      case "review_selfie_evidence": {
        const evidenceId = String(payload.evidence_id ?? "").trim();
        const decision = String(payload.decision ?? "").trim();
        if (!evidenceId || !decision) {
          return jsonResponse({ error: "evidence_id and decision are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_review_selfie_evidence", {
          p_tenant_id: tenantId,
          p_evidence_id: evidenceId,
          p_decision: decision,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "delete_selfie_evidence": {
        const evidenceId = String(payload.evidence_id ?? "").trim();
        if (!evidenceId) {
          return jsonResponse({ error: "evidence_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_mark_selfie_deleted", {
          p_tenant_id: tenantId,
          p_evidence_id: evidenceId,
          p_reason: String(payload.reason ?? "RETENTION_POLICY"),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        const rec = data as Record<string, unknown>;
        const bucket = String(rec.storage_bucket ?? "attendance-selfies");
        const path = String(rec.storage_object_path ?? "");
        if (path) {
          await supabase.storage.from(bucket).remove([path]);
        }
        return jsonResponse(data, 200, origin);
      }
      case "list_selfie_evidence": {
        const { data, error } = await supabase.rpc("rpc_list_selfie_evidence", {
          p_tenant_id: tenantId,
          p_employee_id: payload.employee_id ?? null,
          p_limit: Number(payload.limit ?? 30),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_selfie_policy": {
        const { data, error } = await supabase.rpc("rpc_upsert_selfie_policy", {
          p_tenant_id: tenantId,
          p_policy_id: payload.policy_id ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_policy_name: String(payload.policy_name ?? "Kebijakan Selfie Standar"),
          p_require_selfie_for_check_in: Boolean(payload.require_selfie_for_check_in ?? true),
          p_require_selfie_for_check_out: Boolean(payload.require_selfie_for_check_out ?? false),
          p_identity_mode: String(payload.identity_mode ?? "MANUAL_VISUAL_REVIEW"),
          p_max_file_size_bytes: Number(payload.max_file_size_bytes ?? 1048576),
          p_retention_days: Number(payload.retention_days ?? 90),
          p_signed_url_ttl_seconds: Number(payload.signed_url_ttl_seconds ?? 120),
          p_require_consent_notice: Boolean(payload.require_consent_notice ?? true),
          p_consent_version: String(payload.consent_version ?? "uupdp-selfie-v1"),
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_shift_definition": {
        const { data, error } = await supabase.rpc("rpc_upsert_shift_definition", {
          p_tenant_id: tenantId,
          p_shift_id: payload.shift_id ?? null,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_shift_type: String(payload.shift_type ?? "REGULAR"),
          p_start_time: String(payload.start_time ?? "08:00"),
          p_end_time: String(payload.end_time ?? "17:00"),
          p_break_minutes: Number(payload.break_minutes ?? 60),
          p_deduct_break_from_work: Boolean(payload.deduct_break_from_work ?? true),
          p_work_duration_target_minutes: Number(payload.work_duration_target_minutes ?? 480),
          p_check_in_tolerance_minutes: Number(payload.check_in_tolerance_minutes ?? 15),
          p_check_out_tolerance_minutes: Number(payload.check_out_tolerance_minutes ?? 0),
          p_grace_period_minutes: Number(payload.grace_period_minutes ?? 5),
          p_applicable_days: Array.isArray(payload.applicable_days) ? payload.applicable_days : [1, 2, 3, 4, 5],
          p_is_overnight: Boolean(payload.is_overnight ?? false),
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_date: payload.effective_date ?? null,
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_shift_definitions": {
        const { data, error } = await supabase.rpc("rpc_list_shift_definitions", {
          p_tenant_id: tenantId,
          p_include_inactive: Boolean(payload.include_inactive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_work_schedule": {
        const { data, error } = await supabase.rpc("rpc_upsert_work_schedule", {
          p_tenant_id: tenantId,
          p_schedule_id: payload.schedule_id ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_default_shift_id: payload.default_shift_id ?? null,
          p_working_days: Array.isArray(payload.working_days) ? payload.working_days : [1, 2, 3, 4, 5],
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_from: payload.effective_from ?? null,
          p_effective_to: payload.effective_to ?? null,
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "assign_work_schedule": {
        const { data, error } = await supabase.rpc("rpc_assign_work_schedule", {
          p_tenant_id: tenantId,
          p_scope_type: String(payload.scope_type ?? "EMPLOYEE"),
          p_scope_target_id: payload.scope_target_id ?? null,
          p_shift_id: payload.shift_id ?? null,
          p_effective_from: payload.effective_from ?? null,
          p_effective_to: payload.effective_to ?? null,
          p_work_schedule_id: payload.work_schedule_id ?? null,
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "resolve_assigned_shifts_for_month": {
        const year = Number(payload.year);
        const month = Number(payload.month);
        if (!Number.isInteger(year) || year < 2000 || year > 2100 ||
            !Number.isInteger(month) || month < 1 || month > 12) {
          return jsonResponse({ error: "year/month is invalid" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_resolve_assigned_shifts_for_month", {
          p_tenant_id: tenantId,
          p_year: year,
          p_month: month,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "resolve_assigned_shift": {
        const { data, error } = await supabase.rpc("rpc_resolve_assigned_shift", {
          p_tenant_id: tenantId,
          p_employee_id: payload.employee_id ?? null,
          p_work_date: payload.work_date ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_schedule_exception": {
        const { data, error } = await supabase.rpc("rpc_upsert_schedule_exception", {
          p_tenant_id: tenantId,
          p_exception_date: payload.exception_date ?? null,
          p_exception_type: String(payload.exception_type ?? "TEMPORARY_SHIFT"),
          p_employee_id: payload.employee_id ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_override_shift_id: payload.override_shift_id ?? null,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "record_attendance_break": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_record_attendance_break", {
          p_tenant_id: tenantId,
          p_attendance_record_id: payload.attendance_record_id ?? null,
          p_event_type: String(payload.event_type ?? "START"),
          p_idempotency_key: idempotencyKey,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "reconcile_attendance_time": {
        const { data, error } = await supabase.rpc("rpc_reconcile_attendance_time", {
          p_tenant_id: tenantId,
          p_attendance_record_id: payload.attendance_record_id ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_schedule_history": {
        const { data, error } = await supabase.rpc("rpc_list_schedule_history", {
          p_tenant_id: tenantId,
          p_scope_target_id: payload.scope_target_id ?? null,
          p_limit: Number(payload.limit ?? 50),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "detect_attendance_exceptions": {
        const { data, error } = await supabase.rpc("rpc_detect_and_sync_attendance_exceptions", {
          p_tenant_id: tenantId,
          p_work_date: payload.work_date ?? null,
          p_employee_id: payload.employee_id ?? null,
          p_idempotency_key: payload.idempotency_key ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_attendance_exceptions": {
        const { data, error } = await supabase.rpc("rpc_list_attendance_exceptions", {
          p_tenant_id: tenantId,
          p_domain: payload.domain ?? null,
          p_status: payload.status ?? null,
          p_branch_id: payload.branch_id ?? null,
          p_department_id: payload.department_id ?? null,
          p_employee_id: payload.employee_id ?? null,
          p_from_date: payload.from_date ?? null,
          p_to_date: payload.to_date ?? null,
          p_limit: Number(payload.limit ?? 30),
          p_offset: Number(payload.offset ?? 0),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "submit_exception_clarification": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_exception_clarification", {
          p_tenant_id: tenantId,
          p_exception_id: payload.exception_id ?? null,
          p_request_kind: String(payload.request_kind ?? "LATE_CLARIFICATION"),
          p_absence_category: String(payload.absence_category ?? "PERSONAL_LEAVE"),
          p_reason_category: String(payload.reason_category ?? "OTHER"),
          p_reason_detail: String(payload.reason_detail ?? ""),
          p_idempotency_key: idempotencyKey,
          p_start_date: payload.start_date ?? null,
          p_end_date: payload.end_date ?? null,
          p_work_date: payload.work_date ?? null,
          p_shift_id: payload.shift_id ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "review_attendance_exception": {
        const exceptionId = String(payload.exception_id ?? "").trim();
        const decision = String(payload.decision ?? "").trim();
        if (!exceptionId || !decision) {
          return jsonResponse({ error: "exception_id and decision are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_review_attendance_exception", {
          p_tenant_id: tenantId,
          p_exception_id: exceptionId,
          p_decision: decision,
          p_reason: String(payload.reason ?? ""),
          p_hr_note: payload.hr_note ?? null,
          p_idempotency_key: payload.idempotency_key ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "authorize_exception_document": {
        const exceptionId = String(payload.exception_id ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!exceptionId || !idempotencyKey) {
          return jsonResponse({ error: "exception_id and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_authorize_exception_document_upload", {
          p_tenant_id: tenantId,
          p_exception_id: exceptionId,
          p_file_name: String(payload.file_name ?? "lampiran.pdf"),
          p_mime_type: String(payload.mime_type ?? "application/pdf"),
          p_file_size_bytes: Number(payload.file_size_bytes ?? 0),
          p_sha256_hex: String(payload.sha256_hex ?? ""),
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        const rec = data as Record<string, unknown>;
        const path = String(rec.storage_object_path ?? "");
        const bucket = String(rec.bucket_id ?? "attendance-exception-docs");
        let signedUploadUrl: string | null = null;
        if (path && !rec.idempotent_replay) {
          const uploadRes = await supabase.storage.from(bucket).createSignedUploadUrl(path);
          if (uploadRes.error) return jsonResponse({ error: uploadRes.error.message }, 502, origin);
          signedUploadUrl = uploadRes.data?.signedUrl ?? null;
        }
        return jsonResponse({ ...rec, signed_upload_url: signedUploadUrl }, 200, origin);
      }
      case "confirm_exception_document": {
        const documentId = String(payload.document_id ?? "").trim();
        if (!documentId) {
          return jsonResponse({ error: "document_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_confirm_exception_document_upload", {
          p_tenant_id: tenantId,
          p_document_id: documentId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_exception_summary": {
        const { data, error } = await supabase.rpc("rpc_get_exception_summary", {
          p_tenant_id: tenantId,
          p_branch_id: payload.branch_id ?? null,
          p_department_id: payload.department_id ?? null,
          p_employee_id: payload.employee_id ?? null,
          p_from_date: payload.from_date ?? null,
          p_to_date: payload.to_date ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_exception_detail": {
        const exceptionId = String(payload.exception_id ?? "").trim();
        if (!exceptionId) {
          return jsonResponse({ error: "exception_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_exception_detail", {
          p_tenant_id: tenantId,
          p_exception_id: exceptionId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        const detail = (data ?? {}) as Record<string, unknown>;
        const docs = Array.isArray(detail.documents) ? (detail.documents as Array<Record<string, unknown>>) : [];
        const signedDocs = await Promise.all(
          docs.map(async (d) => {
            const path = String(d.storage_object_path ?? "");
            const bucket = String(d.bucket_id ?? "attendance-exception-docs");
            if (!path) return d;
            const signed = await supabase.storage.from(bucket).createSignedUrl(path, 120);
            return { ...d, signed_download_url: signed.data?.signedUrl ?? null };
          }),
        );
        return jsonResponse({ ...detail, documents: signedDocs }, 200, origin);
      }
      case "submit_overtime_request": {
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!idempotencyKey) {
          return jsonResponse({ error: "idempotency_key is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_overtime_request_v2", {
          p_tenant_id: tenantId,
          p_work_date: payload.work_date,
          p_planned_start_at: payload.planned_start_at,
          p_planned_end_at: payload.planned_end_at,
          p_overtime_type: String(payload.overtime_type ?? "PLANNED"),
          p_workday_type: String(payload.workday_type ?? "WORKDAY"),
          p_work_system: String(payload.work_system ?? "FIVE_DAY"),
          p_reason: String(payload.reason ?? ""),
          p_project_code: payload.project_code ?? null,
          p_shift_id: payload.shift_id ?? null,
          p_idempotency_key: idempotencyKey,
          p_work_done: String(payload.work_done ?? ""),
          p_save_as_draft: Boolean(payload.save_as_draft ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_overtime_policy": {
        const workDate = String(payload.work_date ?? new Date().toISOString().slice(0, 10));
        const workSystem = String(payload.work_system ?? "FIVE_DAY");
        if (!/^\\d{4}-\\d{2}-\\d{2}$/.test(workDate)) {
          return jsonResponse({ error: "work_date must use YYYY-MM-DD" }, 400, origin);
        }
        if (!["FIVE_DAY", "SIX_DAY", "SHIFT_FLEXIBLE", "CUSTOM"].includes(workSystem)) {
          return jsonResponse({ error: "work_system is invalid" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_overtime_policy", {
          p_tenant_id: tenantId,
          p_work_date: workDate,
          p_work_system: workSystem,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_overtime_requests": {
        let query = supabase
          .from("overtime_requests")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("work_date", { ascending: false })
          .limit(Math.min(Math.max(Number(payload.limit ?? 50), 1), 200));
        if (payload.employee_id) query = query.eq("employee_id", String(payload.employee_id));
        if (payload.status) query = query.eq("status", String(payload.status));
        if (payload.department_id) query = query.eq("department_id", String(payload.department_id));
        if (payload.branch_id) query = query.eq("branch_id", String(payload.branch_id));
        const { data, error } = await query;
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "decide_overtime_request": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_decide_overtime_request", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_decision: String(payload.decision ?? ""),
          p_expected_version: Number(payload.expected_version ?? 1),
          p_comment: String(payload.comment ?? ""),
          p_approved_minutes: payload.approved_minutes ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cancel_overtime_request": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_cancel_overtime_request", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_expected_version: Number(payload.expected_version ?? 1),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "record_overtime_execution": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_record_overtime_execution", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_phase: String(payload.phase ?? "START"),
          p_attendance_record_id: payload.attendance_record_id ?? null,
          p_location_event_id: payload.location_event_id ?? null,
          p_break_minutes: Number(payload.break_minutes ?? 0),
          p_normal_overlap_minutes: Number(payload.normal_overlap_minutes ?? 0),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "verify_calculate_overtime": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_verify_and_calculate_overtime", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_verified_minutes: payload.verified_minutes ?? null,
          p_base_wage_reference: payload.base_wage_reference ?? null,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "export_overtime_payroll": {
        const requestId = String(payload.request_id ?? "").trim();
        const payrollPeriodId = String(payload.payroll_period_id ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!requestId || !payrollPeriodId || !idempotencyKey) {
          return jsonResponse({ error: "request_id, payroll_period_id, and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_export_overtime_to_payroll", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_payroll_period_id: payrollPeriodId,
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_leave_type": {
        const { data, error } = await supabase.rpc("rpc_upsert_leave_type", {
          p_tenant_id: tenantId,
          p_id: payload.id ?? null,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_description: String(payload.description ?? ""),
          p_category_tier: String(payload.category_tier ?? "COMPANY_BENEFIT"),
          p_is_paid: Boolean(payload.is_paid ?? true),
          p_unit: String(payload.unit ?? "DAY"),
          p_accent_color_key: String(payload.accent_color_key ?? "emerald"),
          p_is_active: Boolean(payload.is_active ?? true),
          p_uses_balance: Boolean(payload.uses_balance ?? true),
          p_allow_half_day: Boolean(payload.allow_half_day ?? false),
          p_requires_attachment: Boolean(payload.requires_attachment ?? false),
          p_attachment_required_after_days: payload.attachment_required_after_days ?? null,
          p_requires_approval: Boolean(payload.requires_approval ?? true),
          p_eligible_employment_statuses: Array.isArray(payload.eligible_employment_statuses) ? payload.eligible_employment_statuses : ["PKWTT", "PKWT", "PROBATION"],
          p_effective_from: payload.effective_from ?? undefined,
          p_effective_to: payload.effective_to ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_leave_policy": {
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        if (!leaveTypeId) {
          return jsonResponse({ error: "leave_type_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_leave_policy", {
          p_tenant_id: tenantId,
          p_leave_type_id: leaveTypeId,
          p_policy_name: String(payload.policy_name ?? ""),
          p_source_tier: String(payload.source_tier ?? "COMPANY_POLICY"),
          p_source_reference: String(payload.source_reference ?? ""),
          p_effective_from: String(payload.effective_from ?? ""),
          p_effective_to: payload.effective_to ?? null,
          p_min_tenure_months: Number(payload.min_tenure_months ?? 0),
          p_max_consecutive_days: payload.max_consecutive_days ?? null,
          p_min_notice_days: Number(payload.min_notice_days ?? 0),
          p_include_weekends: Boolean(payload.include_weekends ?? false),
          p_include_public_holidays: Boolean(payload.include_public_holidays ?? false),
          p_allow_half_day: Boolean(payload.allow_half_day ?? false),
          p_allow_negative_balance: Boolean(payload.allow_negative_balance ?? false),
          p_reserve_on_submit: Boolean(payload.reserve_on_submit ?? true),
          p_requires_attachment: Boolean(payload.requires_attachment ?? false),
          p_requires_approval: Boolean(payload.requires_approval ?? true),
          p_allow_past_date_requests: Boolean(payload.allow_past_date_requests ?? false),
          p_max_past_days: Number(payload.max_past_days ?? 0),
          p_entitlement_reference: payload.entitlement_reference ?? null,
          p_accrual_reference: payload.accrual_reference ?? null,
          p_carry_over_reference: payload.carry_over_reference ?? null,
          p_expiration_reference: payload.expiration_reference ?? null,
          p_legal_verification_status: String(payload.legal_verification_status ?? "NEEDS_LEGAL_CONFIGURATION"),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "submit_leave_request_v2": {
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!leaveTypeId || !idempotencyKey) {
          return jsonResponse({ error: "leave_type_id and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_leave_request_v2", {
          p_tenant_id: tenantId,
          p_leave_type_id: leaveTypeId,
          p_start_date: String(payload.start_date ?? ""),
          p_end_date: String(payload.end_date ?? ""),
          p_half_day_period: String(payload.half_day_period ?? "FULL_DAY"),
          p_reason: String(payload.reason ?? ""),
          p_additional_note: String(payload.additional_note ?? ""),
          p_delegate_name: String(payload.delegate_name ?? ""),
          p_save_as_draft: Boolean(payload.save_as_draft ?? false),
          p_has_attachment: Boolean(payload.has_attachment ?? false),
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_leave_bootstrap": {
        const { data, error } = await supabase.rpc("rpc_get_leave_bootstrap_v2", {
          p_tenant_id: tenantId,
          p_limit: Math.min(Math.max(Number(payload.limit ?? 200), 1), 200),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "list_leave_types": {
        const { data, error } = await supabase
          .from("leave_types")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("sort_order", { ascending: true })
          .order("code", { ascending: true });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "list_leave_policies": {
        let query = supabase
          .from("leave_policies")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("leave_type_id", { ascending: true })
          .order("version", { ascending: false });
        if (payload.leave_type_id) query = query.eq("leave_type_id", String(payload.leave_type_id));
        const { data, error } = await query;
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "list_leave_holidays": {
        const { data, error } = await supabase
          .from("holiday_calendars")
          .select("holiday_date,name,is_national,tenant_id")
          .or(`tenant_id.is.null,tenant_id.eq.${tenantId}`)
          .order("holiday_date", { ascending: true });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "list_leave_audit_logs": {
        const { data, error } = await supabase
          .from("leave_audit_logs")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("created_at", { ascending: false })
          .limit(Math.min(Math.max(Number(payload.limit ?? 100), 1), 200));
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "list_leave_requests": {
        let query = supabase
          .from("leave_requests")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("updated_at", { ascending: false })
          .limit(Math.min(Math.max(Number(payload.limit ?? 50), 1), 200));
        if (payload.employee_id) query = query.eq("employee_id", String(payload.employee_id));
        if (payload.status) query = query.eq("status", String(payload.status));
        if (payload.department_id) query = query.eq("department_id", String(payload.department_id));
        if (payload.branch_id) query = query.eq("branch_id", String(payload.branch_id));
        const { data, error } = await query;
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse({ items: data ?? [] }, 200, origin);
      }
      case "decide_leave_request": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_decide_leave_request_v2", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_decision: String(payload.decision ?? ""),
          p_expected_version: Number(payload.expected_version ?? 1),
          p_comment: String(payload.comment ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cancel_leave_request_v2": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_cancel_leave_request_v2", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_expected_version: Number(payload.expected_version ?? 1),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "register_leave_document": {
        const requestId = String(payload.leave_request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "leave_request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_register_leave_document", {
          p_tenant_id: tenantId,
          p_leave_request_id: requestId,
          p_file_name: String(payload.file_name ?? ""),
          p_extension: String(payload.extension ?? ""),
          p_mime_type: String(payload.mime_type ?? ""),
          p_size_bytes: Number(payload.size_bytes ?? 0),
          p_storage_path: String(payload.storage_path ?? ""),
          p_sha256_hash: payload.sha256_hash ?? null,
          p_replaces_attachment_id: payload.replaces_attachment_id ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_leave_calendar": {
        const { data, error } = await supabase.rpc("rpc_get_leave_calendar_v2", {
          p_tenant_id: tenantId,
          p_start_date: String(payload.start_date ?? ""),
          p_end_date: String(payload.end_date ?? ""),
          p_leave_type_id: payload.leave_type_id ?? null,
          p_department_id: payload.department_id ?? null,
          p_branch_id: payload.branch_id ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "submit_draft_or_revision_leave_request": {
        const requestId = String(payload.request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_draft_or_revision_leave_request_v2", {
          p_tenant_id: tenantId,
          p_request_id: requestId,
          p_expected_version: Number(payload.expected_version ?? 1),
          p_leave_type_id: payload.leave_type_id ?? null,
          p_start_date: payload.start_date ?? null,
          p_end_date: payload.end_date ?? null,
          p_half_day_period: payload.half_day_period ?? null,
          p_reason: payload.reason ?? null,
          p_additional_note: payload.additional_note ?? null,
          p_delegate_name: payload.delegate_name ?? null,
          p_keep_as_draft: Boolean(payload.keep_as_draft ?? false),
          p_idempotency_key: payload.idempotency_key ?? null,
        });
        if (error) return jsonResponse({ error: error.message }, 409, origin);
        return jsonResponse(data, 200, origin);
      }
      case "authorize_leave_document_upload": {
        const requestId = String(payload.leave_request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "leave_request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_authorize_leave_document_upload", {
          p_tenant_id: tenantId,
          p_leave_request_id: requestId,
          p_file_name: String(payload.file_name ?? ""),
          p_extension: String(payload.extension ?? ""),
          p_mime_type: String(payload.mime_type ?? ""),
          p_size_bytes: Number(payload.size_bytes ?? 0),
          p_sha256_hash: String(payload.sha256_hash ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        const rec = (data ?? {}) as Record<string, unknown>;
        const bucket = String(rec.bucket_id ?? "leave-attachments");
        const objectPath = String(rec.storage_object_path ?? "");
        if (!objectPath) {
          return jsonResponse({ error: "Failed to allocate private storage path" }, 500, origin);
        }
        const signed = await supabase.storage.from(bucket).createSignedUploadUrl(objectPath);
        if (signed.error || !signed.data?.signedUrl) {
          return jsonResponse({ error: signed.error?.message ?? "Failed to create signed upload URL" }, 502, origin);
        }
        return jsonResponse({
          ...rec,
          signed_upload_url: signed.data.signedUrl,
          signed_upload_token: signed.data.token ?? null,
        }, 200, origin);
      }
      case "get_leave_document_urls": {
        const requestId = String(payload.leave_request_id ?? "").trim();
        if (!requestId) {
          return jsonResponse({ error: "leave_request_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_leave_document_access", {
          p_tenant_id: tenantId,
          p_leave_request_id: requestId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        const resObj = (data ?? {}) as Record<string, unknown>;
        const bucket = String(resObj.bucket_id ?? "leave-attachments");
        const docs = Array.isArray(resObj.documents) ? (resObj.documents as Array<Record<string, unknown>>) : [];
        const signedDocs = await Promise.all(
          docs.map(async (d) => {
            const objectPath = String(d.object_path ?? "");
            if (!objectPath) return d;
            const signed = await supabase.storage.from(bucket).createSignedUrl(objectPath, 120);
            return { ...d, signed_download_url: signed.data?.signedUrl ?? null };
          }),
        );
        return jsonResponse({ bucket_id: bucket, documents: signedDocs }, 200, origin);
      }
      case "deactivate_leave_document": {
        const attachmentId = String(payload.attachment_id ?? "").trim();
        if (!attachmentId) {
          return jsonResponse({ error: "attachment_id is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_deactivate_leave_document", {
          p_tenant_id: tenantId,
          p_attachment_id: attachmentId,
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "upsert_leave_accrual_rule": {
        const policyId = String(payload.leave_policy_id ?? "").trim();
        const effFrom = String(payload.effective_from ?? "").trim();
        if (!isUuid(policyId) || !isIsoDate(effFrom)) {
          return jsonResponse({ error: "Valid leave_policy_id UUID and effective_from (YYYY-MM-DD) are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_leave_accrual_rule_v2", {
          p_tenant_id: tenantId,
          p_leave_policy_id: policyId,
          p_accrual_frequency: String(payload.accrual_frequency ?? "ANNUAL"),
          p_amount_per_cycle: Number(payload.amount_per_cycle ?? 0),
          p_max_balance_cap: payload.max_balance_cap ?? null,
          p_prorate_on_join: Boolean(payload.prorate_on_join ?? true),
          p_proration_method: String(payload.proration_method ?? "MONTHLY_JOIN_DATE"),
          p_carry_over_enabled: Boolean(payload.carry_over_enabled ?? false),
          p_max_carry_over_units: Number(payload.max_carry_over_units ?? 0),
          p_carry_over_expiry_months: payload.carry_over_expiry_months ?? null,
          p_expiration_months: payload.expiration_months ?? null,
          p_min_service_months: Number(payload.min_service_months ?? 0),
          p_eligible_employment_statuses: Array.isArray(payload.eligible_employment_statuses)
            ? payload.eligible_employment_statuses
            : ["PKWTT", "PKWT", "PROBATION"],
          p_eligible_job_level_codes: Array.isArray(payload.eligible_job_level_codes)
            ? payload.eligible_job_level_codes
            : [],
          p_effective_from: effFrom,
          p_effective_to: payload.effective_to ?? null,
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "set_leave_policy_active": {
        const policyId = String(payload.leave_policy_id ?? "").trim();
        if (!isUuid(policyId)) {
          return jsonResponse({ error: "Valid leave_policy_id UUID is required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_set_leave_policy_active_v2", {
          p_tenant_id: tenantId,
          p_leave_policy_id: policyId,
          p_is_active: Boolean(payload.is_active ?? true),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "grant_opening_balance": {
        const employeeId = String(payload.employee_id ?? "").trim();
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        const effectiveDate = String(payload.effective_date ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!isUuid(employeeId) || !isUuid(leaveTypeId) || !isIsoDate(effectiveDate) || !idempotencyKey) {
          return jsonResponse({ error: "Valid employee_id, leave_type_id, effective_date, and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_grant_opening_balance_v2", {
          p_tenant_id: tenantId,
          p_employee_id: employeeId,
          p_leave_type_id: leaveTypeId,
          p_quantity: Number(payload.quantity ?? 0),
          p_effective_date: effectiveDate,
          p_expires_at: payload.expires_at ?? null,
          p_reason: String(payload.reason ?? ""),
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "adjust_leave_balance": {
        const employeeId = String(payload.employee_id ?? "").trim();
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        const effectiveDate = String(payload.effective_date ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        const revTxId = payload.reverses_transaction_id ? String(payload.reverses_transaction_id).trim() : null;
        if (!isUuid(employeeId) || !isUuid(leaveTypeId) || !isIsoDate(effectiveDate) || !idempotencyKey) {
          return jsonResponse({ error: "Valid employee_id, leave_type_id, effective_date, and idempotency_key are required" }, 400, origin);
        }
        if (revTxId && !isUuid(revTxId)) {
          return jsonResponse({ error: "reverses_transaction_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_adjust_leave_balance_v2", {
          p_tenant_id: tenantId,
          p_employee_id: employeeId,
          p_leave_type_id: leaveTypeId,
          p_quantity: Number(payload.quantity ?? 0),
          p_effective_date: effectiveDate,
          p_reason: String(payload.reason ?? ""),
          p_idempotency_key: idempotencyKey,
          p_is_reversal: Boolean(payload.is_reversal ?? false),
          p_reverses_transaction_id: revTxId,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "run_leave_accrual": {
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        const periodKey = String(payload.period_key ?? "").trim();
        const asOfDate = String(payload.as_of_date ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!isUuid(leaveTypeId) || !periodKey || !isIsoDate(asOfDate) || !idempotencyKey) {
          return jsonResponse({ error: "Valid leave_type_id, period_key, as_of_date, and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_run_leave_accrual_v2", {
          p_tenant_id: tenantId,
          p_leave_type_id: leaveTypeId,
          p_period_key: periodKey,
          p_as_of_date: asOfDate,
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "run_leave_carry_over_expiration": {
        const leaveTypeId = String(payload.leave_type_id ?? "").trim();
        const periodKey = String(payload.period_key ?? "").trim();
        const asOfDate = String(payload.as_of_date ?? "").trim();
        const idempotencyKey = String(payload.idempotency_key ?? "").trim();
        if (!isUuid(leaveTypeId) || !periodKey || !isIsoDate(asOfDate) || !idempotencyKey) {
          return jsonResponse({ error: "Valid leave_type_id, period_key, as_of_date, and idempotency_key are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_run_leave_carry_over_and_expiration_v2", {
          p_tenant_id: tenantId,
          p_leave_type_id: leaveTypeId,
          p_period_key: periodKey,
          p_as_of_date: asOfDate,
          p_idempotency_key: idempotencyKey,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "reconcile_leave_balance_ledger": {
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const typeId = payload.leave_type_id ? String(payload.leave_type_id).trim() : null;
        if ((empId && !isUuid(empId)) || (typeId && !isUuid(typeId))) {
          return jsonResponse({ error: "employee_id and leave_type_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_reconcile_leave_balance_ledger_v2", {
          p_tenant_id: tenantId,
          p_employee_id: empId,
          p_leave_type_id: typeId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_leave_balance_detail": {
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const typeId = payload.leave_type_id ? String(payload.leave_type_id).trim() : null;
        if ((empId && !isUuid(empId)) || (typeId && !isUuid(typeId))) {
          return jsonResponse({ error: "employee_id and leave_type_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_leave_balance_detail_v2", {
          p_tenant_id: tenantId,
          p_employee_id: empId,
          p_leave_type_id: typeId,
          p_tx_limit: Math.min(Math.max(Number(payload.tx_limit ?? 100), 1), 200),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "get_hr_leave_balance_overview": {
        const typeId = payload.leave_type_id ? String(payload.leave_type_id).trim() : null;
        if (typeId && !isUuid(typeId)) {
          return jsonResponse({ error: "leave_type_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_hr_leave_balance_overview_v2", {
          p_tenant_id: tenantId,
          p_leave_type_id: typeId,
          p_limit: Math.min(Math.max(Number(payload.limit ?? 100), 1), 200),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      // ── Phase 03C: Workforce Scheduling Engine ──────────────────────────────
      case "sched_bootstrap": {
        const startDate = payload.start_date ? String(payload.start_date).trim() : null;
        const endDate = payload.end_date ? String(payload.end_date).trim() : null;
        if ((startDate && !isIsoDate(startDate)) || (endDate && !isIsoDate(endDate))) {
          return jsonResponse({ error: "start_date and end_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_scheduling_bootstrap_v2", {
          p_tenant_id: tenantId,
          ...(startDate ? { p_start_date: startDate } : {}),
          ...(endDate ? { p_end_date: endDate } : {}),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_upsert_shift": {
        const shiftId = payload.shift_id ? String(payload.shift_id).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        if ((shiftId && !isUuid(shiftId)) || (branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId))) {
          return jsonResponse({ error: "shift_id, branch_id, and department_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_shift_definition_v2", {
          p_tenant_id: tenantId,
          p_shift_id: shiftId,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_shift_type: String(payload.shift_type ?? "REGULAR"),
          p_shift_pattern: String(payload.shift_pattern ?? "FIXED"),
          p_start_time: String(payload.start_time ?? "08:00"),
          p_end_time: String(payload.end_time ?? "17:00"),
          p_break_minutes: Number(payload.break_minutes ?? 60),
          p_paid_break: Boolean(payload.paid_break ?? false),
          p_deduct_break_from_work: Boolean(payload.deduct_break_from_work ?? true),
          p_work_duration_target_minutes: Number(payload.work_duration_target_minutes ?? 480),
          p_applicable_days: Array.isArray(payload.applicable_days) ? payload.applicable_days : [1, 2, 3, 4, 5],
          p_is_overnight: Boolean(payload.is_overnight ?? false),
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_date: payload.effective_date && isIsoDate(String(payload.effective_date)) ? String(payload.effective_date) : null,
          p_expiration_date: payload.expiration_date && isIsoDate(String(payload.expiration_date)) ? String(payload.expiration_date) : null,
          p_branch_id: branchId,
          p_department_id: deptId,
          p_is_active: Boolean(payload.is_active ?? true),
          p_archive: Boolean(payload.archive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_manage_schedule": {
        const scheduleId = payload.schedule_id ? String(payload.schedule_id).trim() : null;
        const shiftId = payload.default_shift_id ? String(payload.default_shift_id).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const targetId = payload.scope_target_id ? String(payload.scope_target_id).trim() : null;
        if ((scheduleId && !isUuid(scheduleId)) || (shiftId && !isUuid(shiftId)) ||
            (branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId)) || (targetId && !isUuid(targetId))) {
          return jsonResponse({ error: "Invalid UUID field in schedule request" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_manage_work_schedule_v2", {
          p_tenant_id: tenantId,
          p_action: String(payload.schedule_action ?? "UPSERT"),
          p_schedule_id: scheduleId,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_description: String(payload.description ?? ""),
          p_default_shift_id: shiftId,
          p_schedule_period: String(payload.schedule_period ?? "WEEKLY"),
          p_scope_type: String(payload.scope_type ?? "BRANCH"),
          p_scope_target_id: targetId,
          p_branch_id: branchId,
          p_department_id: deptId,
          p_working_days: Array.isArray(payload.working_days) ? payload.working_days : [1, 2, 3, 4, 5],
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_from: payload.effective_from && isIsoDate(String(payload.effective_from)) ? String(payload.effective_from) : null,
          p_effective_to: payload.effective_to && isIsoDate(String(payload.effective_to)) ? String(payload.effective_to) : null,
          p_is_rotating: Boolean(payload.is_rotating ?? false),
          p_is_flexible: Boolean(payload.is_flexible ?? false),
          p_comment: String(payload.comment ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_assign_shift": {
        const shiftId = payload.shift_id ? String(payload.shift_id).trim() : null;
        const scheduleId = payload.work_schedule_id ? String(payload.work_schedule_id).trim() : null;
        const deactivateId = payload.deactivate_assignment_id ? String(payload.deactivate_assignment_id).trim() : null;
        const targetIds: string[] = Array.isArray(payload.target_ids) ? payload.target_ids.map((v: unknown) => String(v).trim()) : [];
        if ((shiftId && !isUuid(shiftId)) || (scheduleId && !isUuid(scheduleId)) ||
            (deactivateId && !isUuid(deactivateId)) || targetIds.some((id) => !isUuid(id))) {
          return jsonResponse({ error: "Invalid UUID field in shift assignment request" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_assign_shift_v2", {
          p_tenant_id: tenantId,
          p_scope_type: String(payload.scope_type ?? "EMPLOYEE"),
          p_target_ids: targetIds,
          p_shift_id: shiftId,
          p_work_schedule_id: scheduleId,
          p_effective_from: payload.effective_from && isIsoDate(String(payload.effective_from)) ? String(payload.effective_from) : null,
          p_effective_to: payload.effective_to && isIsoDate(String(payload.effective_to)) ? String(payload.effective_to) : null,
          p_status: String(payload.status ?? "PUBLISHED"),
          p_replace_overlapping: Boolean(payload.replace_overlapping ?? true),
          p_deactivate_assignment_id: deactivateId,
          p_reason: String(payload.reason ?? ""),
          p_idempotency_key: payload.idempotency_key ? String(payload.idempotency_key) : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_detect_conflicts": {
        const startDate = String(payload.start_date ?? "").trim();
        const endDate = String(payload.end_date ?? "").trim();
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        if (!isIsoDate(startDate) || !isIsoDate(endDate) || (empId && !isUuid(empId))) {
          return jsonResponse({ error: "Invalid date range or employee_id" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_detect_schedule_conflicts_v2", {
          p_tenant_id: tenantId,
          p_start_date: startDate,
          p_end_date: endDate,
          p_employee_id: empId,
          p_min_rest_hours: Math.min(Math.max(Number(payload.min_rest_hours ?? 11), 0), 48),
          p_max_weekly_hours: Math.min(Math.max(Number(payload.max_weekly_hours ?? 40), 1), 84),
          p_persist: Boolean(payload.persist ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_upsert_rotation_rule": {
        const ruleId = payload.rule_id ? String(payload.rule_id).trim() : null;
        if (ruleId && !isUuid(ruleId)) {
          return jsonResponse({ error: "rule_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_shift_rotation_rule_v2", {
          p_tenant_id: tenantId,
          p_rule_id: ruleId,
          p_code: payload.code ?? null,
          p_name: payload.name ?? null,
          p_rotation_type: String(payload.rotation_type ?? "WEEKLY"),
          p_cycle_length_days: Number(payload.cycle_length_days ?? 7),
          p_pattern_steps: Array.isArray(payload.pattern_steps) ? payload.pattern_steps : [],
          p_branch_id: payload.branch_id && isUuid(String(payload.branch_id)) ? String(payload.branch_id) : null,
          p_department_id: payload.department_id && isUuid(String(payload.department_id)) ? String(payload.department_id) : null,
          p_min_rest_hours: Number(payload.min_rest_hours ?? 11),
          p_max_weekly_hours: Number(payload.max_weekly_hours ?? 40),
          p_effective_from: payload.effective_from && isIsoDate(String(payload.effective_from)) ? String(payload.effective_from) : null,
          p_effective_to: payload.effective_to && isIsoDate(String(payload.effective_to)) ? String(payload.effective_to) : null,
          p_is_active: Boolean(payload.is_active ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_preview_rotation": {
        const ruleId = String(payload.rotation_rule_id ?? "").trim();
        const startDate = String(payload.period_start ?? "").trim();
        const endDate = String(payload.period_end ?? "").trim();
        const empIds: string[] = Array.isArray(payload.employee_ids) ? payload.employee_ids.map((v: unknown) => String(v).trim()) : [];
        if (!isUuid(ruleId) || !isIsoDate(startDate) || !isIsoDate(endDate) || empIds.some((id) => !isUuid(id))) {
          return jsonResponse({ error: "Invalid rotation preview parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_generate_shift_rotation_preview_v2", {
          p_tenant_id: tenantId,
          p_rotation_rule_id: ruleId,
          p_employee_ids: empIds,
          p_period_start: startDate,
          p_period_end: endDate,
          p_work_schedule_id: payload.work_schedule_id && isUuid(String(payload.work_schedule_id)) ? String(payload.work_schedule_id) : null,
          p_idempotency_key: payload.idempotency_key ? String(payload.idempotency_key) : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_decide_rotation": {
        const runId = String(payload.run_id ?? "").trim();
        if (!isUuid(runId)) {
          return jsonResponse({ error: "run_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_decide_and_apply_shift_rotation_v2", {
          p_tenant_id: tenantId,
          p_run_id: runId,
          p_action: String(payload.rotation_action ?? "SUBMIT"),
          p_comment: String(payload.comment ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_submit_exchange": {
        const targetEmp = String(payload.target_employee_id ?? "").trim();
        const reqDate = String(payload.requester_date ?? "").trim();
        const tgtDate = String(payload.target_date ?? "").trim();
        const reqShift = String(payload.requester_shift_id ?? "").trim();
        const tgtShift = String(payload.target_shift_id ?? "").trim();
        if (!isUuid(targetEmp) || !isUuid(reqShift) || !isUuid(tgtShift) || !isIsoDate(reqDate) || !isIsoDate(tgtDate)) {
          return jsonResponse({ error: "Invalid shift exchange parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_shift_exchange_v2", {
          p_tenant_id: tenantId,
          p_target_employee_id: targetEmp,
          p_requester_date: reqDate,
          p_target_date: tgtDate,
          p_requester_shift_id: reqShift,
          p_target_shift_id: tgtShift,
          p_reason: String(payload.reason ?? ""),
          p_idempotency_key: payload.idempotency_key ? String(payload.idempotency_key) : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_decide_exchange": {
        const exId = String(payload.exchange_id ?? "").trim();
        if (!isUuid(exId)) {
          return jsonResponse({ error: "exchange_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_decide_shift_exchange_v2", {
          p_tenant_id: tenantId,
          p_exchange_id: exId,
          p_action: String(payload.exchange_action ?? "REJECT"),
          p_comment: String(payload.comment ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "sched_resolve_published": {
        const startDate = String(payload.start_date ?? "").trim();
        const endDate = String(payload.end_date ?? "").trim();
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        if (!isIsoDate(startDate) || !isIsoDate(endDate) || (empId && !isUuid(empId))) {
          return jsonResponse({ error: "Invalid published schedule query parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_resolve_published_schedule_v2", {
          p_tenant_id: tenantId,
          p_start_date: startDate,
          p_end_date: endDate,
          p_employee_id: empId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_bootstrap": {
        const year = Math.min(Math.max(Number(payload.year ?? new Date().getUTCFullYear()), 2000), 2100);
        const startDate = String(payload.start_date ?? "").trim();
        const endDate = String(payload.end_date ?? "").trim();
        if (!isIsoDate(startDate) || !isIsoDate(endDate)) {
          return jsonResponse({ error: "start_date and end_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_calendar_availability_bootstrap_v2", {
          p_tenant_id: tenantId,
          p_year: year,
          p_start_date: startDate,
          p_end_date: endDate,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_upsert_holiday": {
        const holidayId = payload.holiday_id ? String(payload.holiday_id).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const holidayDate = payload.holiday_date ? String(payload.holiday_date).trim() : null;
        if ((holidayId && !isUuid(holidayId)) || (branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId))) {
          return jsonResponse({ error: "holiday_id, branch_id, and department_id must be valid UUIDs" }, 400, origin);
        }
        if (holidayDate && !isIsoDate(holidayDate)) {
          return jsonResponse({ error: "holiday_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_holiday_v2", {
          p_tenant_id: tenantId,
          p_holiday_id: holidayId,
          p_holiday_date: holidayDate,
          p_name: payload.name ?? null,
          p_description: String(payload.description ?? ""),
          p_holiday_category: String(payload.holiday_category ?? "COMPANY"),
          p_scope_type: String(payload.scope_type ?? "COMPANY"),
          p_branch_id: branchId,
          p_department_id: deptId,
          p_employee_group_code: payload.employee_group_code ? String(payload.employee_group_code) : null,
          p_province_code: payload.province_code ? String(payload.province_code) : null,
          p_city_name: payload.city_name ? String(payload.city_name) : null,
          p_partial_start_time: payload.partial_start_time ? String(payload.partial_start_time) : null,
          p_partial_end_time: payload.partial_end_time ? String(payload.partial_end_time) : null,
          p_source_reference: String(payload.source_reference ?? ""),
          p_validation_status: String(payload.validation_status ?? "DRAFT"),
          p_archive: Boolean(payload.archive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_import_holidays": {
        const holidays = Array.isArray(payload.holidays) ? payload.holidays : [];
        const sourceRef = String(payload.source_reference ?? "").trim();
        if (!sourceRef || holidays.length === 0 || holidays.length > 100) {
          return jsonResponse({ error: "source_reference and 1-100 holidays are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_import_holidays_batch_v2", {
          p_tenant_id: tenantId,
          p_holidays: holidays,
          p_source_reference: sourceRef,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_upsert_workday_policy": {
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const effFrom = payload.effective_from ? String(payload.effective_from).trim() : null;
        const effTo = payload.effective_to ? String(payload.effective_to).trim() : null;
        if ((branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId))) {
          return jsonResponse({ error: "branch_id and department_id must be valid UUIDs" }, 400, origin);
        }
        if ((effFrom && !isIsoDate(effFrom)) || (effTo && !isIsoDate(effTo))) {
          return jsonResponse({ error: "effective_from and effective_to must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_working_day_policy_v2", {
          p_tenant_id: tenantId,
          p_code: String(payload.code ?? "").trim(),
          p_name: String(payload.name ?? "").trim(),
          p_workweek_type: String(payload.workweek_type ?? "FIVE_DAY"),
          p_scope_type: String(payload.scope_type ?? "COMPANY"),
          p_branch_id: branchId,
          p_department_id: deptId,
          p_employee_group_code: payload.employee_group_code ? String(payload.employee_group_code) : null,
          p_working_days: Array.isArray(payload.working_days) ? payload.working_days : [1, 2, 3, 4, 5],
          p_weekly_rest_days: Array.isArray(payload.weekly_rest_days) ? payload.weekly_rest_days : [6, 7],
          p_special_operating_dates: Array.isArray(payload.special_operating_dates) ? payload.special_operating_dates : [],
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_effective_from: effFrom,
          p_effective_to: effTo,
          p_legal_basis: String(payload.legal_basis ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_upsert_override": {
        const empId = String(payload.employee_id ?? "").trim();
        const startDate = String(payload.start_date ?? "").trim();
        const endDate = String(payload.end_date ?? "").trim();
        if (!isUuid(empId) || !isIsoDate(startDate) || !isIsoDate(endDate)) {
          return jsonResponse({ error: "employee_id must be UUID and start_date/end_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_availability_override_v2", {
          p_tenant_id: tenantId,
          p_employee_id: empId,
          p_start_date: startDate,
          p_end_date: endDate,
          p_availability_status: String(payload.availability_status ?? "TEMPORARY_UNAVAILABILITY"),
          p_public_label: String(payload.public_label ?? "Tidak Tersedia Sementara"),
          p_internal_reason: String(payload.internal_reason ?? ""),
          p_is_sensitive: Boolean(payload.is_sensitive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_publish": {
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const year = Math.min(Math.max(Number(payload.calendar_year ?? new Date().getUTCFullYear()), 2000), 2100);
        if ((branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId))) {
          return jsonResponse({ error: "branch_id and department_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_publish_calendar_v2", {
          p_tenant_id: tenantId,
          p_calendar_year: year,
          p_scope_type: String(payload.scope_type ?? "COMPANY"),
          p_branch_id: branchId,
          p_department_id: deptId,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_compute_availability": {
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const startDate = String(payload.start_date ?? "").trim();
        const endDate = String(payload.end_date ?? "").trim();
        if (!isIsoDate(startDate) || !isIsoDate(endDate) || (empId && !isUuid(empId))) {
          return jsonResponse({ error: "Invalid employee availability query parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_compute_employee_availability_v2", {
          p_tenant_id: tenantId,
          p_start_date: startDate,
          p_end_date: endDate,
          p_employee_id: empId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "cal_validate_assignment": {
        const empId = String(payload.employee_id ?? "").trim();
        const targetDate = String(payload.target_date ?? "").trim();
        if (!isUuid(empId) || !isIsoDate(targetDate)) {
          return jsonResponse({ error: "employee_id must be UUID and target_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_validate_availability_assignment_v2", {
          p_tenant_id: tenantId,
          p_employee_id: empId,
          p_target_date: targetDate,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_bootstrap": {
        const { data, error } = await supabase.rpc("rpc_get_workforce_planning_bootstrap_v1", {
          p_tenant_id: tenantId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_upsert_policy": {
        const { data, error } = await supabase.rpc("rpc_upsert_workforce_planning_policy_v1", {
          p_tenant_id: tenantId,
          p_critical_shortage_pct: Number(payload.critical_shortage_pct ?? -20),
          p_shortage_pct: Number(payload.shortage_pct ?? -5),
          p_surplus_pct: Number(payload.surplus_pct ?? 10),
          p_critical_surplus_pct: Number(payload.critical_surplus_pct ?? 25),
          p_default_hours_per_fte: Number(payload.default_hours_per_fte ?? 160),
          p_max_weekly_hours: Number(payload.max_weekly_hours ?? 40),
          p_min_rest_hours: Number(payload.min_rest_hours ?? 11),
          p_min_forecast_history_months: Number(payload.min_forecast_history_months ?? 6),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_upsert_demand_plan": {
        const planId = payload.plan_id ? String(payload.plan_id).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const divId = payload.division_id ? String(payload.division_id).trim() : null;
        const pStart = payload.period_start ? String(payload.period_start).trim() : null;
        const pEnd = payload.period_end ? String(payload.period_end).trim() : null;
        if ((planId && !isUuid(planId)) || (branchId && !isUuid(branchId)) ||
            (deptId && !isUuid(deptId)) || (divId && !isUuid(divId))) {
          return jsonResponse({ error: "Invalid UUID field in demand plan request" }, 400, origin);
        }
        if ((pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "period_start and period_end must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_workforce_demand_plan_v1", {
          p_tenant_id: tenantId,
          p_plan_id: planId,
          p_plan_code: payload.plan_code ?? null,
          p_title: payload.title ?? null,
          p_description: String(payload.description ?? ""),
          p_source_basis: String(payload.source_basis ?? "Operasional Tenant"),
          p_branch_id: branchId,
          p_department_id: deptId,
          p_division_id: divId,
          p_period_start: pStart,
          p_period_end: pEnd,
          p_requirements: Array.isArray(payload.requirements) ? payload.requirements : [],
          p_idempotency_key: payload.idempotency_key ? String(payload.idempotency_key) : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_transition_plan_status": {
        const planId = String(payload.plan_id ?? "").trim();
        if (!isUuid(planId)) {
          return jsonResponse({ error: "plan_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_transition_workforce_plan_status_v1", {
          p_tenant_id: tenantId,
          p_plan_id: planId,
          p_target_status: String(payload.target_status ?? "").trim().toUpperCase(),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_compute_capacity_gap": {
        const pStart = String(payload.period_start ?? "").trim();
        const pEnd = String(payload.period_end ?? "").trim();
        const planId = payload.plan_id ? String(payload.plan_id).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        if (!isIsoDate(pStart) || !isIsoDate(pEnd) ||
            (planId && !isUuid(planId)) || (branchId && !isUuid(branchId)) || (deptId && !isUuid(deptId))) {
          return jsonResponse({ error: "Invalid capacity/gap parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_compute_workforce_capacity_and_gap_v1", {
          p_tenant_id: tenantId,
          p_period_start: pStart,
          p_period_end: pEnd,
          p_plan_id: planId,
          p_branch_id: branchId,
          p_department_id: deptId,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_run_optimization": {
        const gapId = String(payload.gap_analysis_id ?? "").trim();
        if (!isUuid(gapId)) {
          return jsonResponse({ error: "gap_analysis_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_run_workforce_optimization_v1", {
          p_tenant_id: tenantId,
          p_gap_analysis_id: gapId,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_upsert_scenario": {
        const pStart = String(payload.period_start ?? "").trim();
        const pEnd = String(payload.period_end ?? "").trim();
        const basePlanId = payload.base_plan_id ? String(payload.base_plan_id).trim() : null;
        if (!isIsoDate(pStart) || !isIsoDate(pEnd) || (basePlanId && !isUuid(basePlanId))) {
          return jsonResponse({ error: "Invalid scenario parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_workforce_scenario_v1", {
          p_tenant_id: tenantId,
          p_scenario_code: String(payload.scenario_code ?? "").trim(),
          p_name: String(payload.name ?? "").trim(),
          p_scenario_type: String(payload.scenario_type ?? "EXISTING").trim().toUpperCase(),
          p_period_start: pStart,
          p_period_end: pEnd,
          p_base_plan_id: basePlanId,
          p_headcount_delta: Number(payload.headcount_delta ?? 0),
          p_workload_multiplier: Number(payload.workload_multiplier ?? 1.0),
          p_notes: String(payload.notes ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfp_compute_forecast": {
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const horizon = Number(payload.horizon_months ?? 3);
        if ((deptId && !isUuid(deptId)) || ![3, 6, 12].includes(horizon)) {
          return jsonResponse({ error: "horizon_months must be 3, 6, or 12 and department_id must be UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_compute_workforce_forecast_v1", {
          p_tenant_id: tenantId,
          p_horizon_months: horizon,
          p_department_id: deptId,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      // ── Phase 03F: Workforce Analytics & Reporting Engine ───────────────────
      case "wfa_dashboard": {
        const pStart = payload.start_date ? String(payload.start_date).trim() : null;
        const pEnd = payload.end_date ? String(payload.end_date).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const divId = payload.division_id ? String(payload.division_id).trim() : null;
        const posId = payload.position_id ? String(payload.position_id).trim() : null;
        const lvlId = payload.job_level_id ? String(payload.job_level_id).trim() : null;
        if ((pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "start_date and end_date must be YYYY-MM-DD" }, 400, origin);
        }
        if ([branchId, deptId, divId, posId, lvlId].some((id) => id && !isUuid(id))) {
          return jsonResponse({ error: "Filter IDs must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_workforce_analytics_dashboard_v1", {
          p_tenant_id: tenantId,
          p_start_date: pStart,
          p_end_date: pEnd,
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta"),
          p_branch_id: branchId,
          p_department_id: deptId,
          p_division_id: divId,
          p_position_id: posId,
          p_job_level_id: lvlId,
          p_employment_status: payload.employment_status ? String(payload.employment_status).trim() : null,
          p_employment_type: payload.employment_type ? String(payload.employment_type).trim() : null,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_bootstrap": {
        const { data, error } = await supabase.rpc("rpc_get_analytics_bootstrap_v1", {
          p_tenant_id: tenantId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_upsert_preferences": {
        const { data, error } = await supabase.rpc("rpc_upsert_analytics_preferences_v1", {
          p_tenant_id: tenantId,
          p_default_timezone_id: String(payload.default_timezone_id ?? "Asia/Jakarta"),
          p_min_attendance_rate_pct: Number(payload.min_attendance_rate_pct ?? 90),
          p_max_late_rate_pct: Number(payload.max_late_rate_pct ?? 10),
          p_max_overtime_hours_per_employee: Number(payload.max_overtime_hours_per_employee ?? 40),
          p_max_leave_utilization_pct: Number(payload.max_leave_utilization_pct ?? 80),
          p_max_monthly_turnover_pct: Number(payload.max_monthly_turnover_pct ?? 5),
          p_shortage_alert_gap_pct: Number(payload.shortage_alert_gap_pct ?? -5),
          p_min_shift_coverage_pct: Number(payload.min_shift_coverage_pct ?? 90),
          p_small_group_min_size: Number(payload.small_group_min_size ?? 5),
          p_new_hire_retention_days: Number(payload.new_hire_retention_days ?? 90),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_evaluate_insights": {
        const pStart = payload.start_date ? String(payload.start_date).trim() : null;
        const pEnd = payload.end_date ? String(payload.end_date).trim() : null;
        if ((pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "start_date and end_date must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_evaluate_workforce_insights_v1", {
          p_tenant_id: tenantId,
          p_start_date: pStart,
          p_end_date: pEnd,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_upsert_report_def": {
        const pStart = payload.date_range_start ? String(payload.date_range_start).trim() : null;
        const pEnd = payload.date_range_end ? String(payload.date_range_end).trim() : null;
        if ((pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "date_range_start and date_range_end must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_report_definition_v1", {
          p_tenant_id: tenantId,
          p_report_code: String(payload.report_code ?? "").trim(),
          p_title: String(payload.title ?? "").trim(),
          p_category: String(payload.category ?? "WORKFORCE").trim().toUpperCase(),
          p_selected_fields: Array.isArray(payload.selected_fields) ? payload.selected_fields.map(String) : [],
          p_filters: typeof payload.filters === "object" && payload.filters !== null ? payload.filters : {},
          p_date_range_start: pStart,
          p_date_range_end: pEnd,
          p_group_by: payload.group_by ? String(payload.group_by) : null,
          p_sort_by: payload.sort_by ? String(payload.sort_by) : null,
          p_sort_direction: String(payload.sort_direction ?? "DESC").toUpperCase(),
          p_description: String(payload.description ?? ""),
          p_is_shared: Boolean(payload.is_shared ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_run_report": {
        const pStart = payload.start_date ? String(payload.start_date).trim() : null;
        const pEnd = payload.end_date ? String(payload.end_date).trim() : null;
        const branchId = payload.branch_id ? String(payload.branch_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const defId = payload.report_definition_id ? String(payload.report_definition_id).trim() : null;
        if ((pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd)) ||
            [branchId, deptId, defId].some((id) => id && !isUuid(id))) {
          return jsonResponse({ error: "Invalid report parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_run_custom_report_v1", {
          p_tenant_id: tenantId,
          p_category: String(payload.category ?? "WORKFORCE").trim().toUpperCase(),
          p_selected_fields: Array.isArray(payload.selected_fields) ? payload.selected_fields.map(String) : null,
          p_start_date: pStart,
          p_end_date: pEnd,
          p_branch_id: branchId,
          p_department_id: deptId,
          p_report_definition_id: defId,
          p_limit: Math.min(Math.max(Number(payload.limit ?? 200), 1), 500),
          p_offset: Math.max(Number(payload.offset ?? 0), 0),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "wfa_record_export": {
        const fmt = String(payload.export_format ?? "").trim().toUpperCase();
        if (!["CSV", "XLSX", "PDF"].includes(fmt)) {
          return jsonResponse({ error: "export_format must be CSV, XLSX, or PDF" }, 400, origin);
        }
        const runId = payload.report_run_id ? String(payload.report_run_id).trim() : null;
        const defId = payload.report_definition_id ? String(payload.report_definition_id).trim() : null;
        if ((runId && !isUuid(runId)) || (defId && !isUuid(defId))) {
          return jsonResponse({ error: "Invalid UUID in export audit payload" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_record_report_export_v1", {
          p_tenant_id: tenantId,
          p_category: String(payload.category ?? "WORKFORCE").trim().toUpperCase(),
          p_export_format: fmt,
          p_file_name: String(payload.file_name ?? "").trim(),
          p_exported_fields: Array.isArray(payload.exported_fields) ? payload.exported_fields.map(String) : [],
          p_row_count: Math.max(0, Number(payload.row_count ?? 0)),
          p_file_size_bytes: Math.max(0, Number(payload.file_size_bytes ?? 0)),
          p_sha256_checksum: payload.sha256_checksum ? String(payload.sha256_checksum) : null,
          p_report_run_id: runId,
          p_report_definition_id: defId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      // ── Phase 03G: Employee Performance & KPI Management Engine ─────────────
      case "perf_bootstrap": {
        const cycleId = payload.cycle_id ? String(payload.cycle_id).trim() : null;
        if (cycleId && !isUuid(cycleId)) {
          return jsonResponse({ error: "cycle_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_get_performance_bootstrap_v1", {
          p_tenant_id: tenantId,
          p_cycle_id: cycleId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_upsert_settings": {
        const scaleMax = Math.min(Math.max(Number(payload.scoring_scale_max ?? 5.0), 1.0), 100.0);
        const { data, error } = await supabase.rpc("rpc_upsert_performance_settings_v1", {
          p_tenant_id: tenantId,
          p_enforce_kpi_weight_100: Boolean(payload.enforce_kpi_weight_100 ?? true),
          p_scoring_scale_max: scaleMax,
          p_peer_feedback_enabled: Boolean(payload.peer_feedback_enabled ?? false),
          p_require_self_before_manager: Boolean(payload.require_self_before_manager ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_upsert_kpi": {
        const cycleId = payload.cycle_id ? String(payload.cycle_id).trim() : null;
        const assignEmpId = payload.assign_employee_id ? String(payload.assign_employee_id).trim() : null;
        if ((cycleId && !isUuid(cycleId)) || (assignEmpId && !isUuid(assignEmpId))) {
          return jsonResponse({ error: "cycle_id and assign_employee_id must be valid UUIDs" }, 400, origin);
        }
        const kpiCode = String(payload.kpi_code ?? "").trim();
        const title = String(payload.title ?? "").trim();
        if (!kpiCode || !title) {
          return jsonResponse({ error: "kpi_code and title are required" }, 400, origin);
        }
        const weightPct = Math.min(Math.max(Number(payload.weight_pct ?? 20), 0), 100);
        const targetVal = Number(payload.target_value ?? 100);
        if (!Number.isFinite(targetVal)) {
          return jsonResponse({ error: "target_value must be finite" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_kpi_v1", {
          p_tenant_id: tenantId,
          p_kpi_code: kpiCode,
          p_title: title,
          p_category: String(payload.category ?? "OPERATIONAL").trim().toUpperCase(),
          p_description: String(payload.description ?? ""),
          p_measurement_unit: String(payload.measurement_unit ?? "%").trim() || "%",
          p_measurement_method: String(payload.measurement_method ?? "HIGHER_IS_BETTER").trim().toUpperCase(),
          p_formula_expression: String(payload.formula_expression ?? "ACTUAL_DIV_TARGET").trim().toUpperCase(),
          p_weight_pct: weightPct,
          p_target_value: targetVal,
          p_cycle_id: cycleId,
          p_assign_employee_id: assignEmpId,
          p_archive: Boolean(payload.archive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_record_kpi_measurement": {
        const assignId = String(payload.kpi_assignment_id ?? "").trim();
        const actualVal = Number(payload.actual_value);
        if (!isUuid(assignId) || !Number.isFinite(actualVal)) {
          return jsonResponse({ error: "kpi_assignment_id (UUID) and finite actual_value are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_record_kpi_measurement_v1", {
          p_tenant_id: tenantId,
          p_kpi_assignment_id: assignId,
          p_actual_value: actualVal,
          p_evidence_storage_path: payload.evidence_storage_path ? String(payload.evidence_storage_path).trim() : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_upsert_goal": {
        const cycleId = payload.cycle_id ? String(payload.cycle_id).trim() : null;
        const ownerEmpId = payload.owner_employee_id ? String(payload.owner_employee_id).trim() : null;
        const deadline = payload.time_bound_deadline ? String(payload.time_bound_deadline).trim() : null;
        if ((cycleId && !isUuid(cycleId)) || (ownerEmpId && !isUuid(ownerEmpId))) {
          return jsonResponse({ error: "cycle_id and owner_employee_id must be valid UUIDs" }, 400, origin);
        }
        if (deadline && !isIsoDate(deadline)) {
          return jsonResponse({ error: "time_bound_deadline must be YYYY-MM-DD" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_goal_v1", {
          p_tenant_id: tenantId,
          p_cycle_id: cycleId,
          p_goal_level: String(payload.goal_level ?? "INDIVIDUAL").trim().toUpperCase(),
          p_title: String(payload.title ?? "").trim(),
          p_specific_desc: String(payload.specific_desc ?? ""),
          p_measurable_metric: String(payload.measurable_metric ?? ""),
          p_achievable_plan: String(payload.achievable_plan ?? ""),
          p_relevant_alignment: String(payload.relevant_alignment ?? ""),
          p_time_bound_deadline: deadline,
          p_weight_pct: Math.min(Math.max(Number(payload.weight_pct ?? 25), 0), 100),
          p_target_value: Math.max(1, Number(payload.target_value ?? 100)),
          p_owner_employee_id: ownerEmpId,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_update_goal_progress": {
        const goalId = String(payload.goal_id ?? "").trim();
        if (!isUuid(goalId)) {
          return jsonResponse({ error: "goal_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_update_goal_progress_v1", {
          p_tenant_id: tenantId,
          p_goal_id: goalId,
          p_new_value: Number(payload.new_value ?? 0),
          p_note: String(payload.note ?? ""),
          p_approve_status: payload.approve_status ? String(payload.approve_status).trim().toUpperCase() : null,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_manage_cycle": {
        const cycleId = payload.cycle_id ? String(payload.cycle_id).trim() : null;
        const pStart = payload.period_start ? String(payload.period_start).trim() : null;
        const pEnd = payload.period_end ? String(payload.period_end).trim() : null;
        if ((cycleId && !isUuid(cycleId)) || (pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "Invalid cycle UUID or YYYY-MM-DD period dates" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_manage_performance_cycle_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_cycle_id: cycleId,
          p_cycle_code: payload.cycle_code ? String(payload.cycle_code).trim() : null,
          p_title: payload.title ? String(payload.title).trim() : null,
          p_cycle_type: String(payload.cycle_type ?? "ANNUAL").trim().toUpperCase(),
          p_period_start: pStart,
          p_period_end: pEnd,
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_submit_self_assessment": {
        const cycleId = String(payload.cycle_id ?? "").trim();
        if (!isUuid(cycleId)) {
          return jsonResponse({ error: "cycle_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_self_assessment_v1", {
          p_tenant_id: tenantId,
          p_cycle_id: cycleId,
          p_comments: String(payload.comments ?? ""),
          p_submit: Boolean(payload.submit ?? false),
          p_evidence_paths: Array.isArray(payload.evidence_paths) ? payload.evidence_paths.map(String) : [],
          p_competency_ratings: Array.isArray(payload.competency_ratings) ? payload.competency_ratings : [],
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_submit_manager_assessment": {
        const cycleId = String(payload.cycle_id ?? "").trim();
        const empId = String(payload.employee_id ?? "").trim();
        if (!isUuid(cycleId) || !isUuid(empId)) {
          return jsonResponse({ error: "cycle_id and employee_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_submit_manager_assessment_v1", {
          p_tenant_id: tenantId,
          p_cycle_id: cycleId,
          p_employee_id: empId,
          p_manager_comments: String(payload.manager_comments ?? ""),
          p_competency_ratings: Array.isArray(payload.competency_ratings) ? payload.competency_ratings : [],
          p_submit: Boolean(payload.submit ?? true),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_calibrate_and_finalize": {
        const cycleId = String(payload.cycle_id ?? "").trim();
        const empId = String(payload.employee_id ?? "").trim();
        const calibratedScore = Number(payload.calibrated_score);
        if (!isUuid(cycleId) || !isUuid(empId) || !Number.isFinite(calibratedScore)) {
          return jsonResponse({ error: "cycle_id, employee_id, and finite calibrated_score are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_calibrate_and_finalize_v1", {
          p_tenant_id: tenantId,
          p_cycle_id: cycleId,
          p_employee_id: empId,
          p_calibrated_score: Math.min(Math.max(calibratedScore, 0), 100),
          p_reason: String(payload.reason ?? ""),
          p_approve_final: Boolean(payload.approve_final ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_manage_pip": {
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const pipId = payload.pip_id ? String(payload.pip_id).trim() : null;
        const startD = payload.start_date ? String(payload.start_date).trim() : null;
        const endD = payload.end_date ? String(payload.end_date).trim() : null;
        if ((empId && !isUuid(empId)) || (pipId && !isUuid(pipId)) ||
            (startD && !isIsoDate(startD)) || (endD && !isIsoDate(endD))) {
          return jsonResponse({ error: "Invalid PIP UUID or YYYY-MM-DD date parameters" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_manage_pip_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_employee_id: empId,
          p_pip_id: pipId,
          p_reason: String(payload.reason ?? ""),
          p_start_date: startD,
          p_end_date: endD,
          p_objective_title: String(payload.objective_title ?? ""),
          p_action_title: String(payload.action_title ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_send_or_ack_feedback": {
        const recEmpId = payload.recipient_employee_id ? String(payload.recipient_employee_id).trim() : null;
        const fbId = payload.feedback_id ? String(payload.feedback_id).trim() : null;
        if ((recEmpId && !isUuid(recEmpId)) || (fbId && !isUuid(fbId))) {
          return jsonResponse({ error: "recipient_employee_id and feedback_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_send_or_ack_feedback_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "SEND").trim().toUpperCase(),
          p_recipient_employee_id: recEmpId,
          p_feedback_type: String(payload.feedback_type ?? "MANAGER").trim().toUpperCase(),
          p_category: String(payload.category ?? "COACHING").trim().toUpperCase(),
          p_message: String(payload.message ?? ""),
          p_feedback_id: fbId,
          p_ack_note: String(payload.ack_note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "perf_upsert_competency": {
        const compCode = String(payload.competency_code ?? "").trim();
        const title = String(payload.title ?? "").trim();
        if (!compCode || !title) {
          return jsonResponse({ error: "competency_code and title are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_upsert_competency_v1", {
          p_tenant_id: tenantId,
          p_competency_code: compCode,
          p_title: title,
          p_category: String(payload.category ?? "CORE").trim().toUpperCase(),
          p_definition: String(payload.definition ?? ""),
          p_rating_scale_max: Math.min(Math.max(Number(payload.rating_scale_max ?? 5), 3), 10),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_bootstrap": {
        const { data, error } = await supabase.rpc("rpc_lnd_bootstrap_v1", {
          p_tenant_id: tenantId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_upsert_settings": {
        const defaultPassing = Number(payload.default_passing_score ?? 75);
        const maxRetakes = Number(payload.max_assessment_retakes ?? 2);
        const scaleMax = Number(payload.scoring_scale_max ?? 100);
        if (!Number.isFinite(defaultPassing) || !Number.isFinite(maxRetakes) || !Number.isFinite(scaleMax)) {
          return jsonResponse({ error: "Numeric L&D settings must be finite" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_upsert_settings_v1", {
          p_tenant_id: tenantId,
          p_default_passing_score: Math.min(Math.max(defaultPassing, 0), 100),
          p_max_assessment_retakes: Math.min(Math.max(Math.trunc(maxRetakes), 0), 10),
          p_scoring_scale_max: Math.min(Math.max(scaleMax, 10), 1000),
          p_allow_self_enroll: Boolean(payload.allow_employee_self_enrollment ?? true),
          p_require_manager_approval: Boolean(payload.require_manager_approval ?? true),
          p_default_currency: String(payload.default_currency ?? "IDR").trim().toUpperCase(),
          p_industry_profile: String(payload.industry_compliance_profile ?? "UMUM_INDONESIA").trim().toUpperCase(),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_need": {
        const needId = payload.need_id ? String(payload.need_id).trim() : null;
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const catId = payload.catalog_id ? String(payload.catalog_id).trim() : null;
        const compId = payload.competency_id ? String(payload.competency_id).trim() : null;
        const ratingId = payload.performance_rating_id ? String(payload.performance_rating_id).trim() : null;
        if ((needId && !isUuid(needId)) || (empId && !isUuid(empId)) || (deptId && !isUuid(deptId)) ||
            (catId && !isUuid(catId)) || (compId && !isUuid(compId)) || (ratingId && !isUuid(ratingId))) {
          return jsonResponse({ error: "Invalid UUID in lnd_manage_need payload" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_manage_training_need_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_need_id: needId,
          p_need_code: payload.need_code ? String(payload.need_code).trim() : null,
          p_source_scope: String(payload.source_scope ?? "EMPLOYEE").trim().toUpperCase(),
          p_employee_id: empId,
          p_department_id: deptId,
          p_catalog_id: catId,
          p_competency_id: compId,
          p_performance_rating_id: ratingId,
          p_title: String(payload.title ?? ""),
          p_gap_description: String(payload.gap_description ?? ""),
          p_justification: String(payload.justification ?? ""),
          p_priority: String(payload.priority ?? "MEDIUM").trim().toUpperCase(),
          p_is_mandatory: Boolean(payload.is_mandatory_regulation ?? false),
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_upsert_catalog": {
        const courseCode = String(payload.course_code ?? "").trim();
        const title = String(payload.title ?? "").trim();
        const duration = Number(payload.duration_hours ?? 4);
        if (!courseCode || !title || !Number.isFinite(duration)) {
          return jsonResponse({ error: "course_code, title, and finite duration_hours are required" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_upsert_catalog_v1", {
          p_tenant_id: tenantId,
          p_course_code: courseCode,
          p_title: title,
          p_description: String(payload.description ?? ""),
          p_category_code: String(payload.category_code ?? "TECHNICAL").trim().toUpperCase(),
          p_category_name: String(payload.category_name ?? "Teknis & Kompetensi"),
          p_delivery_type: String(payload.delivery_type ?? "INTERNAL").trim().toUpperCase(),
          p_training_level: String(payload.training_level ?? "INTERMEDIATE").trim().toUpperCase(),
          p_duration_hours: Math.max(duration, 0.5),
          p_trainer_requirements: String(payload.trainer_requirements ?? ""),
          p_learning_objective: String(payload.learning_objective ?? ""),
          p_material_title: String(payload.material_title ?? ""),
          p_material_storage_path: payload.material_storage_path ? String(payload.material_storage_path).trim() : null,
          p_is_k3_safety: Boolean(payload.is_k3_safety ?? false),
          p_is_mandatory_compliance: Boolean(payload.is_mandatory_compliance ?? false),
          p_archive: Boolean(payload.archive ?? false),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_program_schedule": {
        const progId = payload.program_id ? String(payload.program_id).trim() : null;
        const catId = payload.catalog_id ? String(payload.catalog_id).trim() : null;
        const sessionDate = payload.session_date ? String(payload.session_date).trim() : null;
        const startTime = payload.start_time ? String(payload.start_time).trim() : "09:00";
        const endTime = payload.end_time ? String(payload.end_time).trim() : "12:00";
        const isIsoTime = (v: string): boolean => /^\d{2}:\d{2}(:\d{2})?$/.test(v);
        if ((progId && !isUuid(progId)) || (catId && !isUuid(catId)) ||
            (sessionDate && !isIsoDate(sessionDate)) || !isIsoTime(startTime) || !isIsoTime(endTime)) {
          return jsonResponse({ error: "Invalid program/schedule UUID, date, or HH:mm time" }, 400, origin);
        }
        const maxCap = Number(payload.max_capacity ?? 25);
        const { data, error } = await supabase.rpc("rpc_lnd_manage_program_and_schedule_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_program_id: progId,
          p_catalog_id: catId,
          p_program_code: payload.program_code ? String(payload.program_code).trim() : null,
          p_title: String(payload.title ?? ""),
          p_description: String(payload.description ?? ""),
          p_delivery_type: String(payload.delivery_type ?? "INTERNAL").trim().toUpperCase(),
          p_max_capacity: Number.isFinite(maxCap) ? Math.max(Math.trunc(maxCap), 1) : 25,
          p_instructor_name: String(payload.instructor_name ?? ""),
          p_location_name: String(payload.location_name ?? "Ruang Pelatihan Utama"),
          p_location_mode: String(payload.location_mode ?? "ONSITE").trim().toUpperCase(),
          p_timezone_id: String(payload.timezone_id ?? "Asia/Jakarta").trim(),
          p_session_date: sessionDate,
          p_start_time: startTime,
          p_end_time: endTime,
          p_online_url: payload.online_meeting_url ? String(payload.online_meeting_url).trim() : null,
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_enrollment": {
        const progId = payload.program_id ? String(payload.program_id).trim() : null;
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const enrId = payload.enrollment_id ? String(payload.enrollment_id).trim() : null;
        const needId = payload.need_id ? String(payload.need_id).trim() : null;
        if ((progId && !isUuid(progId)) || (empId && !isUuid(empId)) || (enrId && !isUuid(enrId)) || (needId && !isUuid(needId))) {
          return jsonResponse({ error: "Invalid UUID in lnd_manage_enrollment" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_manage_enrollment_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_program_id: progId,
          p_employee_id: empId,
          p_enrollment_id: enrId,
          p_need_id: needId,
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_record_attendance": {
        const sessionId = String(payload.session_id ?? "").trim();
        const empId = String(payload.employee_id ?? "").trim();
        if (!isUuid(sessionId) || !isUuid(empId)) {
          return jsonResponse({ error: "session_id and employee_id must be valid UUIDs" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_record_training_attendance_v1", {
          p_tenant_id: tenantId,
          p_session_id: sessionId,
          p_employee_id: empId,
          p_attendance_status: String(payload.attendance_status ?? "PRESENT").trim().toUpperCase(),
          p_notes: String(payload.notes ?? ""),
          p_trainer_confirm: Boolean(payload.trainer_confirm ?? false),
          p_hr_verify: Boolean(payload.hr_verify ?? false),
          p_adjustment_reason: String(payload.adjustment_reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_assessment": {
        const progId = payload.program_id ? String(payload.program_id).trim() : null;
        const assId = payload.assessment_id ? String(payload.assessment_id).trim() : null;
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        if ((progId && !isUuid(progId)) || (assId && !isUuid(assId)) || (empId && !isUuid(empId))) {
          return jsonResponse({ error: "Invalid UUID in lnd_manage_assessment" }, 400, origin);
        }
        const practical = payload.practical_score !== undefined && payload.practical_score !== null
          ? Number(payload.practical_score)
          : null;
        if (practical !== null && !Number.isFinite(practical)) {
          return jsonResponse({ error: "practical_score must be finite" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_manage_assessment_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_program_id: progId,
          p_assessment_id: assId,
          p_employee_id: empId,
          p_assessment_type: String(payload.assessment_type ?? "POST_TRAINING").trim().toUpperCase(),
          p_title: String(payload.title ?? ""),
          p_passing_score: Math.min(Math.max(Number(payload.passing_score ?? 75), 0), 100),
          p_max_retakes: Math.min(Math.max(Math.trunc(Number(payload.max_retakes ?? 2)), 0), 10),
          p_answers_json: Array.isArray(payload.answers_json) ? payload.answers_json : [],
          p_practical_score: practical,
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_certification": {
        const certId = payload.certification_id ? String(payload.certification_id).trim() : null;
        const empCertId = payload.emp_cert_id ? String(payload.emp_cert_id).trim() : null;
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const issueDate = payload.issue_date ? String(payload.issue_date).trim() : null;
        const expDate = payload.expiration_date ? String(payload.expiration_date).trim() : null;
        if ((certId && !isUuid(certId)) || (empCertId && !isUuid(empCertId)) || (empId && !isUuid(empId)) ||
            (issueDate && !isIsoDate(issueDate)) || (expDate && !isIsoDate(expDate))) {
          return jsonResponse({ error: "Invalid certification UUID or YYYY-MM-DD date" }, 400, origin);
        }
        const validity = payload.validity_months !== undefined && payload.validity_months !== null
          ? Math.max(Math.trunc(Number(payload.validity_months)), 1)
          : 24;
        const { data, error } = await supabase.rpc("rpc_lnd_manage_certification_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_certification_id: certId,
          p_emp_cert_id: empCertId,
          p_employee_id: empId,
          p_cert_code: payload.cert_code ? String(payload.cert_code).trim() : null,
          p_title: String(payload.title ?? ""),
          p_origin: String(payload.origin ?? "INTERNAL_COMPANY").trim().toUpperCase(),
          p_issuer_name: String(payload.issuer_name ?? "Internal Perusahaan"),
          p_validity_months: validity,
          p_certificate_number: String(payload.certificate_number ?? ""),
          p_issue_date: issueDate,
          p_expiration_date: expDate,
          p_document_storage_path: payload.document_storage_path ? String(payload.document_storage_path).trim() : null,
          p_is_mandatory: Boolean(payload.is_mandatory ?? false),
          p_reason: String(payload.reason ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_idp": {
        const idpId = payload.idp_id ? String(payload.idp_id).trim() : null;
        const empId = payload.employee_id ? String(payload.employee_id).trim() : null;
        const pStart = payload.period_start ? String(payload.period_start).trim() : null;
        const pEnd = payload.period_end ? String(payload.period_end).trim() : null;
        if ((idpId && !isUuid(idpId)) || (empId && !isUuid(empId)) ||
            (pStart && !isIsoDate(pStart)) || (pEnd && !isIsoDate(pEnd))) {
          return jsonResponse({ error: "Invalid IDP UUID or YYYY-MM-DD period" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_manage_idp_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_idp_id: idpId,
          p_employee_id: empId,
          p_title: String(payload.title ?? ""),
          p_period_start: pStart,
          p_period_end: pEnd,
          p_objective_title: String(payload.objective_title ?? ""),
          p_activity_type: String(payload.activity_type ?? "TRAINING").trim().toUpperCase(),
          p_activity_title: String(payload.activity_title ?? ""),
          p_mentor_name: payload.mentor_name ? String(payload.mentor_name).trim() : null,
          p_progress_pct: Math.min(Math.max(Number(payload.progress_pct ?? 0), 0), 100),
          p_note: String(payload.note ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_manage_budget_expense": {
        const budgetId = payload.budget_id ? String(payload.budget_id).trim() : null;
        const deptId = payload.department_id ? String(payload.department_id).trim() : null;
        const progId = payload.program_id ? String(payload.program_id).trim() : null;
        const expDate = payload.expense_date ? String(payload.expense_date).trim() : null;
        const amount = Number(payload.amount ?? 0);
        if ((budgetId && !isUuid(budgetId)) || (deptId && !isUuid(deptId)) || (progId && !isUuid(progId)) ||
            (expDate && !isIsoDate(expDate)) || !Number.isFinite(amount)) {
          return jsonResponse({ error: "Invalid budget UUID, date, or amount" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_manage_budget_and_expense_v1", {
          p_tenant_id: tenantId,
          p_operation: String(payload.operation ?? "").trim().toUpperCase(),
          p_budget_id: budgetId,
          p_budget_code: payload.budget_code ? String(payload.budget_code).trim() : null,
          p_title: String(payload.title ?? ""),
          p_fiscal_year: Math.min(Math.max(Math.trunc(Number(payload.fiscal_year ?? 2026)), 2020), 2100),
          p_budget_scope: String(payload.budget_scope ?? "ANNUAL_COMPANY").trim().toUpperCase(),
          p_department_id: deptId,
          p_program_id: progId,
          p_currency: String(payload.currency ?? "IDR").trim().toUpperCase(),
          p_amount: Math.max(amount, 0),
          p_expense_category: String(payload.expense_category ?? "TRAINER_FEE").trim().toUpperCase(),
          p_expense_date: expDate,
          p_source_reference: String(payload.source_reference ?? ""),
          p_description: String(payload.description ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_submit_feedback": {
        const progId = String(payload.program_id ?? "").trim();
        if (!isUuid(progId)) {
          return jsonResponse({ error: "Valid UUID program_id is required" }, 400, origin);
        }
        const clampStar = (val: unknown): number => {
          const n = Math.trunc(Number(val ?? 5));
          return Number.isFinite(n) ? Math.min(Math.max(n, 1), 5) : 5;
        };
        const { data, error } = await supabase.rpc("rpc_lnd_submit_training_feedback_v1", {
          p_tenant_id: tenantId,
          p_program_id: progId,
          p_overall_rating: clampStar(payload.overall_rating),
          p_trainer_rating: clampStar(payload.trainer_rating),
          p_relevance_rating: clampStar(payload.material_relevance_rating),
          p_comments: String(payload.comments ?? ""),
        });
        if (error) return jsonResponse({ error: error.message }, 400, origin);
        return jsonResponse(data, 200, origin);
      }
      case "lnd_compute_effectiveness": {
        const progId = payload.program_id ? String(payload.program_id).trim() : null;
        if (progId && !isUuid(progId)) {
          return jsonResponse({ error: "program_id must be a valid UUID" }, 400, origin);
        }
        const { data, error } = await supabase.rpc("rpc_lnd_compute_effectiveness_v1", {
          p_tenant_id: tenantId,
          p_program_id: progId,
        });
        if (error) return jsonResponse({ error: error.message }, 403, origin);
        return jsonResponse(data, 200, origin);
      }
      default:
        return jsonResponse({ error: `Unsupported action: ${action}` }, 400, origin);
    }
  } catch {
    return jsonResponse({ error: "Internal attendance gateway error" }, 500, origin);
  }
});
