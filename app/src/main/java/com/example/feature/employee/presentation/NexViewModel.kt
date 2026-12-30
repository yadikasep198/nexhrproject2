package com.example.feature.employee.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.location.GeofenceCheckResult
import com.example.core.model.AttendanceDayStatus
import com.example.core.model.DataViewState
import com.example.core.model.LeaveApprovalStatus
import com.example.core.model.LeaveRequest
import com.example.core.model.NexRole
import com.example.core.model.WorkStatus
import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.domain.AttendanceStateReducer
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.selfie.CapturedSelfieResult
import com.example.feature.attendance.selfie.SelfieUploadStatus
import com.example.feature.dashboard.data.PreviewAttendanceRepository
import com.example.feature.dashboard.data.PreviewEmployeeHomeRepository
import com.example.feature.dashboard.domain.AttendanceRepository
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.AttendanceTransaction
import com.example.feature.dashboard.domain.EmployeeHomeRepository
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.SelfieEvidence
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class NexViewModel(
  private val homeRepository: EmployeeHomeRepository = PreviewEmployeeHomeRepository(),
  private val attendanceRepository: AttendanceRepository = PreviewAttendanceRepository(),
) : ViewModel() {

  private val _uiState = MutableStateFlow(NexUiState())
  val uiState: StateFlow<NexUiState> = _uiState.asStateFlow()

  private val tenantTimeZone = TimeZone.getTimeZone("Asia/Jakarta")
  private val timeFormat =
    SimpleDateFormat("HH:mm:ss", Locale.forLanguageTag("id-ID")).apply { timeZone = tenantTimeZone }
  private val shortTimeFormat =
    SimpleDateFormat("HH:mm", Locale.forLanguageTag("id-ID")).apply { timeZone = tenantTimeZone }

  init {
    viewModelScope.launch {
      homeRepository.loadEmployeeHome().onSuccess { home ->
        _uiState.update { state ->
          state.copy(
            workplace = home.workplace,
            shift = home.shift,
            attendanceStatus = home.attendanceSummary.status,
          )
        }
      }
    }
    viewModelScope.launch {
      while (true) {
        val now = Date()
        _uiState.update { state -> state.copy(liveClockText = timeFormat.format(now)) }
        delay(1000L)
      }
    }
  }

  fun selectBottomTab(tab: NexBottomNavTab) {
    _uiState.update { it.copy(currentTab = tab, profileSubDestination = ProfileSubDestination.NONE) }
  }

  fun setAttendanceTab(tabId: String) = _uiState.update { it.copy(attendanceTabId = tabId) }
  fun setLeaveTab(tabId: String) = _uiState.update { it.copy(leaveTabId = tabId) }
  fun setInboxTab(tabId: String) = _uiState.update { it.copy(inboxTabId = tabId) }
  fun setProfileTab(tabId: String) = _uiState.update { it.copy(profileTabId = tabId) }
  fun openProfileSub(destination: ProfileSubDestination) = _uiState.update { it.copy(profileSubDestination = destination) }
  fun closeProfileSub() = _uiState.update { it.copy(profileSubDestination = ProfileSubDestination.NONE) }
  fun openHomeModal(destination: HomeModalDestination) = _uiState.update { it.copy(homeModalDestination = destination) }
  fun closeHomeModal() = _uiState.update { it.copy(homeModalDestination = HomeModalDestination.NONE) }

  fun openLeaveDetail(request: LeaveRequest) {
    _uiState.update {
      it.copy(selectedLeaveDetail = request, homeModalDestination = HomeModalDestination.LEAVE_DETAIL)
    }
  }

  /** Guarded transition into Attendance Verification sheet preventing double checkout/checkin. */
  fun startAttendanceVerification() {
    val current = _uiState.value
    val nextIsCheckOut = AttendanceStateReducer.nextIsCheckOut(current.attendanceStatus)
    if (nextIsCheckOut == null ||
      !AttendanceStateReducer.isTransitionAllowedForStart(current.attendanceFlowState, current.attendanceStatus)
    ) {
      _uiState.update {
        it.copy(
          snackbarMessage =
            when (current.attendanceStatus) {
              AttendanceStatus.CHECKED_OUT -> "Absensi hari ini sudah selesai. Tidak dapat check-out kedua kali."
              AttendanceStatus.PENDING_VERIFICATION -> "Transaksi absensi sebelumnya sedang menunggu validasi server."
              else -> "Proses absensi sedang berjalan."
            }
        )
      }
      return
    }
    _uiState.update {
      it.copy(
        showVerificationSheet = true,
        verificationIsCheckOut = nextIsCheckOut,
        latestSelfieEvidence = null,
        selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
        selfieUploadError = null,
        attendanceFlowState =
          if (it.latestLocationEvidence != null) {
            AttendanceStateReducer.evaluateLocation(
              isCheckOut = nextIsCheckOut,
              evidence = it.latestLocationEvidence,
              requireSelfie = it.workplace.requireSelfie,
              existingSelfie = null,
            )
          } else {
            AttendanceFlowState.CheckingLocation(isCheckOut = nextIsCheckOut)
          },
      )
    }
  }

  fun openVerificationSheet(isCheckOut: Boolean) {
    val status = _uiState.value.attendanceStatus
    if (status == AttendanceStatus.CHECKED_OUT) {
      _uiState.update { it.copy(snackbarMessage = "Absensi hari ini sudah selesai.") }
      return
    }
    startAttendanceVerification()
  }

  fun dismissVerificationSheet() {
    _uiState.update { state ->
      val restored =
        when (state.attendanceStatus) {
          AttendanceStatus.NOT_CHECKED_IN -> AttendanceFlowState.NotCheckedIn
          AttendanceStatus.CHECKED_IN -> AttendanceFlowState.CheckedIn(state.checkInTimeLabel)
          AttendanceStatus.PENDING_VERIFICATION ->
            AttendanceFlowState.PendingVerification(
              isCheckOut = state.verificationIsCheckOut,
              message = "Menunggu validasi server (Supabase belum terhubung).",
              idempotencyKey = "",
            )
          AttendanceStatus.CHECKED_OUT ->
            AttendanceFlowState.CheckedOut(
              checkInTimeLabel = state.checkInTimeLabel,
              checkOutTimeLabel = state.checkOutTimeLabel,
              totalDurationLabel = state.totalWorkDurationLabel,
            )
        }
      state.copy(
        showVerificationSheet = false,
        attendanceFlowState = restored,
        latestSelfieEvidence = null,
        selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
        selfieUploadError = null,
      )
    }
  }

  fun updateLocationEvidence(evidence: LocationEvidence, isLiveGps: Boolean = true) {
    _uiState.update { state ->
      val updatedFlow =
        if (state.showVerificationSheet) {
          AttendanceStateReducer.evaluateLocation(
            isCheckOut = state.verificationIsCheckOut,
            evidence = evidence,
            requireSelfie = state.workplace.requireSelfie,
            existingSelfie = state.latestSelfieEvidence,
          )
        } else {
          state.attendanceFlowState
        }
      state.copy(
        latestLocationEvidence = evidence,
        gpsValidationStatus = evidence.validationStatus,
        gpsDistanceMeters = evidence.distanceMeters,
        gpsAccuracyMeters = evidence.accuracyMeters,
        isGpsValid = evidence.validationStatus == GpsValidationStatus.GPS_OK,
        isUsingRealGps = isLiveGps,
        gpsStatusNote = evidence.message,
        attendanceFlowState = updatedFlow,
      )
    }
  }

  fun updateRealGpsResult(result: GeofenceCheckResult) {
    val status =
      if (result.isWithinRadius) GpsValidationStatus.GPS_OK else GpsValidationStatus.OUTSIDE_GEOFENCE
    updateLocationEvidence(
      LocationEvidence(
        latitude = null,
        longitude = null,
        accuracyMeters = result.accuracyMeters?.toFloat(),
        deviceTimestampMs = System.currentTimeMillis(),
        provider = "fused",
        distanceMeters = result.distanceMeters,
        geofenceRadiusMeters = _uiState.value.workplace.geofenceRadiusMeters,
        validationStatus = status,
        message = result.statusMessage,
      ),
      isLiveGps = result.isLiveGps,
    )
  }

  fun onSelfieCaptured(localPath: String) {
    _uiState.update { state ->
      val candidate =
        SelfieEvidence(
          localFilePath = localPath,
          capturedAtMs = System.currentTimeMillis(),
          isCaptured = localPath.isNotBlank(),
          faceDetectionImplemented = false,
          statusMessage = "Selfie tersimpan lokal • Pengenalan wajah & liveness otomatis belum dikonfigurasi",
          uploadStatusLabel = SelfieUploadStatus.CAPTURED_LOCAL.label,
          consentAccepted = state.selfieConsentAccepted,
        )
      if (!AttendanceStateReducer.isValidSelfieEvidence(candidate)) {
        return@update state.copy(
          latestSelfieEvidence = null,
          selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
          selfieUploadError = "Bukti selfie tidak valid atau berupa placeholder.",
          snackbarMessage = "Bukti selfie tidak valid atau berupa placeholder. Ambil foto kamera asli.",
        )
      }
      val loc = state.latestLocationEvidence
      val newFlow =
        if (loc != null) {
          AttendanceStateReducer.onSelfieCaptured(state.verificationIsCheckOut, loc, candidate)
        } else {
          state.attendanceFlowState
        }
      state.copy(
        latestSelfieEvidence = candidate,
        selfieUploadStatus = SelfieUploadStatus.CAPTURED_LOCAL,
        selfieUploadError = null,
        attendanceFlowState = newFlow,
      )
    }
  }

  fun onSelfieCapturedResult(result: CapturedSelfieResult) {
    _uiState.update { state ->
      val sizeKb = (result.fileSizeBytes / 1024L).coerceAtLeast(1L)
      val candidate =
        SelfieEvidence(
          localFilePath = result.localFilePath,
          capturedAtMs = result.capturedAtEpochMs,
          isCaptured = result.localFilePath.isNotBlank() && result.fileSizeBytes >= 1024L,
          faceDetectionImplemented = false,
          statusMessage = "Foto siap (${sizeKb} KB, ${result.widthPx}×${result.heightPx}) • Pengenalan wajah belum aktif",
          sha256Hex = result.sha256Hex,
          mimeType = result.mimeType,
          fileSizeBytes = result.fileSizeBytes,
          widthPx = result.widthPx,
          heightPx = result.heightPx,
          rotationDegrees = result.rotationDegrees,
          uploadStatusLabel = SelfieUploadStatus.CAPTURED_LOCAL.label,
          consentAccepted = state.selfieConsentAccepted,
        )
      if (!AttendanceStateReducer.isValidSelfieEvidence(candidate)) {
        return@update state.copy(
          latestSelfieEvidence = null,
          selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
          selfieUploadError = "Bukti selfie tidak valid atau berupa placeholder.",
          snackbarMessage = "Bukti selfie tidak valid atau berupa placeholder. Ambil foto kamera asli.",
        )
      }
      val loc = state.latestLocationEvidence
      val newFlow =
        if (loc != null) {
          AttendanceStateReducer.onSelfieCaptured(state.verificationIsCheckOut, loc, candidate)
        } else {
          state.attendanceFlowState
        }
      state.copy(
        latestSelfieEvidence = candidate,
        selfieUploadStatus = SelfieUploadStatus.CAPTURED_LOCAL,
        selfieUploadError = null,
        attendanceFlowState = newFlow,
      )
    }
  }

  fun retakeSelfie() {
    _uiState.update { state ->
      val loc = state.latestLocationEvidence
      val resetFlow =
        if (loc != null) {
          AttendanceStateReducer.evaluateLocation(
            isCheckOut = state.verificationIsCheckOut,
            evidence = loc,
            requireSelfie = state.workplace.requireSelfie,
            existingSelfie = null,
          )
        } else {
          AttendanceFlowState.CheckingLocation(isCheckOut = state.verificationIsCheckOut)
        }
      state.copy(
        latestSelfieEvidence = null,
        selfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
        selfieUploadError = null,
        attendanceFlowState = resetFlow,
      )
    }
  }

  fun setSelfieConsentAccepted(accepted: Boolean) {
    _uiState.update { it.copy(selfieConsentAccepted = accepted) }
  }

  fun setSelfieUploadStatus(status: SelfieUploadStatus, error: String? = null) {
    _uiState.update { state ->
      state.copy(
        selfieUploadStatus = status,
        selfieUploadError = error,
        latestSelfieEvidence = state.latestSelfieEvidence?.copy(uploadStatusLabel = status.label),
      )
    }
  }

  /** Submits attendance only if state machine & policy checks pass; prevents double taps. */
  fun submitVerifiedAttendance() {
    val state = _uiState.value
    val ready = state.attendanceFlowState as? AttendanceFlowState.ReadyToSubmit ?: return
    if (!AttendanceStateReducer.canConfirmSubmission(ready, state.workplace.requireSelfie, state.isSubmittingAttendance)) {
      _uiState.update {
        it.copy(snackbarMessage = "Pastikan GPS valid dan foto selfie sudah diambil sesuai kebijakan.")
      }
      return
    }

    val nowShort = shortTimeFormat.format(Date())
    val transaction =
      AttendanceTransaction(
        idempotencyKey = ready.idempotencyKey,
        isCheckOut = ready.isCheckOut,
        workplaceId = state.workplace.id,
        deviceTimestampMs = System.currentTimeMillis(),
        locationEvidence = ready.location,
        selfieEvidence = ready.selfie,
      )

    viewModelScope.launch {
      _uiState.update {
        it.copy(
          isSubmittingAttendance = true,
          attendanceFlowState = AttendanceFlowState.Submitting(ready.isCheckOut, ready.idempotencyKey),
        )
      }
      val result = attendanceRepository.submitAttendance(transaction)
      val computedDuration =
        if (ready.isCheckOut) {
          val start = parseShortClockTime(state.checkInTimeLabel)
          val end = parseShortClockTime(nowShort)
          if (start != null && end != null) {
            val crossesMidnight = end.toMinutesOfDay() < start.toMinutesOfDay()
            AttendanceTimeCalculator.formatDuration(
              AttendanceTimeCalculator.calculateDurationMinutes(start, end, crossesMidnight)
            )
          } else {
            state.totalWorkDurationLabel
          }
        } else {
          "0j 1m"
        }
      val nextFlow =
        AttendanceStateReducer.onSubmissionResult(
          isCheckOut = ready.isCheckOut,
          result = result,
          transaction = transaction,
          existingCheckInLabel = state.checkInTimeLabel,
          formattedNow = nowShort,
          computedDuration = computedDuration,
        )
      val nextStatus =
        when (nextFlow) {
          is AttendanceFlowState.PendingVerification -> AttendanceStatus.PENDING_VERIFICATION
          is AttendanceFlowState.CheckedOut -> AttendanceStatus.CHECKED_OUT
          is AttendanceFlowState.CheckedIn -> AttendanceStatus.CHECKED_IN
          else -> state.attendanceStatus
        }
      val updatedHistory =
        state.attendanceHistory.mapIndexed { idx, rec ->
          if (idx == 0) {
            rec.copy(
              timeRange =
                if (ready.isCheckOut) "${state.checkInTimeLabel} – $nowShort" else "$nowShort – --:--",
              subtitle = "${state.workplace.name} • Menunggu validasi server",
              status = AttendanceDayStatus.TODAY,
            )
          } else rec
        }
      _uiState.update {
        it.copy(
          isSubmittingAttendance = false,
          attendanceFlowState = nextFlow,
          attendanceStatus = nextStatus,
          workStatus =
            when (nextStatus) {
              AttendanceStatus.CHECKED_OUT -> WorkStatus.COMPLETED
              AttendanceStatus.CHECKED_IN, AttendanceStatus.PENDING_VERIFICATION -> WorkStatus.WORKING
              AttendanceStatus.NOT_CHECKED_IN -> WorkStatus.NOT_CHECKED_IN
            },
          checkInTimeLabel = if (ready.isCheckOut) it.checkInTimeLabel else nowShort,
          checkOutTimeLabel = if (ready.isCheckOut) nowShort else it.checkOutTimeLabel,
          totalWorkDurationLabel =
            if (nextFlow is AttendanceFlowState.CheckedOut) nextFlow.totalDurationLabel
            else if (nextFlow is AttendanceFlowState.CheckedIn) "0j 1m"
            else it.totalWorkDurationLabel,
          showVerificationSheet = false,
          attendanceHistory = updatedHistory,
          snackbarMessage =
            when (nextFlow) {
              is AttendanceFlowState.PendingVerification -> nextFlow.message
              is AttendanceFlowState.SubmissionFailed -> nextFlow.message
              else -> "Absensi tercatat (pratinjau lokal)."
            },
        )
      }
    }
  }

  /**
   * Synchronizes location-verified check-in or check-out from [EmployeeGeofenceVerificationHost]
   * with the shared personal attendance state shown on Home and Absensi screens.
   */
  fun recordGeofenceAttendanceResult(
    isCheckOut: Boolean,
    evidence: LocationEvidence,
    evaluation: com.example.feature.attendance.geofence.GeofenceEvaluationResult,
  ) {
    val nowShort = shortTimeFormat.format(Date())
    _uiState.update { state ->
      val computedDuration =
        if (isCheckOut) {
          val start = parseShortClockTime(state.checkInTimeLabel)
          val end = parseShortClockTime(nowShort)
          if (start != null && end != null) {
            val crossesMidnight = end.toMinutesOfDay() < start.toMinutesOfDay()
            AttendanceTimeCalculator.formatDuration(
              AttendanceTimeCalculator.calculateDurationMinutes(start, end, crossesMidnight)
            )
          } else {
            state.totalWorkDurationLabel
          }
        } else {
          "0j 1m"
        }

      val nextStatus =
        when {
          evaluation.requiresReview -> AttendanceStatus.PENDING_VERIFICATION
          isCheckOut -> AttendanceStatus.CHECKED_OUT
          else -> AttendanceStatus.CHECKED_IN
        }

      val nextFlow =
        when (nextStatus) {
          AttendanceStatus.PENDING_VERIFICATION ->
            AttendanceFlowState.PendingVerification(
              isCheckOut = isCheckOut,
              message = "Lokasi absensi terkirim untuk tinjauan HR.",
              idempotencyKey = "",
            )
          AttendanceStatus.CHECKED_OUT ->
            AttendanceFlowState.CheckedOut(
              checkInTimeLabel = state.checkInTimeLabel,
              checkOutTimeLabel = nowShort,
              totalDurationLabel = computedDuration,
            )
          AttendanceStatus.CHECKED_IN ->
            AttendanceFlowState.CheckedIn(checkInTimeLabel = nowShort)
          AttendanceStatus.NOT_CHECKED_IN -> state.attendanceFlowState
        }

      val locationTitle = evaluation.matchedLocation?.name ?: state.workplace.name
      val updatedHistory =
        state.attendanceHistory.mapIndexed { idx, rec ->
          if (idx == 0) {
            rec.copy(
              timeRange =
                if (isCheckOut) "${state.checkInTimeLabel} – $nowShort" else "$nowShort – --:--",
              subtitle =
                if (evaluation.requiresReview) "$locationTitle • Tinjauan Lokasi HR"
                else "$locationTitle • GPS Terverifikasi",
              status = AttendanceDayStatus.TODAY,
            )
          } else rec
        }

      state.copy(
        latestLocationEvidence = evidence,
        gpsValidationStatus = evidence.validationStatus,
        gpsDistanceMeters = evidence.distanceMeters,
        gpsAccuracyMeters = evidence.accuracyMeters,
        isGpsValid = evidence.validationStatus == GpsValidationStatus.GPS_OK,
        isUsingRealGps = true,
        gpsStatusNote = evidence.message,
        attendanceStatus = nextStatus,
        workStatus =
          when (nextStatus) {
            AttendanceStatus.CHECKED_OUT -> WorkStatus.COMPLETED
            AttendanceStatus.CHECKED_IN, AttendanceStatus.PENDING_VERIFICATION -> WorkStatus.WORKING
            AttendanceStatus.NOT_CHECKED_IN -> WorkStatus.NOT_CHECKED_IN
          },
        attendanceFlowState = nextFlow,
        checkInTimeLabel = if (isCheckOut) state.checkInTimeLabel else nowShort,
        checkOutTimeLabel = if (isCheckOut) nowShort else state.checkOutTimeLabel,
        totalWorkDurationLabel =
          if (nextStatus == AttendanceStatus.CHECKED_OUT) computedDuration
          else if (nextStatus == AttendanceStatus.CHECKED_IN) "0j 1m"
          else state.totalWorkDurationLabel,
        attendanceHistory = updatedHistory,
        snackbarMessage =
          if (evaluation.requiresReview) "Lokasi absensi terkirim untuk tinjauan HR ($locationTitle)."
          else if (isCheckOut) "Check-out GPS terverifikasi di $locationTitle."
          else "Check-in GPS terverifikasi di $locationTitle.",
      )
    }
  }

  fun submitLeaveRequest(typeName: String, dateRange: String, durationDays: Int, reason: String) {
    val newRequest =
      LeaveRequest(
        id = "lr-${System.currentTimeMillis()}",
        typeName = typeName,
        dateRange = dateRange.ifBlank { "Menunggu tanggal" },
        durationDays = durationDays.coerceAtLeast(1),
        reason = reason.ifBlank { "-" },
        approverName = "Siti Rahmawati",
        delegateName = "Nadya Putri",
        status = LeaveApprovalStatus.PENDING,
        submittedAt = "Baru saja • Pratinjau",
      )
    _uiState.update { state ->
      state.copy(
        leaveRequests = listOf(newRequest) + state.leaveRequests,
        leaveTabId = "ringkasan",
        snackbarMessage = "Pengajuan $typeName ditambahkan di pratinjau UI (menunggu Supabase).",
      )
    }
  }

  fun markAllNotificationsRead() {
    _uiState.update { state ->
      state.copy(
        inboxMessages = state.inboxMessages.map { if (!it.isAnnouncement) it.copy(isUnread = false) else it },
        snackbarMessage = "Semua notifikasi ditandai dibaca (lokal).",
      )
    }
  }

  fun markNotificationRead(id: String) {
    _uiState.update { state ->
      state.copy(inboxMessages = state.inboxMessages.map { if (it.id == id) it.copy(isUnread = false) else it })
    }
  }

  fun setDataViewState(viewState: DataViewState) {
    _uiState.update { it.copy(dataViewState = viewState, homeModalDestination = HomeModalDestination.NONE) }
  }

  fun setWorkStatusForPreview(workStatus: WorkStatus) {
    _uiState.update { state ->
      when (workStatus) {
        WorkStatus.NOT_CHECKED_IN ->
          state.copy(
            workStatus = workStatus,
            attendanceStatus = AttendanceStatus.NOT_CHECKED_IN,
            attendanceFlowState = AttendanceFlowState.NotCheckedIn,
            checkInTimeLabel = "--:--",
            checkOutTimeLabel = "--:--",
            totalWorkDurationLabel = "0j 0m",
            homeModalDestination = HomeModalDestination.NONE,
          )
        WorkStatus.WORKING ->
          state.copy(
            workStatus = workStatus,
            attendanceStatus = AttendanceStatus.CHECKED_IN,
            attendanceFlowState = AttendanceFlowState.CheckedIn("07:32"),
            checkInTimeLabel = "07:32",
            checkOutTimeLabel = "--:--",
            totalWorkDurationLabel = "0j 1m",
            homeModalDestination = HomeModalDestination.NONE,
          )
        WorkStatus.COMPLETED ->
          state.copy(
            workStatus = workStatus,
            attendanceStatus = AttendanceStatus.CHECKED_OUT,
            attendanceFlowState = AttendanceFlowState.CheckedOut("07:32", "17:35", "10j 3m"),
            checkInTimeLabel = "07:32",
            checkOutTimeLabel = "17:35",
            totalWorkDurationLabel = "10j 3m",
            homeModalDestination = HomeModalDestination.NONE,
          )
      }
    }
  }

  fun selectPreviewRole(role: NexRole) {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) {
      _uiState.update {
        it.copy(
          snackbarMessage =
            "Platform Super Admin hanya tersedia melalui aplikasi web terpisah — diblokir di Android.",
        )
      }
      return
    }
    _uiState.update { state ->
      state.copy(
        selectedPreviewRole = role,
        employee = state.employee.copy(activeRole = role),
        snackbarMessage = "Pratinjau peran diubah ke ${role.displayName} (${role.scopeLabel}).",
      )
    }
  }

  fun applyAuthorizedTenantContext(tenantId: String, companyName: String, role: NexRole) {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) {
      showMessage("Platform Super Admin diblokir pada klien Android.")
      return
    }
    _uiState.update { state ->
      state.copy(
        tenant = state.tenant.copy(id = tenantId, companyName = companyName),
        selectedPreviewRole = role,
        employee = state.employee.copy(activeRole = role),
        profileSubDestination = ProfileSubDestination.NONE,
        snackbarMessage = "Konteks aktif: $companyName (${role.displayName}).",
      )
    }
  }

  fun applyAuthorizedSession(session: com.example.core.auth.UnifiedAuthSession, isSupabaseConnected: Boolean) {
    val membership = session.activeMembership ?: return
    if (membership.role == NexRole.PLATFORM_SUPER_ADMIN) {
      showMessage("Platform Super Admin diblokir pada klien Android.")
      return
    }
    val cleanFullName = session.fullName.ifBlank { "Pengguna NexHR" }
    val firstWord = cleanFullName.trim().substringBefore(" ").ifBlank { cleanFullName }
    val initials =
      cleanFullName.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .joinToString("") { it.first().uppercaseChar().toString() }
        .ifBlank { "NH" }
    _uiState.update { state ->
      state.copy(
        isSupabaseConnected = isSupabaseConnected,
        tenant =
          state.tenant.copy(
            id = membership.tenantId,
            companyName = membership.tenantName.ifBlank { state.tenant.companyName },
          ),
        selectedPreviewRole = membership.role,
        employee =
          state.employee.copy(
            id = membership.linkedEmployeeId ?: session.authUserId,
            fullName = cleanFullName,
            firstName = firstWord,
            initials = initials,
            email = session.email.ifBlank { state.employee.email },
            activeRole = membership.role,
          ),
      )
    }
  }

  fun clearSessionOnLogout() {
    _uiState.value =
      NexUiState(
        liveClockText = _uiState.value.liveClockText,
        isSupabaseConnected = _uiState.value.isSupabaseConnected,
      )
  }

  fun refreshData() {
    _uiState.update {
      it.copy(
        dataViewState = DataViewState.SUCCESS,
        snackbarMessage = "Tampilan diperbarui. Backend Supabase belum terhubung (Phase UI-02).",
      )
    }
  }

  fun showMessage(message: String) = _uiState.update { it.copy(snackbarMessage = message) }

  fun clearSnackbar() = _uiState.update { it.copy(snackbarMessage = null) }

  private fun parseShortClockTime(value: String): AttendanceClockTime? {
    val parts = value.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return AttendanceClockTime(h, m)
  }
}
