package com.example.feature.leave.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.leave.data.repository.PreviewLeaveRepository
import com.example.feature.leave.domain.model.AttachmentValidationStatus
import com.example.feature.leave.domain.model.EmployeeLeaveProfileContext
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveDurationResult
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveRequestAttachment
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.TeamAbsenceSummary
import com.example.feature.leave.domain.repository.LeaveRepository
import com.example.feature.leave.domain.usecase.CancelLeaveRequestUseCase
import com.example.feature.leave.domain.usecase.SubmitLeaveRequestUseCase
import com.example.feature.leave.domain.validation.LeaveDomainEngine
import com.example.feature.leave.domain.validation.LeaveValidationResult
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class LeaveRequestFormState(
  val selectedTypeId: String = "",
  val startDateInput: String = "2027-01-05",
  val endDateInput: String = "2027-01-05",
  val halfDayPeriod: HalfDayPeriod = HalfDayPeriod.FULL_DAY,
  val startTimeInput: String = "09:00",
  val endTimeInput: String = "11:00",
  val reasonInput: String = "",
  val additionalNoteInput: String = "",
  val delegateNameInput: String = "Nadya Putri",
  val attachments: List<LeaveRequestAttachment> = emptyList(),
  val durationPreview: LeaveDurationResult? = null,
  val formError: String? = null,
  val isSubmitting: Boolean = false,
  val pendingIdempotencyKey: String = UUID.randomUUID().toString(),
)

@Immutable
data class LeaveHistoryFilterState(
  val leaveTypeId: String? = null,
  val status: LeaveStatus? = null,
  val query: String = "",
  val page: Int = 0,
  val pageSize: Int = 10,
)

@Immutable
data class LeaveUiState(
  val isLoading: Boolean = false,
  val errorMessage: String? = null,
  val employeeContext: EmployeeLeaveProfileContext =
    EmployeeLeaveProfileContext(
      tenantId = AttendancePreviewSeed.TENANT_ID,
      employeeId = AttendancePreviewSeed.EMPLOYEE_ID,
    ),
  val leaveTypes: List<LeaveType> = emptyList(),
  val balances: List<LeaveBalance> = emptyList(),
  val transactions: List<LeaveTransaction> = emptyList(),
  val allRequests: List<LeaveRequest> = emptyList(),
  val filteredHistory: List<LeaveRequest> = emptyList(),
  val hasMoreHistory: Boolean = false,
  val filter: LeaveHistoryFilterState = LeaveHistoryFilterState(),
  val form: LeaveRequestFormState = LeaveRequestFormState(),
  val calendarYear: Int = AttendancePreviewSeed.DEFAULT_TODAY.year,
  val calendarMonth: Int = AttendancePreviewSeed.DEFAULT_TODAY.month,
  val selectedCalendarDate: AttendanceDate = AttendancePreviewSeed.DEFAULT_TODAY,
  val calendarEntries: List<LeaveCalendarEntry> = emptyList(),
  val holidayDates: Map<AttendanceDate, String> = emptyMap(),
  val teamAbsenceSummary: List<TeamAbsenceSummary> = emptyList(),
  val selectedDetailRequest: LeaveRequest? = null,
  val showDetailSheet: Boolean = false,
  val feedbackMessage: String? = null,
  val isPreviewData: Boolean = true,
) {
  val summaryBalances: List<LeaveBalance>
    get() =
      balances.filter { b ->
        leaveTypes.firstOrNull { it.id == b.leaveTypeId }?.showInSummaryGrid == true
      }.take(4)

  val recentRequests: List<LeaveRequest>
    get() = allRequests.take(3)

  val calendarMonthTitle: String
    get() = "${AttendanceTimeCalculator.monthNameId(calendarMonth)} $calendarYear"
}

class LeaveViewModel(
  private val repository: LeaveRepository = PreviewLeaveRepository(),
  private val today: AttendanceDate = AttendancePreviewSeed.DEFAULT_TODAY,
) : ViewModel() {

  private val submitUseCase = SubmitLeaveRequestUseCase(repository)
  private val cancelUseCase = CancelLeaveRequestUseCase(repository)

  private val _uiState =
    MutableStateFlow(
      LeaveUiState(
        calendarYear = today.year,
        calendarMonth = today.month,
        selectedCalendarDate = today,
      )
    )
  val uiState: StateFlow<LeaveUiState> = _uiState.asStateFlow()

  init {
    refreshAll()
  }

  fun refreshAll() {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null) }
      val ctx = repository.getEmployeeContext().getOrElse {
        _uiState.update { s -> s.copy(isLoading = false, errorMessage = it.localizedMessage ?: "Gagal memuat profil cuti.") }
        return@launch
      }
      val types = repository.getLeaveTypes().getOrElse {
        _uiState.update { s -> s.copy(isLoading = false, errorMessage = it.localizedMessage ?: "Gagal memuat jenis cuti.") }
        return@launch
      }
      val balances = repository.getBalances(today).getOrDefault(emptyList())
      val transactions = repository.getTransactions().getOrDefault(emptyList())
      val allRequests = repository.getAllRequests().getOrDefault(emptyList())
      val currentState = _uiState.value
      val selectedTypeId = currentState.form.selectedTypeId.ifBlank { types.firstOrNull()?.id ?: "" }
      val holidays =
        repository.getHolidayDates(currentState.calendarYear, currentState.calendarMonth).getOrDefault(emptyMap())
      val calEntries =
        repository.getCalendarEntries(currentState.calendarYear, currentState.calendarMonth).getOrDefault(emptyList())
      val teamSummary =
        repository.getTeamAbsenceSummary(currentState.calendarYear, currentState.calendarMonth).getOrDefault(emptyList())

      val filtered = applyFilters(allRequests, currentState.filter)
      val nextForm =
        currentState.form.copy(selectedTypeId = selectedTypeId, delegateNameInput = ctx.defaultDelegateName)
      val preview = computeDurationPreview(types, nextForm, holidays.keys)

      _uiState.update {
        it.copy(
          isLoading = false,
          errorMessage = null,
          employeeContext = ctx,
          leaveTypes = types,
          balances = balances,
          transactions = transactions,
          allRequests = allRequests,
          filteredHistory = filtered.first,
          hasMoreHistory = filtered.second,
          holidayDates = holidays,
          calendarEntries = calEntries,
          teamAbsenceSummary = teamSummary,
          form = nextForm.copy(durationPreview = preview),
          isPreviewData = allRequests.any { req -> req.isPreviewData } || true,
        )
      }
    }
  }

  // --- Form Actions ---
  fun selectLeaveType(typeId: String) = updateForm { it.copy(selectedTypeId = typeId, halfDayPeriod = HalfDayPeriod.FULL_DAY, formError = null) }
  fun onStartDateChange(value: String) = updateForm { it.copy(startDateInput = value, formError = null) }
  fun onEndDateChange(value: String) = updateForm { it.copy(endDateInput = value, formError = null) }
  fun onHalfDayChange(period: HalfDayPeriod) = updateForm { it.copy(halfDayPeriod = period, formError = null) }
  fun onStartTimeChange(value: String) = updateForm { it.copy(startTimeInput = value, formError = null) }
  fun onEndTimeChange(value: String) = updateForm { it.copy(endTimeInput = value, formError = null) }
  fun onReasonChange(value: String) = updateForm { it.copy(reasonInput = value, formError = null) }
  fun onAdditionalNoteChange(value: String) = updateForm { it.copy(additionalNoteInput = value) }
  fun onDelegateNameChange(value: String) = updateForm { it.copy(delegateNameInput = value) }

  fun addAttachment(attachment: LeaveRequestAttachment) {
    val state = _uiState.value
    val leaveType = state.leaveTypes.firstOrNull { it.id == state.form.selectedTypeId }
    when (LeaveDomainEngine.validateAttachment(attachment, leaveType?.policy)) {
      AttachmentValidationStatus.INVALID_FORMAT ->
        _uiState.update { it.copy(form = it.form.copy(formError = "Format file '${attachment.fileName}' harus PDF, JPG, atau PNG.")) }
      AttachmentValidationStatus.TOO_LARGE ->
        _uiState.update { it.copy(form = it.form.copy(formError = "Ukuran file '${attachment.fileName}' melebihi batas maksimal 5 MB.")) }
      AttachmentValidationStatus.VALID ->
        _uiState.update { it.copy(form = it.form.copy(attachments = it.form.attachments + attachment, formError = null)) }
    }
  }

  fun removeAttachment(attachmentId: String) {
    _uiState.update {
      it.copy(form = it.form.copy(attachments = it.form.attachments.filterNot { att -> att.id == attachmentId }))
    }
  }

  fun submitRequest(saveAsDraft: Boolean, onSuccessNavigate: (() -> Unit)? = null) {
    val state = _uiState.value
    if (state.form.isSubmitting) return

    val leaveType = state.leaveTypes.firstOrNull { it.id == state.form.selectedTypeId }
    val balance = state.balances.firstOrNull { it.leaveTypeId == state.form.selectedTypeId }
    val startDate = AttendanceDate.parseIso(state.form.startDateInput)
    val endDate = AttendanceDate.parseIso(state.form.endDateInput)
    val startTime = AttendanceClockTime.parse(state.form.startTimeInput)
    val endTime = AttendanceClockTime.parse(state.form.endTimeInput)

    val validation =
      LeaveDomainEngine.validateLeaveRequest(
        context = state.employeeContext,
        leaveType = leaveType,
        balance = balance,
        startDate = startDate,
        endDate = endDate,
        halfDayPeriod = state.form.halfDayPeriod,
        startTime = startTime,
        endTime = endTime,
        reason = state.form.reasonInput,
        attachments = state.form.attachments,
        existingRequests = state.allRequests,
        holidayDates = state.holidayDates.keys,
        idempotencyKey = state.form.pendingIdempotencyKey,
        saveAsDraft = saveAsDraft,
      )

    if (validation is LeaveValidationResult.Invalid) {
      _uiState.update { it.copy(form = it.form.copy(formError = validation.message)) }
      return
    }

    val valid = validation as LeaveValidationResult.Valid
    val safeType = leaveType ?: return
    val safeStart = startDate ?: return
    val safeEnd = endDate ?: return

    viewModelScope.launch {
      _uiState.update { it.copy(form = it.form.copy(isSubmitting = true, formError = null)) }
      val newRequest =
        LeaveRequest(
          id = "",
          requestNumber = "",
          tenantId = state.employeeContext.tenantId,
          employeeId = state.employeeContext.employeeId,
          leaveTypeId = safeType.id,
          leaveTypeName = safeType.name,
          unit = safeType.unit,
          startDate = safeStart,
          endDate = safeEnd,
          halfDayPeriod = state.form.halfDayPeriod,
          startTime = if (safeType.allowHourly) startTime else null,
          endTime = if (safeType.allowHourly) endTime else null,
          durationUnits = valid.duration.durationUnits,
          workingDaysCount = valid.duration.workingDays,
          reason = state.form.reasonInput.trim(),
          additionalNote = state.form.additionalNoteInput.trim(),
          delegateName = state.form.delegateNameInput.trim().ifBlank { state.employeeContext.defaultDelegateName },
          attachments = state.form.attachments,
          status = if (saveAsDraft) LeaveStatus.DRAFT else LeaveStatus.PENDING,
          submittedAtLabel = "Baru saja • Pratinjau",
          approverName = state.employeeContext.defaultApproverName,
          idempotencyKey = state.form.pendingIdempotencyKey,
          isPreviewData = true,
        )

      submitUseCase(newRequest, saveAsDraft)
        .onSuccess { saved ->
          val refreshedBalances = repository.getBalances(today).getOrDefault(state.balances)
          val refreshedTx = repository.getTransactions().getOrDefault(state.transactions)
          val refreshedReqs = repository.getAllRequests().getOrDefault(listOf(saved) + state.allRequests)
          val refreshedCal =
            repository.getCalendarEntries(state.calendarYear, state.calendarMonth).getOrDefault(state.calendarEntries)
          val filtered = applyFilters(refreshedReqs, state.filter)
          _uiState.update { current ->
            current.copy(
              balances = refreshedBalances,
              transactions = refreshedTx,
              allRequests = refreshedReqs,
              filteredHistory = filtered.first,
              hasMoreHistory = filtered.second,
              calendarEntries = refreshedCal,
              form =
                LeaveRequestFormState(
                  selectedTypeId = safeType.id,
                  delegateNameInput = current.employeeContext.defaultDelegateName,
                  pendingIdempotencyKey = UUID.randomUUID().toString(),
                ),
              feedbackMessage =
                if (saveAsDraft) "Draft ${saved.requestNumber} disimpan lokal."
                else "Pengajuan ${saved.requestNumber} masuk antrean pratinjau • Saldo direservasi (menunggu Supabase).",
            )
          }
          onSuccessNavigate?.invoke()
        }
        .onFailure { error ->
          _uiState.update {
            it.copy(
              form =
                it.form.copy(
                  isSubmitting = false,
                  formError = error.localizedMessage ?: "Gagal menyimpan pengajuan cuti.",
                )
            )
          }
        }
    }
  }

  // --- History Filter & Pagination ---
  fun filterByType(typeId: String?) = updateFilter { it.copy(leaveTypeId = typeId, page = 0) }
  fun filterByStatus(status: LeaveStatus?) = updateFilter { it.copy(status = status, page = 0) }
  fun filterByQuery(query: String) = updateFilter { it.copy(query = query, page = 0) }

  fun loadMoreHistory() {
    val nextPage = _uiState.value.filter.page + 1
    updateFilter { it.copy(page = nextPage) }
  }

  // --- Detail & Cancellation ---
  fun openRequestDetail(request: LeaveRequest) {
    _uiState.update { it.copy(selectedDetailRequest = request, showDetailSheet = true) }
  }

  fun dismissDetailSheet() {
    _uiState.update { it.copy(showDetailSheet = false) }
  }

  fun cancelRequest(requestId: String, reason: String = "Dibatalkan oleh karyawan.") {
    viewModelScope.launch {
      cancelUseCase(requestId, reason)
        .onSuccess { updated ->
          val state = _uiState.value
          val balances = repository.getBalances(today).getOrDefault(state.balances)
          val transactions = repository.getTransactions().getOrDefault(state.transactions)
          val allReqs = repository.getAllRequests().getOrDefault(state.allRequests)
          val calEntries =
            repository.getCalendarEntries(state.calendarYear, state.calendarMonth).getOrDefault(state.calendarEntries)
          val filtered = applyFilters(allReqs, state.filter)
          _uiState.update {
            it.copy(
              balances = balances,
              transactions = transactions,
              allRequests = allReqs,
              filteredHistory = filtered.first,
              hasMoreHistory = filtered.second,
              calendarEntries = calEntries,
              selectedDetailRequest = updated,
              feedbackMessage = "Pengajuan ${updated.requestNumber} dibatalkan dan reservasi saldo dilepas.",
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

  // --- Calendar Navigation ---
  fun goToPreviousMonth() {
    val (y, m) = AttendanceTimeCalculator.previousMonth(_uiState.value.calendarYear, _uiState.value.calendarMonth)
    loadCalendarMonth(y, m)
  }

  fun goToNextMonth() {
    val (y, m) = AttendanceTimeCalculator.nextMonth(_uiState.value.calendarYear, _uiState.value.calendarMonth)
    loadCalendarMonth(y, m)
  }

  fun selectCalendarDate(date: AttendanceDate) {
    _uiState.update { it.copy(selectedCalendarDate = date) }
  }

  private fun loadCalendarMonth(year: Int, month: Int) {
    viewModelScope.launch {
      val holidays = repository.getHolidayDates(year, month).getOrDefault(emptyMap())
      val entries = repository.getCalendarEntries(year, month).getOrDefault(emptyList())
      val teamSummary = repository.getTeamAbsenceSummary(year, month).getOrDefault(emptyList())
      _uiState.update {
        it.copy(
          calendarYear = year,
          calendarMonth = month,
          holidayDates = holidays,
          calendarEntries = entries,
          teamAbsenceSummary = teamSummary,
          selectedCalendarDate = AttendanceDate(year, month, 1),
        )
      }
    }
  }

  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null) }

  private fun updateForm(transform: (LeaveRequestFormState) -> LeaveRequestFormState) {
    _uiState.update { state ->
      val updated = transform(state.form)
      val preview = computeDurationPreview(state.leaveTypes, updated, state.holidayDates.keys)
      state.copy(form = updated.copy(durationPreview = preview))
    }
  }

  private fun updateFilter(transform: (LeaveHistoryFilterState) -> LeaveHistoryFilterState) {
    _uiState.update { state ->
      val nextFilter = transform(state.filter)
      val (items, hasMore) = applyFilters(state.allRequests, nextFilter)
      state.copy(filter = nextFilter, filteredHistory = items, hasMoreHistory = hasMore)
    }
  }

  private fun applyFilters(
    all: List<LeaveRequest>,
    filter: LeaveHistoryFilterState,
  ): Pair<List<LeaveRequest>, Boolean> {
    val trimmed = filter.query.trim().lowercase()
    val matched =
      all.filter { req ->
        (filter.leaveTypeId == null || req.leaveTypeId == filter.leaveTypeId) &&
          (filter.status == null || req.status == filter.status) &&
          (trimmed.isBlank() ||
            req.leaveTypeName.lowercase().contains(trimmed) ||
            req.requestNumber.lowercase().contains(trimmed) ||
            req.reason.lowercase().contains(trimmed))
      }
    val limit = (filter.page + 1) * filter.pageSize
    return matched.take(limit) to (matched.size > limit)
  }

  private fun computeDurationPreview(
    types: List<LeaveType>,
    form: LeaveRequestFormState,
    holidays: Set<AttendanceDate>,
  ) =
    types.firstOrNull { it.id == form.selectedTypeId }?.let { type ->
      val start = AttendanceDate.parseIso(form.startDateInput)
      val end = AttendanceDate.parseIso(form.endDateInput)
      if (start != null && end != null) {
        LeaveDomainEngine.calculateDuration(
          leaveType = type,
          startDate = start,
          endDate = end,
          halfDayPeriod = form.halfDayPeriod,
          startTime = AttendanceClockTime.parse(form.startTimeInput),
          endTime = AttendanceClockTime.parse(form.endTimeInput),
          holidayDates = holidays,
        )
      } else null
    }
}
