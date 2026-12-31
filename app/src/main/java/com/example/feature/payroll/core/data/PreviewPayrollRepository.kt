package com.example.feature.payroll.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.domain.AttendanceSnapshotInput
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.OvertimeDayCategory
import com.example.feature.payroll.core.domain.OvertimeInput
import com.example.feature.payroll.core.domain.PaymentBatch
import com.example.feature.payroll.core.domain.PaymentBatchStatus
import com.example.feature.payroll.core.domain.PaymentTransaction
import com.example.feature.payroll.core.domain.PayrollAccountingLine
import com.example.feature.payroll.core.domain.PayrollAuditEntry
import com.example.feature.payroll.core.domain.PayrollCalculationEngine
import com.example.feature.payroll.core.domain.PayrollContext
import com.example.feature.payroll.core.domain.PayrollCorrectionRequest
import com.example.feature.payroll.core.domain.PayrollDashboardSummary
import com.example.feature.payroll.core.domain.PayrollFrequency
import com.example.feature.payroll.core.domain.PayrollPeriod
import com.example.feature.payroll.core.domain.PayrollPermissions
import com.example.feature.payroll.core.domain.PayrollPersona
import com.example.feature.payroll.core.domain.PayrollRegulatoryEntry
import com.example.feature.payroll.core.domain.PayrollReportDefinition
import com.example.feature.payroll.core.domain.PayrollRepository
import com.example.feature.payroll.core.domain.PayrollRunRecord
import com.example.feature.payroll.core.domain.PayrollStatus
import com.example.feature.payroll.core.domain.PayslipDetail
import com.example.feature.payroll.core.domain.PtkpStatus
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.SafeFormulaType
import com.example.feature.payroll.core.domain.SalaryChangeHistoryEntry
import com.example.feature.payroll.core.domain.SalaryComponentDef
import com.example.feature.payroll.core.domain.TaxMethod
import com.example.feature.payroll.core.domain.ThrRecord
import com.example.core.model.NexRole
import java.math.BigDecimal
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Honest local Preview repository for UI-05 Payroll & Finance.
 * Uses synthetic test numbers ONLY and computes payroll live via PayrollCalculationEngine (BigDecimal).
 * Includes cross-tenant & exception fixtures to validate RBAC, masking, and maker-checker guards.
 */
class PreviewPayrollRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : PayrollRepository {

  companion object {
    /** Explicit synthetic-only context; never used by the live application composition. */
    fun createPreviewContext(tenantId: String = AttendancePreviewSeed.TENANT_ID): PayrollContext =
      PayrollContext(
        tenantId = tenantId,
        companyId = "comp-nusantara-01",
        companyName = "PT Nusantara Digital Grup",
        actorEmployeeId = "emp-payroll-maya",
        actorName = "Maya Wijaya",
        activeRole = NexRole.PAYROLL_ADMIN,
        persona = PayrollPersona.PAYROLL_ADMIN,
        scopedBranchIds = setOf("wp-jakarta-hq", "wp-bandung-hub"),
        permissions = PayrollPermissions.defaultPayrollAdminPermissions,
        isCompanyWideScope = true,
      )
  }

  private val mutex = Mutex()
  private val decidedRunIds = mutableSetOf<String>()

  private val periods =
    mutableListOf(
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
      ),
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
      ),
    )

  private val components =
    mutableListOf(
      SalaryComponentDef("cmp-basic", tenantId, "BASIC", "Gaji Pokok", ComponentCategory.EARNING, SafeFormulaType.FIXED, BigDecimal("10000000"), true, true, true, true, true, "2026-01-01", "Semua Karyawan", true, true),
      SalaryComponentDef("cmp-pos", tenantId, "ALLOW_POS", "Tunjangan Jabatan", ComponentCategory.EARNING, SafeFormulaType.FIXED, BigDecimal("2500000"), true, true, true, true, true, "2026-01-01", "Staff & Lead", true, true),
      SalaryComponentDef("cmp-trans", tenantId, "ALLOW_TRANS", "Tunjangan Transport", ComponentCategory.EARNING, SafeFormulaType.DAILY_RATE, BigDecimal("50000"), true, false, false, false, true, "2026-01-01", "WFO/Hybrid", false, true),
      SalaryComponentDef("cmp-ot", tenantId, "OVERTIME", "Upah Lembur (PP 35/2021)", ComponentCategory.EARNING, SafeFormulaType.HOURLY_OVERTIME, BigDecimal.ZERO, true, false, false, false, false, "2026-01-01", "Non-Exempt", true, true),
      SalaryComponentDef("cmp-bpjs-kes", tenantId, "BPJS_KES_EEE", "Potongan BPJS Kesehatan", ComponentCategory.DEDUCTION, SafeFormulaType.PERCENT_OF_BASIC, BigDecimal("1.00"), false, true, false, true, true, "2026-01-01", "Peserta BPJS Kes", false, true),
      SalaryComponentDef("cmp-bpjs-jht", tenantId, "BPJS_JHT_EEE", "Potongan BPJS TK JHT", ComponentCategory.DEDUCTION, SafeFormulaType.PERCENT_OF_BASIC, BigDecimal("2.00"), false, false, true, true, true, "2026-01-01", "Peserta BPJS TK", false, true),
      SalaryComponentDef("cmp-loan", tenantId, "LOAN", "Cicilan Pinjaman Karyawan", ComponentCategory.DEDUCTION, SafeFormulaType.FIXED, BigDecimal.ZERO, false, false, false, true, true, "2026-01-01", "Karyawan Berpinjaman", true, true),
    )

  private val profiles =
    mutableListOf(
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
        changeHistory = listOf(
          SalaryChangeHistoryEntry("sch-1", "2026-04-01", "Gaji Pokok", "Rp 12.500.000", "Rp 14.000.000", "Evaluasi tahunan 2025", "Dina Aulia", "Hendra Pratama"),
        ),
      ),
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
        monthsOfService = 66,
        isActive = true,
        rawNpwp = "081234567891000",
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
        rawAccountNumber = "124000987654",
        accountHolderName = "Siti Rahmawati",
        bankVerified = true,
      ),
      EmployeePayrollProfile(
        id = "pp-fajar",
        tenantId = tenantId,
        branchId = "wp-bandung-hub",
        departmentId = "dept-product-design",
        employeeId = "emp-0204",
        employeeCode = "NXR-2024-0204",
        employeeName = "Fajar Nugroho",
        departmentName = "Produk & Desain",
        branchName = "Bandung Hub",
        salaryGrade = "P3",
        salaryStructureName = "Specialist PKWT 2026",
        salaryType = "Monthly",
        basicSalary = BigDecimal("9500000"),
        fixedAllowance = BigDecimal("1500000"),
        variableAllowances = BigDecimal("800000"),
        effectiveDateIso = "2026-01-15",
        paymentFrequency = PayrollFrequency.MONTHLY,
        payrollGroup = "PKWT Bandung",
        isPermanentEmployee = true,
        monthsOfService = 35,
        isActive = true,
        rawNpwp = null, // Triggers TAX_INCOMPLETE warning
        ptkpStatus = PtkpStatus.TK0,
        taxMethod = TaxMethod.GROSS,
        taxVerified = false,
        bpjsKesEnrolled = true,
        bpjsTkJhtEnrolled = true,
        bpjsTkJpEnrolled = true,
        bpjsTkJkkRatePercent = BigDecimal("0.24"),
        bpjsTkJkmEnrolled = true,
        bpjsVerified = true,
        bankName = "BNI",
        rawAccountNumber = "0812345678",
        accountHolderName = "Fajar Nugroho",
        bankVerified = false, // Triggers BANK_UNVERIFIED critical exception!
        loanInstallment = BigDecimal("500000"),
      ),
      EmployeePayrollProfile(
        id = "pp-rama",
        tenantId = tenantId,
        branchId = "wp-jakarta-hq",
        departmentId = "dept-engineering",
        employeeId = "emp-0209",
        employeeCode = "NXR-2025-0209",
        employeeName = "Rama Putra",
        departmentName = "Engineering",
        branchName = "Jakarta HQ",
        salaryGrade = "P2",
        salaryStructureName = "Probation 2026",
        salaryType = "Monthly",
        basicSalary = BigDecimal("8000000"),
        fixedAllowance = BigDecimal("1000000"),
        variableAllowances = BigDecimal("500000"),
        effectiveDateIso = "2026-10-15",
        paymentFrequency = PayrollFrequency.MONTHLY,
        payrollGroup = "Probation HQ",
        isPermanentEmployee = false,
        monthsOfService = 3, // Triggers proportional THR (3/12)!
        isActive = true,
        rawNpwp = "071234567891000",
        ptkpStatus = PtkpStatus.TK0,
        taxMethod = TaxMethod.GROSS,
        taxVerified = true,
        bpjsKesEnrolled = true,
        bpjsTkJhtEnrolled = true,
        bpjsTkJpEnrolled = false,
        bpjsTkJkkRatePercent = BigDecimal("0.24"),
        bpjsTkJkmEnrolled = true,
        bpjsVerified = false, // Triggers BPJS_INCOMPLETE
        bankName = "BCA",
        rawAccountNumber = "5270998877",
        accountHolderName = "Rama Putra",
        bankVerified = true,
      ),
      // Cross-tenant record — MUST NEVER be visible or calculated for this tenant!
      EmployeePayrollProfile(
        id = "pp-foreign",
        tenantId = "tenant-other-999",
        branchId = "wp-ext",
        departmentId = "dept-ext",
        employeeId = "emp-foreign-tenant",
        employeeCode = "EXT-999",
        employeeName = "Rahasia Tenant Lain",
        departmentName = "Other",
        branchName = "Other",
        salaryGrade = "X",
        salaryStructureName = "Foreign",
        salaryType = "Monthly",
        basicSalary = BigDecimal("99000000"),
        fixedAllowance = BigDecimal.ZERO,
        variableAllowances = BigDecimal.ZERO,
        effectiveDateIso = "2026-01-01",
        paymentFrequency = PayrollFrequency.MONTHLY,
        payrollGroup = "Other",
        isPermanentEmployee = true,
        monthsOfService = 12,
        isActive = true,
        rawNpwp = "999999999999999",
        ptkpStatus = PtkpStatus.TK0,
        taxMethod = TaxMethod.GROSS,
        taxVerified = true,
        bpjsKesEnrolled = false,
        bpjsTkJhtEnrolled = false,
        bpjsTkJpEnrolled = false,
        bpjsTkJkkRatePercent = BigDecimal("0.24"),
        bpjsTkJkmEnrolled = false,
        bpjsVerified = true,
        bankName = "Other",
        rawAccountNumber = "0000000000",
        accountHolderName = "Foreign",
        bankVerified = true,
      ),
    )

  private val attendanceInputs =
    listOf(
      AttendanceSnapshotInput("emp-preview-0142", "per-2026-12", 22, 22, 0, 0, 0),
      AttendanceSnapshotInput("emp-sup-siti", "per-2026-12", 22, 22, 0, 0, 0),
      AttendanceSnapshotInput("emp-0204", "per-2026-12", 22, 21, 1, 15, 1), // Missing punch warning
      AttendanceSnapshotInput("emp-0209", "per-2026-12", 22, 22, 0, 0, 0),
    )

  private val overtimeInputs =
    listOf(
      OvertimeInput("ot-1", "emp-preview-0142", "2026-12-10", OvertimeDayCategory.WORKDAY, BigDecimal("3"), true),
      OvertimeInput("ot-2", "emp-0204", "2026-12-14", OvertimeDayCategory.REST_DAY_5_DAYS, BigDecimal("4"), false), // Unapproved -> excluded!
    )

  private val reimbursements =
    mutableListOf(
      ReimbursementClaim("rmb-1", tenantId, "emp-preview-0142", "Budi Santoso", "Transport Klien", "Perjalanan workshop klien Jakarta", BigDecimal("450000"), "hr-private/$tenantId/reimb/rmb-1.pdf", "2026-12-12", "APPROVED", "INCLUDED_IN_PAYROLL"),
      ReimbursementClaim("rmb-2", tenantId, "emp-sup-siti", "Siti Rahmawati", "Peralatan Kerja", "Adapter USB-C presentasi", BigDecimal("325000"), "hr-private/$tenantId/reimb/rmb-2.pdf", "2026-12-18", "PENDING", "UNPAID"),
      ReimbursementClaim("rmb-3", tenantId, "emp-0204", "Fajar Nugroho", "Kesehatan", "Kuitansi duplikat klaim obat", BigDecimal("200000"), "hr-private/$tenantId/reimb/rmb-3.pdf", "2026-12-19", "PENDING", "UNPAID", isDuplicateFlagged = true),
    )

  private val thrRecords =
    mutableListOf(
      buildThr("thr-1", "emp-preview-0142", "Budi Santoso", "THR Keagamaan 2026", 45, BigDecimal("17000000"), "PAID"),
      buildThr("thr-2", "emp-0209", "Rama Putra", "THR Keagamaan 2026", 3, BigDecimal("9000000"), "PENDING_APPROVAL"),
    )

  private val runs = mutableListOf<PayrollRunRecord>()
  private val batches = mutableListOf<PaymentBatch>()
  private val corrections =
    mutableListOf(
      PayrollCorrectionRequest("cor-1", tenantId, "run-2026-11", "emp-0204", "Fajar Nugroho", "Tunjangan Variabel", BigDecimal("600000"), BigDecimal("800000"), "Selisih tunjangan makan lapangan Nov 2026", "Maya Wijaya", "PENDING_APPROVAL", "22 Des 2026"),
    )

  private val auditEntries =
    mutableListOf(
      PayrollAuditEntry("aud-1", tenantId, "22 Des 2026 • 10:15 WIB", "Maya Wijaya", "Payroll Admin", "RUN_SUBMITTED", "RUN/2026/12-01", "Mengirim kalkulasi Desember 2026 ke tahap Pending Approval."),
      PayrollAuditEntry("aud-2", tenantId, "25 Nov 2026 • 16:00 WIB", "Hendra Pratama", "Finance Manager", "PERIOD_LOCKED", "November 2026", "Periode dikunci setelah pembayaran terkonfirmasi."),
    )

  private val regulatoryEntries =
    listOf(
      PayrollRegulatoryEntry("pr-1", "PP 58 Tahun 2023", "Tarif Efektif Rata-rata (TER) PPh 21", "Pajak", "2023.1", "2024-01-01", "2026-12-27", "JDIH BPK / DJP", false, "Subset bracket TER A/B/C terimplementasi; verifikasi tabel penuh DJP sebelum pelaporan SPT."),
      PayrollRegulatoryEntry("pr-2", "PMK 168 Tahun 2023", "Petunjuk Pelaksanaan Pemotongan PPh 21", "Pajak", "2023.1", "2024-01-01", "2026-12-27", "DJP / Kemenkeu", false, "Memisahkan TER Jan–Nov dan rekonsiliasi Pasal 17 masa pajak terakhir (Desember)."),
      PayrollRegulatoryEntry("pr-3", "PP 35 Tahun 2021 (Ps. 31–32)", "Upah Kerja Lembur (1/173)", "Lembur", "2021.1", "2021-02-02", "2026-12-27", "JDIH BPK", true, "Tarif 1.5x/2x hari kerja & 2x/3x/4x hari libur/istirahat (5/6 hari kerja)."),
      PayrollRegulatoryEntry("pr-4", "PP 36 Tahun 2021 (+ perubahan)", "Kebijakan Pengupahan", "Pengupahan", "2023.2", "2021-02-02", "2026-12-27", "Kemnaker", false, "Cek upah minimum provinsi/kabupaten terbaru per cabang tenant."),
      PayrollRegulatoryEntry("pr-5", "BPJS Kesehatan (Perpres 64/2020)", "Iuran 5% (4% perusahaan / 1% pekerja), plafon Rp 12.000.000", "BPJS", "2026.1", "2020-07-01", "2026-12-27", "BPJS Kesehatan / Ortax", false, "Premi 4% perusahaan menambah bruto pajak per PMK 168/2023."),
      PayrollRegulatoryEntry("pr-6", "BPJS Ketenagakerjaan (JP 2025/2026)", "JHT 3.7%+2%, JP 2%+1% plafon Rp 11.086.300, JKK, JKM", "BPJS", "2026.1", "2026-03-01", "2026-12-27", "BPJS TK", false, "Batas atas JP diperbarui tahunan berdasarkan PDB; konfirmasi sebelum produksi."),
      PayrollRegulatoryEntry("pr-7", "JKP (PP 37/2021)", "Jaminan Kehilangan Pekerjaan (plafon Rp 5.000.000)", "BPJS", "2021.1", "2021-02-02", "2026-12-27", "Kemnaker", false, "Tidak memotong gaji pekerja; dicatat sebagai administrasi kepesertaan."),
      PayrollRegulatoryEntry("pr-8", "Permenaker 6 Tahun 2016", "Tunjangan Hari Raya (THR) Keagamaan", "THR", "2016.1", "2016-03-08", "2026-12-27", "Kemnaker", true, "≥12 bln = 1× upah; 1–11 bln = proporsional masa kerja/12."),
      PayrollRegulatoryEntry("pr-9", "UU 27 Tahun 2022 (PDP)", "Pelindungan Data Pribadi (Gaji, Pajak, Rekening)", "Privasi", "2024.1", "2024-10-17", "2026-12-27", "Komdigi / BPK", true, "Masking rekening/NPWP, private bucket payslips, dan audit akses wajib."),
    )

  init {
    val decRun = computeRunInternal("run-2026-12", periods.first(), PayrollStatus.PENDING_APPROVAL, "emp-payroll-maya", "Maya Wijaya")
    val novRun = computeRunInternal("run-2026-11", periods[1], PayrollStatus.LOCKED, "emp-payroll-maya", "Maya Wijaya").copy(
      checkerEmployeeId = "emp-fin-hendra",
      checkerName = "Hendra Pratama",
      approvedAtLabel = "24 Nov 2026 • 14:20 WIB",
    )
    runs += decRun
    runs += novRun
    batches += PaymentBatch(
      id = "bat-2026-12",
      tenantId = tenantId,
      runId = decRun.id,
      batchCode = "PAY/2026/12-B1",
      paymentDateIso = "2026-12-25",
      paymentMethod = "Bank Transfer (Konfirmasi Manual / Export File — Tanpa Live Bank API)",
      totalAmount = decRun.totalNet,
      status = PaymentBatchStatus.PARTIALLY_PAID,
      note = "Simulasi status parsial: 1 transaksi gagal menunggu verifikasi rekening & retry.",
      transactions = decRun.employeeResults.map { er ->
        val prof = profiles.first { it.employeeId == er.employeeId }
        val isFailed = er.employeeId == "emp-0204"
        PaymentTransaction(
          id = "tx-${er.employeeId}",
          batchId = "bat-2026-12",
          employeeId = er.employeeId,
          employeeName = er.employeeName,
          bankName = prof.bankName,
          maskedAccount = PayrollCalculationEngine.maskBankAccount(prof.rawAccountNumber),
          amount = er.netSalary,
          status = if (isFailed) PaymentBatchStatus.FAILED else PaymentBatchStatus.READY_FOR_PAYMENT,
          paymentReference = null,
          failureReason = if (isFailed) "Rekening BNI belum terverifikasi" else null,
        )
      },
    )
  }

  private fun buildThr(id: String, empId: String, name: String, period: String, months: Int, basis: BigDecimal, status: String): ThrRecord {
    val (eligible, amount, formula) = PayrollCalculationEngine.calculateThr(basis, months)
    return ThrRecord(id, tenantId, empId, name, period, months, basis, amount, formula, eligible, status)
  }

  private fun computeRunInternal(runId: String, period: PayrollPeriod, status: PayrollStatus, makerId: String, makerName: String): PayrollRunRecord {
    val scopedProfiles = profiles.filter { it.tenantId == tenantId && it.isActive }
    val results = mutableListOf<com.example.feature.payroll.core.domain.PayrollCalculationBreakdown>()
    val exceptions = mutableListOf<com.example.feature.payroll.core.domain.PayrollExceptionItem>()
    scopedProfiles.forEach { p ->
      val att = attendanceInputs.firstOrNull { it.employeeId == p.employeeId && it.periodId == period.id } ?: attendanceInputs.firstOrNull { it.employeeId == p.employeeId }
      val ots = overtimeInputs.filter { it.employeeId == p.employeeId }
      val rmbs = reimbursements.filter { it.tenantId == tenantId && it.employeeId == p.employeeId && it.approvalStatus == "APPROVED" }
      val ytdTax = if (period.taxMonth == 12) p.basicSalary.multiply(BigDecimal("0.60")) else BigDecimal.ZERO
      val prevNet = p.basicSalary.add(p.fixedAllowance).multiply(BigDecimal("0.88"))
      val (res, excs) = PayrollCalculationEngine.calculateEmployeePayroll(period, p, att, ots, rmbs, ytdTaxWithheldBefore = ytdTax, previousNetSalary = prevNet, runId = runId)
      results += res
      exceptions += excs
    }
    return PayrollRunRecord(
      id = runId,
      tenantId = tenantId,
      periodId = period.id,
      periodName = period.name,
      runCode = "RUN/${period.startDateIso.take(7).replace("-", "/")}",
      idempotencyKey = "idem-${period.id}-${PayrollCalculationEngine.ENGINE_VERSION}",
      calculationVersion = PayrollCalculationEngine.ENGINE_VERSION,
      formulaVersion = PayrollCalculationEngine.FORMULA_VERSION,
      bpjsRuleVersion = PayrollCalculationEngine.defaultBpjsRule2026.version,
      taxRuleVersion = PayrollCalculationEngine.TAX_RULE_VERSION,
      status = status,
      makerEmployeeId = makerId,
      makerName = makerName,
      totalGross = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.grossEarnings) },
      totalDeductions = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.totalDeductions) },
      totalNet = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.netSalary) },
      totalBpjsEmployer = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.bpjsEmployerTotal) },
      totalBpjsEmployee = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.bpjsEmployeeTotal) },
      totalPph21 = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.pph21Amount) },
      totalOvertime = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.overtimePay) },
      totalReimbursement = results.fold(BigDecimal.ZERO) { a, b -> a.add(b.reimbursementTotal) },
      employeeResults = results,
      exceptions = exceptions,
      calculatedAtLabel = "27 Des 2026 • Pratinjau Deterministik",
      inputSnapshotHash = "sha256:snap-${period.id}-v1",
    )
  }

  override suspend fun getDashboardSummary(context: PayrollContext): Result<PayrollDashboardSummary> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.DASHBOARD_VIEW)) {
        return Result.failure(SecurityException("Akses ditolak: izin payroll.dashboard.view diperlukan."))
      }
      val activeRun = runs.firstOrNull { it.tenantId == context.tenantId } ?: return Result.failure(IllegalStateException("Belum ada payroll run."))
      val scopedResults = activeRun.employeeResults.filter { context.canAccessBranch(context.tenantId, it.branchId) }
      Result.success(
        PayrollDashboardSummary(
          activePeriodName = activeRun.periodName,
          activeRunStatus = activeRun.status,
          employeeCount = scopedResults.size,
          totalGross = scopedResults.fold(BigDecimal.ZERO) { a, b -> a.add(b.grossEarnings) },
          totalDeductions = scopedResults.fold(BigDecimal.ZERO) { a, b -> a.add(b.totalDeductions) },
          totalNet = scopedResults.fold(BigDecimal.ZERO) { a, b -> a.add(b.netSalary) },
          pendingApprovalCount = runs.count { it.tenantId == context.tenantId && it.status == PayrollStatus.PENDING_APPROVAL },
          approvedCount = runs.count { it.tenantId == context.tenantId && (it.status == PayrollStatus.APPROVED || it.status == PayrollStatus.LOCKED) },
          paidCount = runs.count { it.tenantId == context.tenantId && it.status == PayrollStatus.PAID },
          exceptionCount = activeRun.exceptions.count { !it.isResolved },
          isPreviewData = true,
        )
      )
    }

  override suspend fun getPeriods(context: PayrollContext): Result<List<PayrollPeriod>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PERIOD_VIEW)) return Result.failure(SecurityException("Izin payroll.period.view diperlukan."))
      Result.success(periods.filter { it.tenantId == context.tenantId })
    }

  override suspend fun createPeriod(context: PayrollContext, name: String, frequency: PayrollFrequency, startDateIso: String, endDateIso: String, cutOffDateIso: String, paymentDateIso: String, taxMonth: Int): Result<PayrollPeriod> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PERIOD_MANAGE)) return Result.failure(SecurityException("Izin payroll.period.manage diperlukan."))
      val candidate = PayrollPeriod("per-${System.currentTimeMillis()}", context.tenantId, context.companyId, null, "Semua Cabang", name.trim(), frequency, startDateIso, endDateIso, cutOffDateIso, paymentDateIso, taxMonth.coerceIn(1, 12), PayrollStatus.DRAFT, false, "Baru saja")
      if (PayrollCalculationEngine.hasDuplicatePeriod(periods, candidate)) {
        return Result.failure(IllegalArgumentException("Periode duplikat untuk rentang tanggal dan cakupan yang sama."))
      }
      periods.add(0, candidate)
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, "PERIOD_CREATED", candidate.name, "Membuat periode ${frequency.label}"))
      Result.success(candidate)
    }

  override suspend fun closePeriod(context: PayrollContext, periodId: String): Result<PayrollPeriod> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PERIOD_CLOSE)) return Result.failure(SecurityException("Izin payroll.period.close diperlukan."))
      val idx = periods.indexOfFirst { it.id == periodId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Periode tidak ditemukan."))
      if (periods[idx].isLocked) return Result.failure(IllegalStateException("Periode sudah terkunci."))
      val hasUnapprovedRun = runs.any { it.tenantId == context.tenantId && it.periodId == periodId && it.status == PayrollStatus.PENDING_APPROVAL }
      if (hasUnapprovedRun) return Result.failure(IllegalStateException("Periode belum dapat ditutup: masih ada payroll menunggu approval."))
      val updated = periods[idx].copy(isLocked = true, status = PayrollStatus.LOCKED, updatedAtLabel = "Baru saja")
      periods[idx] = updated
      Result.success(updated)
    }

  override suspend fun getProfiles(context: PayrollContext): Result<List<EmployeePayrollProfile>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PROFILE_VIEW) || !context.hasPermission(PayrollPermissions.SALARY_VIEW)) {
        return Result.failure(SecurityException("Akses data gaji dibatasi (memerlukan payroll.view_salary)."))
      }
      val showBank = context.hasPermission(PayrollPermissions.BANK_VIEW_UNMASKED)
      val showTax = context.hasPermission(PayrollPermissions.TAX_VIEW)
      Result.success(
        profiles
          .filter { context.canAccessBranch(it.tenantId, it.branchId) }
          .map { p ->
            p.copy(
              rawAccountNumber = if (showBank) p.rawAccountNumber else PayrollCalculationEngine.maskBankAccount(p.rawAccountNumber),
              rawNpwp = if (showTax) PayrollCalculationEngine.maskNpwp(p.rawNpwp) else "Dibatasi",
            )
          }
      )
    }

  override suspend fun getComponents(context: PayrollContext): Result<List<SalaryComponentDef>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.COMPONENT_VIEW)) return Result.failure(SecurityException("Izin payroll.component.view diperlukan."))
      Result.success(components.filter { it.tenantId == context.tenantId })
    }

  override suspend fun toggleComponentActive(context: PayrollContext, componentId: String): Result<SalaryComponentDef> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.COMPONENT_MANAGE)) return Result.failure(SecurityException("Izin payroll.component.manage diperlukan."))
      val idx = components.indexOfFirst { it.id == componentId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Komponen tidak ditemukan."))
      val updated = components[idx].copy(isActive = !components[idx].isActive)
      components[idx] = updated
      Result.success(updated)
    }

  override suspend fun createComponent(context: PayrollContext, code: String, name: String, category: ComponentCategory, formulaType: SafeFormulaType, amount: BigDecimal, isTaxable: Boolean, bpjsKesBase: Boolean, bpjsTkBase: Boolean): Result<SalaryComponentDef> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.COMPONENT_MANAGE)) return Result.failure(SecurityException("Izin payroll.component.manage diperlukan."))
      if (code.trim().length < 2 || name.trim().length < 3 || amount.signum() < 0) return Result.failure(IllegalArgumentException("Kode, nama, atau nominal komponen tidak valid."))
      val def = SalaryComponentDef("cmp-${System.currentTimeMillis()}", context.tenantId, code.trim().uppercase(), name.trim(), category, formulaType, amount, isTaxable, bpjsKesBase, bpjsTkBase, formulaType == SafeFormulaType.FIXED, true, "2026-12-27", "Semua Karyawan", true, true)
      components.add(0, def)
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, "COMPONENT_CREATED", def.code, "${def.name} (${formulaType.label})"))
      Result.success(def)
    }

  override suspend fun getRuns(context: PayrollContext): Result<List<PayrollRunRecord>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.SALARY_VIEW)) return Result.failure(SecurityException("Izin payroll.view_salary diperlukan."))
      Result.success(runs.filter { it.tenantId == context.tenantId })
    }

  override suspend fun runCalculation(context: PayrollContext, periodId: String): Result<PayrollRunRecord> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.CALCULATE)) return Result.failure(SecurityException("Izin payroll.calculate diperlukan."))
      val period = periods.firstOrNull { it.id == periodId && it.tenantId == context.tenantId } ?: return Result.failure(IllegalArgumentException("Periode tidak ditemukan."))
      if (period.isLocked) return Result.failure(IllegalStateException("Periode terkunci tidak dapat dihitung ulang."))
      val newRun = computeRunInternal("run-${period.id}", period, PayrollStatus.VALIDATION_REQUIRED, context.actorEmployeeId, context.actorName)
      val existingIdx = runs.indexOfFirst { it.periodId == periodId && it.tenantId == context.tenantId }
      if (existingIdx >= 0 && runs[existingIdx].status !in setOf(PayrollStatus.APPROVED, PayrollStatus.LOCKED, PayrollStatus.PAID)) {
        runs[existingIdx] = newRun
      } else if (existingIdx < 0) {
        runs.add(0, newRun)
      } else {
        return Result.failure(IllegalStateException("Payroll sudah Approved/Locked — gunakan alur koreksi."))
      }
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, "RUN_CALCULATED", newRun.runCode, "Engine ${newRun.calculationVersion} • Net ${PayrollCalculationEngine.formatRupiah(newRun.totalNet)}"))
      Result.success(newRun)
    }

  override suspend fun submitRunForApproval(context: PayrollContext, runId: String): Result<PayrollRunRecord> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.RUN_SUBMIT)) return Result.failure(SecurityException("Izin payroll.run.submit diperlukan."))
      val idx = runs.indexOfFirst { it.id == runId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Run tidak ditemukan."))
      val err = PayrollCalculationEngine.validateStatusTransition(runs[idx].status, PayrollStatus.PENDING_APPROVAL)
      if (err != null) return Result.failure(IllegalStateException(err))
      val updated = runs[idx].copy(status = PayrollStatus.PENDING_APPROVAL)
      runs[idx] = updated
      Result.success(updated)
    }

  override suspend fun decideRunApproval(context: PayrollContext, runId: String, approve: Boolean, rejectionReason: String): Result<PayrollRunRecord> =
    mutex.withLock {
      val idx = runs.indexOfFirst { it.id == runId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Payroll run tidak ditemukan."))
      val err = PayrollCalculationEngine.validateRunApproval(runs[idx], context, approve, rejectionReason, decidedRunIds)
      if (err != null) return Result.failure(SecurityException(err))
      val nextStatus = if (approve) PayrollStatus.LOCKED else PayrollStatus.REJECTED
      val updated = runs[idx].copy(status = nextStatus, checkerEmployeeId = context.actorEmployeeId, checkerName = context.actorName, approvedAtLabel = "Baru saja (Pratinjau)", rejectionReason = if (!approve) rejectionReason.trim() else null)
      runs[idx] = updated
      decidedRunIds += runId
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, if (approve) "RUN_APPROVED_LOCKED" else "RUN_REJECTED", updated.runCode, if (approve) "Disetujui & dikunci (maker-checker)" else rejectionReason))
      Result.success(updated)
    }

  override suspend fun getPaymentBatches(context: PayrollContext): Result<List<PaymentBatch>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PAYMENT_VIEW)) return Result.failure(SecurityException("Izin payroll.payment.view diperlukan."))
      Result.success(batches.filter { it.tenantId == context.tenantId })
    }

  override suspend fun confirmManualPayment(context: PayrollContext, batchId: String, transactionId: String, reference: String): Result<PaymentBatch> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PAYMENT_CONFIRM)) return Result.failure(SecurityException("Izin payroll.payment.confirm diperlukan."))
      if (reference.trim().length < 4) return Result.failure(IllegalArgumentException("Nomor referensi pembayaran minimal 4 karakter."))
      val bIdx = batches.indexOfFirst { it.id == batchId && it.tenantId == context.tenantId }
      if (bIdx < 0) return Result.failure(IllegalArgumentException("Payment batch tidak ditemukan."))
      val targetTx = batches[bIdx].transactions.firstOrNull { it.id == transactionId }
        ?: return Result.failure(IllegalArgumentException("Transaksi pembayaran tidak ditemukan."))
      if (targetTx.status == PaymentBatchStatus.PAID) {
        return Result.failure(IllegalStateException("Konfirmasi ganda ditolak: transaksi sudah berstatus Dibayar."))
      }
      val updatedTxs = batches[bIdx].transactions.map { if (it.id == transactionId) it.copy(status = PaymentBatchStatus.PAID, paymentReference = reference.trim(), failureReason = null) else it }
      val allPaid = updatedTxs.all { it.status == PaymentBatchStatus.PAID }
      val updated = batches[bIdx].copy(transactions = updatedTxs, status = if (allPaid) PaymentBatchStatus.PAID else PaymentBatchStatus.PARTIALLY_PAID)
      batches[bIdx] = updated
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, "PAYMENT_CONFIRMED_MANUAL", reference.trim(), "Konfirmasi manual (tanpa transfer bank otomatis)"))
      Result.success(updated)
    }

  override suspend fun retryFailedPayment(context: PayrollContext, batchId: String, transactionId: String): Result<PaymentBatch> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.PAYMENT_MANAGE) && !context.hasPermission(PayrollPermissions.PAYMENT_CONFIRM)) return Result.failure(SecurityException("Izin pembayaran diperlukan."))
      val bIdx = batches.indexOfFirst { it.id == batchId && it.tenantId == context.tenantId }
      if (bIdx < 0) return Result.failure(IllegalArgumentException("Payment batch tidak ditemukan."))
      val updatedTxs = batches[bIdx].transactions.map { if (it.id == transactionId && it.status == PaymentBatchStatus.FAILED) it.copy(status = PaymentBatchStatus.READY_FOR_PAYMENT, failureReason = null) else it }
      val updated = batches[bIdx].copy(transactions = updatedTxs)
      batches[bIdx] = updated
      Result.success(updated)
    }

  override suspend fun getThrRecords(context: PayrollContext): Result<List<ThrRecord>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.SALARY_VIEW)) return Result.failure(SecurityException("Izin payroll.view_salary diperlukan."))
      Result.success(thrRecords.filter { it.tenantId == context.tenantId })
    }

  override suspend fun getReimbursements(context: PayrollContext): Result<List<ReimbursementClaim>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.REIMBURSEMENT_VIEW)) return Result.failure(SecurityException("Izin payroll.reimbursement.view diperlukan."))
      Result.success(reimbursements.filter { it.tenantId == context.tenantId })
    }

  override suspend fun decideReimbursement(context: PayrollContext, claimId: String, approve: Boolean): Result<ReimbursementClaim> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.REIMBURSEMENT_APPROVE)) return Result.failure(SecurityException("Izin payroll.reimbursement.approve diperlukan."))
      val idx = reimbursements.indexOfFirst { it.id == claimId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Klaim tidak ditemukan."))
      if (approve && reimbursements[idx].isDuplicateFlagged) return Result.failure(IllegalStateException("Klaim terindikasi duplikat tidak boleh disetujui otomatis."))
      val updated = reimbursements[idx].copy(approvalStatus = if (approve) "APPROVED" else "REJECTED")
      reimbursements[idx] = updated
      Result.success(updated)
    }

  override suspend fun getCorrections(context: PayrollContext): Result<List<PayrollCorrectionRequest>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.AUDIT_VIEW)) return Result.failure(SecurityException("Izin payroll.audit.view diperlukan."))
      Result.success(corrections.filter { it.tenantId == context.tenantId })
    }

  override suspend fun submitCorrection(context: PayrollContext, runId: String, employeeId: String, fieldLabel: String, correctedValue: BigDecimal, reason: String): Result<PayrollCorrectionRequest> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.CORRECTION_SUBMIT)) return Result.failure(SecurityException("Izin payroll.correction.submit diperlukan."))
      if (reason.trim().length < 5) return Result.failure(IllegalArgumentException("Alasan koreksi wajib diisi minimal 5 karakter."))
      val emp = profiles.firstOrNull { it.employeeId == employeeId && it.tenantId == context.tenantId } ?: return Result.failure(IllegalArgumentException("Karyawan tidak ditemukan."))
      val req = PayrollCorrectionRequest("cor-${System.currentTimeMillis()}", context.tenantId, runId, employeeId, emp.employeeName, fieldLabel, emp.variableAllowances, correctedValue, reason.trim(), context.actorName, "PENDING_APPROVAL", "Baru saja")
      corrections.add(0, req)
      auditEntries.add(0, PayrollAuditEntry("aud-${System.currentTimeMillis()}", context.tenantId, "Baru saja", context.actorName, context.persona.label, "CORRECTION_SUBMITTED", emp.employeeName, "$fieldLabel → ${PayrollCalculationEngine.formatRupiah(correctedValue)}"))
      Result.success(req)
    }

  override suspend fun decideCorrection(context: PayrollContext, correctionId: String, approve: Boolean): Result<PayrollCorrectionRequest> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.CORRECTION_APPROVE)) return Result.failure(SecurityException("Izin payroll.correction.approve diperlukan."))
      val idx = corrections.indexOfFirst { it.id == correctionId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Koreksi tidak ditemukan."))
      val existing = corrections[idx]
      if (existing.status != "PENDING_APPROVAL") return Result.failure(IllegalStateException("Koreksi sudah diputuskan sebelumnya."))
      if (approve && existing.requesterName == context.actorName) return Result.failure(SecurityException("Self-approval dilarang: pengaju koreksi tidak boleh menyetujui koreksinya sendiri."))
      val updated = existing.copy(status = if (approve) "APPROVED" else "REJECTED")
      corrections[idx] = updated
      Result.success(updated)
    }

  override suspend fun getPayslips(context: PayrollContext, employeeOnly: Boolean): Result<List<PayslipDetail>> =
    mutex.withLock {
      val canAll = context.hasPermission(PayrollPermissions.PAYSLIP_VIEW_ALL) && !employeeOnly
      if (!canAll && !context.hasPermission(PayrollPermissions.PAYSLIP_VIEW_OWN)) return Result.failure(SecurityException("Izin melihat payslip diperlukan."))
      val activeRun = runs.firstOrNull { it.tenantId == context.tenantId } ?: return Result.success(emptyList())
      val filtered = activeRun.employeeResults.filter { canAll || it.employeeId == context.actorEmployeeId }
      Result.success(
        filtered.map { er ->
          PayslipDetail(
            id = "ps-${activeRun.id}-${er.employeeId}",
            tenantId = context.tenantId,
            employeeId = er.employeeId,
            employeeName = er.employeeName,
            periodLabel = activeRun.periodName,
            paymentDateIso = "2026-12-25",
            paymentStatus = activeRun.status.label,
            privateStoragePath = "payslips-private/${context.tenantId}/${er.employeeId}/2026-12.pdf",
            grossEarnings = er.grossEarnings,
            totalDeductions = er.totalDeductions,
            netSalary = er.netSalary,
            lines = er.lines,
            taxRuleNote = er.pph21BreakdownNote,
          )
        }
      )
    }

  override suspend fun getAccountingJournal(context: PayrollContext): Result<List<PayrollAccountingLine>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.ACCOUNTING_VIEW)) return Result.failure(SecurityException("Akses jurnal akuntansi dibatasi (memerlukan payroll.accounting.view)."))
      val run = runs.firstOrNull { it.tenantId == context.tenantId } ?: return Result.success(emptyList())
      Result.success(
        listOf(
          PayrollAccountingLine("CC-PROD", "Produk & Desain", "Jakarta HQ", "6101", "Beban Gaji & Tunjangan Bruto", run.totalGross, BigDecimal.ZERO),
          PayrollAccountingLine("CC-CORP", "All Departments", "Semua Cabang", "6105", "Beban Iuran BPJS Perusahaan", run.totalBpjsEmployer, BigDecimal.ZERO),
          PayrollAccountingLine("CC-CORP", "All Departments", "Semua Cabang", "2101", "Hutang Pajak PPh 21", BigDecimal.ZERO, run.totalPph21),
          PayrollAccountingLine("CC-CORP", "All Departments", "Semua Cabang", "2102", "Hutang BPJS (Pekerja + Perusahaan)", BigDecimal.ZERO, run.totalBpjsEmployee.add(run.totalBpjsEmployer)),
          PayrollAccountingLine("CC-CORP", "All Departments", "Semua Cabang", "2109", "Hutang Gaji Bersih (Net Payable)", BigDecimal.ZERO, run.totalNet),
        )
      )
    }

  override suspend fun getReports(context: PayrollContext): Result<List<PayrollReportDefinition>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.REPORT_VIEW)) return Result.failure(SecurityException("Izin payroll.report.view diperlukan."))
      Result.success(
        listOf(
          PayrollReportDefinition("rp-1", "Payroll Register", "Payroll", "Rincian komponen seluruh karyawan per periode."),
          PayrollReportDefinition("rp-2", "Gross-to-Net Report", "Payroll", "Rekonsiliasi penghasilan bruto hingga gaji bersih."),
          PayrollReportDefinition("rp-3", "Laporan BPJS (Kes & TK)", "Kepatuhan", "Rincian iuran pemberi kerja vs potongan pekerja."),
          PayrollReportDefinition("rp-4", "Laporan PPh 21 (TER & Tahunan)", "Pajak", "Breakdown bruto pajak, TER, dan rekonsiliasi Pasal 17."),
          PayrollReportDefinition("rp-5", "Laporan Lembur (PP 35/2021)", "Operasional", "Jam lembur disetujui dan dasar perhitungan 1/173."),
          PayrollReportDefinition("rp-6", "Laporan THR & Reimbursement", "Kompensasi", "Daftar THR proporsional/penuh & klaim disetujui."),
          PayrollReportDefinition("rp-7", "Rekonsiliasi Pembayaran", "Keuangan", "Status transaksi bank batch, parsial, & retry gagal."),
          PayrollReportDefinition("rp-8", "Variance & Audit Trail", "Audit", "Perubahan antar periode & riwayat maker-checker."),
        )
      )
    }

  override suspend fun getAuditEntries(context: PayrollContext): Result<List<PayrollAuditEntry>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.AUDIT_VIEW)) return Result.failure(SecurityException("Izin payroll.audit.view diperlukan."))
      Result.success(auditEntries.filter { it.tenantId == context.tenantId })
    }

  override suspend fun getRegulatoryEntries(context: PayrollContext): Result<List<PayrollRegulatoryEntry>> =
    mutex.withLock {
      if (!context.hasPermission(PayrollPermissions.REGULATORY_VIEW)) return Result.failure(SecurityException("Izin payroll.regulatory.view diperlukan."))
      Result.success(regulatoryEntries)
    }
}
