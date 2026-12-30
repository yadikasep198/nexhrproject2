package com.example.core.realtime

import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseRuntimeConfig
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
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

  private val tenantTables = listOf(
    "announcement_audiences", "announcements", "anomaly_events", "anomaly_findings",
    "anomaly_investigations", "approval_instances", "approval_steps",
    "attendance_clarification_requests", "attendance_corrections", "attendance_daily_summaries",
    "attendance_events", "attendance_exception_records", "attendance_records",
    "attendance_selfie_evidence", "branches", "companies", "customer_feedback", "departments",
    "divisions", "employee_activity_logs", "employee_documents", "employee_employment_history",
    "employee_lifecycle_events", "employee_movements", "employee_profile_correction_requests",
    "employee_tasks", "employees", "experience_analytics_snapshots", "holiday_calendars",
    "hr_cases", "hr_requests", "job_levels", "leave_approval_steps", "leave_calendar_entries",
    "leave_requests", "leave_status_history", "leave_transactions", "memberships", "notifications",
    "overtime_approval_history", "overtime_calculation_results", "overtime_execution_records",
    "overtime_payroll_references", "overtime_requests", "payroll_corrections", "payroll_periods",
    "payroll_run_items", "payroll_runs", "payslips", "positions", "reporting_lines",
    "schedule_assignment_history", "schedule_assignments", "schedule_exceptions",
    "self_service_requests", "shift_assignments", "shifts", "support_ticket_messages",
    "support_tickets", "tenant_lifecycle_events", "tenant_onboarding_journeys",
    "tenant_onboarding_steps", "tenant_onboarding_tasks", "work_schedules", "workflow_assignments",
    "regulatory_impact_assessments", "regulatory_action_items", "regulatory_review_comments",
  )

  // Global regulatory catalogue tables have no tenant_id column. RLS still governs
  // row visibility; these subscriptions intentionally carry no client tenant filter.
  private val globalTables = listOf(
    "regulatory_sources", "regulatory_versions", "regulatory_articles",
    "regulatory_relationships", "regulatory_change_events", "regulatory_analysis",
    "regulatory_obligations", "regulatory_references", "regulatory_verification_records",
  )

  private val activeSockets = ConcurrentHashMap.newKeySet<WebSocket>()

  fun observeTenantChanges(
    tenantId: String,
    accessTokenProvider: suspend () -> String?,
  ): Flow<SupabaseDatabaseChange> = flow {
    require(tenantId.isNotBlank()) { "Tenant aktif wajib tersedia untuk Realtime." }
    var retryAttempt = 0
    while (currentCoroutineContext().isActive) {
      try {
        val accessToken = accessTokenProvider()?.takeIf(String::isNotBlank)
          ?: throw IllegalStateException("Access token tidak tersedia untuk Realtime.")
        emitAll(connectOnce(tenantId, accessToken, accessTokenProvider))
        retryAttempt = 0
      } catch (cancelled: CancellationException) {
        throw cancelled
      } catch (_: Exception) {
        retryAttempt += 1
      }
      if (currentCoroutineContext().isActive) {
        delay((1_000L shl retryAttempt.coerceAtMost(5)).coerceAtMost(30_000L))
      }
    }
  }

  private fun connectOnce(
    tenantId: String,
    accessToken: String,
    accessTokenProvider: suspend () -> String?,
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
        globalTables.forEach { table ->
          subscriptions.put(
            JSONObject()
              .put("event", "*")
              .put("schema", "public")
              .put("table", table),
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
        if (event == "phx_reply" && payload.optString("status") == "error") {
          output.close(IllegalStateException("Realtime channel join rejected"))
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
    httpClient.dispatcher.cancelAll()
  }
}
