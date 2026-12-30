package com.example

import com.example.core.location.GeofenceEvaluator
import com.example.core.network.EmployeeHomeDto
import com.example.core.network.SupabaseConfig
import com.example.core.network.SupabaseErrorMapper
import com.example.core.network.toDomain
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.domain.AttendanceStateReducer
import com.example.feature.dashboard.data.PreviewAttendanceRepository
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.AttendanceTransaction
import com.example.feature.dashboard.domain.AttendanceVerification
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.SelfieEvidence
import com.example.feature.dashboard.domain.Workplace
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi01CTest {

  private val workplace =
    Workplace(
      id = "wp-1",
      name = "Jakarta HQ",
      address = "Menara Sudirman, Jakarta",
      latitude = -6.2246,
      longitude = 106.8098,
      geofenceRadiusMeters = 100,
      maxAccuracyMeters = 50,
      requireSelfie = true,
    )

  @Test
  fun geofence_validates_inside_radius_low_accuracy_outside_stale_and_null() {
    val now = 1_000_000L
    val valid = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 20f, now - 5_000L, now, "gps")
    assertEquals(GpsValidationStatus.GPS_OK, valid.validationStatus)

    val outside = GeofenceEvaluator.evaluate(workplace, -6.2300, 106.8098, 15f, now - 5_000L, now, "gps")
    assertEquals(GpsValidationStatus.OUTSIDE_GEOFENCE, outside.validationStatus)

    val lowAcc = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 80f, now - 5_000L, now, "network")
    assertEquals(GpsValidationStatus.LOW_ACCURACY, lowAcc.validationStatus)

    val stale = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 15f, now - 200_000L, now, "gps")
    assertEquals(GpsValidationStatus.UNAVAILABLE, stale.validationStatus)

    val missing = GeofenceEvaluator.evaluate(workplace, null, null, null, null, now, null)
    assertEquals(GpsValidationStatus.UNAVAILABLE, missing.validationStatus)
  }

  @Test
  fun state_machine_prevents_second_checkout_and_requires_selfie() {
    assertEquals(false, AttendanceStateReducer.nextIsCheckOut(AttendanceStatus.NOT_CHECKED_IN))
    assertEquals(true, AttendanceStateReducer.nextIsCheckOut(AttendanceStatus.CHECKED_IN))
    assertNull(AttendanceStateReducer.nextIsCheckOut(AttendanceStatus.CHECKED_OUT))
    assertFalse(
      AttendanceStateReducer.isTransitionAllowedForStart(
        AttendanceFlowState.Submitting(false, "key-1"),
        AttendanceStatus.NOT_CHECKED_IN,
      )
    )

    val now = 1_000_000L
    val validGps = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 20f, now, now, "gps")
    val awaiting = AttendanceStateReducer.evaluateLocation(false, validGps, requireSelfie = true)
    assertTrue(awaiting is AttendanceFlowState.AwaitingSelfie)
    assertFalse(AttendanceStateReducer.canConfirmSubmission(awaiting, requireSelfie = true, hasActiveSubmission = false))

    val selfie = SelfieEvidence("/tmp/selfie.jpg", now, isCaptured = true, faceDetectionImplemented = false, statusMessage = "OK")
    val ready = AttendanceStateReducer.onSelfieCaptured(false, validGps, selfie)
    assertTrue(ready is AttendanceFlowState.ReadyToSubmit)
    assertTrue(AttendanceStateReducer.canConfirmSubmission(ready, requireSelfie = true, hasActiveSubmission = false))
    assertFalse(AttendanceStateReducer.canConfirmSubmission(ready, requireSelfie = true, hasActiveSubmission = true))
  }

  @Test
  fun state_machine_handles_pending_and_failed_submissions() {
    val now = 1_000_000L
    val loc = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 18f, now, now, "gps")
    val tx = AttendanceTransaction("idem-123", false, "wp-1", now, loc, null)
    val pending =
      AttendanceStateReducer.onSubmissionResult(
        isCheckOut = false,
        result = Result.success(AttendanceVerification(tx, acceptedByServer = false, isPendingSync = true, serverMessage = "Menunggu")),
        transaction = tx,
        existingCheckInLabel = "--:--",
        formattedNow = "08:00",
        computedDuration = "0j 0m",
      )
    assertTrue(pending is AttendanceFlowState.PendingVerification)

    val failed =
      AttendanceStateReducer.onSubmissionResult(
        isCheckOut = false,
        result = Result.failure(RuntimeException("Network down")),
        transaction = tx,
        existingCheckInLabel = "--:--",
        formattedNow = "08:00",
        computedDuration = "0j 0m",
      )
    assertTrue(failed is AttendanceFlowState.SubmissionFailed)
  }

  @Test
  fun preview_attendance_repo_blocks_duplicate_idempotency_key() = runTest {
    val repo = PreviewAttendanceRepository()
    val now = 1_000_000L
    val loc = GeofenceEvaluator.evaluate(workplace, -6.2246, 106.8098, 18f, now, now, "gps")
    val tx = AttendanceTransaction("dup-key-1", false, "wp-1", now, loc, null)
    assertTrue(repo.submitAttendance(tx).isSuccess)
    assertTrue(repo.submitAttendance(tx).isFailure)
  }

  @Test
  fun supabase_dto_mapper_and_error_mapper_behave_safely() {
    assertFalse(SupabaseConfig("", "").isConfigured)
    assertTrue(SupabaseConfig("https://xyz.supabase.co", "anon-key").isConfigured)
    assertTrue(SupabaseErrorMapper.toUserMessage(409, null).contains("sudah tercatat"))
    assertTrue(SupabaseErrorMapper.toUserMessage(403, null).contains("izin"))

    val dto =
      EmployeeHomeDto(
        tenant_id = "t1",
        company_name = "PT Test",
        employee_id = "e1",
        full_name = "Budi Santoso",
        first_name = "Budi",
        initials = "BS",
        nip = "001",
        department = "Produk",
        position = "Designer",
        workplace_id = "w1",
        workplace_name = "HQ",
        workplace_address = "Jakarta",
        workplace_lat = -6.2,
        workplace_lng = 106.8,
        geofence_radius_m = 100,
        shift_id = "s1",
        shift_name = "Pagi",
        shift_start = "09:00",
        shift_end = "17:30",
        date_label = "Minggu",
        attendance_status = "CHECKED_IN",
      )
    val domain = dto.toDomain()
    assertEquals(AttendanceStatus.CHECKED_IN, domain.attendanceSummary.status)
    assertFalse(domain.isPreviewData)
  }
}
