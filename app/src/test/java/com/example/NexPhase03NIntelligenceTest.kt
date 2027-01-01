package com.example.feature.intelligence

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.core.realtime.RealtimeConnectionState
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.intelligence.domain.IntelligenceReportExporter
import com.example.feature.intelligence.domain.IntelligenceRepository
import com.example.feature.intelligence.presentation.IntelligenceHubViewModel
import com.example.feature.intelligence.presentation.IntelligenceUiEvent
import com.example.feature.intelligence.ui.IntelligenceHubScreen
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class NexPhase03NIntelligenceTest {

  @get:Rule
  val composeTestRule = createComposeRule()

  private fun repoRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".")
    repeat(5) {
      if (File(dir, "supabase/migrations").exists()) return dir
      dir = dir.parentFile ?: dir
    }
    return File(System.getProperty("user.dir") ?: ".")
  }

  private fun actorFor(role: NexRole) = AttendanceActorContext(
    authUserId = "11111111-1111-4111-8111-111111111111",
    tenantId = "22222222-2222-4222-8222-222222222222",
    companyName = "PT Nusantara Maju",
    role = role,
    fullName = "Rani Wijaya",
    employeeId = "33333333-3333-4333-8333-333333333333",
    departmentId = "44444444-4444-4444-8444-444444444444",
  )

  private fun sampleSnapshot(costAccess: Boolean = true, sufficientHistory: Boolean = false): IntelligenceDashboardSnapshot =
    IntelligenceDashboardSnapshot(
      periodStart = "2026-10-01",
      periodEnd = "2026-12-31",
      scopeLevel = if (costAccess) "COMPANY" else "TEAM",
      roleCode = if (costAccess) "HR_MANAGER" else "DEPARTMENT_MANAGER",
      smallGroupMinSize = 5,
      minForecastHistoryMonths = 3,
      overview = OverviewSection(
        totalActive = 42,
        newHires = 4,
        exitsTotal = 2,
        netGrowth = 2,
        netGrowthPct = 5.0,
        openingHeadcount = 40,
        closingHeadcount = 42,
        byDepartment = listOf(CountSlice("Engineering", 18), CountSlice("Operasional", 16), CountSlice("Finance", 8)),
      ),
      movements = MovementSection(
        turnoverRatePct = 4.9,
        voluntaryTurnoverPct = 4.9,
        involuntaryTurnoverPct = 0.0,
        retentionRatePct = 95.0,
        newHireRetentionPct = 92.5,
        internalMobilityCount = 3,
        promotionCount = 2,
        avgTenureMonths = 22.4,
      ),
      attendance = AttendanceSection(
        attendanceRatePct = 94.5,
        punctualityRatePct = 91.2,
        lateRatePct = 8.8,
        absenceRatePct = 2.1,
        overtimeHoursTotal = 180.0,
        overtimeHoursPerEmployee = 4.3,
        leaveUtilizationPct = 41.0,
        scheduleCoveragePct = 96.0,
      ),
      performance = PerformanceSection(
        activeCyclesCount = 1,
        ratedCount = 38,
        approvedRatingsCount = 35,
        completionRatePct = 90.5,
        avgFinalScore = 84.2,
        kpiAssignmentsCount = 40,
        activePipCount = 1,
      ),
      talent = TalentSection(
        lndEnrollmentsTotal = 55,
        lndCompletedTotal = 44,
        lndCompletionRatePct = 80.0,
        certificationsVerified = 18,
        certificationsExpiring30d = 2,
        careerActiveProgressions = 9,
        internalMobilityApplications = 5,
        successionApprovedPlans = 4,
        successionReadyCandidates = 6,
        engagementRespondents = 30,
        engagementScoreAvg = 78.5,
        enpsScore = 32.0,
        complianceScorePct = 92.0,
        complianceOverdueCount = 1,
        complianceOpenCapaCount = 1,
      ),
      cost = if (costAccess) {
        CostSection(
          costAccessGranted = true,
          payrollRunsIncluded = 3,
          totalGrossSpend = 520_000_000.0,
          totalNetSpend = 465_000_000.0,
          totalEmployerBpjs = 38_000_000.0,
          totalOvertimeSpend = 19_000_000.0,
          costPerActiveEmployee = 13_285_714.0,
          overtimeCostRatioPct = 3.65,
          byDepartment = listOf(DeptCostSlice("Engineering", 18, 280_000_000.0)),
          spendTrend = listOf(SpendTrendSlice("Des 2026", 558_000_000.0)),
        )
      } else {
        CostSection(costAccessGranted = false, restrictedNotice = "Terbatas")
      },
      forecasts = ForecastSection(
        monthlyHistoryPoints = if (sufficientHistory) 4 else 1,
        minHistoryRequired = 3,
        hasSufficientHistory = sufficientHistory,
        runs = if (sufficientHistory) {
          listOf(
            ForecastRunItem(
              id = "fc-1",
              metricCode = ForecastMetricCode.HEADCOUNT,
              horizonMonths = 6,
              method = ForecastMethod.LINEAR_TREND,
              historyPointsCount = 4,
              hasSufficientData = true,
              backtestMae = 1.2,
              baselineMae = 1.5,
              limitations = "Indikatif berbasis 4 snapshot bulanan.",
              calculatedAt = "2027-01-01T00:00:00Z",
              results = listOf(
                ForecastPoint(1, "2027-01", 43.0, 41.0, 45.0),
                ForecastPoint(2, "2027-02", 44.0, 41.2, 46.8),
              ),
              assumptions = listOf(ForecastAssumption("METHOD_BASIS", "Regresi Tren Linear", false)),
            ),
          )
        } else emptyList(),
      ),
      scenarios = listOf(
        ScenarioItem(
          id = "sc-1",
          scenarioName = "Ekspansi Q3",
          planningPeriod = "Q3–Q4",
          departmentId = null,
          isSimulationOnly = true,
          baselineHeadcount = 42,
          projectedHeadcount = 47,
          baselineMonthlyCost = if (costAccess) 558_000_000.0 else null,
          projectedMonthlyCost = if (costAccess) 624_000_000.0 else null,
          createdAt = "2027-01-01T00:00:00Z",
          changes = listOf(ScenarioChangeItem("ADDITIONAL_HIRES", 5.0, "Tim produk")),
        ),
      ),
      insights = listOf(
        RiskInsightItem(
          id = "ins-1",
          insightCode = "INT_CERT_EXPIRING",
          sourceModule = "LND",
          severity = "WARNING",
          title = "Sertifikasi Karyawan Segera Kedaluwarsa",
          explanation = "2 sertifikasi mendekati batas berlaku.",
          metricKey = "certifications_expiring_30d",
          metricValue = 2.0,
          thresholdValue = 0.0,
          unit = "sertifikat",
          periodStart = "2026-10-01",
          periodEnd = "2026-12-31",
          dataSource = "lnd_employee_certifications",
          status = "ACTIVE",
          actionStatus = InsightActionStatus.OPEN,
          assignedEmployeeId = null,
          assignedEmployeeName = null,
          actionPlan = "",
          dueDate = null,
          followUpNote = "",
          resolutionNote = "",
        ),
      ),
      assigneeOptions = listOf(FilterOption("33333333-3333-4333-8333-333333333333", "Rani Wijaya")),
      permissions = IntelligencePermissions(
        canViewDashboard = true,
        canViewCompany = costAccess,
        canViewCostAggregate = costAccess,
        canRunForecast = true,
        canManageScenario = true,
        canManageDecision = true,
        canExport = true,
        canManageSettings = costAccess,
      ),
    )

  @Test
  fun migration68_enforcesZeroAnon_kAnonymity_minForecastHistory_isolatedSimulations_andRealtime() {
    val sqlFile = File(repoRoot(), "supabase/migrations/20270107_phase03n_workforce_intelligence_decision_support.sql")
    assertTrue("Migration #68 missing", sqlFile.exists())
    val sql = sqlFile.readText()
    val nonCommentSql = sql.lineSequence().map { it.substringBefore("--") }.joinToString("\n")
    assertFalse("Must never contain TO anon", nonCommentSql.contains(Regex("""\bTO\s+anon\b""", RegexOption.IGNORE_CASE)))
    assertFalse("Must never GRANT EXECUTE to anon", nonCommentSql.contains(Regex("""GRANT\s+EXECUTE.*TO\s+anon\b""", RegexOption.IGNORE_CASE)))

    assertTrue(sql.contains("workforce_intelligence_settings"))
    assertTrue(sql.contains("workforce_insight_actions"))
    assertTrue(sql.contains("workforce_intelligence_audit_logs"))
    assertTrue(sql.contains("trg_int_block_audit_mutation"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("INSUFFICIENT_HISTORY"))
    assertTrue(sql.contains("is_simulation_only"))
    assertTrue(sql.contains("small_group_min_size"))
    assertTrue(sql.contains("min_forecast_history_months"))
    assertTrue(sql.contains("intelligence.cost.view_aggregate"))
    assertTrue(sql.contains("PLATFORM_SUPER_ADMIN"))
    assertTrue("workforce_insight_actions" in SupabaseRealtimeClient.INTELLIGENCE_TABLES)
  }

  @Test
  fun gatewayRealtimeAndAllFiveShells_wirePhase03N() {
    val root = repoRoot()
    val gateway = File(root, "supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    listOf(
      "int_dashboard",
      "int_refresh_snapshots",
      "int_run_forecast",
      "int_save_scenario",
      "int_evaluate_risks",
      "int_update_insight_action",
      "int_upsert_settings",
      "int_record_export",
    ).forEach { action ->
      assertTrue("Missing gateway action $action", gateway.contains("\"$action\""))
    }

    val nexRoot = File(root, "src/main/java/com/example/core/navigation/NexAppRoot.kt").readText()
    assertTrue(nexRoot.contains("NexSharedIntelligenceRepositoryRegistry"))
    assertTrue(nexRoot.contains("INTELLIGENCE_TABLES"))

    listOf(
      "src/main/java/com/example/feature/hr/presentation/HrAppShell.kt",
      "src/main/java/com/example/feature/manager/presentation/ManagerAppShell.kt",
      "src/main/java/com/example/feature/supervisor/presentation/SupervisorAppShell.kt",
      "src/main/java/com/example/feature/tenant/presentation/TenantAppShell.kt",
      "src/main/java/com/example/feature/payroll/presentation/PayrollAppShell.kt",
    ).forEach { rel ->
      val content = File(root, rel).readText()
      assertTrue("Shell $rel must invoke IntelligenceHubHost", content.contains("IntelligenceHubHost"))
    }
  }

  @Test
  fun roleGuard_blocksEmployeeAndPlatformAdmin_andRedactsCostForManagers() {
    assertFalse(IntelligenceRoleGuard.canAccessHub(NexRole.EMPLOYEE))
    assertFalse(IntelligenceRoleGuard.canAccessHub(NexRole.PLATFORM_SUPER_ADMIN))
    assertTrue(IntelligenceRoleGuard.canAccessHub(NexRole.DEPARTMENT_MANAGER))
    assertFalse(IntelligenceRoleGuard.canViewCostAggregate(NexRole.DEPARTMENT_MANAGER))
    assertTrue(IntelligenceRoleGuard.canViewCostAggregate(NexRole.FINANCE))
    assertTrue(IntelligenceRoleGuard.canViewCostAggregate(NexRole.PAYROLL_ADMIN))
    assertTrue(IntelligenceRoleGuard.canViewCostAggregate(NexRole.HR_MANAGER))
    assertTrue(IntelligenceRoleGuard.canViewCostAggregate(NexRole.TENANT_OWNER))

    val raw = sampleSnapshot(costAccess = true)
    val redactedMgr = IntelligenceRoleGuard.redactSnapshotForRole(NexRole.DEPARTMENT_MANAGER, raw)
    assertFalse(redactedMgr.cost.costAccessGranted)
    assertNull(redactedMgr.cost.totalGrossSpend)
    assertNull(redactedMgr.scenarios.first().baselineMonthlyCost)
    assertFalse(redactedMgr.permissions.canViewCostAggregate)
  }

  @Test
  fun remoteMapper_preservesJsonNullForPrivacySuppressedFields() {
    val json = JSONObject()
      .put("period_start", "2026-10-01")
      .put("period_end", "2026-12-31")
      .put("scope_level", "TEAM")
      .put("role_code", "DEPARTMENT_MANAGER")
      .put("small_group_min_size", 5)
      .put("min_forecast_history_months", 3)
      .put(
        "overview",
        JSONObject()
          .put("total_active", 3)
          .put("new_hires", 1)
          .put("exits_total", JSONObject.NULL)
          .put("privacy_suppressed", true),
      )
      .put(
        "movements",
        JSONObject()
          .put("turnover_rate_pct", JSONObject.NULL)
          .put("retention_rate_pct", JSONObject.NULL)
          .put("privacy_suppressed", true),
      )
      .put(
        "cost",
        JSONObject()
          .put("cost_access_granted", false)
          .put("restricted_notice", "Terbatas")
          .put("total_gross_spend", JSONObject.NULL),
      )
      .put(
        "forecasts",
        JSONObject()
          .put("monthly_history_points", 2)
          .put("min_history_required", 3)
          .put("has_sufficient_history", false)
          .put("runs", JSONArray()),
      )

    val parsed = IntelligenceRemoteMapper.parseDashboard(json)
    assertTrue(parsed.overview.privacySuppressed)
    assertNull(parsed.overview.exitsTotal)
    assertNull(parsed.movements.turnoverRatePct)
    assertNull(parsed.movements.retentionRatePct)
    assertFalse(parsed.cost.costAccessGranted)
    assertNull(parsed.cost.totalGrossSpend)
    assertFalse(parsed.forecasts.hasSufficientHistory)
    assertEquals(2, parsed.forecasts.monthlyHistoryPoints)
  }

  @Test
  fun reportExporter_generatesRealCsvXlsxAndPdf_andGuardsUnauthorizedCost() {
    val outDir = File(System.getProperty("java.io.tmpdir"), "int_export_test_${System.currentTimeMillis()}")
    val snap = sampleSnapshot(costAccess = true)

    val csvNoCost = IntelligenceReportExporter.exportToDirectory(
      outputDir = outDir,
      snapshot = snap,
      companyName = "=CMD|calc",
      format = IntelligenceExportFormat.CSV,
      includeCost = false,
    ).getOrThrow()
    val csvText = File(csvNoCost.filePath).readText(Charsets.UTF_8)
    assertTrue(csvText.startsWith("\uFEFF"))
    assertTrue("Must neutralize formula injection", csvText.contains("'=CMD|calc"))
    assertFalse("Must exclude payroll cost when includeCost=false", csvText.contains("Total Biaya Bruto Payroll"))
    assertEquals(64, csvNoCost.sha256Hex.length)

    val xlsxWithCost = IntelligenceReportExporter.exportToDirectory(
      outputDir = outDir,
      snapshot = snap,
      companyName = "PT Nusantara Maju",
      format = IntelligenceExportFormat.XLSX,
      includeCost = true,
    ).getOrThrow()
    val zipNames = mutableSetOf<String>()
    ZipInputStream(ByteArrayInputStream(File(xlsxWithCost.filePath).readBytes())).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        zipNames += entry.name
        entry = zis.nextEntry
      }
    }
    assertTrue("xl/worksheets/sheet1.xml" in zipNames)
    assertTrue("[Content_Types].xml" in zipNames)

    val pdf = IntelligenceReportExporter.exportToDirectory(
      outputDir = outDir,
      snapshot = snap,
      companyName = "PT Nusantara Maju",
      format = IntelligenceExportFormat.PDF,
      includeCost = true,
    ).getOrThrow()
    val pdfText = String(File(pdf.filePath).readBytes(), Charsets.US_ASCII)
    assertTrue(pdfText.startsWith("%PDF-1.4"))
    assertTrue(pdfText.trimEnd().endsWith("%%EOF"))
    outDir.deleteRecursively()
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun viewModel_runsForecastScenarioDecisionAndAuditedExport() = runTest {
    val dispatcher = StandardTestDispatcher(testScheduler)
    Dispatchers.setMain(dispatcher)
    try {
      val repo = FakeIntelligenceRepository(sampleSnapshot(costAccess = true, sufficientHistory = true))
      val vm = IntelligenceHubViewModel(repo)
      val events = mutableListOf<IntelligenceUiEvent>()
      val job = launch(dispatcher) { vm.events.collect { events += it } }

      val actor = actorFor(NexRole.HR_MANAGER)
      vm.initialize(actor)
      advanceUntilIdle()
      assertEquals(42, vm.uiState.value.snapshot.overview.totalActive)

      vm.runForecast(actor, ForecastMetricCode.HEADCOUNT, 6, ForecastMethod.LINEAR_TREND, null, "Ekspansi Q3")
      advanceUntilIdle()
      assertTrue(repo.forecastCalls == 1)

      vm.updateInsightAction(
        actor = actor,
        insightId = "ins-1",
        actionStatus = InsightActionStatus.RESOLVED,
        assignedEmployeeId = actor.employeeId,
        actionPlan = "Perpanjang sertifikat",
        dueDate = "2027-01-15",
        followUpNote = "Sudah dijadwalkan",
        resolutionNote = "Seluruh sertifikat telah diperbarui dan diverifikasi.",
      )
      advanceUntilIdle()
      assertEquals(1, repo.actionUpdateCalls)

      val outDir = File(System.getProperty("java.io.tmpdir"), "vm_exp_${System.currentTimeMillis()}")
      vm.exportDashboard(actor, IntelligenceExportFormat.CSV, outDir)
      advanceUntilIdle()
      assertEquals(1, repo.exportAuditCalls)
      assertTrue(events.any { it is IntelligenceUiEvent.ExportReady })
      outDir.deleteRecursively()
      job.cancel()
    } finally {
      Dispatchers.resetMain()
    }
  }

  @Test
  fun composeUi_hrManagerNavigatesAllTabs_managerCannotSeeCost_andBackHandlerWorks() {
    var backClicks = 0
    val hrSnapshot = sampleSnapshot(costAccess = true, sufficientHistory = false)
    composeTestRule.setContent {
      NexHRTheme {
        IntelligenceHubScreen(
          actor = actorFor(NexRole.HR_MANAGER),
          snapshot = hrSnapshot,
          syncState = IntelligenceSyncState.Success(),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          onBack = { backClicks += 1 },
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("intelligence_hub_root").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_TALENTA").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("intelligence_talent_list").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_BIAYA").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("intelligence_cost_list").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_PROYEKSI").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Data Belum Cukup (1/3 bln)").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_SKENARIO").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("intelligence_scenario_list").performScrollToNode(hasTestTag("intelligence_create_scenario_btn"))
    composeTestRule.onNodeWithText("SIMULASI NON-PRODUKSI (TERISOLASI)").assertIsDisplayed()

    composeTestRule.onNodeWithTag("tab_RISIKO").performScrollTo().performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("intelligence_risk_list").assertIsDisplayed()

    composeTestRule.onNodeWithTag("intelligence_back_btn").performClick()
    assertEquals(1, backClicks)
  }

  @Test
  fun composeUi_departmentManagerHasNoCostTab() {
    composeTestRule.setContent {
      NexHRTheme {
        IntelligenceHubScreen(
          actor = actorFor(NexRole.DEPARTMENT_MANAGER),
          snapshot = sampleSnapshot(costAccess = true),
          syncState = IntelligenceSyncState.Success(),
          realtimeState = RealtimeConnectionState.CONNECTED,
          isStale = false,
          onBack = {},
        )
      }
    }
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("tab_BIAYA").assertDoesNotExist()
  }

  private class FakeIntelligenceRepository(
    initial: IntelligenceDashboardSnapshot,
  ) : IntelligenceRepository {
    private val _snapshot = MutableStateFlow(initial)
    override val snapshot: StateFlow<IntelligenceDashboardSnapshot> = _snapshot.asStateFlow()
    override val syncState: StateFlow<IntelligenceSyncState> = MutableStateFlow(IntelligenceSyncState.Success()).asStateFlow()
    override val realtimeState: StateFlow<RealtimeConnectionState> = MutableStateFlow(RealtimeConnectionState.CONNECTED).asStateFlow()
    override val lastSyncedAtEpochMs: StateFlow<Long?> = MutableStateFlow(1_700_000_000_000L).asStateFlow()
    override val isStale: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    var forecastCalls = 0
    var actionUpdateCalls = 0
    var exportAuditCalls = 0

    override fun attachSuspendTokenProvider(provider: (suspend () -> String?)?) {}
    override fun updateRealtimeState(state: RealtimeConnectionState) {}
    override fun clearForTenantSwitch(newTenantId: String) {}

    override suspend fun refresh(
      actor: AttendanceActorContext,
      filter: IntelligenceFilter,
      bearerJwt: String?,
      forceRefresh: Boolean,
    ): Result<IntelligenceDashboardSnapshot> = Result.success(_snapshot.value)

    override suspend fun onRealtimeEvent(actor: AttendanceActorContext, table: String, eventKey: String, bearerJwt: String?) {}
    override suspend fun refreshMonthlySnapshots(actor: AttendanceActorContext, monthsBack: Int, bearerJwt: String?) = Result.success(4)

    override suspend fun runForecast(
      actor: AttendanceActorContext,
      metricCode: ForecastMetricCode,
      horizonMonths: Int,
      method: ForecastMethod,
      departmentId: String?,
      assumptionNote: String,
      bearerJwt: String?,
    ): Result<Boolean> {
      forecastCalls += 1
      return Result.success(true)
    }

    override suspend fun saveScenario(
      actor: AttendanceActorContext,
      scenarioName: String,
      planningPeriod: String,
      departmentId: String?,
      additionalHires: Int,
      attritionDeltaPct: Double,
      overtimeReductionPct: Double,
      salaryChangePct: Double,
      note: String,
      bearerJwt: String?,
    ) = Result.success(Unit)

    override suspend fun evaluateRisks(actor: AttendanceActorContext, bearerJwt: String?) = Result.success(1)

    override suspend fun updateInsightAction(
      actor: AttendanceActorContext,
      insightId: String,
      actionStatus: InsightActionStatus,
      assignedEmployeeId: String?,
      actionPlan: String,
      dueDate: String?,
      followUpNote: String,
      resolutionNote: String,
      bearerJwt: String?,
    ): Result<Unit> {
      actionUpdateCalls += 1
      return Result.success(Unit)
    }

    override suspend fun upsertSettings(actor: AttendanceActorContext, settings: IntelligenceSettings, bearerJwt: String?) = Result.success(Unit)

    override suspend fun recordExport(actor: AttendanceActorContext, artifact: IntelligenceExportArtifact, bearerJwt: String?): Result<Unit> {
      exportAuditCalls += 1
      return Result.success(Unit)
    }
  }
}
