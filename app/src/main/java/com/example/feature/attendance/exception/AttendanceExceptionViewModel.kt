package com.example.feature.attendance.exception

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.auth.AuthBackendMode
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreRecord
import com.example.feature.attendance.core.AttendancePolicyConfig
import com.example.feature.attendance.shift.ShiftDefinition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExceptionHubTab(val id: String, val label: String) {
  DASHBOARD("dashboard", "Dasbor"),
  LATE("late", "Terlambat"),
  EARLY("early", "Pulang Awal"),
  ABSENCE("absence", "Ketidakhadiran"),
  SUMMARY("summary", "Rekapitulasi"),
}

enum class ExceptionPeriodPreset(val id: String, val label: String) {
  ALL("all", "Semua Periode"),
  LAST_7_DAYS("7d", "7 Hari"),
  THIS_MONTH("month", "Bulan Ini"),
}

@Immutable
data class AttendanceExceptionUiState(
  val backendMode: AuthBackendMode = AuthBackendMode.BLOCKED_NOT_CONFIGURED,
  val isLoading: Boolean = false,
  val isSubmitting: Boolean = false,
  val errorMessage: String? = null,
  val feedbackMessage: String? = null,
  val selectedTab: ExceptionHubTab = ExceptionHubTab.DASHBOARD,
  val filter: ExceptionFilter = ExceptionFilter(),
  val selectedPeriodPreset: ExceptionPeriodPreset = ExceptionPeriodPreset.ALL,
  val availableBranches: List<Pair<String, String>> = emptyList(),
  val availableDepartments: List<Pair<String, String>> = emptyList(),
  val items: List<AttendanceExceptionRecord> = emptyList(),
  val summary: ExceptionPeriodSummary = ExceptionPeriodSummary(),
  val selectedDetail: AttendanceExceptionRecord? = null,
  val detailApprovals: List<ExceptionApprovalEntry> = emptyList(),
  val detailClarifications: List<ClarificationRequestRecord> = emptyList(),
  val detailDocuments: List<ExceptionDocumentRecord> = emptyList(),
  val detailAuditLogs: List<ExceptionAuditEntry> = emptyList(),
  val notifications: List<ExceptionNotificationEvent> = emptyList(),
  val pageLimit: Int = 20,
  val hasMorePages: Boolean = false,
  // Clarification / Permit Form
  val showClarificationForm: Boolean = false,
  val formTargetExceptionId: String? = null,
  val formKind: ClarificationKind = ClarificationKind.LATE_CLARIFICATION,
  val formAbsenceCategory: AbsenceCategory = AbsenceCategory.PERSONAL_LEAVE,
  val formReasonCategory: String = "KENDALA_TRANSPORTASI",
  val formWorkDateIso: String = "2026-12-29",
  val formEndDateIso: String = "2026-12-29",
  val formReasonDetail: String = "",
  val formAttachmentName: String? = null,
  val formAttachmentMime: String? = null,
  val formAttachmentBytes: Long = 0L,
  val formAttachmentSha256: String? = null,
)

class AttendanceExceptionViewModel(
  private val repository: NexAttendanceExceptionRepository = NexAttendanceExceptionRepository(),
  private val engine: AttendanceExceptionEngine = AttendanceExceptionEngine(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(AttendanceExceptionUiState(backendMode = repository.mode))
  val uiState: StateFlow<AttendanceExceptionUiState> = _uiState.asStateFlow()

  private var activeActor: AttendanceActorContext? = null
  private var activeJwt: String? = null

  fun bindContext(actor: AttendanceActorContext, bearerJwt: String? = null) {
    activeActor = actor
    activeJwt = bearerJwt
    refresh()
  }

  fun refresh() {
    val actor = activeActor ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoading = true, errorMessage = null, backendMode = repository.mode) }
      val currentFilter = effectiveFilterForTab(_uiState.value.selectedTab, _uiState.value.filter)
      val listRes = repository.listExceptions(actor, currentFilter, limit = _uiState.value.pageLimit, offset = 0, bearerJwt = activeJwt)
      val sumRes = repository.getSummary(actor, _uiState.value.filter, bearerJwt = activeJwt)
      if (listRes.isFailure) {
        _uiState.update {
          it.copy(isLoading = false, errorMessage = listRes.exceptionOrNull()?.message ?: "Gagal memuat data exception.")
        }
        return@launch
      }
      val rows = listRes.getOrThrow()
      val snap = repository.snapshotState()
      val visibleAll = engine.filterExceptions(snap, actor, ExceptionFilter())
      val branches = visibleAll.mapNotNull { r ->
        r.branchId?.takeIf { it.isNotBlank() }?.let { id -> id to r.branchName.ifBlank { id } }
      }.distinctBy { it.first }
      val depts = visibleAll.mapNotNull { r ->
        r.departmentId?.takeIf { it.isNotBlank() }?.let { id -> id to r.departmentName.ifBlank { id } }
      }.distinctBy { it.first }
      _uiState.update {
        it.copy(
          isLoading = false,
          items = rows,
          availableBranches = branches,
          availableDepartments = depts,
          summary = sumRes.getOrDefault(it.summary),
          hasMorePages = rows.size >= it.pageLimit,
          notifications = snap.notifications.filter { n -> n.tenantId == actor.tenantId },
        )
      }
    }
  }

  fun selectTab(tab: ExceptionHubTab) {
    _uiState.update { it.copy(selectedTab = tab, selectedDetail = null) }
    refresh()
  }

  fun updateFilter(transform: (ExceptionFilter) -> ExceptionFilter) {
    _uiState.update { it.copy(filter = transform(it.filter), pageLimit = 20) }
    refresh()
  }

  fun applyPeriodPreset(preset: ExceptionPeriodPreset, referenceDateIso: String? = null) {
    val tz = TimeZone.getTimeZone("Asia/Jakarta")
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
    val todayCal = Calendar.getInstance(tz).apply {
      if (!referenceDateIso.isNullOrBlank()) {
        runCatching { fmt.parse(referenceDateIso) }.getOrNull()?.let { time = it }
      }
    }
    val toIso = fmt.format(todayCal.time)
    val fromIso = when (preset) {
      ExceptionPeriodPreset.ALL -> null
      ExceptionPeriodPreset.LAST_7_DAYS -> {
        val c = (todayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
        fmt.format(c.time)
      }
      ExceptionPeriodPreset.THIS_MONTH -> {
        val c = (todayCal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
        fmt.format(c.time)
      }
    }
    _uiState.update {
      it.copy(
        selectedPeriodPreset = preset,
        filter = it.filter.copy(fromDateIso = fromIso, toDateIso = if (preset == ExceptionPeriodPreset.ALL) null else toIso),
        pageLimit = 20,
      )
    }
    refresh()
  }

  fun triggerReconciliation(
    workDateIso: String = _uiState.value.formWorkDateIso,
    shift: ShiftDefinition? = null,
    attendanceRecord: AttendanceCoreRecord? = null,
  ) {
    val actor = activeActor ?: return
    val empId = actor.employeeId ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
      val res = repository.detectAndSync(
        actor = actor,
        targetEmployeeId = empId,
        targetEmployeeName = actor.fullName,
        targetEmployeeNumber = actor.employeeNumber,
        targetBranchId = actor.branchId,
        targetDepartmentId = actor.departmentId,
        workDateIso = workDateIso,
        shift = shift,
        policy = AttendancePolicyConfig(policyId = "pol-default", tenantId = actor.tenantId),
        attendanceRecord = attendanceRecord,
        idempotencySeed = "manual-$workDateIso",
        bearerJwt = activeJwt,
      )
      _uiState.update {
        if (res.isSuccess) {
          it.copy(isSubmitting = false, feedbackMessage = "Sinkronisasi deteksi kehadiran tanggal $workDateIso selesai.")
        } else {
          it.copy(isSubmitting = false, errorMessage = res.exceptionOrNull()?.message)
        }
      }
      refresh()
    }
  }

  fun loadNextPage() {
    _uiState.update { it.copy(pageLimit = it.pageLimit + 20) }
    refresh()
  }

  fun openDetail(record: AttendanceExceptionRecord) {
    val snap = repository.snapshotState()
    _uiState.update {
      it.copy(
        selectedDetail = record,
        detailApprovals = snap.approvals.filter { a -> a.exceptionRecordId == record.id },
        detailClarifications = snap.clarifications.filter { c -> c.exceptionRecordId == record.id },
        detailDocuments = snap.documents.filter { d -> d.exceptionRecordId == record.id },
        detailAuditLogs = snap.auditLogs.filter { a -> a.exceptionRecordId == record.id },
      )
    }
    val actor = activeActor ?: return
    viewModelScope.launch {
      repository.getDetail(actor, record.id, activeJwt).onSuccess { bundle ->
        _uiState.update { cur ->
          if (cur.selectedDetail?.id != record.id) cur
          else cur.copy(
            selectedDetail = bundle.record,
            detailApprovals = bundle.approvals,
            detailClarifications = bundle.clarifications,
            detailDocuments = bundle.documents,
            detailAuditLogs = bundle.auditLogs,
          )
        }
      }
    }
  }

  fun closeDetail() = _uiState.update { it.copy(selectedDetail = null) }

  fun openClarificationForm(
    targetException: AttendanceExceptionRecord? = null,
    kind: ClarificationKind = ClarificationKind.LATE_CLARIFICATION,
  ) {
    _uiState.update {
      it.copy(
        showClarificationForm = true,
        formTargetExceptionId = targetException?.id,
        formKind = kind,
        formWorkDateIso = targetException?.workDateIso ?: it.formWorkDateIso,
        formEndDateIso = targetException?.endDateIso ?: it.formEndDateIso,
        formAbsenceCategory = targetException?.absenceCategory ?: AbsenceCategory.PERSONAL_LEAVE,
        formReasonDetail = "",
        formAttachmentName = null,
        formAttachmentMime = null,
        formAttachmentBytes = 0L,
        formAttachmentSha256 = null,
        errorMessage = null,
      )
    }
  }

  fun closeClarificationForm() = _uiState.update { it.copy(showClarificationForm = false) }
  fun onFormKindChange(kind: ClarificationKind) = _uiState.update { it.copy(formKind = kind) }
  fun onFormAbsenceCategoryChange(cat: AbsenceCategory) = _uiState.update { it.copy(formAbsenceCategory = cat) }
  fun onFormReasonCategoryChange(cat: String) = _uiState.update { it.copy(formReasonCategory = cat) }
  fun onFormWorkDateChange(dateIso: String) = _uiState.update { it.copy(formWorkDateIso = dateIso) }
  fun onFormEndDateChange(dateIso: String) = _uiState.update { it.copy(formEndDateIso = dateIso) }
  fun onFormReasonDetailChange(detail: String) = _uiState.update { it.copy(formReasonDetail = detail) }

  fun onFormAttachmentSelected(name: String, mimeType: String, sizeBytes: Long, sha256Hex: String) {
    _uiState.update {
      it.copy(
        formAttachmentName = name,
        formAttachmentMime = mimeType,
        formAttachmentBytes = sizeBytes,
        formAttachmentSha256 = sha256Hex,
      )
    }
  }

  fun submitClarificationForm() {
    val actor = activeActor ?: return
    val st = _uiState.value
    viewModelScope.launch {
      _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
      val res = repository.submitClarification(
        actor = actor,
        exceptionId = st.formTargetExceptionId,
        requestKind = st.formKind,
        absenceCategory = st.formAbsenceCategory,
        reasonCategory = st.formReasonCategory,
        reasonDetail = st.formReasonDetail,
        workDateIso = st.formWorkDateIso,
        endDateIso = st.formEndDateIso,
        idempotencyKey = "clr-${UUID.randomUUID()}",
        bearerJwt = activeJwt,
      )
      if (res.isFailure) {
        _uiState.update { it.copy(isSubmitting = false, errorMessage = res.exceptionOrNull()?.message) }
        return@launch
      }
      val rec = res.getOrThrow()
      if (!st.formAttachmentName.isNullOrBlank() && !st.formAttachmentMime.isNullOrBlank() && !st.formAttachmentSha256.isNullOrBlank()) {
        val docRes = repository.attachDocument(
          actor = actor,
          exceptionId = rec.id,
          fileName = st.formAttachmentName,
          mimeType = st.formAttachmentMime,
          fileSizeBytes = st.formAttachmentBytes,
          sha256Hex = st.formAttachmentSha256,
          idempotencyKey = "doc-${UUID.randomUUID()}",
          bearerJwt = activeJwt,
        )
        if (docRes.isFailure) {
          _uiState.update { it.copy(isSubmitting = false, errorMessage = docRes.exceptionOrNull()?.message) }
          return@launch
        }
      }
      _uiState.update {
        it.copy(
          isSubmitting = false,
          showClarificationForm = false,
          feedbackMessage = "Pengajuan berhasil dikirim untuk tinjauan atasan/HR.",
        )
      }
      refresh()
    }
  }

  fun decideException(
    exceptionId: String,
    decision: ApprovalDecision,
    reason: String = "",
    hrNote: String? = null,
  ) {
    val actor = activeActor ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isSubmitting = true, errorMessage = null) }
      val res = repository.reviewException(
        actor = actor,
        exceptionId = exceptionId,
        decision = decision,
        reason = reason,
        hrNote = hrNote,
        idempotencyKey = "rev-${UUID.randomUUID()}",
        bearerJwt = activeJwt,
      )
      if (res.isFailure) {
        _uiState.update { it.copy(isSubmitting = false, errorMessage = res.exceptionOrNull()?.message) }
        return@launch
      }
      val updated = res.getOrThrow()
      _uiState.update {
        it.copy(
          isSubmitting = false,
          feedbackMessage = "Status diperbarui: ${updated.status.label}",
        )
      }
      refresh()
      openDetail(updated)
    }
  }

  fun canApprove(record: AttendanceExceptionRecord): Boolean {
    val actor = activeActor ?: return false
    return engine.canApproveRecord(actor, record)
  }

  fun canEditHrNote(record: AttendanceExceptionRecord): Boolean {
    val actor = activeActor ?: return false
    return engine.canEditHrNote(actor, record)
  }

  fun clearFeedback() = _uiState.update { it.copy(feedbackMessage = null, errorMessage = null) }

  private fun effectiveFilterForTab(tab: ExceptionHubTab, base: ExceptionFilter): ExceptionFilter =
    when (tab) {
      ExceptionHubTab.LATE -> base.copy(domain = ExceptionDomain.LATE_ARRIVAL)
      ExceptionHubTab.EARLY -> base.copy(domain = ExceptionDomain.EARLY_DEPARTURE)
      ExceptionHubTab.ABSENCE -> base.copy(domain = ExceptionDomain.ABSENCE)
      else -> base
    }
}
