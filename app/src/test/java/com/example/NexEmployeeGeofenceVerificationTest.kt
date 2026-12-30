package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.geofence.EmployeeGeofenceVerificationContent
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.GeofenceEvaluationResult
import com.example.feature.attendance.geofence.GeofencePolicy
import com.example.feature.attendance.geofence.GeofenceVerificationUiState
import com.example.feature.attendance.geofence.GeofenceVerificationViewModel
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.attendance.geofence.LocationSnapshot
import com.example.feature.attendance.geofence.NexGeofenceRepository
import com.example.feature.attendance.geofence.SpoofingRiskEvaluation
import com.example.feature.attendance.geofence.SpoofingRiskSignal
import com.example.feature.attendance.geofence.WorkLocation
import com.example.feature.attendance.geofence.WorkLocationType
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.Workplace
import com.example.feature.employee.presentation.NexViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexEmployeeGeofenceVerificationTest {

  @get:Rule val composeTestRule = createComposeRule()

  private val hqLocation =
    WorkLocation(
      id = "wp-hq",
      tenantId = "tenant-01",
      name = "Jakarta HQ",
      type = WorkLocationType.HEAD_OFFICE,
      address = "Menara Sudirman, Jakarta",
      latitude = -6.2246,
      longitude = 106.8098,
      geofenceRadiusMeters = 100,
      maxAccuracyMeters = 50,
      timezoneId = "Asia/Jakarta",
    )

  private val branchLocation =
    WorkLocation(
      id = "wp-bdg",
      tenantId = "tenant-01",
      name = "Bandung Hub",
      type = WorkLocationType.BRANCH,
      address = "Jl. Braga, Bandung",
      latitude = -6.9175,
      longitude = 107.6191,
      geofenceRadiusMeters = 120,
      maxAccuracyMeters = 50,
      timezoneId = "Asia/Jakarta",
    )

  @Test
  fun permission_required_state_blocks_submit_and_prompts_permission() {
    var permissionRequested = false
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(hqLocation),
        selectedLocationId = hqLocation.id,
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.PERMISSION_REQUIRED,
            message = "Izin lokasi diperlukan untuk verifikasi kehadiran.",
          ),
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = {},
          onRequestLocationPermission = { permissionRequested = true },
          onOpenLocationSettings = {},
          onRefreshGps = {},
          onSelectLocation = {},
          onSubmit = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geofence_submit_button").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("geofence_permission_cta").performScrollTo().assertIsDisplayed().performClick()
    assertTrue(permissionRequested)
  }

  @Test
  fun gps_disabled_state_shows_open_settings_cta_and_disables_submit() {
    var settingsOpened = false
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(hqLocation),
        selectedLocationId = hqLocation.id,
        hasAnyLocationPermission = true,
        isGpsEnabled = false,
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.GPS_DISABLED,
            isPrecisePermission = true,
            isGpsEnabled = false,
            message = "Layanan GPS perangkat tidak aktif.",
          ),
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = {},
          onRequestLocationPermission = {},
          onOpenLocationSettings = { settingsOpened = true },
          onRefreshGps = {},
          onSelectLocation = {},
          onSubmit = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geofence_submit_button").assertIsNotEnabled()
    composeTestRule.onNodeWithTag("geofence_settings_cta").performScrollTo().assertIsDisplayed().performClick()
    assertTrue(settingsOpened)
  }

  @Test
  fun inside_geofence_valid_fix_enables_checkin_and_displays_metrics() {
    var submitted = false
    var refreshed = false
    var backPressed = false
    val eval =
      GeofenceEvaluationResult(
        decision = GeofenceDecision.INSIDE_GEOFENCE,
        accepted = true,
        requiresReview = false,
        reason = "Dalam radius Jakarta HQ (28m).",
        matchedLocation = hqLocation,
        distanceMeters = 28,
        configuredRadiusMeters = 100,
        accuracyMeters = 12f,
        serverRecordedAtEpochMs = 1_767_000_000_000L,
      )
    val state =
      GeofenceVerificationUiState(
        isCheckOut = false,
        assignedLocations = listOf(hqLocation, branchLocation),
        selectedLocationId = hqLocation.id,
        hasAnyLocationPermission = true,
        hasPreciseLocationPermission = true,
        isGpsEnabled = true,
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
            latitude = -6.2248,
            longitude = 106.8099,
            accuracyMeters = 12f,
            ageSeconds = 4,
            provider = "fused",
            isPrecisePermission = true,
            isGpsEnabled = true,
          ),
        evaluation = eval,
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = { backPressed = true },
          onRequestLocationPermission = {},
          onOpenLocationSettings = {},
          onRefreshGps = { refreshed = true },
          onSelectLocation = {},
          onSubmit = { submitted = true },
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geofence_radar_canvas").assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_location_chip_${branchLocation.id}").assertIsDisplayed()
    composeTestRule.onNodeWithText("±12 meter", substring = true).performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_submit_button").assertIsEnabled().performClick()
    composeTestRule.onNodeWithTag("geofence_refresh_button").performClick()
    composeTestRule.onNodeWithTag("geofence_back_button").performClick()
    assertTrue(submitted)
    assertTrue(refreshed)
    assertTrue(backPressed)
  }

  @Test
  fun outside_geofence_and_low_accuracy_disable_submit() {
    val outsideEval =
      GeofenceEvaluationResult(
        decision = GeofenceDecision.OUTSIDE_GEOFENCE,
        accepted = false,
        requiresReview = false,
        reason = "Di luar radius Jakarta HQ (450m dari batas 100m).",
        matchedLocation = hqLocation,
        distanceMeters = 450,
        configuredRadiusMeters = 100,
        accuracyMeters = 15f,
        serverRecordedAtEpochMs = 1_767_000_000_000L,
      )
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(hqLocation),
        selectedLocationId = hqLocation.id,
        hasAnyLocationPermission = true,
        hasPreciseLocationPermission = true,
        isGpsEnabled = true,
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
            latitude = -6.2286,
            longitude = 106.8098,
            accuracyMeters = 15f,
            ageSeconds = 5,
            provider = "gps",
            isPrecisePermission = true,
            isGpsEnabled = true,
          ),
        evaluation = outsideEval,
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = {},
          onRequestLocationPermission = {},
          onOpenLocationSettings = {},
          onRefreshGps = {},
          onSelectLocation = {},
          onSubmit = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithText("Di Luar Area").assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_submit_button").assertIsNotEnabled()
  }

  @Test
  fun mock_location_indicator_shows_non_accusatory_warning_banner() {
    val eval =
      GeofenceEvaluationResult(
        decision = GeofenceDecision.LOCATION_REQUIRES_REVIEW,
        accepted = true,
        requiresReview = true,
        reason = "Tercatat indikator lokasi tiruan; diperlukan tinjauan tambahan.",
        matchedLocation = hqLocation,
        distanceMeters = 20,
        configuredRadiusMeters = 100,
        accuracyMeters = 10f,
        riskEvaluation =
          SpoofingRiskEvaluation(
            riskScore = 50,
            signals = listOf(SpoofingRiskSignal.MOCK_LOCATION_FLAG),
            requiresReview = true,
            summary = "Diperlukan tinjauan tambahan.",
          ),
        serverRecordedAtEpochMs = 1_767_000_000_000L,
      )
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(hqLocation),
        selectedLocationId = hqLocation.id,
        policy = GeofencePolicy(id = "pol-1", tenantId = "tenant-01"),
        hasAnyLocationPermission = true,
        hasPreciseLocationPermission = true,
        isGpsEnabled = true,
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
            latitude = -6.2246,
            longitude = 106.8099,
            accuracyMeters = 10f,
            ageSeconds = 2,
            provider = "gps",
            isPrecisePermission = true,
            isGpsEnabled = true,
            isMockSuspected = true,
          ),
        evaluation = eval,
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = {},
          onRequestLocationPermission = {},
          onOpenLocationSettings = {},
          onRefreshGps = {},
          onSelectLocation = {},
          onSubmit = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geofence_mock_warning_banner").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithText("Kirim untuk Tinjauan").assertIsDisplayed()
  }

  @Test
  fun viewmodel_evaluates_inside_and_outside_snapshots_accurately() = runBlocking {
    val vm = GeofenceVerificationViewModel()
    val actor =
      AttendanceActorContext(
        authUserId = "emp-01",
        tenantId = "tenant-01",
        companyName = "PT Test",
        role = NexRole.EMPLOYEE,
        fullName = "Budi Santoso",
        employeeId = "emp-01",
      )
    val workplace =
      Workplace(
        id = "wp-hq",
        name = "Jakarta HQ",
        address = "Menara Sudirman",
        latitude = -6.2246,
        longitude = 106.8098,
        geofenceRadiusMeters = 100,
        maxAccuracyMeters = 50,
        timezoneId = "Asia/Jakarta",
        timezoneLabel = "WIB",
        requireSelfie = false,
      )

    vm.configure(
      actor = actor,
      fallbackWorkplace = workplace,
      isCheckOut = false,
      hasAnyPermission = true,
      hasPrecisePermission = true,
      isGpsEnabled = true,
    )

    // Inside geofence
    vm.applySnapshotAndEvaluate(
      LocationSnapshot(
        acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
        latitude = -6.2246,
        longitude = 106.8099,
        accuracyMeters = 10f,
        ageSeconds = 3,
        provider = "fused",
        isPrecisePermission = true,
        isGpsEnabled = true,
      )
    )
    assertNotNull(vm.uiState.value.evaluation)
    assertEquals(GeofenceDecision.INSIDE_GEOFENCE, vm.uiState.value.evaluation?.decision)
    assertTrue(vm.uiState.value.canSubmit)

    // Outside geofence
    vm.applySnapshotAndEvaluate(
      LocationSnapshot(
        acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
        latitude = -6.2300,
        longitude = 106.8098,
        accuracyMeters = 10f,
        ageSeconds = 3,
        provider = "fused",
        isPrecisePermission = true,
        isGpsEnabled = true,
      )
    )
    assertEquals(GeofenceDecision.OUTSIDE_GEOFENCE, vm.uiState.value.evaluation?.decision)
    assertFalse(vm.uiState.value.canSubmit)
  }

  @Test
  fun multi_location_selection_reevaluates_radius_and_eligibility_for_chosen_workplace() = runBlocking {
    val repo = NexGeofenceRepository()
    val admin =
      AttendanceActorContext(
        authUserId = "adm-01",
        tenantId = "tenant-01",
        companyName = "PT Test",
        role = NexRole.HR_ADMIN,
        fullName = "Admin HR",
        employeeId = "adm-01",
      )
    val actor =
      AttendanceActorContext(
        authUserId = "emp-01",
        tenantId = "tenant-01",
        companyName = "PT Test",
        role = NexRole.EMPLOYEE,
        fullName = "Budi Santoso",
        employeeId = "emp-01",
      )
    repo.upsertWorkLocation(admin, hqLocation).getOrThrow()
    repo.upsertWorkLocation(admin, branchLocation).getOrThrow()
    repo.assignEmployeeLocation(admin, "emp-01", hqLocation.id, isPrimary = true).getOrThrow()
    repo.assignEmployeeLocation(admin, "emp-01", branchLocation.id, isPrimary = false).getOrThrow()

    val vm = GeofenceVerificationViewModel(repository = repo)
    vm.configure(
      actor = actor,
      fallbackWorkplace =
        Workplace(
          id = hqLocation.id,
          name = hqLocation.name,
          address = hqLocation.address,
          latitude = hqLocation.latitude,
          longitude = hqLocation.longitude,
          geofenceRadiusMeters = hqLocation.geofenceRadiusMeters,
          maxAccuracyMeters = hqLocation.maxAccuracyMeters,
          timezoneId = hqLocation.timezoneId,
          timezoneLabel = "WIB",
          requireSelfie = false,
        ),
      isCheckOut = false,
      hasAnyPermission = true,
      hasPrecisePermission = true,
      isGpsEnabled = true,
    )

    // GPS at Jakarta HQ -> initially inside Jakarta HQ
    vm.applySnapshotAndEvaluate(
      LocationSnapshot(
        acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
        latitude = -6.2246,
        longitude = 106.8099,
        accuracyMeters = 10f,
        ageSeconds = 2,
        provider = "fused",
        isPrecisePermission = true,
        isGpsEnabled = true,
      )
    )
    assertEquals(hqLocation.id, vm.uiState.value.evaluation?.matchedLocation?.id)
    assertEquals(GeofenceDecision.INSIDE_GEOFENCE, vm.uiState.value.evaluation?.decision)
    assertTrue(vm.uiState.value.canSubmit)

    // Switching chip to Bandung Hub immediately re-evaluates against Bandung Hub -> outside radius
    vm.selectLocation(branchLocation.id)
    assertEquals(branchLocation.id, vm.uiState.value.selectedLocationId)
    assertEquals(branchLocation.id, vm.uiState.value.evaluation?.matchedLocation?.id)
    assertEquals(GeofenceDecision.OUTSIDE_GEOFENCE, vm.uiState.value.evaluation?.decision)
    assertFalse(vm.uiState.value.canSubmit)

    // Switching back to Jakarta HQ restores INSIDE_GEOFENCE and enables submit
    vm.selectLocation(hqLocation.id)
    assertEquals(hqLocation.id, vm.uiState.value.evaluation?.matchedLocation?.id)
    assertEquals(GeofenceDecision.INSIDE_GEOFENCE, vm.uiState.value.evaluation?.decision)
    assertTrue(vm.uiState.value.canSubmit)
  }

  @Test
  fun completed_attendance_guard_displays_banner_and_blocks_submit() {
    val eval =
      GeofenceEvaluationResult(
        decision = GeofenceDecision.INSIDE_GEOFENCE,
        accepted = true,
        requiresReview = false,
        reason = "Dalam radius Jakarta HQ (15m).",
        matchedLocation = hqLocation,
        distanceMeters = 15,
        configuredRadiusMeters = 100,
        accuracyMeters = 10f,
        serverRecordedAtEpochMs = 1_767_000_000_000L,
      )
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(hqLocation),
        selectedLocationId = hqLocation.id,
        hasAnyLocationPermission = true,
        hasPreciseLocationPermission = true,
        isGpsEnabled = true,
        isAttendanceAlreadyCompleted = true,
        attendanceCompletedReason = "Check-in & check-out hari ini sudah selesai.",
        snapshot =
          LocationSnapshot(
            acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
            latitude = -6.2246,
            longitude = 106.8098,
            accuracyMeters = 10f,
            ageSeconds = 2,
            provider = "fused",
            isPrecisePermission = true,
            isGpsEnabled = true,
          ),
        evaluation = eval,
      )

    composeTestRule.setContent {
      NexHRTheme {
        EmployeeGeofenceVerificationContent(
          uiState = state,
          onBack = {},
          onRequestLocationPermission = {},
          onOpenLocationSettings = {},
          onRefreshGps = {},
          onSelectLocation = {},
          onSubmit = {},
        )
      }
    }

    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("geofence_radius_validation_card").assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_already_completed_banner").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_submit_button").assertIsNotEnabled()
  }

  @Test
  fun nex_viewmodel_records_geofence_checkin_and_checkout_state_sync() {
    val nexVm = NexViewModel()
    val evidence =
      LocationEvidence(
        latitude = -6.2246,
        longitude = 106.8098,
        accuracyMeters = 10f,
        deviceTimestampMs = 1_767_000_000_000L,
        provider = "fused",
        distanceMeters = 18,
        geofenceRadiusMeters = 100,
        validationStatus = GpsValidationStatus.GPS_OK,
        message = "Dalam radius Jakarta HQ (18m)",
      )
    val eval =
      GeofenceEvaluationResult(
        decision = GeofenceDecision.INSIDE_GEOFENCE,
        accepted = true,
        requiresReview = false,
        reason = "Dalam area Jakarta HQ (18m).",
        matchedLocation = hqLocation,
        distanceMeters = 18,
        configuredRadiusMeters = 100,
        accuracyMeters = 10f,
        serverRecordedAtEpochMs = 1_767_000_000_000L,
      )

    nexVm.recordGeofenceAttendanceResult(isCheckOut = false, evidence = evidence, evaluation = eval)
    assertEquals(AttendanceStatus.CHECKED_IN, nexVm.uiState.value.attendanceStatus)
    assertTrue(nexVm.uiState.value.isGpsValid)
    assertEquals(18, nexVm.uiState.value.gpsDistanceMeters)

    nexVm.recordGeofenceAttendanceResult(isCheckOut = true, evidence = evidence, evaluation = eval)
    assertEquals(AttendanceStatus.CHECKED_OUT, nexVm.uiState.value.attendanceStatus)
    assertFalse(nexVm.uiState.value.checkOutTimeLabel == "--:--")
  }

  @Test
  fun reconfiguring_for_checkout_clears_previous_checkin_submission_banner() = runBlocking {
    val vm = GeofenceVerificationViewModel()
    val actor =
      AttendanceActorContext(
        authUserId = "emp-01",
        tenantId = "tenant-01",
        companyName = "PT Test",
        role = NexRole.EMPLOYEE,
        fullName = "Budi Santoso",
        employeeId = "emp-01",
      )
    val workplace =
      Workplace(
        id = hqLocation.id,
        name = hqLocation.name,
        address = hqLocation.address,
        latitude = hqLocation.latitude,
        longitude = hqLocation.longitude,
        geofenceRadiusMeters = hqLocation.geofenceRadiusMeters,
        maxAccuracyMeters = hqLocation.maxAccuracyMeters,
        timezoneId = hqLocation.timezoneId,
        timezoneLabel = "WIB",
        requireSelfie = false,
      )
    vm.configure(
      actor = actor,
      fallbackWorkplace = workplace,
      isCheckOut = false,
      hasAnyPermission = true,
      hasPrecisePermission = true,
      isGpsEnabled = true,
    )
    vm.applySnapshotAndEvaluate(
      LocationSnapshot(
        acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
        latitude = -6.2246,
        longitude = 106.8099,
        accuracyMeters = 10f,
        ageSeconds = 2,
        provider = "fused",
        isPrecisePermission = true,
        isGpsEnabled = true,
      )
    )
    assertTrue(vm.uiState.value.canSubmit)

    var completedCalled = false
    vm.submitVerifiedLocationAttendance(onCompleted = { _, _ -> completedCalled = true })
    kotlinx.coroutines.delay(50)
    assertTrue(completedCalled)
    assertNotNull(vm.uiState.value.submitSuccessMessage)
    assertFalse(vm.uiState.value.canSubmit)

    // Reconfiguring for Check-out resets the check-in banner and allows Check-out
    vm.configure(
      actor = actor,
      fallbackWorkplace = workplace,
      isCheckOut = true,
      hasAnyPermission = true,
      hasPrecisePermission = true,
      isGpsEnabled = true,
    )
    assertEquals(null, vm.uiState.value.submitSuccessMessage)
    assertTrue(vm.uiState.value.isCheckOut)
    assertTrue(vm.uiState.value.canSubmit)
  }
}
