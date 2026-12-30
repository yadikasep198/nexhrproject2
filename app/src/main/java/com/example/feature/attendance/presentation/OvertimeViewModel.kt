package com.example.feature.attendance.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.data.PreviewOvertimeRepository
import com.example.feature.attendance.data.PreviewShiftRepository
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.OfflineSyncQueueRepository
import com.example.feature.attendance.domain.OvertimePolicy
import com.example.feature.attendance.domain.OvertimeRepository
import com.example.feature.attendance.domain.OvertimeRequest
import com.example.feature.attendance.domain.OvertimeSummary
import com.example.feature.attendance.domain.OvertimeValidationResult
import com.example.feature.attendance.domain.ShiftRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class OvertimeUiState(
  val isLoading: Boolean = false,
  val isSubmitting: Boolean = false,
  val errorMessage: String? = null,
  val policy: OvertimePolicy = OvertimePolicy(),
  val policyConfigured: Boolean = false,
  val requests: List<OvertimeRequest> = emptyList(),
  val summary: OvertimeSummary =
    OvertimeSummary(
      periodLabel = "Desember 2026",
      totalApprovedMinutes = 0,
      totalPendingMinutes = 0,
      pendingCount = 0,
      approvedCount = 0,
      rejectedCount = 0,
    ),
  val showForm: Boolean = false,
  val dateInput: String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()),
  val startTimeInput: String = "18:00",
  val endTimeInput: String = "20:00",
  val crossesMidnight: Boolean = false,
  val reasonInput: String = "",
  val workDoneInput: String = "",
  val attachmentNote: String = "",
  val formError: String? = null,
  val feedbackMessage: String? = null,
  val isPreviewData: Boolean = false,
)

class OvertimeViewModel(
  private val overtimeRepository: OvertimeRepository =
    PreviewOvertimeRepository(InMemoryOfflineSyncQueue()),
  private val shiftRepository: ShiftRepository = PreviewShiftRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(OvertimeUiState())
  val uiState: StateFlow<OvertimeUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val policyResult = overtimeRepository.getPolicy()
      val requestsResult = overtimeRepository.getRequests()
      requestsResult
        .onSuccess { list ->
          _uiState.update { state ->
            state.copy(
              isLoading = false,
              policy = policyResult.getOrDefault(state.policy),
              policyConfigured = policyResult.isSuccess,
              requests = list,
              summary = computeSummary(list),
              errorMessage = policyResult.exceptionOrNull()?.localizedMessage,
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = error.localizedMessage ?: "Gagal memuat data lembur.",
            )
          }
        }
    }
  }

  fun toggleForm(visible: Boolean) = _uiState.update { it.copy(showForm = visible, formError = null) }
  fun onDateChange(value: String) = _uiState.update { it.copy(dateInput = value, formError = null) }
  fun onStartTimeChange(value: String) = _uiState.update { it.copy(startTimeInput = value, formError = null) }
  fun onEndTimeChange(value: String) = _uiState.update { it.copy(endTimeInput = value, formError = null) }
  fun onCrossesMidnightChange(value: Boolean) = _uiState.update { it.copy(crossesMidnight = value, formError = null) }
  fun onReasonChange(value: String) = _uiState.update { it.copy(reasonInput = value, formError = null) }
  fun onWorkDoneChange(value: String) = _uiState.update { it.copy(workDoneInput = value, formError = null) }
  fun onAttachmentNoteChange(value: String) = _uiState.update { it.copy(attachmentNote = value) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }

  fun submit(saveAsDraft: Boolean = false) {
    val state = _uiState.value
    if (state.isSubmitting) return
    if (!state.policyConfigured && !saveAsDraft) {
      _uiState.update {
        it.copy(formError = "Pengajuan belum dapat dikirim. HR tenant harus mengonfigurasi dan memverifikasi kebijakan lembur terlebih dahulu.")
      }
      return
    }

    viewModelScope.launch {
      val parsedDate = AttendanceDate.parseIso(state.dateInput)
      val shiftAssignment =
        parsedDate?.let { shiftRepository.getShiftAssignmentForDate(it).getOrNull() }
      val usedMonthMinutes =
        state.requests
          .filter {
            it.status == ApprovalStatus.APPROVED ||
              it.status == ApprovalStatus.PENDING_APPROVAL ||
              it.status == ApprovalStatus.SUBMITTED
          }
          .sumOf { it.durationMinutes }

      val validation =
        AttendanceTimeCalculator.validateOvertimeRequest(
          date = parsedDate,
          startTimeRaw = state.startTimeInput,
          endTimeRaw = state.endTimeInput,
          crossesMidnight = state.crossesMidnight,
          reason = state.reasonInput,
          workDone = state.workDoneInput,
          policy = state.policy,
          shiftOnDate = shiftAssignment,
          currentMonthApprovedAndPendingMinutes = usedMonthMinutes,
        )

      if (validation is OvertimeValidationResult.Invalid) {
        _uiState.update { it.copy(formError = validation.message) }
        return@launch
      }

      val valid = validation as OvertimeValidationResult.Valid
      _uiState.update { it.copy(isSubmitting = true, formError = null) }

      val newRequest =
        OvertimeRequest(
          id = "",
          tenantId = "",
          employeeId = "",
          date = valid.date,
          startTime = valid.startTime,
          endTime = valid.endTime,
          crossesMidnight = state.crossesMidnight,
          durationMinutes = valid.durationMinutes,
          reason = state.reasonInput.trim(),
          workDone = state.workDoneInput.trim(),
          attachmentName = state.attachmentNote.trim().ifBlank { null },
          status = if (saveAsDraft) ApprovalStatus.DRAFT else ApprovalStatus.PENDING_APPROVAL,
          submittedAtLabel = "Baru saja",
          approverName = "Alur persetujuan tenant",
          isPreviewData = false,
        )

      overtimeRepository
        .submitRequest(newRequest, saveAsDraft = saveAsDraft)
        .onSuccess {
          val updatedList = overtimeRepository.getRequests().getOrDefault(listOf(it) + state.requests)
          _uiState.update { current ->
            current.copy(
              isSubmitting = false,
              showForm = false,
              requests = updatedList,
              summary = computeSummary(updatedList),
              reasonInput = "",
              workDoneInput = "",
              attachmentNote = "",
              crossesMidnight = false,
              feedbackMessage =
                if (saveAsDraft) "Draft lembur berhasil disimpan ke server."
                else "Pengajuan lembur berhasil dikirim ke server untuk persetujuan.",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isSubmitting = false,
              formError = error.localizedMessage ?: "Gagal menyimpan pengajuan lembur.",
            )
          }
        }
    }
  }

  fun cancel(requestId: String) {
    viewModelScope.launch {
      overtimeRepository
        .cancelRequest(requestId)
        .onSuccess {
          val updatedList = overtimeRepository.getRequests().getOrDefault(_uiState.value.requests)
          _uiState.update {
            it.copy(
              requests = updatedList,
              summary = computeSummary(updatedList),
              feedbackMessage = "Pengajuan lembur berhasil dibatalkan di server.",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(feedbackMessage = error.localizedMessage ?: "Pengajuan tidak dapat dibatalkan.")
          }
        }
    }
  }

  private fun computeSummary(list: List<OvertimeRequest>): OvertimeSummary {
    val approved = list.filter { it.status == ApprovalStatus.APPROVED }
    val pending =
      list.filter {
        it.status == ApprovalStatus.PENDING_APPROVAL || it.status == ApprovalStatus.SUBMITTED
      }
    val rejected = list.filter { it.status == ApprovalStatus.REJECTED }
    return OvertimeSummary(
      periodLabel = "Desember 2026",
      totalApprovedMinutes = approved.sumOf { it.durationMinutes },
      totalPendingMinutes = pending.sumOf { it.durationMinutes },
      pendingCount = pending.size,
      approvedCount = approved.size,
      rejectedCount = rejected.size,
    )
  }
}
