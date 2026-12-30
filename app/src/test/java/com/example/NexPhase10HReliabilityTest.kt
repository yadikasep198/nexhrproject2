package com.example

import com.example.core.network.SupabaseConfig
import com.example.core.reliability.AppEnvironment
import com.example.core.reliability.EnvironmentGuard
import com.example.core.reliability.HealthCheckEvaluator
import com.example.core.reliability.HealthCheckResult
import com.example.core.reliability.HealthCheckType
import com.example.core.reliability.HealthStatus
import com.example.core.reliability.InMemoryIdempotentJobRunner
import com.example.core.reliability.JobExecutionStatus
import com.example.core.reliability.LogSeverity
import com.example.core.reliability.RetryPolicy
import com.example.core.reliability.SensitiveDataRedactor
import com.example.core.reliability.StructuredRedactedLogger
import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.tenant.support.domain.ImportColumnMapping
import com.example.feature.tenant.support.domain.OnboardingSupportRules
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase10HReliabilityTest {

  private fun base64UrlEncode(raw: String): String {
    val bytes = raw.toByteArray(Charsets.UTF_8)
    val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = StringBuilder()
    var i = 0
    while (i < bytes.size) {
      val b0 = bytes[i].toInt() and 0xFF
      val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else -1
      val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else -1
      out.append(alphabet[b0 ushr 2])
      out.append(alphabet[((b0 and 0x03) shl 4) or (if (b1 >= 0) b1 ushr 4 else 0)])
      if (b1 >= 0) {
        out.append(alphabet[((b1 and 0x0F) shl 2) or (if (b2 >= 0) b2 ushr 6 else 0)])
      }
      if (b2 >= 0) {
        out.append(alphabet[b2 and 0x3F])
      }
      i += 3
    }
    return out.toString()
  }

  @Test
  fun api24_safe_supabase_key_guard_blocks_service_role_and_accepts_anon_jwt() {
    val header = base64UrlEncode("""{"alg":"HS256","typ":"JWT"}""")
    val anonPayload = base64UrlEncode("""{"role":"anon","iss":"supabase"}""")
    val servicePayload = base64UrlEncode("""{"role":"service_role","iss":"supabase"}""")
    val anonJwt = "$header.$anonPayload.sig_placeholder_anon"
    val serviceJwt = "$header.$servicePayload.sig_placeholder_srv"

    assertTrue(SupabaseConfig("https://example.supabase.co", anonJwt).isSafePublishableKey)
    assertTrue(SupabaseConfig("https://example.supabase.co", anonJwt).isConfigured)
    assertFalse(SupabaseConfig("https://example.supabase.co", serviceJwt).isSafePublishableKey)
    assertFalse(SupabaseConfig("https://example.supabase.co", serviceJwt).isConfigured)
    assertFalse(SupabaseConfig("https://example.supabase.co", "sb_service_role_dummy").isSafePublishableKey)
  }

  @Test
  fun environment_guard_enforces_separation_and_production_safety() {
    val anonJwt =
      "${base64UrlEncode("""{"alg":"HS256"}""")}.${base64UrlEncode("""{"role":"anon"}""")}.sig"
    val prodHost = "prod-nexhr.supabase.co"
    val prodCfg = SupabaseConfig("https://$prodHost", anonJwt)
    val stagingCfg = SupabaseConfig("https://stg-nexhr.supabase.co", anonJwt)

    val prodInvalid =
      EnvironmentGuard.validate(
        environment = AppEnvironment.PRODUCTION,
        supabaseConfig = prodCfg,
        isDebugBuild = true,
        isPreviewModeActive = true,
        knownProductionProjectHost = prodHost,
      )
    assertFalse(prodInvalid.isValid)
    assertTrue(prodInvalid.violations.size >= 2)

    val prodValid =
      EnvironmentGuard.validate(
        environment = AppEnvironment.PRODUCTION,
        supabaseConfig = prodCfg,
        isDebugBuild = false,
        isPreviewModeActive = false,
        knownProductionProjectHost = prodHost,
      )
    assertTrue(prodValid.isValid)

    val devPointingToProd =
      EnvironmentGuard.validate(
        environment = AppEnvironment.LOCAL_DEV,
        supabaseConfig = prodCfg,
        isDebugBuild = true,
        isPreviewModeActive = true,
        knownProductionProjectHost = prodHost,
      )
    assertFalse(devPointingToProd.isValid)

    val stagingIsolated =
      EnvironmentGuard.validate(
        environment = AppEnvironment.STAGING,
        supabaseConfig = stagingCfg,
        isDebugBuild = false,
        isPreviewModeActive = false,
        knownProductionProjectHost = prodHost,
      )
    assertTrue(stagingIsolated.isValid)
  }

  @Test
  fun structured_logger_redacts_secrets_tokens_and_pii_numbers() {
    val logger = StructuredRedactedLogger(maxBufferSize = 10)
    val fakeJwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signatureTokenXYZ123"
    val entry =
      logger.log(
        severity = LogSeverity.ERROR,
        component = "PayrollWorker",
        event = "SYNC_FAILED",
        message = "Auth failed Bearer $fakeJwt password=MySecretPass123 nik=3271012345678901 service_role=abc123",
        correlationId = "corr-10h-01",
        tenantId = "tenant-a",
        metadata =
          mapOf(
            "npwp" to "012345678901234",
            "bank_account" to "123456789012",
            "authorization" to "Bearer secret",
            "batch_size" to "300",
          ),
      )

    assertFalse(entry.redactedMessage.contains("MySecretPass123"))
    assertFalse(entry.redactedMessage.contains("signatureTokenXYZ123"))
    assertFalse(entry.redactedMessage.contains("3271012345678901"))
    assertFalse(entry.redactedMessage.contains("abc123"))
    assertEquals("[REDACTED]", entry.redactedMetadata["npwp"])
    assertEquals("[REDACTED]", entry.redactedMetadata["bank_account"])
    assertEquals("[REDACTED]", entry.redactedMetadata["authorization"])
    assertEquals("300", entry.redactedMetadata["batch_size"])

    val redactedStandalone = SensitiveDataRedactor.redactText("card 4111222233334444")
    assertFalse(redactedStandalone.contains("4111222233334444"))
    assertTrue(redactedStandalone.endsWith("4444"))
  }

  @Test
  fun health_check_evaluator_does_not_mask_business_failure_with_http_200_liveness() {
    val checks =
      listOf(
        HealthCheckResult("android_app", HealthCheckType.LIVENESS, HealthStatus.HEALTHY, 2L, "HTTP 200 OK"),
        HealthCheckResult("payroll_engine", HealthCheckType.BUSINESS, HealthStatus.DOWN, 420L, "postgres host internal-db-01 refused connection"),
      )

    assertEquals(HealthStatus.DOWN, HealthCheckEvaluator.evaluateOverall(checks))
    val publicSummary = HealthCheckEvaluator.toPublicSummary(checks)
    assertEquals(HealthStatus.DOWN, publicSummary.overallStatus)
    assertFalse(publicSummary.statusMessage.contains("internal-db-01"))
    assertFalse(publicSummary.statusMessage.contains("postgres"))
  }

  @Test
  fun idempotent_job_runner_supports_backoff_recovery_and_dead_letter() = runBlocking {
    val policy = RetryPolicy(maxAttempts = 3, baseBackoffMs = 1_000L, maxBackoffMs = 3_000L)
    assertEquals(1_000L, policy.computeBackoffMs(1))
    assertEquals(2_000L, policy.computeBackoffMs(2))
    assertEquals(3_000L, policy.computeBackoffMs(3))
    assertEquals(3_000L, policy.computeBackoffMs(10))

    val runner = InMemoryIdempotentJobRunner(policy)

    // 20 concurrent enqueues with identical idempotency key must produce exactly 1 job
    val concurrentJobs =
      (1..20).map {
        async {
          runner.enqueue(
            jobType = "PAYROLL_SNAPSHOT",
            idempotencyKey = "idem-payroll-2026-12",
            tenantId = "tenant-a",
            correlationId = "corr-20",
          )
        }
      }.awaitAll()
    assertEquals(1, concurrentJobs.map { it.jobId }.distinct().size)
    assertEquals(1, runner.snapshot().size)

    // Transient failure then recovery on attempt 2
    val firstAttempt =
      runner.executeWithRetry("idem-payroll-2026-12", policy, { 10_000L }) {
        throw IllegalStateException("timeout password=leakme")
      }
    assertEquals(JobExecutionStatus.RETRY_SCHEDULED, firstAttempt.status)
    assertEquals(11_000L, firstAttempt.nextAttemptAtMs)
    assertFalse(firstAttempt.lastErrorRedacted.orEmpty().contains("leakme"))

    val secondAttempt =
      runner.executeWithRetry("idem-payroll-2026-12", policy, { 11_500L }) { attempt ->
        assertEquals(2, attempt)
      }
    assertEquals(JobExecutionStatus.SUCCEEDED, secondAttempt.status)

    // Re-running a succeeded job is a safe no-op
    var reExecuted = false
    val thirdCall =
      runner.executeWithRetry("idem-payroll-2026-12", policy, { 12_000L }) {
        reExecuted = true
      }
    assertFalse(reExecuted)
    assertEquals(JobExecutionStatus.SUCCEEDED, thirdCall.status)

    // Exhausted retries transition to DEAD_LETTER
    runner.enqueue("BILLING_WEBHOOK", "idem-dlq-1", tenantId = "tenant-b", maxAttempts = 2)
    val fail1 = runner.executeWithRetry("idem-dlq-1", policy) { error("gateway 503") }
    assertEquals(JobExecutionStatus.RETRY_SCHEDULED, fail1.status)
    val fail2 = runner.executeWithRetry("idem-dlq-1", policy) { error("gateway 503") }
    assertEquals(JobExecutionStatus.DEAD_LETTER, fail2.status)
    assertEquals(1, runner.deadLetterJobs().size)
  }

  @Test
  fun synthetic_local_jvm_benchmarks_measure_payroll_and_csv_throughput() {
    // IMPORTANT: Synthetic local JVM benchmark only — NOT a live Supabase Postgres load test.
    val period =
      PayrollPeriod(
        id = "per-bench",
        tenantId = "tenant-bench",
        companyId = "co-bench",
        branchId = null,
        branchLabel = "Semua Cabang",
        name = "Desember 2026 (Bench)",
        frequency = PayrollFrequency.MONTHLY,
        startDateIso = "2026-12-01",
        endDateIso = "2026-12-31",
        cutOffDateIso = "2026-12-25",
        paymentDateIso = "2026-12-28",
        taxMonth = 12,
        status = PayrollStatus.DRAFT,
        isLocked = false,
        updatedAtLabel = "bench",
      )

    val profiles =
      (1..500).map { i ->
        EmployeePayrollProfile(
          id = "pp-$i",
          tenantId = "tenant-bench",
          branchId = "br-${(i % 5) + 1}",
          departmentId = "dept-${(i % 10) + 1}",
          employeeId = "emp-$i",
          employeeCode = "EMP-${i.toString().padStart(4, '0')}",
          employeeName = "Pegawai Sintetis $i",
          departmentName = "Operasional",
          branchName = "Cabang ${(i % 5) + 1}",
          salaryGrade = "G${(i % 5) + 1}",
          salaryStructureName = "Tetap",
          salaryType = "Monthly",
          basicSalary = BigDecimal(6_000_000 + (i % 10) * 1_000_000),
          fixedAllowance = BigDecimal(1_500_000),
          variableAllowances = BigDecimal.ZERO,
          effectiveDateIso = "2026-01-01",
          paymentFrequency = PayrollFrequency.MONTHLY,
          payrollGroup = "Staff",
          isPermanentEmployee = true,
          monthsOfService = 24,
          isActive = true,
          rawNpwp = "01234567890${i.toString().padStart(4, '0')}",
          ptkpStatus = PtkpStatus.TK0,
          taxMethod = TaxMethod.GROSS,
          taxVerified = true,
          bpjsKesEnrolled = true,
          bpjsTkJhtEnrolled = true,
          bpjsTkJpEnrolled = true,
          bpjsTkJkkRatePercent = BigDecimal("0.24"),
          bpjsTkJkmEnrolled = true,
          bpjsVerified = true,
          bankName = "Bank Demo",
          rawAccountNumber = "123456${i.toString().padStart(4, '0')}",
          accountHolderName = "Pegawai Sintetis $i",
          bankVerified = true,
        )
      }

    val payrollStartNs = System.nanoTime()
    val calculatedCount =
      profiles.count { p ->
        val att = AttendanceSnapshotInput(p.employeeId, period.id, 22, 22, 0, 0, 0)
        val ot = listOf(OvertimeInput("ot-${p.employeeId}", p.employeeId, "2026-12-05", OvertimeDayCategory.WORKDAY, BigDecimal("2"), true))
        val (breakdown, _) = PayrollCalculationEngine.calculateEmployeePayroll(period, p, att, ot, emptyList())
        breakdown.netSalary > BigDecimal.ZERO
      }
    val payrollElapsedMs = (System.nanoTime() - payrollStartNs) / 1_000_000.0
    assertEquals(500, calculatedCount)

    val csvBuilder = StringBuilder("employee_code,full_name,email,department,join_date\n")
    for (i in 1..300) {
      csvBuilder.append("EMP-${i.toString().padStart(4, '0')},\"Pegawai, Sintetis $i\",user$i@demo.local,Operasional,2026-01-15\n")
    }
    val csvStartNs = System.nanoTime()
    val csvResult =
      OnboardingSupportRules.parseAndValidateEmployeeCsv(
        csvContent = csvBuilder.toString(),
        mapping = ImportColumnMapping(),
        existingDedupKeys = emptySet(),
      )
    val csvElapsedMs = (System.nanoTime() - csvStartNs) / 1_000_000.0
    assertTrue(csvResult.isSuccess)
    assertEquals(300, csvResult.getOrThrow().size)

    println(
      "PHASE10H_BENCH_JVM_SYNTHETIC: payroll_500_ms=${"%.2f".format(payrollElapsedMs)} csv_300_ms=${"%.2f".format(csvElapsedMs)}"
    )
    assertTrue("Expected positive duration", payrollElapsedMs >= 0.0 && csvElapsedMs >= 0.0)
  }

  @Test
  fun phase10h_sql_migration_enforces_internal_rls_and_service_role_only_worker_rpcs() {
    val sqlFile = File("supabase/migrations/20261228_phase10h_operational_readiness.sql")
    assertTrue("Missing Phase 10H SQL migration at ${sqlFile.absolutePath}", sqlFile.exists())
    val sql = sqlFile.readText()

    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    val sqlNoComments = sql.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
    assertFalse("Must not grant policies to anon", Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE).containsMatchIn(sqlNoComments))

    val createPolicyCount = Regex("""(?im)^\s*CREATE\s+POLICY\b""").findAll(sql).count()
    val dropPolicyCount = Regex("""(?im)^\s*DROP\s+POLICY\s+IF\s+EXISTS\b""").findAll(sql).count()
    assertEquals(4, createPolicyCount)
    assertEquals(createPolicyCount, dropPolicyCount)

    assertTrue(sql.contains("USING (false)"))
    assertTrue(sql.contains("SET search_path = public, auth"))
    assertTrue(sql.contains("FROM PUBLIC, anon, authenticated"))
    assertTrue(sql.contains("TO service_role"))
    assertFalse(sql.contains("GRANT EXECUTE ON FUNCTION public.rpc_enqueue_idempotent_job(TEXT, TEXT, UUID, JSONB, INT, TEXT) TO authenticated"))
    assertFalse(sql.contains("GRANT EXECUTE ON FUNCTION public.rpc_claim_next_retry_job(TEXT, INT) TO authenticated"))
    assertFalse(sql.contains("GRANT EXECUTE ON FUNCTION public.rpc_complete_or_retry_job(UUID, TEXT, BOOLEAN, TEXT, INT, INT) TO authenticated"))
  }
}
