package com.example.feature.attendance.domain

import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.AttendanceTransaction
import com.example.feature.dashboard.domain.AttendanceVerification
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.SelfieEvidence
import java.util.UUID

/**
 * Deterministic state machine governing Employee check-in/check-out verification.
 * Prevents double taps, duplicate check-ins, check-out without check-in, and repeat check-outs.
 */
sealed interface AttendanceFlowState {
  data object NotCheckedIn : AttendanceFlowState

  data class CheckingLocation(val isCheckOut: Boolean) : AttendanceFlowState

  data class LocationInvalid(
    val isCheckOut: Boolean,
    val evidence: LocationEvidence,
  ) : AttendanceFlowState

  data class AwaitingSelfie(
    val isCheckOut: Boolean,
    val location: LocationEvidence,
  ) : AttendanceFlowState

  data class CapturingSelfie(
    val isCheckOut: Boolean,
    val location: LocationEvidence,
  ) : AttendanceFlowState

  data class ReadyToSubmit(
    val isCheckOut: Boolean,
    val location: LocationEvidence,
    val selfie: SelfieEvidence?,
    val idempotencyKey: String,
  ) : AttendanceFlowState

  data class Submitting(
    val isCheckOut: Boolean,
    val idempotencyKey: String,
  ) : AttendanceFlowState

  data class PendingVerification(
    val isCheckOut: Boolean,
    val message: String,
    val idempotencyKey: String,
  ) : AttendanceFlowState

  data class CheckedIn(
    val checkInTimeLabel: String,
    val idempotencyKey: String? = null,
  ) : AttendanceFlowState

  data class CheckedOut(
    val checkInTimeLabel: String,
    val checkOutTimeLabel: String,
    val totalDurationLabel: String,
  ) : AttendanceFlowState

  data class SubmissionFailed(
    val isCheckOut: Boolean,
    val message: String,
    val retryableTransaction: AttendanceTransaction? = null,
  ) : AttendanceFlowState
}

object AttendanceStateReducer {

  private val PLACEHOLDER_SELFIE_MARKERS =
    listOf("placeholder", "mock", "fake", "dummy", "sample", "stub", "not_captured", "demo_avatar")

  /**
   * Ensures selfie evidence points to a non-empty real captured image path,
   * explicitly rejecting blank or placeholder/mock assets as genuine evidence.
   */
  fun isValidSelfieEvidence(selfie: SelfieEvidence?): Boolean {
    if (selfie == null || !selfie.isCaptured) return false
    val path = selfie.localFilePath?.trim().orEmpty()
    if (path.isBlank()) return false
    val lower = path.lowercase()
    return PLACEHOLDER_SELFIE_MARKERS.none { lower.contains(it) }
  }

  fun isTransitionAllowedForStart(current: AttendanceFlowState, currentStatus: AttendanceStatus): Boolean {
    return when (current) {
      is AttendanceFlowState.Submitting,
      is AttendanceFlowState.CheckingLocation,
      is AttendanceFlowState.CapturingSelfie,
      is AttendanceFlowState.PendingVerification,
      is AttendanceFlowState.CheckedOut -> false
      else -> currentStatus != AttendanceStatus.CHECKED_OUT && currentStatus != AttendanceStatus.PENDING_VERIFICATION
    }
  }

  fun nextIsCheckOut(currentStatus: AttendanceStatus): Boolean? =
    when (currentStatus) {
      AttendanceStatus.NOT_CHECKED_IN -> false
      AttendanceStatus.CHECKED_IN -> true
      AttendanceStatus.PENDING_VERIFICATION,
      AttendanceStatus.CHECKED_OUT -> null
    }

  fun evaluateLocation(
    isCheckOut: Boolean,
    evidence: LocationEvidence,
    requireSelfie: Boolean,
    existingSelfie: SelfieEvidence? = null,
  ): AttendanceFlowState {
    if (evidence.validationStatus != GpsValidationStatus.GPS_OK) {
      return AttendanceFlowState.LocationInvalid(isCheckOut = isCheckOut, evidence = evidence)
    }
    return if (requireSelfie && !isValidSelfieEvidence(existingSelfie)) {
      AttendanceFlowState.AwaitingSelfie(isCheckOut = isCheckOut, location = evidence)
    } else {
      AttendanceFlowState.ReadyToSubmit(
        isCheckOut = isCheckOut,
        location = evidence,
        selfie = existingSelfie,
        idempotencyKey = UUID.randomUUID().toString(),
      )
    }
  }

  fun onSelfieCaptured(
    isCheckOut: Boolean,
    location: LocationEvidence,
    selfie: SelfieEvidence,
  ): AttendanceFlowState {
    if (location.validationStatus != GpsValidationStatus.GPS_OK) {
      return AttendanceFlowState.LocationInvalid(isCheckOut = isCheckOut, evidence = location)
    }
    if (!isValidSelfieEvidence(selfie)) {
      return AttendanceFlowState.AwaitingSelfie(isCheckOut = isCheckOut, location = location)
    }
    return AttendanceFlowState.ReadyToSubmit(
      isCheckOut = isCheckOut,
      location = location,
      selfie = selfie,
      idempotencyKey = UUID.randomUUID().toString(),
    )
  }

  fun canConfirmSubmission(
    state: AttendanceFlowState,
    requireSelfie: Boolean,
    hasActiveSubmission: Boolean,
  ): Boolean {
    if (hasActiveSubmission) return false
    if (state !is AttendanceFlowState.ReadyToSubmit) return false
    if (state.location.validationStatus != GpsValidationStatus.GPS_OK) return false
    if (requireSelfie && !isValidSelfieEvidence(state.selfie)) return false
    return true
  }

  fun onSubmissionResult(
    isCheckOut: Boolean,
    result: Result<AttendanceVerification>,
    transaction: AttendanceTransaction,
    existingCheckInLabel: String,
    formattedNow: String,
    computedDuration: String,
  ): AttendanceFlowState {
    val verification =
      result.getOrElse { error ->
        return AttendanceFlowState.SubmissionFailed(
          isCheckOut = isCheckOut,
          message = error.localizedMessage ?: "Gagal mengirim absensi. Periksa koneksi Anda.",
          retryableTransaction = transaction,
        )
      }
    return when {
      verification.isPendingSync || !verification.acceptedByServer ->
        AttendanceFlowState.PendingVerification(
          isCheckOut = isCheckOut,
          message = verification.serverMessage,
          idempotencyKey = transaction.idempotencyKey,
        )
      isCheckOut ->
        AttendanceFlowState.CheckedOut(
          checkInTimeLabel = existingCheckInLabel,
          checkOutTimeLabel = formattedNow,
          totalDurationLabel = computedDuration,
        )
      else ->
        AttendanceFlowState.CheckedIn(
          checkInTimeLabel = formattedNow,
          idempotencyKey = transaction.idempotencyKey,
        )
    }
  }
}
