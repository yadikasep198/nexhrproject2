package com.example.feature.payroll.core.domain

import java.math.BigDecimal

interface PayrollRepository {
  suspend fun getDashboardSummary(context: PayrollContext): Result<PayrollDashboardSummary>
  suspend fun getPeriods(context: PayrollContext): Result<List<PayrollPeriod>>
  suspend fun createPeriod(
    context: PayrollContext,
    name: String,
    frequency: PayrollFrequency,
    startDateIso: String,
    endDateIso: String,
    cutOffDateIso: String,
    paymentDateIso: String,
    taxMonth: Int,
  ): Result<PayrollPeriod>
  suspend fun closePeriod(context: PayrollContext, periodId: String): Result<PayrollPeriod>

  suspend fun getProfiles(context: PayrollContext): Result<List<EmployeePayrollProfile>>
  suspend fun getComponents(context: PayrollContext): Result<List<SalaryComponentDef>>
  suspend fun toggleComponentActive(context: PayrollContext, componentId: String): Result<SalaryComponentDef>
  suspend fun createComponent(
    context: PayrollContext,
    code: String,
    name: String,
    category: ComponentCategory,
    formulaType: SafeFormulaType,
    amount: BigDecimal,
    isTaxable: Boolean,
    bpjsKesBase: Boolean,
    bpjsTkBase: Boolean,
  ): Result<SalaryComponentDef>

  suspend fun getRuns(context: PayrollContext): Result<List<PayrollRunRecord>>
  suspend fun runCalculation(context: PayrollContext, periodId: String): Result<PayrollRunRecord>
  suspend fun submitRunForApproval(context: PayrollContext, runId: String): Result<PayrollRunRecord>
  suspend fun decideRunApproval(
    context: PayrollContext,
    runId: String,
    approve: Boolean,
    rejectionReason: String,
  ): Result<PayrollRunRecord>

  suspend fun getPaymentBatches(context: PayrollContext): Result<List<PaymentBatch>>
  suspend fun confirmManualPayment(
    context: PayrollContext,
    batchId: String,
    transactionId: String,
    reference: String,
  ): Result<PaymentBatch>
  suspend fun retryFailedPayment(
    context: PayrollContext,
    batchId: String,
    transactionId: String,
  ): Result<PaymentBatch>

  suspend fun getThrRecords(context: PayrollContext): Result<List<ThrRecord>>
  suspend fun getReimbursements(context: PayrollContext): Result<List<ReimbursementClaim>>
  suspend fun decideReimbursement(
    context: PayrollContext,
    claimId: String,
    approve: Boolean,
  ): Result<ReimbursementClaim>

  suspend fun getCorrections(context: PayrollContext): Result<List<PayrollCorrectionRequest>>
  suspend fun submitCorrection(
    context: PayrollContext,
    runId: String,
    employeeId: String,
    fieldLabel: String,
    correctedValue: BigDecimal,
    reason: String,
  ): Result<PayrollCorrectionRequest>
  suspend fun decideCorrection(
    context: PayrollContext,
    correctionId: String,
    approve: Boolean,
  ): Result<PayrollCorrectionRequest>

  suspend fun getPayslips(context: PayrollContext, employeeOnly: Boolean): Result<List<PayslipDetail>>
  suspend fun getAccountingJournal(context: PayrollContext): Result<List<PayrollAccountingLine>>
  suspend fun getReports(context: PayrollContext): Result<List<PayrollReportDefinition>>
  suspend fun getAuditEntries(context: PayrollContext): Result<List<PayrollAuditEntry>>
  suspend fun getRegulatoryEntries(context: PayrollContext): Result<List<PayrollRegulatoryEntry>>
}
