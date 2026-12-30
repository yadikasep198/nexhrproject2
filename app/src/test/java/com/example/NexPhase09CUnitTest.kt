package com.example

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.workforce.core.data.PreviewWorkforceRepository
import com.example.feature.workforce.core.domain.AttendanceEventRecord
import com.example.feature.workforce.core.domain.EmploymentRecordSnapshot
import com.example.feature.workforce.core.domain.ForecastHorizon
import com.example.feature.workforce.core.domain.ForecastMethod
import com.example.feature.workforce.core.domain.HistoricalMetricPoint
import com.example.feature.workforce.core.domain.OvertimeRecordEntry
import com.example.feature.workforce.core.domain.ReportingGranularity
import com.example.feature.workforce.core.domain.WorkforceAnalyticsEngine
import com.example.feature.workforce.core.domain.WorkforceContext
import com.example.feature.workforce.core.domain.WorkforcePermissions
import com.example.feature.workforce.core.domain.WorkforceScenarioInput
import java.math.BigDecimal
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase09CUnitTest {

  private val tenantId = AttendancePreviewSeed.TENANT_ID

  private fun contextFor(
    role: NexRole,
    deptId: String? = null,
    deptName: String? = null,
    overrideTenant: String = tenantId,
  ) =
    WorkforceContext(
      tenantId = overrideTenant,
      companyName = "PT Nusantara Teknologi",
      actorId = "actor-${role.name.lowercase()}",
      actorName = "Tester ${role.displayName}",
      role = role,
      departmentId = deptId,
      departmentName = deptName,
    )

  @Test
  fun headcount_separatesHeadcountAndFte_andDeduplicatesEffectiveDatedTransfers() {
    val records =
      listOf(
        EmploymentRecordSnapshot(tenantId, "e1", "d1", "Dept A", "b1", "HQ", "PKWTT", "Lead", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2024-01-01", effectiveDateIso = "2026-06-01", tenureMonths = 30),
        EmploymentRecordSnapshot(tenantId, "e1", "d2", "Dept B", "b1", "HQ", "PKWTT", "Engineer", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2024-01-01", effectiveDateIso = "2025-01-01", tenureMonths = 30, hasInternalTransfer = true),
        EmploymentRecordSnapshot(tenantId, "e2", "d1", "Dept A", "b1", "HQ", "PKWT", "Part-time", BigDecimal("0.5"), "ACTIVE", hireDateIso = "2025-06-01", effectiveDateIso = "2025-06-01", tenureMonths = 18),
        EmploymentRecordSnapshot(tenantId, "e3", "d1", "Dept A", "b1", "HQ", "PKWTT", "Researcher", BigDecimal("1.0"), "ON_LEAVE", hireDateIso = "2025-01-01", effectiveDateIso = "2026-12-01", tenureMonths = 22),
        EmploymentRecordSnapshot(tenantId, "e4", "d1", "Dept A", "b1", "HQ", "PKWTT", "Designer", BigDecimal("1.0"), "RESIGNED", isVoluntarySeparation = true, separationReason = "Karier", hireDateIso = "2023-01-01", separationDateIso = "2026-11-30", effectiveDateIso = "2026-11-30", tenureMonths = 46),
      )

    val hc = WorkforceAnalyticsEngine.computeHeadcount("Des 2026", records, approvedHeadcount = 5, previousActiveHeadcount = 2)

    assertEquals(3, hc.activeHeadcount)
    assertEquals(BigDecimal("2.50"), hc.fteCount)
    assertEquals(BigDecimal("2.50"), hc.averageHeadcount)
    assertEquals(1, hc.onLeaveCount)
    assertEquals(1, hc.resignedCount)
    assertEquals(2, hc.vacancyCount)
    assertEquals(BigDecimal("50.00"), hc.growthRatePercent)
    assertEquals(3, hc.byDepartment["Dept A"])
    assertNull(hc.byDepartment["Dept B"])
  }

  @Test
  fun turnover_computesVoluntaryInvoluntary_andSuppressesSmallGroupsUnderThreshold() {
    val records =
      buildList {
        repeat(5) { i ->
          add(EmploymentRecordSnapshot(tenantId, "big-$i", "d-big", "Engineering", "b1", "HQ", "PKWTT", "Dev", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2024-01-01", effectiveDateIso = "2026-01-01", tenureMonths = 24))
        }
        add(EmploymentRecordSnapshot(tenantId, "big-res", "d-big", "Engineering", "b1", "HQ", "PKWTT", "Dev", BigDecimal("1.0"), "RESIGNED", isVoluntarySeparation = true, separationReason = "Relokasi", hireDateIso = "2024-01-01", separationDateIso = "2026-12-01", effectiveDateIso = "2026-12-01", tenureMonths = 24))
        repeat(3) { i ->
          add(EmploymentRecordSnapshot(tenantId, "sm-$i", "d-sm", "Operasional", "b2", "Bandung", "PKWT", "Ops", BigDecimal("1.0"), "ACTIVE", hireDateIso = "2025-01-01", effectiveDateIso = "2026-01-01", tenureMonths = 12))
        }
        add(EmploymentRecordSnapshot(tenantId, "sm-term", "d-sm", "Operasional", "b2", "Bandung", "PKWT", "Ops", BigDecimal("1.0"), "TERMINATED", isVoluntarySeparation = false, separationReason = "Kontrak berakhir", hireDateIso = "2025-01-01", separationDateIso = "2026-12-01", effectiveDateIso = "2026-12-01", tenureMonths = 12))
      }

    val to = WorkforceAnalyticsEngine.computeTurnover("Des 2026", records, averageHeadcount = BigDecimal("10.00"), smallGroupMinThreshold = 5)

    assertEquals(2, to.numeratorSeparations)
    assertEquals(BigDecimal("20.00"), to.overallTurnoverRatePercent)
    assertEquals(BigDecimal("10.00"), to.voluntaryTurnoverRatePercent)
    assertEquals(BigDecimal("10.00"), to.involuntaryTurnoverRatePercent)
    assertEquals(BigDecimal("80.00"), to.retentionRatePercent)
    assertEquals(1, to.resignationCount)

    val ops = to.byDepartment.first { it.groupName == "Operasional" }
    assertTrue(ops.isSuppressedForPrivacy)
    assertNull(ops.separations)
    assertNull(ops.turnoverRatePercent)

    val eng = to.byDepartment.first { it.groupName == "Engineering" }
    assertFalse(eng.isSuppressedForPrivacy)
    assertEquals(1, eng.separations)
    assertEquals(BigDecimal("20.00"), eng.turnoverRatePercent)
  }

  @Test
  fun attendance_deduplicatesDailyEvents_andSeparatesMissingSyncFromAbsence() {
    val events =
      listOf(
        AttendanceEventRecord(tenantId, "e1", "d1", "b1", "2026-12-15", "PRESENT"),
        AttendanceEventRecord(tenantId, "e1", "d1", "b1", "2026-12-15", "PRESENT"), // duplicate
        AttendanceEventRecord(tenantId, "e2", "d1", "b1", "2026-12-15", "LATE"),
        AttendanceEventRecord(tenantId, "e3", "d1", "b1", "2026-12-15", "MISSING_SYNC"),
        AttendanceEventRecord(tenantId, "e4", "d1", "b1", "2026-12-15", "UNPLANNED_ABSENCE"),
        AttendanceEventRecord(tenantId, "e5", "d1", "b1", "2026-12-15", "APPROVED_LEAVE"),
        AttendanceEventRecord(tenantId, "e6", "d1", "b1", "2026-12-15", "PRESENT", isOvernightShift = true, wasCorrected = true),
        AttendanceEventRecord(tenantId, "e1", "d1", "b1", "2026-12-25", "HOLIDAY", isScheduledDay = false),
      )

    val att = WorkforceAnalyticsEngine.computeAttendanceIntelligence("Des 2026", events)

    assertEquals(6, att.totalScheduledEvents)
    assertEquals(2, att.presentCount)
    assertEquals(1, att.lateCount)
    assertEquals(1, att.missingDataSyncCount)
    assertEquals(1, att.unplannedAbsenceCount)
    assertEquals(1, att.approvedLeaveCount)
    assertEquals(1, att.overnightShiftsCount)
    assertEquals(1, att.publicHolidayCount)
    assertEquals(1, att.correctionsCount)
    // validExpected = 6 - 1 holiday - 1 leave - 1 missingSync = 3; present+late = 3 -> 100.00%
    assertEquals(BigDecimal("100.00"), att.attendanceRatePercent)
  }

  @Test
  fun overtime_hidesCostWithoutPermission_andGeneratesInvestigationSignalsOnly() {
    val entries =
      listOf(
        OvertimeRecordEntry(tenantId, "e1", "d1", "Eng", "b1", "HQ", "Teknis", BigDecimal("20"), true, BigDecimal("2000000")),
        OvertimeRecordEntry(tenantId, "e2", "d1", "Eng", "b1", "HQ", "Teknis", BigDecimal("5"), true, BigDecimal("500000")),
        OvertimeRecordEntry(tenantId, "e3", "d1", "Eng", "b1", "HQ", "Teknis", BigDecimal("14"), false, BigDecimal("1400000")),
      )

    val withoutCost = WorkforceAnalyticsEngine.computeOvertimeIntelligence("Des 2026", entries, activeHeadcount = 5, includeAuthorizedCost = false)
    assertNull(withoutCost.authorizedCostIdr)
    assertEquals(BigDecimal("25.00"), withoutCost.totalApprovedHours)
    assertEquals(BigDecimal("14.00"), withoutCost.totalUnapprovedHours)
    assertEquals(BigDecimal("80.00"), withoutCost.overtimeConcentrationTopPercent)
    assertTrue(withoutCost.investigationSignals.size >= 2)

    val withCost = WorkforceAnalyticsEngine.computeOvertimeIntelligence("Des 2026", entries, activeHeadcount = 5, includeAuthorizedCost = true)
    assertEquals(BigDecimal("2500000"), withCost.authorizedCostIdr)
  }

  @Test
  fun forecast_supportsMethodsHorizonsBacktest_andHandlesInsufficientHistoryHonestly() {
    val history12m =
      listOf(13, 13, 14, 14, 15, 15, 15, 16, 16, 16, 17, 17).mapIndexed { i, v ->
        HistoricalMetricPoint("M${i + 1}", BigDecimal(v))
      }

    for (method in ForecastMethod.entries) {
      val res = WorkforceAnalyticsEngine.generateForecast("MET_HC_ACTIVE", "Headcount Aktif", history12m, ForecastHorizon.TWELVE_MONTHS, method)
      assertTrue(res.hasSufficientData)
      assertEquals(12, res.points.size)
      assertNotNull(res.backtestMae)
      assertNotNull(res.backtestBaselineMae)
      assertNotNull(res.beatsNaiveBaseline)
      println("PHASE09C_BACKTEST method=${method.name} mae=${res.backtestMae} naiveMae=${res.backtestBaselineMae} beats=${res.beatsNaiveBaseline}")
    }

    val shortRes = WorkforceAnalyticsEngine.generateForecast("MET_NEW", "Cabang Baru", history12m.take(2), ForecastHorizon.THREE_MONTHS)
    assertFalse(shortRes.hasSufficientData)
    assertEquals("Data belum cukup untuk proyeksi", shortRes.statusMessage)
    assertTrue(shortRes.points.isEmpty())
    assertNull(shortRes.backtestMae)
  }

  @Test
  fun scenario_isIsolated_andHidesCostWithoutPermission() {
    val input =
      WorkforceScenarioInput(
        scenarioName = "Ekspansi Q1",
        planningPeriod = "Q1 2027",
        additionalHires = 3,
        vacanciesFilled = 1,
        newBranchCount = 1, // +5 heads
        overtimeReductionPercent = BigDecimal("20"),
        salaryAssumptionChangePercent = BigDecimal("5"),
      )

    val noCost =
      WorkforceAnalyticsEngine.simulateScenario(
        scenarioId = "s1",
        input = input,
        ownerName = "Dept Head",
        baselineHeadcount = 17,
        baselineMonthlyCostIdr = BigDecimal("241360000"),
        baselineOvertimeHours = BigDecimal("40"),
        avgCostPerHeadcountIdr = BigDecimal("14000000"),
        includeCost = false,
      )
    assertTrue(noCost.isSimulationOnly)
    assertEquals(26, noCost.projectedHeadcount)
    assertEquals(9, noCost.headcountDelta)
    assertEquals(BigDecimal("32.00"), noCost.projectedOvertimeHours)
    assertNull(noCost.projectedMonthlyCostIdr)

    val withCost =
      WorkforceAnalyticsEngine.simulateScenario(
        scenarioId = "s2",
        input = input,
        ownerName = "HR Mgr",
        baselineHeadcount = 17,
        baselineMonthlyCostIdr = BigDecimal("241360000"),
        baselineOvertimeHours = BigDecimal("40"),
        avgCostPerHeadcountIdr = BigDecimal("14000000"),
        includeCost = true,
      )
    assertNotNull(withCost.projectedMonthlyCostIdr)
    assertNotNull(withCost.costDeltaIdr)
    assertTrue(withCost.costDeltaIdr!!.signum() > 0)
  }

  @Test
  fun repository_enforcesRoleMatrix_tenantIsolation_andHumanApproval() = runTest {
    val repo = PreviewWorkforceRepository()

    // Employee denied
    assertTrue(repo.loadWorkforceIntelligence(contextFor(NexRole.EMPLOYEE), ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).isFailure)
    // Platform Super Admin excluded from Android
    assertTrue(WorkforcePermissions.permissionsForRole(NexRole.PLATFORM_SUPER_ADMIN).isEmpty())

    // Supervisor sees operational patterns only (NO turnover, NO labor cost)
    val supBundle = repo.loadWorkforceIntelligence(contextFor(NexRole.SUPERVISOR), ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).getOrThrow()
    assertNotNull(supBundle.attendance)
    assertNotNull(supBundle.overtime)
    assertNull(supBundle.overtime?.authorizedCostIdr)
    assertNull(supBundle.turnover)
    assertNull(supBundle.laborCost)

    // HR Admin vs HR Manager separation
    assertFalse(WorkforcePermissions.permissionsForRole(NexRole.HR_ADMIN).contains(WorkforcePermissions.TURNOVER_VIEW))
    assertFalse(WorkforcePermissions.permissionsForRole(NexRole.HR_ADMIN).contains(WorkforcePermissions.EXPORT_ANALYTICS))
    assertTrue(WorkforcePermissions.permissionsForRole(NexRole.HR_MANAGER).contains(WorkforcePermissions.TURNOVER_VIEW))
    assertTrue(WorkforcePermissions.permissionsForRole(NexRole.HR_MANAGER).contains(WorkforcePermissions.EXPORT_ANALYTICS))

    // Department manager scoped strictly to dept-engineering
    val mgrBundle =
      repo.loadWorkforceIntelligence(
        contextFor(NexRole.DEPARTMENT_MANAGER, deptId = "dept-engineering", deptName = "Engineering"),
        ReportingGranularity.MONTHLY,
        ForecastHorizon.SIX_MONTHS,
      ).getOrThrow()
    assertEquals(setOf("Engineering"), mgrBundle.headcount?.byDepartment?.keys)

    // Cross-tenant isolation: different tenant gets zero records from tenantId
    val otherTenant = repo.loadWorkforceIntelligence(contextFor(NexRole.HR_MANAGER, overrideTenant = "tenant-unknown-xyz"), ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).getOrThrow()
    assertEquals(0, otherTenant.headcount?.activeHeadcount)

    // HR Manager company-wide bundle checks: privacy suppression, skills verification, advisory-only recs
    val hrBundle = repo.loadWorkforceIntelligence(contextFor(NexRole.HR_MANAGER), ReportingGranularity.MONTHLY, ForecastHorizon.SIX_MONTHS).getOrThrow()
    assertEquals(17, hrBundle.headcount?.activeHeadcount)
    assertEquals(BigDecimal("16.50"), hrBundle.headcount?.fteCount)
    val opsTurnover = hrBundle.turnover?.byDepartment?.first { it.groupName == "Operasional" }
    assertTrue(opsTurnover?.isSuppressedForPrivacy == true)
    assertNull(opsTurnover?.separations)

    val kotlinSkill = hrBundle.skillGaps.first { it.skillCode == "SK_KOTLIN" }
    assertEquals(1, kotlinSkill.verifiedCertCount)
    assertEquals(1, kotlinSkill.expiringCertificationsCount)
    assertEquals(1, kotlinSkill.managerAssessedCount)
    assertTrue(hrBundle.recommendations.isNotEmpty())
    assertTrue(hrBundle.recommendations.all { it.requiresHumanApproval })

    // Export restricted to authorized roles and honest about live server requirement
    assertTrue(repo.requestExportAnalytics(contextFor(NexRole.HR_ADMIN), "CSV").isFailure)
    val expMsg = repo.requestExportAnalytics(contextFor(NexRole.HR_MANAGER), "CSV").getOrThrow()
    assertTrue(expMsg.contains("BLOCKED"))

    // Unified metric dictionary contains 10 core metrics
    assertEquals(10, WorkforceAnalyticsEngine.metricDictionary.size)
  }
}
