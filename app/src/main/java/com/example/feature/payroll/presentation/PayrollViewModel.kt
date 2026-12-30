package com.example.feature.payroll.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.payroll.core.data.PreviewPayrollRepository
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
      tenantId = AttendancePreviewSeed.TENANT_ID,
      companyId = "comp-nusantara-01",
      companyName = "PT Nusantara Digital Grup",
      actorEmployeeId = "emp-payroll-maya",
      actorName = "Maya Wijaya",
      activeRole = NexRole.PAYROLL_ADMIN,
      persona = PayrollPersona.PAYROLL_ADMIN,
      permissions = PayrollPermissions.defaultPayrollAdminPermissions,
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
)

class PayrollViewModel(
  private val repository: PayrollRepository = PreviewPayrollRepository(),
  initialContext: PayrollContext = PayrollUiState().context,
) : ViewModel() {

  private val _uiState = MutableStateFlow(PayrollUiState(context = initialContext))
  val uiState: StateFlow<PayrollUiState> = _uiState.asStateFlow()

  init {
    refreshAll()
  }

  fun applyPersona(persona: PayrollPersona) {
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

  fun refreshAll() {
    val ctx = _uiState.value.context
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true) }
      val summary = repository.getDashboardSummary(ctx).getOrNull()
      val periods = repository.getPeriods(ctx).getOrDefault(emptyList())
      val runs = repository.getRuns(ctx).getOrDefault(emptyList())
      val batches = repository.getPaymentBatches(ctx).getOrDefault(emptyList())
      val components = repository.getComponents(ctx).getOrDefault(emptyList())
      val profiles = repository.getProfiles(ctx).getOrDefault(emptyList())
      val thrs = repository.getThrRecords(ctx).getOrDefault(emptyList())
      val rmbs = repository.getReimbursements(ctx).getOrDefault(emptyList())
      val cors = repository.getCorrections(ctx).getOrDefault(emptyList())
      val acc = repository.getAccountingJournal(ctx).getOrDefault(emptyList())
      val rps = repository.getReports(ctx).getOrDefault(emptyList())
      val aud = repository.getAuditEntries(ctx).getOrDefault(emptyList())
      val regs = repository.getRegulatoryEntries(ctx).getOrDefault(emptyList())
      _uiState.update {
        it.copy(
          isLoading = false,
          summary = summary,
          periods = periods,
          runs = runs,
          paymentBatches = batches,
          components = components,
          profiles = profiles,
          thrRecords = thrs,
          reimbursements = rmbs,
          corrections = cors,
          accountingLines = acc,
          reports = rps,
          auditEntries = aud,
          regulatoryEntries = regs,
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
