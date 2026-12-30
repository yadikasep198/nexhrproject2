package com.example.feature.payroll.core.domain

import java.math.BigDecimal

enum class PayrollStatus(val label: String) {
  DRAFT("Draft"),
  CALCULATING("Calculating"),
  VALIDATION_REQUIRED("Validation Required"),
  PENDING_APPROVAL("Pending Approval"),
  APPROVED("Approved"),
  PROCESSING_PAYMENT("Processing Payment"),
  PARTIALLY_PAID("Partially Paid"),
  PAID("Paid"),
  REJECTED("Rejected"),
  LOCKED("Locked"),
}

enum class PayrollFrequency(val label: String) {
  MONTHLY("Bulanan"),
  WEEKLY("Mingguan"),
  BIWEEKLY("Dua Mingguan"),
  CUSTOM("Kustom"),
}

enum class PaymentBatchStatus(val label: String) {
  NOT_PREPARED("Not Prepared"),
  PREPARED("Prepared"),
  PENDING_APPROVAL("Pending Approval"),
  READY_FOR_PAYMENT("Ready for Payment"),
  PROCESSING("Processing"),
  PARTIALLY_PAID("Partially Paid"),
  PAID("Paid"),
  FAILED("Failed"),
  CANCELLED("Cancelled"),
}

enum class ComponentCategory(val label: String) {
  EARNING("Penghasilan"),
  DEDUCTION("Potongan"),
}

enum class SafeFormulaType(val label: String) {
  FIXED("Nominal Tetap"),
  PERCENT_OF_BASIC("% Gaji Pokok"),
  PERCENT_OF_GROSS("% Penghasilan Bruto"),
  DAILY_RATE("Tarif Harian"),
  HOURLY_OVERTIME("Lembur PP 35/2021 (1/173)"),
}

enum class PtkpStatus(val code: String, val annualExemptionIdr: BigDecimal, val terCategory: TerCategory) {
  TK0("TK/0", BigDecimal("54000000"), TerCategory.A),
  TK1("TK/1", BigDecimal("58500000"), TerCategory.A),
  K0("K/0", BigDecimal("58500000"), TerCategory.A),
  TK2("TK/2", BigDecimal("63000000"), TerCategory.B),
  TK3("TK/3", BigDecimal("67500000"), TerCategory.B),
  K1("K/1", BigDecimal("63000000"), TerCategory.B),
  K2("K/2", BigDecimal("67500000"), TerCategory.B),
  K3("K/3", BigDecimal("72000000"), TerCategory.C),
}

enum class TerCategory(val label: String) {
  A("TER A"),
  B("TER B"),
  C("TER C"),
}

enum class TaxMethod(val label: String) {
  GROSS("Gross"),
  GROSS_UP("Gross Up"),
  NET("Net"),
}

enum class OvertimeDayCategory(val label: String) {
  WORKDAY("Hari Kerja"),
  REST_DAY_5_DAYS("Hari Istirahat/Libur (5 Hari)"),
  REST_DAY_6_DAYS("Hari Istirahat/Libur (6 Hari)"),
  PUBLIC_HOLIDAY("Libur Nasional (5 Hari)"),
}

enum class ExceptionSeverity(val label: String) {
  INFO("Info"),
  WARNING("Peringatan"),
  CRITICAL("Kritis"),
}

enum class ExceptionType(val label: String) {
  ATTENDANCE_INCOMPLETE("Absensi Belum Lengkap"),
  OVERTIME_UNAPPROVED("Lembur Belum Disetujui"),
  COMPONENT_MISSING("Komponen Gaji Kurang"),
  BANK_UNVERIFIED("Rekening Belum Diverifikasi"),
  TAX_INCOMPLETE("Data Pajak Belum Lengkap"),
  BPJS_INCOMPLETE("Profil BPJS Belum Lengkap"),
  HIGH_VARIANCE("Variance Payroll Tinggi"),
  CALCULATION_ERROR("Error Kalkulasi"),
  APPROVAL_PENDING("Menunggu Persetujuan"),
  PAYMENT_FAILED("Pembayaran Gagal"),
  DUPLICATE_INPUT("Input Duplikat"),
}

data class PayrollPeriod(
  val id: String,
  val tenantId: String,
  val companyId: String,
  val branchId: String?,
  val branchLabel: String,
  val name: String,
  val frequency: PayrollFrequency,
  val startDateIso: String,
  val endDateIso: String,
  val cutOffDateIso: String,
  val paymentDateIso: String,
  val taxMonth: Int, // 1..12 (12 triggers annual reconciliation)
  val status: PayrollStatus,
  val isLocked: Boolean,
  val updatedAtLabel: String,
)

data class SalaryComponentDef(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val category: ComponentCategory,
  val formulaType: SafeFormulaType,
  val defaultValue: BigDecimal, // IDR for FIXED/DAILY_RATE, percentage (e.g. 10 = 10%) for PERCENT_*
  val isTaxable: Boolean,
  val includedInBpjsKesBase: Boolean,
  val includedInBpjsTkBase: Boolean,
  val isFixed: Boolean,
  val isRecurring: Boolean,
  val effectiveDateIso: String,
  val employeeGroup: String,
  val requiresApproval: Boolean,
  val isActive: Boolean,
)

data class SalaryChangeHistoryEntry(
  val id: String,
  val effectiveDateIso: String,
  val fieldLabel: String,
  val previousValue: String,
  val newValue: String,
  val reason: String,
  val requesterName: String,
  val approverName: String,
)

data class EmployeePayrollProfile(
  val id: String,
  val tenantId: String,
  val branchId: String,
  val departmentId: String,
  val employeeId: String,
  val employeeCode: String,
  val employeeName: String,
  val departmentName: String,
  val branchName: String,
  val salaryGrade: String,
  val salaryStructureName: String,
  val salaryType: String, // "Monthly", "Daily"
  val basicSalary: BigDecimal,
  val fixedAllowance: BigDecimal,
  val variableAllowances: BigDecimal,
  val effectiveDateIso: String,
  val paymentFrequency: PayrollFrequency,
  val payrollGroup: String,
  val isPermanentEmployee: Boolean,
  val monthsOfService: Int,
  val isActive: Boolean,
  // Tax
  val rawNpwp: String?,
  val ptkpStatus: PtkpStatus,
  val taxMethod: TaxMethod,
  val taxVerified: Boolean,
  // BPJS
  val bpjsKesEnrolled: Boolean,
  val bpjsTkJhtEnrolled: Boolean,
  val bpjsTkJpEnrolled: Boolean,
  val bpjsTkJkkRatePercent: BigDecimal, // e.g., 0.24
  val bpjsTkJkmEnrolled: Boolean,
  val bpjsVerified: Boolean,
  // Payment
  val bankName: String,
  val rawAccountNumber: String?,
  val accountHolderName: String,
  val bankVerified: Boolean,
  val loanInstallment: BigDecimal = BigDecimal.ZERO,
  val salaryAdvance: BigDecimal = BigDecimal.ZERO,
  val changeHistory: List<SalaryChangeHistoryEntry> = emptyList(),
)

data class AttendanceSnapshotInput(
  val employeeId: String,
  val periodId: String,
  val workingDaysScheduled: Int,
  val presentDays: Int,
  val unpaidLeaveDays: Int,
  val lateMinutesTotal: Int,
  val missingPunchCount: Int,
  val isDuplicateDetected: Boolean = false,
)

data class OvertimeInput(
  val id: String,
  val employeeId: String,
  val dateIso: String,
  val dayCategory: OvertimeDayCategory,
  val hours: BigDecimal,
  val isApproved: Boolean,
)

data class ReimbursementClaim(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val category: String,
  val description: String,
  val amount: BigDecimal,
  val receiptPathPrivate: String?,
  val submittedDateIso: String,
  val approvalStatus: String, // PENDING, APPROVED, REJECTED
  val paymentStatus: String, // UNPAID, INCLUDED_IN_PAYROLL, PAID
  val isDuplicateFlagged: Boolean = false,
)

data class ThrRecord(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val periodLabel: String,
  val monthsOfService: Int,
  val monthlyWageBasis: BigDecimal,
  val thrAmount: BigDecimal,
  val formulaExplanation: String,
  val isEligible: Boolean,
  val status: String, // DRAFT, PENDING_APPROVAL, APPROVED, PAID
)

data class BpjsRuleVersion(
  val version: String,
  val effectiveDateIso: String,
  val endDateIso: String?,
  val sourceRegulation: String,
  val kesEmployerPercent: BigDecimal,
  val kesEmployeePercent: BigDecimal,
  val kesSalaryCap: BigDecimal,
  val jhtEmployerPercent: BigDecimal,
  val jhtEmployeePercent: BigDecimal,
  val jpEmployerPercent: BigDecimal,
  val jpEmployeePercent: BigDecimal,
  val jpSalaryCap: BigDecimal,
  val jkmEmployerPercent: BigDecimal,
  val jkpInfoCap: BigDecimal,
  val isVerifiedForProduction: Boolean,
)

data class PayrollLineItem(
  val code: String,
  val label: String,
  val category: ComponentCategory,
  val amount: BigDecimal,
  val isTaxable: Boolean,
  val explanation: String,
  val isEmployerContributionOnly: Boolean = false,
)

data class PayrollCalculationBreakdown(
  val employeeId: String,
  val employeeName: String,
  val employeeCode: String,
  val branchId: String,
  val departmentName: String,
  val grossEarnings: BigDecimal,
  val totalDeductions: BigDecimal,
  val netSalary: BigDecimal,
  val overtimePay: BigDecimal,
  val bpjsEmployeeTotal: BigDecimal,
  val bpjsEmployerTotal: BigDecimal,
  val pph21Amount: BigDecimal,
  val pph21RuleLabel: String,
  val pph21BreakdownNote: String,
  val reimbursementTotal: BigDecimal,
  val lines: List<PayrollLineItem>,
  val previousNetSalary: BigDecimal? = null,
) {
  val varianceAmount: BigDecimal?
    get() = previousNetSalary?.let { netSalary.subtract(it) }
}

data class PayrollExceptionItem(
  val id: String,
  val runId: String,
  val employeeId: String?,
  val employeeName: String,
  val type: ExceptionType,
  val severity: ExceptionSeverity,
  val message: String,
  val isResolved: Boolean = false,
)

data class PayrollRunRecord(
  val id: String,
  val tenantId: String,
  val periodId: String,
  val periodName: String,
  val runCode: String,
  val idempotencyKey: String,
  val calculationVersion: String,
  val formulaVersion: String,
  val bpjsRuleVersion: String,
  val taxRuleVersion: String,
  val status: PayrollStatus,
  val makerEmployeeId: String,
  val makerName: String,
  val checkerEmployeeId: String? = null,
  val checkerName: String? = null,
  val approvedAtLabel: String? = null,
  val rejectionReason: String? = null,
  val totalGross: BigDecimal,
  val totalDeductions: BigDecimal,
  val totalNet: BigDecimal,
  val totalBpjsEmployer: BigDecimal,
  val totalBpjsEmployee: BigDecimal,
  val totalPph21: BigDecimal,
  val totalOvertime: BigDecimal,
  val totalReimbursement: BigDecimal,
  val employeeResults: List<PayrollCalculationBreakdown>,
  val exceptions: List<PayrollExceptionItem>,
  val calculatedAtLabel: String,
  val inputSnapshotHash: String,
)

data class PaymentTransaction(
  val id: String,
  val batchId: String,
  val employeeId: String,
  val employeeName: String,
  val bankName: String,
  val maskedAccount: String,
  val amount: BigDecimal,
  val status: PaymentBatchStatus,
  val paymentReference: String?,
  val failureReason: String? = null,
)

data class PaymentBatch(
  val id: String,
  val tenantId: String,
  val runId: String,
  val batchCode: String,
  val paymentDateIso: String,
  val paymentMethod: String, // "Bank Transfer (Manual Confirmation / File Export)"
  val totalAmount: BigDecimal,
  val status: PaymentBatchStatus,
  val transactions: List<PaymentTransaction>,
  val note: String,
)

data class PayrollCorrectionRequest(
  val id: String,
  val tenantId: String,
  val runId: String,
  val employeeId: String,
  val employeeName: String,
  val fieldLabel: String,
  val previousValue: BigDecimal,
  val correctedValue: BigDecimal,
  val reason: String,
  val requesterName: String,
  val status: String, // PENDING_APPROVAL, APPROVED, REJECTED
  val createdAtLabel: String,
)

data class PayrollAuditEntry(
  val id: String,
  val tenantId: String,
  val timestampLabel: String,
  val actorName: String,
  val roleLabel: String,
  val action: String,
  val targetObject: String,
  val detail: String,
)

data class PayrollAccountingLine(
  val costCenter: String,
  val departmentName: String,
  val branchName: String,
  val accountCode: String,
  val accountName: String,
  val debit: BigDecimal,
  val credit: BigDecimal,
)

data class PayrollReportDefinition(
  val id: String,
  val title: String,
  val category: String,
  val description: String,
  val requiresExportPermission: Boolean = true,
)

data class PayrollRegulatoryEntry(
  val id: String,
  val code: String,
  val title: String,
  val category: String,
  val version: String,
  val effectiveDateIso: String,
  val verifiedDateIso: String?,
  val sourceName: String,
  val isVerifiedForProduction: Boolean,
  val notes: String,
)

data class PayrollDashboardSummary(
  val activePeriodName: String,
  val activeRunStatus: PayrollStatus,
  val employeeCount: Int,
  val totalGross: BigDecimal,
  val totalDeductions: BigDecimal,
  val totalNet: BigDecimal,
  val pendingApprovalCount: Int,
  val approvedCount: Int,
  val paidCount: Int,
  val exceptionCount: Int,
  val isPreviewData: Boolean = true,
)

data class PayslipDetail(
  val id: String,
  val tenantId: String,
  val employeeId: String,
  val employeeName: String,
  val periodLabel: String,
  val paymentDateIso: String,
  val paymentStatus: String,
  val privateStoragePath: String,
  val grossEarnings: BigDecimal,
  val totalDeductions: BigDecimal,
  val netSalary: BigDecimal,
  val lines: List<PayrollLineItem>,
  val taxRuleNote: String,
)
