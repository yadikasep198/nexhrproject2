package com.example.core.reliability

import com.example.core.network.SupabaseConfig
import kotlin.math.min
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Phase 10H operational reliability primitives.
 * Pure Kotlin & API-24 safe (no java.time.* or android.* dependencies).
 *
 * NOTE: In-memory logger and job runner operate strictly inside the local runtime.
 * Centralized APM/SIEM shipping, pg_cron scheduling, and live uptime telemetry
 * require external infrastructure and are NOT claimed as active here.
 */

enum class AppEnvironment {
  LOCAL_DEV,
  AUTOMATED_TEST,
  STAGING,
  PRODUCTION,
}

data class EnvironmentCheckResult(
  val isValid: Boolean,
  val violations: List<String>,
)

object EnvironmentGuard {
  fun validate(
    environment: AppEnvironment,
    supabaseConfig: SupabaseConfig,
    isDebugBuild: Boolean,
    isPreviewModeActive: Boolean,
    knownProductionProjectHost: String? = null,
  ): EnvironmentCheckResult {
    val violations = mutableListOf<String>()
    val url = supabaseConfig.projectUrl.trim().lowercase()
    val prodHost = knownProductionProjectHost?.trim()?.lowercase()?.takeIf { it.isNotBlank() }

    if (supabaseConfig.publishableAnonKey.isNotBlank() && !supabaseConfig.isSafePublishableKey) {
      violations += "Kunci Supabase tidak aman (terindikasi service_role) dilarang di klien."
    }

    if (url.isNotBlank() && !url.startsWith("https://")) {
      violations += "Endpoint Supabase wajib menggunakan HTTPS."
    }

    if (url.contains("@")) {
      violations += "URL endpoint tidak boleh mengandung kredensial tersemat."
    }

    when (environment) {
      AppEnvironment.PRODUCTION -> {
        if (isDebugBuild) {
          violations += "Build debug dilarang dijalankan pada environment PRODUCTION."
        }
        if (isPreviewModeActive) {
          violations += "Mode preview/in-memory dilarang aktif sebagai backend utama PRODUCTION."
        }
        if (!supabaseConfig.isConfigured) {
          violations += "PRODUCTION memerlukan SUPABASE_URL dan publishable key yang valid."
        }
      }
      AppEnvironment.LOCAL_DEV, AppEnvironment.AUTOMATED_TEST -> {
        if (prodHost != null && url.contains(prodHost)) {
          violations += "Environment $environment tidak boleh mengarah ke host PRODUCTION ($prodHost)."
        }
      }
      AppEnvironment.STAGING -> {
        if (prodHost != null && url.contains(prodHost)) {
          violations += "Environment STAGING tidak boleh berbagi database host dengan PRODUCTION."
        }
      }
    }

    return EnvironmentCheckResult(
      isValid = violations.isEmpty(),
      violations = violations,
    )
  }
}

enum class LogSeverity {
  DEBUG,
  INFO,
  WARN,
  ERROR,
  CRITICAL,
}

data class StructuredLogEntry(
  val timestampMs: Long,
  val severity: LogSeverity,
  val component: String,
  val event: String,
  val correlationId: String?,
  val tenantId: String?,
  val redactedMessage: String,
  val redactedMetadata: Map<String, String>,
)

object SensitiveDataRedactor {
  private val jwtRegex = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""")
  private val bearerRegex = Regex("""(?i)\bbearer\s+[A-Za-z0-9._\-+/=]+""")
  private val serviceRoleRegex = Regex("""(?i)(service_role|sb_secret)[=: ]*[A-Za-z0-9._\-]*""")
  private val secretPairRegex =
    Regex("""(?i)\b(password|passwd|pwd|secret|api_?key|access_?token|refresh_?token|cvv|pin|otp)\s*[:=]\s*["']?[^\s,"';}]+["']?""")
  private val longDigitRegex = Regex("""\b\d{10,19}\b""")

  private val sensitiveKeyNames =
    setOf(
      "password",
      "passwd",
      "token",
      "access_token",
      "refresh_token",
      "authorization",
      "cookie",
      "secret",
      "api_key",
      "service_role",
      "nik",
      "npwp",
      "bank_account",
      "account_number",
      "rekening",
      "salary",
      "gaji",
      "cvv",
      "card_number",
    )

  fun redactText(raw: String): String =
    raw
      .replace(jwtRegex, "[REDACTED_JWT]")
      .replace(bearerRegex, "Bearer [REDACTED_TOKEN]")
      .replace(serviceRoleRegex, "[REDACTED_SECRET_ROLE]")
      .replace(secretPairRegex) { match ->
        val key = match.groupValues.getOrNull(1).orEmpty()
        "$key=[REDACTED]"
      }
      .replace(longDigitRegex) { match ->
        val digits = match.value
        val tail = digits.takeLast(4)
        "******$tail"
      }

  fun redactMetadata(metadata: Map<String, String>): Map<String, String> =
    metadata.entries.associate { (k, v) ->
      val lowerKey = k.trim().lowercase()
      val safeValue =
        if (sensitiveKeyNames.any { lowerKey.contains(it) }) {
          "[REDACTED]"
        } else {
          redactText(v)
        }
      k to safeValue
    }
}

class StructuredRedactedLogger(
  private val maxBufferSize: Int = 200,
) {
  private val buffer = ArrayDeque<StructuredLogEntry>()

  fun log(
    severity: LogSeverity,
    component: String,
    event: String,
    message: String,
    correlationId: String? = null,
    tenantId: String? = null,
    metadata: Map<String, String> = emptyMap(),
    timestampMs: Long = System.currentTimeMillis(),
  ): StructuredLogEntry {
    val entry =
      StructuredLogEntry(
        timestampMs = timestampMs,
        severity = severity,
        component = component.trim(),
        event = event.trim(),
        correlationId = correlationId?.trim()?.takeIf { it.isNotBlank() },
        tenantId = tenantId?.trim()?.takeIf { it.isNotBlank() },
        redactedMessage = SensitiveDataRedactor.redactText(message),
        redactedMetadata = SensitiveDataRedactor.redactMetadata(metadata),
      )
    synchronized(buffer) {
      if (buffer.size >= maxBufferSize) {
        buffer.removeFirst()
      }
      buffer.addLast(entry)
    }
    return entry
  }

  fun recentEntries(): List<StructuredLogEntry> =
    synchronized(buffer) { buffer.toList() }

  fun clear() {
    synchronized(buffer) { buffer.clear() }
  }
}

enum class HealthCheckType {
  LIVENESS,
  READINESS,
  DEPENDENCY,
  BUSINESS,
}

enum class HealthStatus {
  HEALTHY,
  DEGRADED,
  DOWN,
  UNKNOWN,
}

data class HealthCheckResult(
  val component: String,
  val checkType: HealthCheckType,
  val status: HealthStatus,
  val latencyMs: Long,
  val internalDetail: String,
)

data class PublicHealthSummary(
  val overallStatus: HealthStatus,
  val statusMessage: String,
  val evaluatedAtMs: Long,
)

object HealthCheckEvaluator {
  /**
   * Computes aggregate operational status without treating HTTP 200 liveness alone
   * as proof that critical HRIS business workflows are healthy.
   */
  fun evaluateOverall(checks: List<HealthCheckResult>): HealthStatus {
    if (checks.isEmpty()) return HealthStatus.UNKNOWN
    if (checks.any { it.status == HealthStatus.DOWN && (it.checkType == HealthCheckType.READINESS || it.checkType == HealthCheckType.BUSINESS || it.checkType == HealthCheckType.DEPENDENCY) }) {
      return HealthStatus.DOWN
    }
    if (checks.any { it.status == HealthStatus.DOWN || it.status == HealthStatus.DEGRADED }) {
      return HealthStatus.DEGRADED
    }
    if (checks.any { it.status == HealthStatus.UNKNOWN }) {
      return HealthStatus.UNKNOWN
    }
    return HealthStatus.HEALTHY
  }

  /** Strips internal details, stack traces, hosts, and component topology for public callers. */
  fun toPublicSummary(
    checks: List<HealthCheckResult>,
    evaluatedAtMs: Long = System.currentTimeMillis(),
  ): PublicHealthSummary {
    val overall = evaluateOverall(checks)
    val message =
      when (overall) {
        HealthStatus.HEALTHY -> "Layanan utama beroperasi normal."
        HealthStatus.DEGRADED -> "Sebagian layanan mengalami penurunan performa."
        HealthStatus.DOWN -> "Layanan mengalami gangguan sementara."
        HealthStatus.UNKNOWN -> "Status operasional belum dapat diverifikasi."
      }
    return PublicHealthSummary(
      overallStatus = overall,
      statusMessage = message,
      evaluatedAtMs = evaluatedAtMs,
    )
  }
}

data class RetryPolicy(
  val maxAttempts: Int = 5,
  val baseBackoffMs: Long = 1_000L,
  val maxBackoffMs: Long = 60_000L,
) {
  init {
    require(maxAttempts in 1..20) { "maxAttempts must be between 1 and 20" }
    require(baseBackoffMs >= 0L) { "baseBackoffMs must be non-negative" }
    require(maxBackoffMs >= baseBackoffMs) { "maxBackoffMs must be >= baseBackoffMs" }
  }

  fun computeBackoffMs(failedAttemptNumber: Int): Long {
    val exponent = (failedAttemptNumber - 1).coerceIn(0, 20)
    val multiplier = 1L shl exponent
    val candidate =
      if (baseBackoffMs > 0L && multiplier > Long.MAX_VALUE / baseBackoffMs) {
        maxBackoffMs
      } else {
        baseBackoffMs * multiplier
      }
    return min(candidate, maxBackoffMs)
  }
}

enum class JobExecutionStatus {
  QUEUED,
  RUNNING,
  RETRY_SCHEDULED,
  SUCCEEDED,
  DEAD_LETTER,
  CANCELED,
}

data class BackgroundJobRecord(
  val jobId: String,
  val jobType: String,
  val idempotencyKey: String,
  val tenantId: String?,
  val correlationId: String?,
  val status: JobExecutionStatus,
  val attemptCount: Int,
  val maxAttempts: Int,
  val nextAttemptAtMs: Long,
  val lastErrorRedacted: String?,
  val updatedAtMs: Long,
)

class InMemoryIdempotentJobRunner(
  private val defaultPolicy: RetryPolicy = RetryPolicy(),
) {
  private val mutex = Mutex()
  private val jobsByKey = LinkedHashMap<String, BackgroundJobRecord>()
  private var sequence = 0L

  suspend fun enqueue(
    jobType: String,
    idempotencyKey: String,
    tenantId: String? = null,
    correlationId: String? = null,
    maxAttempts: Int = defaultPolicy.maxAttempts,
    nowMs: Long = System.currentTimeMillis(),
  ): BackgroundJobRecord =
    mutex.withLock {
      val cleanKey = idempotencyKey.trim()
      require(cleanKey.isNotEmpty()) { "idempotencyKey must not be blank" }
      val existing = jobsByKey[cleanKey]
      if (existing != null) {
        return@withLock existing
      }
      sequence += 1L
      val created =
        BackgroundJobRecord(
          jobId = "job-$sequence",
          jobType = jobType.trim(),
          idempotencyKey = cleanKey,
          tenantId = tenantId,
          correlationId = correlationId,
          status = JobExecutionStatus.QUEUED,
          attemptCount = 0,
          maxAttempts = maxAttempts.coerceIn(1, 20),
          nextAttemptAtMs = nowMs,
          lastErrorRedacted = null,
          updatedAtMs = nowMs,
        )
      jobsByKey[cleanKey] = created
      created
    }

  suspend fun executeWithRetry(
    idempotencyKey: String,
    policy: RetryPolicy = defaultPolicy,
    nowProviderMs: () -> Long = { System.currentTimeMillis() },
    block: suspend (attempt: Int) -> Unit,
  ): BackgroundJobRecord {
    val cleanKey = idempotencyKey.trim()
    val job =
      mutex.withLock {
        val existing = jobsByKey[cleanKey]
          ?: error("Job not found for key: $cleanKey")
        if (existing.status == JobExecutionStatus.SUCCEEDED || existing.status == JobExecutionStatus.CANCELED) {
          return existing
        }
        val nextAttempt = existing.attemptCount + 1
        val running =
          existing.copy(
            status = JobExecutionStatus.RUNNING,
            attemptCount = nextAttempt,
            updatedAtMs = nowProviderMs(),
          )
        jobsByKey[cleanKey] = running
        running
      }

    return try {
      block(job.attemptCount)
      mutex.withLock {
        val done =
          job.copy(
            status = JobExecutionStatus.SUCCEEDED,
            lastErrorRedacted = null,
            updatedAtMs = nowProviderMs(),
          )
        jobsByKey[cleanKey] = done
        done
      }
    } catch (t: Throwable) {
      val safeError = SensitiveDataRedactor.redactText(t.message ?: t::class.java.simpleName)
      mutex.withLock {
        val now = nowProviderMs()
        val updated =
          if (job.attemptCount >= job.maxAttempts) {
            job.copy(
              status = JobExecutionStatus.DEAD_LETTER,
              lastErrorRedacted = safeError,
              updatedAtMs = now,
            )
          } else {
            val backoffMs = policy.computeBackoffMs(job.attemptCount)
            job.copy(
              status = JobExecutionStatus.RETRY_SCHEDULED,
              nextAttemptAtMs = now + backoffMs,
              lastErrorRedacted = safeError,
              updatedAtMs = now,
            )
          }
        jobsByKey[cleanKey] = updated
        updated
      }
    }
  }

  suspend fun snapshot(): List<BackgroundJobRecord> =
    mutex.withLock { jobsByKey.values.toList() }

  suspend fun deadLetterJobs(): List<BackgroundJobRecord> =
    mutex.withLock { jobsByKey.values.filter { it.status == JobExecutionStatus.DEAD_LETTER } }
}

enum class IncidentSeverity(
  val code: String,
  val targetAckMinutes: Int,
  val description: String,
) {
  SEV_1("SEV-1", 15, "Outage total, kebocoran data, atau kegagalan payroll/billing kritikal lintas tenant."),
  SEV_2("SEV-2", 60, "Modul kritikal (auth, absensi, payroll) terdegradasi signifikan tanpa workaround aman."),
  SEV_3("SEV-3", 240, "Gangguan parsial/non-kritikal dengan workaround tersedia."),
  SEV_4("SEV-4", 1440, "Bug minor, kosmetik, atau permintaan penyempurnaan operasional."),
}

enum class IncidentStatus {
  OPEN,
  CONTAINED,
  RECOVERING,
  RESOLVED,
  POST_INCIDENT_REVIEW,
}

data class IncidentRecord(
  val incidentCode: String,
  val severity: IncidentSeverity,
  val status: IncidentStatus,
  val component: String,
  val impactSummary: String,
  val affectedTenantId: String? = null,
  val ownerLabel: String = "UNASSIGNED",
  val rootCauseSummary: String? = null,
  val preventiveAction: String? = null,
)
