package com.example.core.realtime

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.ByteString
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONArray
import org.json.JSONObject

enum class RealtimeConnectionState(val label: String) {
  DISCONNECTED("Terputus"),
  CONNECTING("Menghubungkan"),
  CONNECTED("Live"),
  RECONNECTING("Menyambung ulang"),
  ERROR("Gangguan Koneksi"),
}

data class SupabaseDatabaseChange(
  val schema: String,
  val table: String,
  val event: String,
  val commitTimestamp: String?,
)

class SupabaseRealtimeClient(
  private val configProvider: () -> SupabaseConfig = { SupabaseRuntimeConfig.current() },
  private val httpClient: OkHttpClient = OkHttpClient.Builder().build(),
) : Closeable {

  private val _connectionState = MutableStateFlow(RealtimeConnectionState.DISCONNECTED)
  val connectionState: StateFlow<RealtimeConnectionState> = _connectionState.asStateFlow()

  private val tenantTables = listOf(
    "announcement_audiences", "announcements", "anomaly_events", "anomaly_findings",
    "anomaly_investigations", "approval_instances", "approval_steps",
    "attendance_clarification_requests", "attendance_corrections", "attendance_daily_summaries",
    "attendance_events", "attendance_exception_records", "attendance_records",
    "attendance_selfie_evidence", "branches", "calendar_events", "calendar_publications",
    "career_paths", "career_progressions", "companies", "compliance_audits", "compliance_corrective_actions", "compliance_obligations", "corrective_actions", "critical_positions", "customer_feedback", "departments",
    "divisions", "employee_activity_logs", "employee_availability_overrides", "employee_document_verifications", "employee_documents", "employee_employment_history",
    "employee_feedback", "employee_lifecycle_events", "employee_movements", "employee_profile_correction_requests",
    "employee_recognition", "employee_relations_case_assignments", "employee_relations_cases",
    "employee_tasks", "employees", "employment_contract_amendments", "employment_contract_approvals", "employment_contract_signatures", "employment_contracts", "engagement_risk_indicators", "engagement_surveys",
    "experience_analytics_snapshots", "holiday_calendars",
    "hr_cases", "hr_policy_versions", "hr_requests", "internal_mobility_applications", "internal_mobility_opportunities",
    "internal_mobility_preferences", "investigation_tasks", "job_levels", "leave_accrual_rules", "leave_accrual_runs",
    "leave_approval_steps", "leave_audit_logs", "leave_calendar_entries", "leave_policies",
    "leave_policy_activation_history", "leave_request_attachments",
    "leave_request_balance_references", "leave_requests", "leave_status_history",
    "leave_transactions", "leave_types",
    "lnd_development_plans", "lnd_employee_certifications", "lnd_training_assessment_results",
    "lnd_training_assessments", "lnd_training_attendance", "lnd_training_budgets",
    "lnd_training_catalog", "lnd_training_effectiveness", "lnd_training_enrollments",
    "lnd_training_expenses", "lnd_training_needs", "lnd_training_programs",
    "lnd_training_schedules", "lnd_training_waitlists",
    "mediation_sessions", "memberships", "notifications",
    "overtime_approval_history", "overtime_calculation_results", "overtime_execution_records",
    "overtime_payroll_references", "overtime_requests", "payroll_corrections", "payroll_periods",
    "payroll_run_items", "payroll_runs", "payslips",
    "performance_cycles", "performance_feedback", "performance_feedback_acknowledgments",
    "performance_final_ratings", "performance_goal_updates", "performance_goals",
    "performance_improvement_plans", "performance_kpi_assignments",
    "performance_kpi_measurements", "performance_manager_assessments",
    "performance_reviews", "performance_self_assessments",
    "positions", "preventive_actions", "promotion_readiness_assessments", "recognition_categories", "regulatory_impact_assessments", "reporting_lines",
    "schedule_approval_steps", "schedule_assignment_history", "schedule_assignments",
    "schedule_conflicts", "schedule_events", "schedule_exceptions",
    "self_service_requests", "shift_assignments", "shift_exchange_requests",
    "shift_rotation_rules", "shift_rotation_runs", "shifts",
    "succession_approvals", "succession_candidates", "succession_development_actions", "succession_plans",
    "support_ticket_messages",
    "support_tickets", "talent_pool_members", "talent_pools", "tenant_lifecycle_events", "tenant_onboarding_journeys",
    "tenant_onboarding_steps", "tenant_onboarding_tasks", "work_schedules", "workflow_assignments",
    "workforce_analytics_events", "workforce_analytics_preferences",
    "workforce_analytics_snapshots", "workforce_capacity_snapshots",
    "workforce_demand_plans", "workforce_demand_requirements",
    "workforce_forecasts", "workforce_forecast_runs", "workforce_gap_analyses",
    "workforce_headcount_snapshots", "workforce_insight_actions", "workforce_insights",
    "workforce_intelligence_settings", "workforce_optimization_recommendations",
    "workforce_optimization_runs", "workforce_plan_approvals", "workforce_plan_revisions",
    "workforce_planning_events", "workforce_planning_scenarios",
    "workforce_report_definitions", "workforce_report_exports",
    "workforce_report_runs", "workforce_scenarios", "working_day_policies",
  )

  private val activeSockets = ConcurrentHashMap.newKeySet<WebSocket>()
  private val activeTenantTopics = ConcurrentHashMap<String, Boolean>()

  fun observeTenantChanges(
    tenantId: String,
    accessTokenProvider: suspend () -> String?,
  ): Flow<SupabaseDatabaseChange> = flow {
    require(tenantId.isNotBlank()) { "Tenant aktif wajib tersedia untuk Realtime." }
    // Prevent duplicate concurrent listeners for the same tenant on this client instance.
    if (activeTenantTopics.putIfAbsent(tenantId, true) != null) {
      return@flow
    }
    var retryAttempt = 0
    var hasConnectedOnce = false
    try {
      while (currentCoroutineContext().isActive) {
        try {
          _connectionState.value =
            if (hasConnectedOnce) RealtimeConnectionState.RECONNECTING
            else RealtimeConnectionState.CONNECTING
          val accessToken = accessTokenProvider()?.takeIf(String::isNotBlank)
            ?: throw IllegalStateException("Access token tidak tersedia untuk Realtime.")
          emitAll(connectOnce(tenantId, accessToken, accessTokenProvider, isReconnect = hasConnectedOnce))
          hasConnectedOnce = true
          retryAttempt = 0
        } catch (cancelled: CancellationException) {
          throw cancelled
        } catch (_: Exception) {
          retryAttempt += 1
          _connectionState.value =
            if (hasConnectedOnce) RealtimeConnectionState.RECONNECTING
            else RealtimeConnectionState.ERROR
        }
        if (currentCoroutineContext().isActive) {
          hasConnectedOnce = true
          delay((1_000L shl retryAttempt.coerceAtMost(5)).coerceAtMost(30_000L))
        }
      }
    } finally {
      activeTenantTopics.remove(tenantId)
      _connectionState.value = RealtimeConnectionState.DISCONNECTED
    }
  }

  private fun connectOnce(
    tenantId: String,
    accessToken: String,
    accessTokenProvider: suspend () -> String?,
    isReconnect: Boolean,
  ): Flow<SupabaseDatabaseChange> = callbackFlow {
    val output = this
    val config = configProvider()
    check(config.isConfigured) { "Supabase belum dikonfigurasi." }
    val base = config.projectUrl.trim().trimEnd('/').toHttpUrl()
    val wsHttpUrl = base.newBuilder()
      .scheme("https")
      .encodedPath("/realtime/v1/websocket")
      .addQueryParameter("apikey", config.publishableAnonKey)
      .addQueryParameter("vsn", "1.0.0")
      .build()
    val wsUrl = wsHttpUrl.toString().replaceFirst("https://", "wss://")
    val topic = "realtime:tenant-$tenantId"
    var socket: WebSocket? = null
    var heartbeat: Job? = null
    val ref = AtomicInteger(1)
    var activeToken = accessToken

    val listener = object : WebSocketListener() {
      override fun onOpen(webSocket: WebSocket, response: okhttp3.Response) {
        val subscriptions = JSONArray()
        tenantTables.forEach { table ->
          subscriptions.put(
            JSONObject()
              .put("event", "*")
              .put("schema", "public")
              .put("table", table)
              .put("filter", "tenant_id=eq.$tenantId"),
          )
        }
        subscriptions.put(
          JSONObject().put("event", "*").put("schema", "public").put("table", "tenants")
            .put("filter", "id=eq.$tenantId"),
        )
        val payload = JSONObject()
          .put(
            "config",
            JSONObject()
              .put("broadcast", JSONObject().put("ack", false).put("self", false))
              .put("presence", JSONObject().put("enabled", false).put("key", ""))
              .put("postgres_changes", subscriptions)
              .put("private", false),
          )
          .put("access_token", accessToken)
        webSocket.send(
          JSONObject().put("topic", topic).put("event", "phx_join").put("payload", payload)
            .put("ref", "1").put("join_ref", "1").toString(),
        )
        heartbeat = output.launch {
          while (isActive) {
            delay(25_000L)
            val refreshedToken = accessTokenProvider()?.takeIf(String::isNotBlank)
            if (refreshedToken != null && refreshedToken != activeToken) {
              activeToken = refreshedToken
              webSocket.send(
                JSONObject().put("topic", topic).put("event", "access_token")
                  .put("payload", JSONObject().put("access_token", refreshedToken))
                  .put("ref", ref.incrementAndGet().toString()).put("join_ref", "1").toString(),
              )
            }
            val heartbeatRef = ref.incrementAndGet().toString()
            webSocket.send(
              JSONObject().put("topic", "phoenix").put("event", "heartbeat")
                .put("payload", JSONObject()).put("ref", heartbeatRef).toString(),
            )
          }
        }
      }

      override fun onMessage(webSocket: WebSocket, text: String) {
        val message = runCatching { JSONObject(text) }.getOrNull() ?: return
        val event = message.optString("event")
        val payload = message.optJSONObject("payload") ?: JSONObject()
        if (event == "phx_reply" && message.optString("topic") == topic) {
          val status = payload.optString("status")
          if (status == "error") {
            _connectionState.value = RealtimeConnectionState.ERROR
            output.close(IllegalStateException("Realtime channel join rejected"))
            return
          }
          if (status == "ok") {
            _connectionState.value = RealtimeConnectionState.CONNECTED
            if (isReconnect) {
              output.trySend(
                SupabaseDatabaseChange(
                  schema = "system",
                  table = RECONNECT_RESYNC_TABLE,
                  event = "RESYNC",
                  commitTimestamp = null,
                ),
              )
            }
          }
          return
        }
        if (event != "postgres_changes") return
        val data = payload.optJSONObject("data") ?: payload
        val table = data.optString("table").ifBlank { payload.optString("table") }
        val schema = data.optString("schema", "public")
        if (table.isNotBlank()) {
          output.trySend(
            SupabaseDatabaseChange(
              schema = schema,
              table = table,
              event = data.optString("type", data.optString("eventType", "UNKNOWN")),
              commitTimestamp = data.optString("commit_timestamp").takeIf(String::isNotBlank),
            ),
          )
        }
      }

      override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
        // Postgres Changes uses JSON text frames for protocol v1.0.0.
      }

      override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
        webSocket.close(code, reason)
      }

      override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
        activeSockets.remove(webSocket)
        output.close()
      }

      override fun onFailure(webSocket: WebSocket, t: Throwable, response: okhttp3.Response?) {
        activeSockets.remove(webSocket)
        _connectionState.value = RealtimeConnectionState.RECONNECTING
        output.close(t)
      }
    }

    socket = httpClient.newWebSocket(Request.Builder().url(wsUrl).build(), listener)
    socket?.let(activeSockets::add)
    awaitClose {
      heartbeat?.cancel()
      socket?.let { activeSockets.remove(it); it.close(1000, "NexHR screen scope ended") }
    }
  }

  override fun close() {
    activeSockets.toList().forEach { it.close(1000, "NexHR realtime scope ended") }
    activeSockets.clear()
    activeTenantTopics.clear()
    _connectionState.value = RealtimeConnectionState.DISCONNECTED
    httpClient.dispatcher.cancelAll()
  }

  companion object {
    const val RECONNECT_RESYNC_TABLE = "__reconnected__"
    val LEAVE_BALANCE_TABLES = setOf(
      "leave_transactions",
      "leave_request_balance_references",
      "leave_requests",
      "leave_policies",
      "leave_policy_activation_history",
      "leave_accrual_rules",
      "leave_accrual_runs",
      "leave_types",
    )
    val SCHEDULING_TABLES = setOf(
      "shifts",
      "work_schedules",
      "schedule_assignments",
      "schedule_assignment_history",
      "schedule_exceptions",
      "shift_rotation_rules",
      "shift_rotation_runs",
      "shift_exchange_requests",
      "schedule_conflicts",
      "schedule_approval_steps",
      "schedule_events",
      "overtime_requests",
    )
    val CALENDAR_TABLES = setOf(
      "holiday_calendars",
      "working_day_policies",
      "employee_availability_overrides",
      "calendar_publications",
      "calendar_events",
      "leave_requests",
      "schedule_assignments",
    )
    val PLANNING_TABLES = setOf(
      "workforce_demand_plans",
      "workforce_demand_requirements",
      "workforce_plan_approvals",
      "workforce_plan_revisions",
      "workforce_planning_scenarios",
      "workforce_optimization_runs",
      "workforce_optimization_recommendations",
      "workforce_capacity_snapshots",
      "workforce_gap_analyses",
      "workforce_forecasts",
      "workforce_planning_events",
    )
    val ANALYTICS_TABLES = setOf(
      "workforce_analytics_preferences",
      "workforce_analytics_snapshots",
      "workforce_report_definitions",
      "workforce_report_runs",
      "workforce_report_exports",
      "workforce_insights",
      "workforce_analytics_events",
    )
    val ANALYTICS_SOURCE_TABLES = setOf(
      "attendance_daily_summaries",
      "attendance_records",
      "overtime_requests",
      "leave_requests",
      "leave_transactions",
      "schedule_assignments",
      "schedule_conflicts",
      "employee_movements",
      "employees",
      "workforce_gap_analyses",
      "workforce_capacity_snapshots",
      "workforce_forecasts",
    )
    val PERFORMANCE_TABLES = setOf(
      "performance_kpi_assignments",
      "performance_kpi_measurements",
      "performance_goals",
      "performance_goal_updates",
      "performance_cycles",
      "performance_self_assessments",
      "performance_manager_assessments",
      "performance_reviews",
      "performance_final_ratings",
      "performance_improvement_plans",
      "performance_feedback",
      "performance_feedback_acknowledgments",
    )
    val LND_TABLES = setOf(
      "lnd_training_needs",
      "lnd_training_catalog",
      "lnd_training_programs",
      "lnd_training_schedules",
      "lnd_training_enrollments",
      "lnd_training_waitlists",
      "lnd_training_attendance",
      "lnd_training_assessments",
      "lnd_training_assessment_results",
      "lnd_employee_certifications",
      "lnd_development_plans",
      "lnd_training_budgets",
      "lnd_training_expenses",
      "lnd_training_effectiveness",
    )
    val CAREER_TABLES = setOf(
      "career_paths",
      "career_progressions",
      "promotion_readiness_assessments",
      "internal_mobility_opportunities",
      "internal_mobility_applications",
      "internal_mobility_preferences",
      "talent_pools",
      "talent_pool_members",
      "critical_positions",
      "succession_plans",
      "succession_candidates",
      "succession_development_actions",
      "succession_approvals",
    )
    // Only safe non-anonymous Phase 03J tables (never responses, answers, or participation).
    val ENGAGEMENT_TABLES = setOf(
      "engagement_surveys",
      "employee_feedback",
      "employee_recognition",
      "engagement_risk_indicators",
      "recognition_categories",
    )
    // Only safe non-sensitive Phase 03K workflow metadata tables (never identity vault, findings, evidence, interviews, comms, or disciplinary).
    val RELATIONS_TABLES = setOf(
      "employee_relations_cases",
      "employee_relations_case_assignments",
      "investigation_tasks",
      "mediation_sessions",
      "corrective_actions",
      "preventive_actions",
    )
    // Only safe non-sensitive Phase 03L status tables (never audit logs, access logs, storage paths, or template bodies).
    val DOCUMENTS_TABLES = setOf(
      "employee_documents",
      "employee_document_verifications",
      "employment_contracts",
      "employment_contract_approvals",
      "employment_contract_signatures",
      "employment_contract_amendments",
    )
    // Only safe non-sensitive Phase 03M workflow status tables (never evidence paths, findings, or acks).
    val COMPLIANCE_TABLES = setOf(
      "compliance_obligations",
      "hr_policy_versions",
      "compliance_audits",
      "compliance_corrective_actions",
      "regulatory_impact_assessments",
    )
    val INTELLIGENCE_TABLES = setOf(
      "workforce_insight_actions",
      "workforce_intelligence_settings",
      "workforce_forecast_runs",
      "workforce_forecast_results",
      "workforce_scenarios",
      "workforce_insights",
      "workforce_headcount_snapshots",
    )
  }
}
