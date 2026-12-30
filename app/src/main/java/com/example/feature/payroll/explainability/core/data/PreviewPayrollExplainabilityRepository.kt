package com.example.feature.payroll.explainability.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.payroll.explainability.core.domain.AdditionalComponentInputs
import com.example.feature.payroll.explainability.core.domain.EmployeePayslipFaq
import com.example.feature.payroll.explainability.core.domain.ExplainabilityAuditRecord
import com.example.feature.payroll.explainability.core.domain.ExplainabilityContext
import com.example.feature.payroll.explainability.core.domain.ExplainabilityPermissions
import com.example.feature.payroll.explainability.core.domain.PayrollExplainabilityEngine
import com.example.feature.payroll.explainability.core.domain.PayrollExplainabilityRepository
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationResult
import com.example.feature.payroll.explainability.core.domain.PayrollSimulationScenarioInput
import com.example.feature.payroll.explainability.core.domain.PayrollTraceBundle
import com.example.feature.payroll.explainability.core.domain.PayrollVarianceMetadata
import com.example.feature.payroll.explainability.core.domain.PayrollVarianceReport
import java.math.BigDecimal
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Local deterministic preview repository for NexHR Phase 09B — Payroll Explainability Engine.
 * All monetary outputs are derived live via PayrollExplainabilityEngine (BigDecimal).
 * Includes immutable finalized November 2026 snapshots & cross-tenant fixture for security tests.
 */
class PreviewPayrollExplainabilityRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : PayrollExplainabilityRepository {

  private val mutex = Mutex()
  private val simulations = mutableListOf<PayrollSimulationResult>()
  private val idempotentSnapshots = mutableMapOf<String, PayrollTraceBundle>()
  private val auditLog = mutableListOf<ExplainabilityAuditRecord>()
  private var simCounter = 1
  private var corrCounter = 1

  private val periodNov =
    PayrollPeriod(
      id = "per-2026-11",
      tenantId = tenantId,
      companyId = "comp-nusantara-01",
      branchId = null,
      branchLabel = "Semua Cabang",
      name = "November 2026",
      frequency = PayrollFrequency.MONTHLY,
      startDateIso = "2026-11-01",
      endDateIso = "2026-11-30",
      cutOffDateIso = "2026-11-20",
      paymentDateIso = "2026-11-25",
      taxMonth = 11,
      status = PayrollStatus.LOCKED,
      isLocked = true,
      updatedAtLabel = "25 Nov 2026 • 16:00 WIB",
    )

  private val periodDec =
    PayrollPeriod(
      id = "per-2026-12",
      tenantId = tenantId,
      companyId = "comp-nusantara-01",
      branchId = null,
      branchLabel = "Semua Cabang",
      name = "Desember 2026",
      frequency = PayrollFrequency.MONTHLY,
      startDateIso = "2026-12-01",
      endDateIso = "2026-12-31",
      cutOffDateIso = "2026-12-20",
      paymentDateIso = "2026-12-25",
      taxMonth = 12,
      status = PayrollStatus.PENDING_APPROVAL,
      isLocked = false,
      updatedAtLabel = "22 Des 2026 • 10:15 WIB",
    )

  private val budiProfile =
    EmployeePayrollProfile(
      id = "pp-budi",
      tenantId = tenantId,
      branchId = "wp-jakarta-hq",
      departmentId = "dept-product-design",
      employeeId = "emp-preview-0142",
      employeeCode = "NXR-2023-0142",
      employeeName = "Budi Santoso",
      departmentName = "Produk & Desain",
      branchName = "Jakarta HQ",
      salaryGrade = "P4",
      salaryStructureName = "Senior IC 2026",
      salaryType = "Monthly",
      basicSalary = BigDecimal("14000000"),
      fixedAllowance = BigDecimal("3000000"),
      variableAllowances = BigDecimal("1000000"),
      effectiveDateIso = "2026-04-01",
      paymentFrequency = PayrollFrequency.MONTHLY,
      payrollGroup = "Staff Tetap HQ",
      isPermanentEmployee = true,
      monthsOfService = 45,
      isActive = true,
      rawNpwp = "091234567891000",
      ptkpStatus = PtkpStatus.K1,
      taxMethod = TaxMethod.GROSS,
      taxVerified = true,
      bpjsKesEnrolled = true,
      bpjsTkJhtEnrolled = true,
      bpjsTkJpEnrolled = true,
      bpjsTkJkkRatePercent = BigDecimal("0.24"),
      bpjsTkJkmEnrolled = true,
      bpjsVerified = true,
      bankName = "BCA",
      rawAccountNumber = "5270123456",
      accountHolderName = "Budi Santoso",
      bankVerified = true,
    )

  private val sitiProfile =
    EmployeePayrollProfile(
      id = "pp-siti",
      tenantId = tenantId,
      branchId = "wp-jakarta-hq",
      departmentId = "dept-product-design",
      employeeId = "emp-sup-siti",
      employeeCode = "NXR-2021-0041",
      employeeName = "Siti Rahmawati",
      departmentName = "Produk & Desain",
      branchName = "Jakarta HQ",
      salaryGrade = "M1",
      salaryStructureName = "Lead & Supervisor 2026",
      salaryType = "Monthly",
      basicSalary = BigDecimal("16000000"),
      fixedAllowance = BigDecimal("4000000"),
      variableAllowances = BigDecimal("1200000"),
      effectiveDateIso = "2026-01-01",
      paymentFrequency = PayrollFrequency.MONTHLY,
      payrollGroup = "Staff Tetap HQ",
      isPermanentEmployee = true,
      monthsOfService = 60,
      isActive = true,
      rawNpwp = "081234567892000",
      ptkpStatus = PtkpStatus.K2,
      taxMethod = TaxMethod.GROSS,
      taxVerified = true,
      bpjsKesEnrolled = true,
      bpjsTkJhtEnrolled = true,
      bpjsTkJpEnrolled = true,
      bpjsTkJkkRatePercent = BigDecimal("0.24"),
      bpjsTkJkmEnrolled = true,
      bpjsVerified = true,
      bankName = "Mandiri",
      rawAccountNumber = "124000998877",
      accountHolderName = "Siti Rahmawati",
      bankVerified = true,
    )

  private val crossTenantProfile =
    budiProfile.copy(
      id = "pp-other-tenant",
      tenantId = "tenant-other-999",
      employeeId = "emp-other-999",
      employeeName = "Karyawan Tenant Lain",
    )

  private val profiles = listOf(budiProfile, sitiProfile, crossTenantProfile)

  private val budiOvertimesDec =
    listOf(
      OvertimeInput("ot-dec-1", budiProfile.employeeId, "2026-12-10", OvertimeDayCategory.WORKDAY, BigDecimal("3"), true),
      OvertimeInput("ot-dec-2", budiProfile.employeeId, "2026-12-14", OvertimeDayCategory.REST_DAY_5_DAYS, BigDecimal("4"), true),
      OvertimeInput("ot-dec-3", budiProfile.employeeId, "2026-12-18", OvertimeDayCategory.WORKDAY, BigDecimal("2"), false),
    )

  private val budiReimbursementsDec =
    listOf(
      ReimbursementClaim("reimb-dec-1", tenantId, budiProfile.employeeId, budiProfile.employeeName, "Transport Dinas", "Kunjungan klien Jakarta Selatan", BigDecimal("450000"), "receipts-private/$tenantId/emp-preview-0142/reimb_1.pdf", "2026-12-12", "APPROVED", "INCLUDED_IN_PAYROLL"),
    )

  private val budiExtrasDec =
    AdditionalComponentInputs(
      mealAllowance = BigDecimal("500000"),
      transportAllowance = BigDecimal("500000"),
      incentiveAmount = BigDecimal("750000"),
      includeThrEvaluation = true,
    )

  private val budiExtrasNov =
    AdditionalComponentInputs(
      mealAllowance = BigDecimal("500000"),
      transportAllowance = BigDecimal("500000"),
      includeThrEvaluation = false,
    )

  init {
    auditLog +=
      ExplainabilityAuditRecord(
        id = "eaud-1",
        tenantId = tenantId,
        timestampIso = "2026-11-25T16:00:00Z",
        actorName = "Rina Kusuma (Finance Manager)",
        roleLabel = "Checker",
        action = "TRACE_SNAPSHOT_LOCKED",
        targetRef = "per-2026-11",
        detail = "Snapshot jejak kalkulasi November 2026 dikunci secara permanen (immutable).",
      )
    auditLog +=
      ExplainabilityAuditRecord(
        id = "eaud-2",
        tenantId = tenantId,
        timestampIso = "2026-12-22T10:15:00Z",
        actorName = "Hendra Pratama (Payroll Admin)",
        roleLabel = "Maker",
        action = "TRACE_CALCULATED",
        targetRef = "per-2026-12",
        detail = "Jejak kalkulasi Desember 2026 dihitung dengan mesin ${PayrollExplainabilityEngine.ENGINE_VERSION} (menunggu persetujuan).",
      )
  }

  private fun buildBundleInternal(
    profile: EmployeePayrollProfile,
    period: PayrollPeriod,
    idempotencyKey: String = "idem-${period.id}-${profile.employeeId}",
  ): PayrollTraceBundle {
    val isBudi = profile.employeeId == budiProfile.employeeId
    val isDec = period.id == periodDec.id
    val att = AttendanceSnapshotInput(profile.employeeId, period.id, 22, if (isDec) 21 else 22, if (isDec && !isBudi) 1 else 0, 0, 0)
    val ots = if (isBudi && isDec) budiOvertimesDec else emptyList()
    val reimbs = if (isBudi && isDec) budiReimbursementsDec else emptyList()
    val extras =
      when {
        isBudi && isDec -> budiExtrasDec
        isBudi && !isDec -> budiExtrasNov
        else -> AdditionalComponentInputs(includeThrEvaluation = isDec)
      }
    val ytdBefore = if (isDec) {
      if (isBudi) BigDecimal("14850000") else BigDecimal("19800000")
    } else BigDecimal.ZERO

    return PayrollExplainabilityEngine.buildEmployeeTraceBundle(
      period = period,
      profile = profile,
      attendance = att,
      overtimes = ots,
      reimbursements = reimbs,
      extras = extras,
      ytdTaxWithheldBefore = ytdBefore,
      runId = if (isDec) "run-2026-12-01" else "run-2026-11-01",
      idempotencyKey = idempotencyKey,
      isFinalizedImmutable = period.isLocked,
      approvalActorName = if (period.isLocked) "Rina Kusuma" else null,
      approvedAtLabel = if (period.isLocked) "25 Nov 2026 • 16:00 WIB" else null,
    )
  }

  override suspend fun getEmployeesInScope(context: ExplainabilityContext): Result<List<Pair<String, String>>> {
    val scoped =
      profiles
        .filter { it.tenantId == context.tenantId }
        .filter { context.canViewEmployeeTrace(it.tenantId, it.employeeId) }
        .map { it.employeeId to it.employeeName }
    return Result.success(scoped)
  }

  override suspend fun getCurrentTraceBundle(
    context: ExplainabilityContext,
    employeeId: String,
    periodId: String,
  ): Result<PayrollTraceBundle> {
    val profile = profiles.firstOrNull { it.employeeId == employeeId }
      ?: return Result.failure(IllegalArgumentException("Data karyawan tidak ditemukan."))
    PayrollExplainabilityEngine.validateTraceAccess(context, profile.tenantId, profile.employeeId)?.let {
      return Result.failure(SecurityException(it))
    }
    val period = if (periodId == periodNov.id) periodNov else periodDec
    return Result.success(buildBundleInternal(profile, period))
  }

  override suspend fun getPreviousTraceBundle(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<PayrollTraceBundle?> {
    val profile = profiles.firstOrNull { it.employeeId == employeeId } ?: return Result.success(null)
    PayrollExplainabilityEngine.validateTraceAccess(context, profile.tenantId, profile.employeeId)?.let {
      return Result.failure(SecurityException(it))
    }
    return Result.success(buildBundleInternal(profile, periodNov))
  }

  override suspend fun getVarianceReport(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<PayrollVarianceReport> {
    val prev = getPreviousTraceBundle(context, employeeId).getOrElse { return Result.failure(it) }
      ?: return Result.failure(IllegalStateException("Periode pembanding tidak tersedia."))
    val curr = getCurrentTraceBundle(context, employeeId, periodDec.id).getOrElse { return Result.failure(it) }
    val meta = PayrollVarianceMetadata()
    return Result.success(PayrollExplainabilityEngine.analyzeVariance(prev, curr, meta))
  }

  override suspend fun getEmployeeFaqs(
    context: ExplainabilityContext,
    employeeId: String,
  ): Result<List<EmployeePayslipFaq>> {
    val curr = getCurrentTraceBundle(context, employeeId, periodDec.id).getOrElse { return Result.failure(it) }
    val prev = getPreviousTraceBundle(context, employeeId).getOrNull()
    return Result.success(PayrollExplainabilityEngine.buildEmployeeFaqExplanations(curr, prev))
  }

  override suspend fun runIsolatedSimulation(
    context: ExplainabilityContext,
    scenario: PayrollSimulationScenarioInput,
  ): Result<PayrollSimulationResult> = mutex.withLock {
    if (!context.canRunSimulation()) {
      return Result.failure(SecurityException("Akses ditolak: izin payroll.simulation.run diperlukan."))
    }
    val profile = profiles.firstOrNull { it.employeeId == scenario.employeeId && it.tenantId == context.tenantId }
      ?: return Result.failure(SecurityException("Karyawan tidak ditemukan dalam tenant Anda."))

    val simId = "sim-2026-${simCounter++}"
    val isBudi = profile.employeeId == budiProfile.employeeId
    val att = AttendanceSnapshotInput(profile.employeeId, periodDec.id, 22, 21, 0, 0, 0)
    val result =
      PayrollExplainabilityEngine.simulateScenario(
        simulationId = simId,
        scenario = scenario,
        period = periodDec,
        baselineProfile = profile,
        baselineAttendance = att,
        baselineOvertimes = if (isBudi) budiOvertimesDec else emptyList(),
        reimbursements = if (isBudi) budiReimbursementsDec else emptyList(),
        baselineExtras = if (isBudi) budiExtrasDec else AdditionalComponentInputs(includeThrEvaluation = true),
        ytdTaxWithheldBefore = if (isBudi) BigDecimal("14850000") else BigDecimal("19800000"),
      )
    simulations.add(0, result)
    auditLog.add(
      0,
      ExplainabilityAuditRecord(
        id = "eaud-${auditLog.size + 1}",
        tenantId = context.tenantId,
        timestampIso = result.createdAtIso,
        actorName = context.actorName,
        roleLabel = context.role.name,
        action = "SIMULATION_RUN_ISOLATED",
        targetRef = simId,
        detail = "Simulasi '${scenario.scenarioName}' untuk ${profile.employeeName} (TIDAK mengubah payroll final).",
      ),
    )
    return Result.success(result)
  }

  override suspend fun getSimulations(context: ExplainabilityContext): Result<List<PayrollSimulationResult>> = mutex.withLock {
    if (!context.canRunSimulation() && !context.hasPermission(ExplainabilityPermissions.TRACE_VIEW_ALL)) {
      return Result.failure(SecurityException("Akses ditolak untuk daftar simulasi."))
    }
    return Result.success(simulations.filter { it.tenantId == context.tenantId })
  }

  override suspend fun submitTraceCorrectionRequest(
    context: ExplainabilityContext,
    traceId: String,
    reason: String,
  ): Result<String> = mutex.withLock {
    if (!context.hasPermission(ExplainabilityPermissions.CORRECTION_REQUEST)) {
      return Result.failure(SecurityException("Akses ditolak: izin payroll.correction.submit diperlukan."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan koreksi minimal 5 karakter."))
    }
    val reqId = "corr-trace-${corrCounter++}"
    auditLog.add(
      0,
      ExplainabilityAuditRecord(
        id = "eaud-${auditLog.size + 1}",
        tenantId = context.tenantId,
        timestampIso = "2026-12-27T09:00:00Z",
        actorName = context.actorName,
        roleLabel = context.role.name,
        action = "CORRECTION_REQUESTED",
        targetRef = "$traceId ($reqId)",
        detail = "Permintaan koreksi diajukan tanpa menimpa snapshot historis: $reason",
      ),
    )
    return Result.success("Permintaan koreksi $reqId diajukan untuk persetujuan Checker. Jejak historis tetap utuh.")
  }

  override suspend fun getAuditHistory(context: ExplainabilityContext): Result<List<ExplainabilityAuditRecord>> = mutex.withLock {
    if (!context.hasPermission(ExplainabilityPermissions.AUDIT_VIEW)) {
      return Result.failure(SecurityException("Akses ditolak: izin payroll.audit.view diperlukan."))
    }
    return Result.success(auditLog.filter { it.tenantId == context.tenantId })
  }

  override suspend fun submitIdempotentSnapshot(
    context: ExplainabilityContext,
    employeeId: String,
    periodId: String,
    idempotencyKey: String,
  ): Result<PayrollTraceBundle> = mutex.withLock {
    val profile = profiles.firstOrNull { it.employeeId == employeeId }
      ?: return Result.failure(IllegalArgumentException("Karyawan tidak ditemukan."))
    PayrollExplainabilityEngine.validateTraceAccess(context, profile.tenantId, profile.employeeId)?.let {
      return Result.failure(SecurityException(it))
    }
    val existing = idempotentSnapshots[idempotencyKey]
    if (existing != null) return Result.success(existing)

    val period = if (periodId == periodNov.id) periodNov else periodDec
    val created = buildBundleInternal(profile, period, idempotencyKey = idempotencyKey)
    idempotentSnapshots[idempotencyKey] = created
    auditLog.add(
      0,
      ExplainabilityAuditRecord(
        id = "eaud-${auditLog.size + 1}",
        tenantId = context.tenantId,
        timestampIso = created.calculatedAtIso,
        actorName = context.actorName,
        roleLabel = context.role.name,
        action = "SNAPSHOT_COMMITTED",
        targetRef = idempotencyKey,
        detail = "Snapshot idempoten tersimpan (${created.inputSnapshotHash.take(12)}...).",
      ),
    )
    return Result.success(created)
  }

  override suspend fun requestExportTrace(
    context: ExplainabilityContext,
    format: String,
  ): Result<String> {
    if (!context.canExportTrace()) {
      return Result.failure(SecurityException("Akses ditolak: izin payroll.trace.export diperlukan."))
    }
    return Result.success("BLOCKED: Ekspor laporan jejak ($format) memerlukan server Supabase live & tanda tangan URL privat.")
  }
}
