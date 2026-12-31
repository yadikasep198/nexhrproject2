package com.example.feature.payroll.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.payroll.core.domain.ComponentCategory
import com.example.feature.payroll.core.domain.EmployeePayrollProfile
import com.example.feature.payroll.core.domain.PaymentBatch
import com.example.feature.payroll.core.domain.PayrollAccountingLine
import com.example.feature.payroll.core.domain.PayrollAuditEntry
import com.example.feature.payroll.core.domain.PayrollCalculationBreakdown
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
import com.example.feature.payroll.core.domain.ReimbursementClaim
import com.example.feature.payroll.core.domain.SafeFormulaType
import com.example.feature.payroll.core.domain.SalaryComponentDef
import com.example.feature.payroll.core.domain.ThrRecord
import java.math.BigDecimal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class PayrollUiState(
  val isLoading: Boolean = false,
  val context: PayrollContext =
    PayrollContext(
      tenantId = "",
      companyId = "",
      companyName = "",
      actorEmployeeId = "",
      actorName = "",
      activeRole = NexRole.EMPLOYEE,
      persona = PayrollPersona.PAYROLL_ADMIN,
      scopedBranchIds = emptySet(),
      permissions = emptySet(),
      isCompanyWideScope = false,
    ),
  val summary: PayrollDashboardSummary? = null,
  val periods: List<PayrollPeriod> = emptyList(),
  val runs: List<PayrollRunRecord> = emptyList(),
  val selectedEmployeeBreakdown: PayrollCalculationBreakdown? = null,
  val paymentBatches: List<PaymentBatch> = emptyList(),
  val components: List<SalaryComponentDef> = emptyList(),
  val profiles: List<EmployeePayrollProfile> = emptyList(),
  val thrRecords: List<ThrRecord> = emptyList(),
  val reimbursements: List<ReimbursementClaim> = emptyList(),
  val corrections: List<PayrollCorrectionRequest> = emptyList(),
  val accountingLines: List<PayrollAccountingLine> = emptyList(),
  val reports: List<PayrollReportDefinition> = emptyList(),
  val auditEntries: List<PayrollAuditEntry> = emptyList(),
  val regulatoryEntries: List<PayrollRegulatoryEntry> = emptyList(),
  val feedbackMessage: String? = null,
  val loadErrors: List<String> = emptyList(),
)

class PayrollViewModel(
  private val repository: PayrollRepository,
  initialContext: PayrollContext,
  private val allowPersonaSimulation: Boolean = false,
) : ViewModel() {

  private val _uiState = MutableStateFlow(PayrollUiState(context = initialContext))
  val uiState: StateFlow<PayrollUiState> = _uiState.asStateFlow()
  private var refreshJob: Job? = null

  init {
    refreshAll()
  }

  fun applyPersona(persona: PayrollPersona) {
    if (!allowPersonaSimulation) return
    val newCtx =
      when (persona) {
        PayrollPersona.PAYROLL_ADMIN ->
          _uiState.value.context.copy(
            activeRole = NexRole.PAYROLL_ADMIN,
            persona = PayrollPersona.PAYROLL_ADMIN,
            actorEmployeeId = "emp-payroll-maya",
            actorName = "Maya Wijaya",
            permissions = PayrollPermissions.defaultPayrollAdminPermissions,
          )
        PayrollPersona.FINANCE_MANAGER ->
          _uiState.value.context.copy(
            activeRole = NexRole.FINANCE,
            persona = PayrollPersona.FINANCE_MANAGER,
            actorEmployeeId = "emp-fin-hendra",
            actorName = "Hendra Pratama",
            permissions = PayrollPermissions.defaultFinanceManagerPermissions,
          )
        PayrollPersona.PAYROLL_APPROVER ->
          _uiState.value.context.copy(
            activeRole = NexRole.FINANCE,
            persona = PayrollPersona.PAYROLL_APPROVER,
            actorEmployeeId = "emp-apr-ratna",
            actorName = "Ratna Dewanti",
            permissions = PayrollPermissions.defaultPayrollApproverPermissions,
          )
      }
    _uiState.update { it.copy(context = newCtx, selectedEmployeeBreakdown = null) }
    refreshAll()
  }

  fun syncFromRole(role: NexRole) {
    when (role) {
      NexRole.PAYROLL_ADMIN -> if (_uiState.value.context.persona != PayrollPersona.PAYROLL_ADMIN) applyPersona(PayrollPersona.PAYROLL_ADMIN)
      NexRole.FINANCE -> if (_uiState.value.context.persona == PayrollPersona.PAYROLL_ADMIN) applyPersona(PayrollPersona.FINANCE_MANAGER)
      else -> Unit
    }
  }

  private suspend fun <T> loadSafely(block: suspend () -> Result<T>): Result<T> =
    try {
      block()
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (error: Exception) {
      Result.failure(error)
    }

  fun refreshAll() {
    val ctx = _uiState.value.context
    refreshJob?.cancel()
    refreshJob = viewModelScope.launch {
      if (ctx.tenantId.isBlank()) {
        _uiState.update {
          it.copy(
            isLoading = false,
            summary = null,
            periods = emptyList(),
            runs = emptyList(),
            paymentBatches = emptyList(),
            components = emptyList(),
            profiles = emptyList(),
            thrRecords = emptyList(),
            reimbursements = emptyList(),
            corrections = emptyList(),
            accountingLines = emptyList(),
            reports = emptyList(),
            auditEntries = emptyList(),
            regulatoryEntries = emptyList(),
            selectedEmployeeBreakdown = null,
            loadErrors = listOf("Tenant Payroll belum tersedia. Data tidak dimuat."),
          )
        }
        return@launch
      }

      _uiState.update { it.copy(isLoading = true, loadErrors = emptyList()) }

      data class RefreshResults(
        val summary: Result<PayrollDashboardSummary>,
        val periods: Result<List<PayrollPeriod>>,
        val runs: Result<List<PayrollRunRecord>>,
        val batches: Result<List<PaymentBatch>>,
        val components: Result<List<SalaryComponentDef>>,
        val profiles: Result<List<EmployeePayrollProfile>>,
        val thrs: Result<List<ThrRecord>>,
        val reimbursements: Result<List<ReimbursementClaim>>,
        val corrections: Result<List<PayrollCorrectionRequest>>,
        val accounting: Result<List<PayrollAccountingLine>>,
        val reports: Result<List<PayrollReportDefinition>>,
        val audit: Result<List<PayrollAuditEntry>>,
        val regulatory: Result<List<PayrollRegulatoryEntry>>,
      )

      val results = coroutineScope {
        val summary = async { loadSafely { repository.getDashboardSummary(ctx) } }
        val periods = async { loadSafely { repository.getPeriods(ctx) } }
        val runs = async { loadSafely { repository.getRuns(ctx) } }
        val batches = async { loadSafely { repository.getPaymentBatches(ctx) } }
        val components = async { loadSafely { repository.getComponents(ctx) } }
        val profiles = async { loadSafely { repository.getProfiles(ctx) } }
        val thrs = async { loadSafely { repository.getThrRecords(ctx) } }
        val reimbursements = async { loadSafely { repository.getReimbursements(ctx) } }
        val corrections = async { loadSafely { repository.getCorrections(ctx) } }
        val accounting = async { loadSafely { repository.getAccountingJournal(ctx) } }
        val reports = async { loadSafely { repository.getReports(ctx) } }
        val audit = async { loadSafely { repository.getAuditEntries(ctx) } }
        val regulatory = async { loadSafely { repository.getRegulatoryEntries(ctx) } }
        RefreshResults(
          summary = summary.await(),
          periods = periods.await(),
          runs = runs.await(),
          batches = batches.await(),
          components = components.await(),
          profiles = profiles.await(),
          thrs = thrs.await(),
          reimbursements = reimbursements.await(),
          corrections = corrections.await(),
          accounting = accounting.await(),
          reports = reports.await(),
          audit = audit.await(),
          regulatory = regulatory.await(),
        )
      }
      val summaryResult = results.summary
      val periodsResult = results.periods
      val runsResult = results.runs
      val batchesResult = results.batches
      val componentsResult = results.components
      val profilesResult = results.profiles
      val thrsResult = results.thrs
      val reimbursementsResult = results.reimbursements
      val correctionsResult = results.corrections
      val accountingResult = results.accounting
      val reportsResult = results.reports
      val auditResult = results.audit
      val regulatoryResult = results.regulatory

      val failures = listOf(
        "Ringkasan payroll" to summaryResult,
        "Periode payroll" to periodsResult,
        "Payroll run" to runsResult,
        "Pembayaran" to batchesResult,
        "Komponen gaji" to componentsResult,
        "Profil gaji" to profilesResult,
        "THR" to thrsResult,
        "Reimbursement" to reimbursementsResult,
        "Koreksi payroll" to correctionsResult,
        "Jurnal akuntansi" to accountingResult,
        "Laporan" to reportsResult,
        "Audit payroll" to auditResult,
        "Regulasi payroll" to regulatoryResult,
      ).mapNotNull { (label, result) ->
        result.exceptionOrNull()?.let { error ->
          "$label: ${error.message?.take(180)?.ifBlank { "gagal dimuat" } ?: "gagal dimuat"}"
        }
      }

      // Never allow a slow response for an old tenant/context to overwrite newer state.
      if (_uiState.value.context != ctx) return@launch

      _uiState.update {
        it.copy(
          isLoading = false,
          summary = summaryResult.getOrNull(),
          periods = periodsResult.getOrDefault(emptyList()),
          runs = runsResult.getOrDefault(emptyList()),
          paymentBatches = batchesResult.getOrDefault(emptyList()),
          components = componentsResult.getOrDefault(emptyList()),
          profiles = profilesResult.getOrDefault(emptyList()),
          thrRecords = thrsResult.getOrDefault(emptyList()),
          reimbursements = reimbursementsResult.getOrDefault(emptyList()),
          corrections = correctionsResult.getOrDefault(emptyList()),
          accountingLines = accountingResult.getOrDefault(emptyList()),
          reports = reportsResult.getOrDefault(emptyList()),
          auditEntries = auditResult.getOrDefault(emptyList()),
          regulatoryEntries = regulatoryResult.getOrDefault(emptyList()),
          loadErrors = failures,
        )
      }
    }
  }

  fun selectEmployeeBreakdown(breakdown: PayrollCalculationBreakdown?) {
    _uiState.update { it.copy(selectedEmployeeBreakdown = breakdown) }
  }

  fun createPeriod(name: String, frequency: PayrollFrequency, startIso: String, endIso: String, cutOffIso: String, payIso: String, taxMonth: Int, onDone: () -> Unit) {
    viewModelScope.launch {
      repository.createPeriod(_uiState.value.context, name, frequency, startIso, endIso, cutOffIso, payIso, taxMonth)
        .onSuccess {
          refreshAll()
          showFeedback("Periode ${it.name} dibuat (pratinjau lokal).")
          onDone()
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal membuat periode.") }
    }
  }

  fun runCalculation(periodId: String) {
    viewModelScope.launch {
      repository.runCalculation(_uiState.value.context, periodId)
        .onSuccess {
          refreshAll()
          showFeedback("Kalkulasi ${it.runCode} selesai (${it.exceptions.size} exception ditemukan).")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Kalkulasi gagal.") }
    }
  }

  fun submitRunForApproval(runId: String) {
    viewModelScope.launch {
      repository.submitRunForApproval(_uiState.value.context, runId)
        .onSuccess {
          refreshAll()
          showFeedback("Payroll dikirim ke antrean Pending Approval.")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal mengirim approval.") }
    }
  }

  fun decideRunApproval(runId: String, approve: Boolean, reason: String) {
    viewModelScope.launch {
      repository.decideRunApproval(_uiState.value.context, runId, approve, reason)
        .onSuccess {
          refreshAll()
          showFeedback(if (approve) "Payroll disetujui & dikunci (maker-checker)." else "Payroll ditolak dengan catatan.")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Aksi approval ditolak.") }
    }
  }

  fun confirmManualPayment(batchId: String, txId: String, reference: String) {
    viewModelScope.launch {
      repository.confirmManualPayment(_uiState.value.context, batchId, txId, reference)
        .onSuccess {
          refreshAll()
          showFeedback("Referensi pembayaran dicatat manual (bukan live bank transfer).")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal mengonfirmasi pembayaran.") }
    }
  }

  fun retryFailedPayment(batchId: String, txId: String) {
    viewModelScope.launch {
      repository.retryFailedPayment(_uiState.value.context, batchId, txId)
        .onSuccess {
          refreshAll()
          showFeedback("Transaksi dijadwalkan ulang ke Ready for Payment.")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal menjadwalkan retry.") }
    }
  }

  fun toggleComponent(componentId: String) {
    viewModelScope.launch {
      repository.toggleComponentActive(_uiState.value.context, componentId)
        .onSuccess { refreshAll() }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal memperbarui komponen.") }
    }
  }

  fun createComponent(code: String, name: String, category: ComponentCategory, formulaType: SafeFormulaType, amount: BigDecimal, taxable: Boolean, bpjsKes: Boolean, bpjsTk: Boolean, onDone: () -> Unit) {
    viewModelScope.launch {
      repository.createComponent(_uiState.value.context, code, name, category, formulaType, amount, taxable, bpjsKes, bpjsTk)
        .onSuccess {
          refreshAll()
          showFeedback("Komponen ${it.code} ditambahkan (formula engine aman).")
          onDone()
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Komponen tidak valid.") }
    }
  }

  fun decideReimbursement(claimId: String, approve: Boolean) {
    viewModelScope.launch {
      repository.decideReimbursement(_uiState.value.context, claimId, approve)
        .onSuccess {
          refreshAll()
          showFeedback("Klaim ditandai ${it.approvalStatus}.")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal memproses klaim.") }
    }
  }

  fun submitCorrection(runId: String, empId: String, field: String, value: BigDecimal, reason: String, onDone: () -> Unit) {
    viewModelScope.launch {
      repository.submitCorrection(_uiState.value.context, runId, empId, field, value, reason)
        .onSuccess {
          refreshAll()
          showFeedback("Permintaan koreksi dikirim ke approval (audit trail tersimpan).")
          onDone()
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal mengajukan koreksi.") }
    }
  }

  fun decideCorrection(correctionId: String, approve: Boolean) {
    viewModelScope.launch {
      repository.decideCorrection(_uiState.value.context, correctionId, approve)
        .onSuccess {
          refreshAll()
          showFeedback("Koreksi ditandai ${it.status}.")
        }
        .onFailure { showFeedback(it.localizedMessage ?: "Gagal memproses koreksi.") }
    }
  }

  fun showFeedback(msg: String) = _uiState.update { it.copy(feedbackMessage = msg) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }
}
