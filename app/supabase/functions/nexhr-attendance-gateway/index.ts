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

  const action = String(payload.action ?? "").trim();
  const tenantId = String(payload.tenant_id ?? "").trim();
  if (!tenantId) {
    return jsonResponse({ error: "tenant_id is required" }, 400, origin);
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
      case "list_leave_requests": {
        let query = supabase
          .from("leave_requests")
          .select("*")
          .eq("tenant_id", tenantId)
          .order("submitted_at", { ascending: false })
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
        if (signed.error) return jsonResponse({ error: signed.error.message }, 502, origin);
        return jsonResponse({ ...rec, signed_upload_url: signed.data?.signedUrl ?? null }, 200, origin);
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
      default:
        return jsonResponse({ error: `Unsupported action: ${action}` }, 400, origin);
    }
  } catch {
    return jsonResponse({ error: "Internal attendance gateway error" }, 500, origin);
  }
});
