package com.example.feature.attendance.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.database.InMemoryOfflineSyncQueue
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.data.PreviewAttendanceCorrectionRepository
import com.example.feature.attendance.data.PreviewAttendanceHistoryRepository
import com.example.feature.attendance.domain.ApprovalStatus
import com.example.feature.attendance.domain.AttendanceCorrection
import com.example.feature.attendance.domain.AttendanceCorrectionRepository
import com.example.feature.attendance.domain.AttendanceCorrectionType
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceHistoryItem
import com.example.feature.attendance.domain.AttendanceHistoryRepository
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.CorrectionValidationResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class AttendanceCorrectionUiState(
  val isLoading: Boolean = false,
  val isSubmitting: Boolean = false,
  val errorMessage: String? = null,
  val corrections: List<AttendanceCorrection> = emptyList(),
  val historyLookup: List<AttendanceHistoryItem> = emptyList(),
  val showForm: Boolean = false,
  val dateInput: String = "2026-12-17",
  val selectedType: AttendanceCorrectionType = AttendanceCorrectionType.FORGOT_CHECK_OUT,
  val recordedTimeInput: String = "--:--",
  val expectedTimeInput: String = "17:35",
  val reasonInput: String = "",
  val attachmentNote: String = "",
  val formError: String? = null,
  val feedbackMessage: String? = null,
  val isPreviewData: Boolean = true,
)

class AttendanceCorrectionViewModel(
  private val correctionRepository: AttendanceCorrectionRepository =
    PreviewAttendanceCorrectionRepository(InMemoryOfflineSyncQueue()),
  private val historyRepository: AttendanceHistoryRepository = PreviewAttendanceHistoryRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(AttendanceCorrectionUiState())
  val uiState: StateFlow<AttendanceCorrectionUiState> = _uiState.asStateFlow()

  init {
    refresh()
  }

  fun refresh() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val correctionsResult = correctionRepository.getCorrections()
      val history =
        historyRepository
          .getHistoryForMonth(
            AttendancePreviewSeed.DEFAULT_TODAY.year,
            AttendancePreviewSeed.DEFAULT_TODAY.month,
          )
          .getOrDefault(emptyList())
      correctionsResult
        .onSuccess { list ->
          val recordedHint = resolveRecordedTimeHint(_uiState.value.dateInput, _uiState.value.selectedType, history)
          _uiState.update {
            it.copy(
              isLoading = false,
              corrections = list,
              historyLookup = history,
              recordedTimeInput = recordedHint,
              errorMessage = null,
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isLoading = false,
              errorMessage = error.localizedMessage ?: "Gagal memuat riwayat koreksi.",
            )
          }
        }
    }
  }

  fun toggleForm(visible: Boolean) = _uiState.update { it.copy(showForm = visible, formError = null) }

  fun onDateChange(value: String) {
    val hint = resolveRecordedTimeHint(value, _uiState.value.selectedType, _uiState.value.historyLookup)
    _uiState.update { it.copy(dateInput = value, recordedTimeInput = hint, formError = null) }
  }

  fun onTypeChange(type: AttendanceCorrectionType) {
    val hint = resolveRecordedTimeHint(_uiState.value.dateInput, type, _uiState.value.historyLookup)
    _uiState.update { it.copy(selectedType = type, recordedTimeInput = hint, formError = null) }
  }

  fun onExpectedTimeChange(value: String) = _uiState.update { it.copy(expectedTimeInput = value, formError = null) }
  fun onReasonChange(value: String) = _uiState.update { it.copy(reasonInput = value, formError = null) }
  fun onAttachmentNoteChange(value: String) = _uiState.update { it.copy(attachmentNote = value) }
  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }

  fun submit(saveAsDraft: Boolean = false) {
    val state = _uiState.value
    if (state.isSubmitting) return

    val parsedDate = AttendanceDate.parseIso(state.dateInput)
    val existingRecord = parsedDate?.let { d -> state.historyLookup.firstOrNull { it.date == d } }
    val validation =
      AttendanceTimeCalculator.validateCorrectionRequest(
        date = parsedDate,
        type = state.selectedType,
        expectedTimeRaw = state.expectedTimeInput,
        reason = state.reasonInput,
        existingRecordStatus = existingRecord?.status,
      )
    if (validation is CorrectionValidationResult.Invalid) {
      _uiState.update { it.copy(formError = validation.message) }
      return
    }
    val valid = validation as CorrectionValidationResult.Valid

    viewModelScope.launch {
      _uiState.update { it.copy(isSubmitting = true, formError = null) }
      val request =
        AttendanceCorrection(
          id = "",
          tenantId = AttendancePreviewSeed.TENANT_ID,
          employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
          targetDate = valid.date,
          type = state.selectedType,
          recordedTimeLabel = state.recordedTimeInput.ifBlank { "--:--" },
          expectedTimeLabel = valid.expectedTimeLabel,
          reason = state.reasonInput.trim(),
          attachmentName = state.attachmentNote.trim().ifBlank { null },
          status = if (saveAsDraft) ApprovalStatus.DRAFT else ApprovalStatus.PENDING_APPROVAL,
          submittedAtLabel = "Baru saja • Pratinjau",
          approverName = "Siti Rahmawati",
          isPreviewData = true,
        )
      correctionRepository
        .submitCorrection(request, saveAsDraft = saveAsDraft)
        .onSuccess {
          val updated = correctionRepository.getCorrections().getOrDefault(listOf(it) + state.corrections)
          _uiState.update { current ->
            current.copy(
              isSubmitting = false,
              showForm = false,
              corrections = updated,
              reasonInput = "",
              attachmentNote = "",
              feedbackMessage =
                if (saveAsDraft) "Draft koreksi disimpan (pratinjau lokal)."
                else "Koreksi diajukan ke antrean persetujuan (pratinjau lokal, data asli tidak diubah langsung).",
            )
          }
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              isSubmitting = false,
              formError = error.localizedMessage ?: "Gagal menyimpan pengajuan koreksi.",
            )
          }
        }
    }
  }

  fun cancel(correctionId: String) {
    viewModelScope.launch {
      correctionRepository
        .cancelCorrection(correctionId)
        .onSuccess {
          val updated = correctionRepository.getCorrections().getOrDefault(_uiState.value.corrections)
          _uiState.update {
            it.copy(
              corrections = updated,
              feedbackMessage = "Pengajuan koreksi dibatalkan (pratinjau lokal).",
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

  private fun resolveRecordedTimeHint(
    dateRaw: String,
    type: AttendanceCorrectionType,
    history: List<AttendanceHistoryItem>,
  ): String {
    val date = AttendanceDate.parseIso(dateRaw) ?: return "--:--"
    val record = history.firstOrNull { it.date == date } ?: return "--:-- (belum tercatat)"
    return when (type) {
      AttendanceCorrectionType.FORGOT_CHECK_IN,
      AttendanceCorrectionType.WRONG_CHECK_IN_TIME -> record.checkIn?.format() ?: "--:--"
      AttendanceCorrectionType.FORGOT_CHECK_OUT,
      AttendanceCorrectionType.WRONG_CHECK_OUT_TIME -> record.checkOut?.format() ?: "--:--"
      AttendanceCorrectionType.LOCATION_ISSUE ->
        "${record.workplaceName} • ${record.status.label}"
      AttendanceCorrectionType.MISSING_RECORD -> record.timeRangeLabel
    }
  }
}
