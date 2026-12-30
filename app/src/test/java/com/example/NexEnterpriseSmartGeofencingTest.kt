package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.location.GeofenceEvaluator
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.geofence.AttendanceLocationEvent
import com.example.feature.attendance.geofence.EmployeeGeofenceVerificationContent
import com.example.feature.attendance.geofence.EncryptedOfflineGeofenceQueue
import com.example.feature.attendance.geofence.GeoPoint
import com.example.feature.attendance.geofence.GeofenceAuditLog
import com.example.feature.attendance.geofence.GeofenceBoundaryState
import com.example.feature.attendance.geofence.GeofenceCoreEngine
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.GeofenceDirectoryState
import com.example.feature.attendance.geofence.GeofenceEvaluationResult
import com.example.feature.attendance.geofence.GeofenceFraudEvent
import com.example.feature.attendance.geofence.GeofenceGeometryType
import com.example.feature.attendance.geofence.GeofenceGeospatialEngine
import com.example.feature.attendance.geofence.GeofencePolicy
import com.example.feature.attendance.geofence.GeofencePolicyAction
import com.example.feature.attendance.geofence.GeofenceRejectedException
import com.example.feature.attendance.geofence.GeofenceVerificationUiState
import com.example.feature.attendance.geofence.GeofenceVersionRecord
import com.example.feature.attendance.geofence.GpsConfidenceLevel
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.attendance.geofence.LocationEventType
import com.example.feature.attendance.geofence.LocationReviewStatus
import com.example.feature.attendance.geofence.LocationSample
import com.example.feature.attendance.geofence.LocationSnapshot
import com.example.feature.attendance.geofence.NexGeofenceRepository
import com.example.feature.attendance.geofence.OfflineSubmissionStatus
import com.example.feature.attendance.geofence.PlayIntegritySignalStatus
import com.example.feature.attendance.geofence.RiskLevel
import com.example.feature.attendance.geofence.SmartGeofenceResult
import com.example.feature.attendance.geofence.SpoofingRiskEvaluation
import com.example.feature.attendance.geofence.SpoofingRiskSignal
import com.example.feature.attendance.geofence.UnconfiguredPlayIntegrityVerifier
import com.example.feature.attendance.geofence.WorkLocation
import com.example.feature.attendance.geofence.WorkLocationType
import com.example.feature.attendance.geofence.WorkLocationsManagementScreen
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Comprehensive 24-category verification suite for:
 * NEXHR INDONESIA — Enterprise Smart Geofencing & Location Intelligence Engine
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexEnterpriseSmartGeofencingTest {

  @get:Rule val composeTestRule = createComposeRule()

  private var nowMs = 1_781_500_000_000L // 2026-06-15 deterministic clock (after 2026-01-01 effectiveDateIso)
  private val engine = GeofenceCoreEngine(serverClockMs = { nowMs })

  private val tenantA = "tenant-a"
  private val tenantB = "tenant-b"

  private val adminA =
    AttendanceActorContext(
      authUserId = "uid-admin-a",
      tenantId = tenantA,
      companyName = "PT NexHR Nusantara",
      role = NexRole.TENANT_ADMIN,
      fullName = "Admin A",
    )

  private val hrA =
    AttendanceActorContext(
      authUserId = "uid-hr-a",
      tenantId = tenantA,
      companyName = "PT NexHR Nusantara",
      role = NexRole.HR_MANAGER,
      fullName = "HR A",
    )

  private val employeeA =
    AttendanceActorContext(
      authUserId = "uid-emp-a",
      tenantId = tenantA,
      companyName = "PT NexHR Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-a1",
      branchId = "br-jkt",
      departmentId = "dept-eng",
    )

  private val employeeOtherDept =
    employeeA.copy(
      authUserId = "uid-emp-fin",
      employeeId = "emp-a2",
      departmentId = "dept-fin",
    )

  private val platformOwner =
    AttendanceActorContext(
      authUserId = "uid-platform",
      tenantId = tenantA,
      companyName = "Platform",
      role = NexRole.PLATFORM_SUPER_ADMIN,
      fullName = "Platform Super Admin",
    )

  private val adminB =
    AttendanceActorContext(
      authUserId = "uid-admin-b",
      tenantId = tenantB,
      companyName = "PT Kompetitor",
      role = NexRole.TENANT_ADMIN,
      fullName = "Admin B",
    )

  private val shiftMorning =
    AttendanceShiftSnapshot(
      shiftId = "shift-pagi",
      tenantId = tenantA,
      shiftName = "Shift Pagi",
      startMinuteOfDay = 8 * 60,
      endMinuteOfDay = 17 * 60,
    )

  private val hqCircle =
    WorkLocation(
      id = "loc-hq",
      tenantId = tenantA,
      branchId = "br-jkt",
      name = "Menara Sudirman HQ",
      type = WorkLocationType.HEAD_OFFICE,
      address = "Jakarta Selatan",
      latitude = -6.2246,
      longitude = 106.8098,
      geofenceRadiusMeters = 100,
      maxAccuracyMeters = 50,
      priority = 10,
    )

  // Rectangular polygon (~200m x ~200m) centered near (-6.2250, 106.8100)
  private val plantPolygonPoints =
    listOf(
      GeoPoint(-6.2240, 106.8090),
      GeoPoint(-6.2240, 106.8110),
      GeoPoint(-6.2260, 106.8110),
      GeoPoint(-6.2260, 106.8090),
    )

  private val plantPolygon =
    WorkLocation(
      id = "loc-plant",
      tenantId = tenantA,
      branchId = "br-jkt",
      name = "Kawasan Pabrik Cikarang",
      type = WorkLocationType.FACTORY,
      address = "Zona Industri",
      latitude = -6.2250,
      longitude = 106.8100,
      geofenceRadiusMeters = 150,
      maxAccuracyMeters = 50,
      geometryType = GeofenceGeometryType.POLYGON,
      polygonPoints = plantPolygonPoints,
      priority = 5,
    )

  private fun baseStateWith(
    vararg locations: WorkLocation,
    assignToEmployee: Boolean = true,
    policy: GeofencePolicy = GeofencePolicy(id = "pol-a", tenantId = tenantA),
  ): GeofenceDirectoryState {
    var st = engine.upsertPolicy(GeofenceDirectoryState(), adminA, policy).getOrThrow()
    for (loc in locations) {
      st = engine.upsertWorkLocation(st, adminA, loc).getOrThrow().first
      if (assignToEmployee) {
        st = engine.assignEmployeeToLocation(st, adminA, employeeA.employeeId!!, loc.id).getOrThrow()
      }
    }
    return st
  }

  private fun validSnapshot(
    lat: Double = -6.2246,
    lng: Double = 106.8098,
    accuracy: Float = 10f,
    ageSec: Int = 5,
    provider: String = "fused",
    mock: Boolean = false,
    spread: Float? = null,
    integrity: PlayIntegritySignalStatus = PlayIntegritySignalStatus.NOT_CONFIGURED,
  ) = LocationSnapshot(
    acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
    latitude = lat,
    longitude = lng,
    accuracyMeters = accuracy,
    locationTimestampMs = nowMs - ageSec * 1000L,
    ageSeconds = ageSec,
    provider = provider,
    isPrecisePermission = true,
    isGpsEnabled = true,
    isMockSuspected = mock,
    sampleSpreadMeters = spread,
    playIntegrityStatus = integrity,
    deviceRefHash = GeofenceGeospatialEngine.hashDeviceReference("test-android-id"),
  )

  // 1. Circular geofence inside & outside
  @Test
  fun cat01_circular_geofence_inside_and_outside() {
    val st = baseStateWith(hqCircle)
    val inside = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 12f, 4, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_INSIDE, inside.smartResult)
    assertEquals(GpsConfidenceLevel.HIGH_CONFIDENCE, inside.confidenceLevel)
    assertTrue(inside.accepted)

    val outside = engine.evaluateLocation(st, employeeA, -6.2280, 106.8098, 12f, 4, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_OUTSIDE, outside.smartResult)
    assertFalse(outside.accepted)
  }

  // 2. Polygon & Hybrid geofence validation and evaluation
  @Test
  fun cat02_polygon_and_hybrid_geofence_evaluation() {
    val st = baseStateWith(plantPolygon)
    val inside = engine.evaluateLocation(st, employeeA, -6.2250, 106.8100, 10f, 3, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_INSIDE, inside.smartResult)
    assertEquals(plantPolygon.id, inside.matchedLocation?.id)

    val outside = engine.evaluateLocation(st, employeeA, -6.2270, 106.8100, 10f, 3, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_OUTSIDE, outside.smartResult)
    assertFalse(outside.accepted)

    val hybrid =
      plantPolygon.copy(
        id = "loc-hybrid",
        geometryType = GeofenceGeometryType.HYBRID,
        geofenceRadiusMeters = 80,
      )
    assertTrue(GeofenceGeospatialEngine.effectiveAreaSqMeters(hybrid) >= GeofenceGeospatialEngine.approximatePolygonAreaSqMeters(plantPolygonPoints))
  }

  // 3. Malformed, self-intersecting, tiny, or out-of-range polygons rejected
  @Test
  fun cat03_malformed_and_self_intersecting_polygons_rejected() {
    assertFalse(GeofenceGeospatialEngine.validatePolygon(listOf(GeoPoint(-6.2, 106.8), GeoPoint(-6.21, 106.81))).isValid)
    val bowtie =
      listOf(
        GeoPoint(-6.2240, 106.8090),
        GeoPoint(-6.2260, 106.8110),
        GeoPoint(-6.2260, 106.8090),
        GeoPoint(-6.2240, 106.8110),
      )
    assertFalse(GeofenceGeospatialEngine.validatePolygon(bowtie).isValid)
    val tiny =
      listOf(
        GeoPoint(-6.224000, 106.809000),
        GeoPoint(-6.224005, 106.809005),
        GeoPoint(-6.224000, 106.809010),
      )
    assertFalse(GeofenceGeospatialEngine.validatePolygon(tiny).isValid)
    val saveResult = engine.upsertWorkLocation(GeofenceDirectoryState(), adminA, plantPolygon.copy(polygonPoints = bowtie))
    assertTrue(saveResult.isFailure)
  }

  // 4. Multiple locations & new WorkLocationType entries
  @Test
  fun cat04_multiple_locations_and_enterprise_types() {
    val projectSite =
      hqCircle.copy(
        id = "loc-proj",
        name = "Proyek MRT Fase 2",
        type = WorkLocationType.PROJECT_SITE,
        latitude = -6.1900,
        longitude = 106.8200,
        isTemporary = true,
      )
    val remoteZone =
      hqCircle.copy(
        id = "loc-remote",
        name = "Zona Remote Jakarta",
        type = WorkLocationType.REMOTE_WORK,
        latitude = -6.3000,
        longitude = 106.8000,
      )
    val customSite =
      hqCircle.copy(
        id = "loc-custom",
        name = "Pos Keamanan",
        type = WorkLocationType.CUSTOM,
        latitude = -6.1500,
        longitude = 106.8500,
      )
    val st = baseStateWith(hqCircle, projectSite, remoteZone, customSite)
    val list = engine.listWorkLocations(st, adminA).getOrThrow()
    assertEquals(4, list.size)
  }

  // 5. Overlapping / nested geofences deterministic priority + cycle guard
  @Test
  fun cat05_overlapping_nested_priority_and_cycle_guard() {
    val campus =
      hqCircle.copy(
        id = "loc-campus",
        name = "Kompleks Utama",
        geofenceRadiusMeters = 400,
        priority = 1,
      )
    val buildingA =
      hqCircle.copy(
        id = "loc-bldg-a",
        name = "Gedung A",
        geofenceRadiusMeters = 80,
        nestedParentLocationId = "loc-campus",
        priority = 20,
      )
    val st = baseStateWith(campus, buildingA)
    val overlaps = engine.detectOverlappingLocations(st, adminA).getOrThrow()
    assertEquals(1, overlaps.size)
    assertTrue(overlaps.first().isNested)

    val eval = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs)
    assertEquals(buildingA.id, eval.matchedLocation?.id)
    assertNotNull(eval.overlapResolutionReason)
    assertEquals(2, eval.overlapCandidateIds.size)

    // Multi-hop cycle guard: campus -> buildingA -> campus must fail
    val cyclic = engine.upsertWorkLocation(st, adminA, campus.copy(nestedParentLocationId = buildingA.id))
    assertTrue(cyclic.isFailure)
  }

  // 6. Boundary tolerance & uncertainty separated from fraud
  @Test
  fun cat06_boundary_uncertainty_separated_from_fraud() {
    val st = baseStateWith(hqCircle)
    // ~99m north of center with 35m accuracy straddles the 100m edge
    val edgeLat = -6.2246 + (99.0 / 111_320.0)
    val eval = engine.evaluateLocation(st, employeeA, edgeLat, 106.8098, 35f, 3, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.LOCATION_UNCERTAIN, eval.smartResult)
    assertEquals(RiskLevel.LOW_RISK, eval.riskEvaluation.riskLevel)
    assertTrue(eval.isBoundaryUncertain)
  }

  // 7. GPS accuracy & low accuracy handling
  @Test
  fun cat07_low_gps_accuracy_rejected_without_fraud_accusation() {
    val st = baseStateWith(hqCircle)
    val eval = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 120f, 5, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.LOW_GPS_ACCURACY, eval.smartResult)
    assertEquals(GpsConfidenceLevel.LOW_ACCURACY, eval.confidenceLevel)
    assertFalse(eval.accepted)
    assertEquals(RiskLevel.LOW_RISK, eval.riskEvaluation.riskLevel)
  }

  // 8. Stale & future-skewed GPS rejected
  @Test
  fun cat08_stale_and_future_timestamp_gps_rejected() {
    val st = baseStateWith(hqCircle)
    val stale = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, 300, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.LOCATION_UNAVAILABLE, stale.smartResult)
    assertFalse(stale.accepted)

    val future = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, -90, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.LOCATION_UNAVAILABLE, future.smartResult)
    assertTrue(future.riskEvaluation.signals.contains(SpoofingRiskSignal.TIMESTAMP_INCONSISTENCY))

    // Monotonic elapsedRealtimeNanos rollback defense
    val effectiveAge =
      GeofenceEvaluator.computeEffectiveAgeSeconds(
        wallClockNowMs = nowMs,
        locationWallClockMs = nowMs + 60_000L, // wall clock rolled backward
        elapsedRealtimeNowNanos = 500_000_000_000L,
        locationElapsedRealtimeNanos = 300_000_000_000L, // actually 200s old
      )
    assertEquals(200, effectiveAge)
  }

  // 9. GPS jitter & hysteresis stability
  @Test
  fun cat09_gps_jitter_hysteresis_and_spread_uncertainty() {
    val stayedInside =
      GeofenceGeospatialEngine.stabilizeBoundaryState(
        previousState = GeofenceBoundaryState.INSIDE,
        signedMarginMeters = 5.0, // slightly past edge, inside 8m hysteresis band
        hysteresisMeters = 8,
      )
    assertEquals(GeofenceBoundaryState.INSIDE, stayedInside)

    val exited =
      GeofenceGeospatialEngine.stabilizeBoundaryState(
        previousState = GeofenceBoundaryState.INSIDE,
        signedMarginMeters = 12.0,
        hysteresisMeters = 8,
      )
    assertEquals(GeofenceBoundaryState.OUTSIDE, exited)

    // Wild sample spread even inside center yields LOCATION_UNCERTAIN
    val st = baseStateWith(hqCircle)
    val scattered =
      engine.evaluateLocation(
        state = st,
        actor = employeeA,
        latitude = -6.2246,
        longitude = 106.8098,
        accuracyMeters = 15f,
        locationAgeSeconds = 3,
        serverNowEpochMs = nowMs,
        sampleSpreadMeters = 80f,
      )
    assertEquals(SmartGeofenceResult.LOCATION_UNCERTAIN, scattered.smartResult)
  }

  // 10. Multi-sample outlier rejection
  @Test
  fun cat10_multi_sample_outlier_rejection() {
    val samples =
      listOf(
        LocationSample(-6.22460, 106.80980, 12f, nowMs, "fused"),
        LocationSample(-6.22462, 106.80981, 10f, nowMs + 500, "fused"),
        LocationSample(-6.22461, 106.80979, 11f, nowMs + 1000, "fused"),
        LocationSample(-6.23000, 106.82000, 25f, nowMs + 1500, "fused"), // outlier ~1.3 km away
      )
    val agg = GeofenceGeospatialEngine.aggregateSamples(samples)
    assertNotNull(agg)
    assertEquals(4, agg!!.sampleCount)
    assertEquals(3, agg.keptSampleCount)
    assertEquals(1, agg.outliersRejected)
    assertTrue(kotlin.math.abs(agg.selectedLat - (-6.22461)) < 0.0001)
  }

  // 11. Mock location flag & mock provider name + honest Play Integrity boundary
  @Test
  fun cat11_mock_flags_provider_hint_and_unconfigured_play_integrity() = runBlocking {
    val st = baseStateWith(hqCircle)
    val mocked =
      engine.evaluateLocation(
        state = st,
        actor = employeeA,
        latitude = -6.2246,
        longitude = 106.8098,
        accuracyMeters = 10f,
        locationAgeSeconds = 2,
        provider = "mock_gps_provider",
        clientMockIndicator = true,
        serverNowEpochMs = nowMs,
      )
    assertTrue(mocked.riskEvaluation.signals.contains(SpoofingRiskSignal.MOCK_LOCATION_FLAG))
    assertTrue(mocked.riskEvaluation.signals.contains(SpoofingRiskSignal.MOCK_PROVIDER_NAME))
    assertTrue(mocked.requiresReview)
    assertNotEquals(RiskLevel.LOW_RISK, mocked.riskEvaluation.riskLevel)

    // Unconfigured Play Integrity must stay honest
    val (status, token) = UnconfiguredPlayIntegrityVerifier.requestIntegritySignal("nonce")
    assertEquals(PlayIntegritySignalStatus.NOT_CONFIGURED, status)
    assertNull(token)
  }

  // 12. Impossible travel speed, repeated suspicious submissions & fraud review
  @Test
  fun cat12_impossible_travel_repeated_suspicious_and_hr_review() {
    var st = baseStateWith(hqCircle)
    val first =
      engine.checkInWithLocation(
        geofenceState = st,
        attendanceState = AttendanceCoreDirectoryState(),
        actor = employeeA,
        assignedShift = shiftMorning,
        idempotencyKey = "idem-1",
        snapshot = validSnapshot(mock = true),
        serverNowEpochMs = nowMs,
      ).getOrThrow()
    st = first.first
    val fraudEvents = engine.listFraudEvents(st, hrA).getOrThrow()
    assertEquals(1, fraudEvents.size)
    assertEquals(LocationReviewStatus.PENDING_REVIEW, fraudEvents.first().reviewStatus)

    // Approve fraud event via HR
    val (afterReview, reviewed) =
      engine.reviewFraudEvent(st, hrA, fraudEvents.first().id, LocationReviewStatus.APPROVED, "Dikonfirmasi dinas").getOrThrow()
    assertEquals(LocationReviewStatus.APPROVED, reviewed.reviewStatus)
    assertTrue(afterReview.auditLogs.any { it.action == "FRAUD_EVENT_REVIEWED" })

    // Impossible travel check 1 minute later (Jakarta -> Bandung ~120 km)
    val risk =
      engine.evaluateSpoofingRisk(
        state = afterReview,
        actor = employeeA,
        policy = engine.resolvePolicy(afterReview, tenantA),
        latitude = -6.9175,
        longitude = 107.6191,
        accuracyMeters = 10f,
        clientMockIndicator = false,
        serverNowEpochMs = nowMs + 60_000L,
      )
    assertTrue(risk.signals.contains(SpoofingRiskSignal.IMPOSSIBLE_MOVEMENT_SPEED))
    assertTrue(risk.requiresReview)
  }

  // 13. Inactive location, version tracking on toggle, effective dates
  @Test
  fun cat13_inactive_location_effective_dates_and_version_audit() {
    var st = baseStateWith(hqCircle)
    val v1Count = engine.listVersions(st, adminA, hqCircle.id).getOrThrow().size
    assertEquals(1, v1Count)

    st = engine.setWorkLocationActive(st, adminA, hqCircle.id, isActive = false).getOrThrow()
    val v2Count = engine.listVersions(st, adminA, hqCircle.id).getOrThrow().size
    assertEquals(2, v2Count)

    val eval = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.LOCATION_INACTIVE, eval.smartResult)
    assertFalse(eval.accepted)

    // Expired temporary project site
    val expired = hqCircle.copy(id = "loc-exp", effectiveDateIso = "2026-01-01", effectiveUntilIso = "2026-01-10", isTemporary = true)
    val stExp = baseStateWith(expired)
    val evalExp = engine.evaluateLocation(stExp, employeeA, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs, workDateIso = "2026-06-01")
    assertEquals(SmartGeofenceResult.LOCATION_NOT_ASSIGNED, evalExp.smartResult)
  }

  // 14. Department & Shift eligibility (fail-closed)
  @Test
  fun cat14_department_and_shift_eligibility_fail_closed() {
    val restrictedLoc =
      hqCircle.copy(
        allowedDepartments = setOf("dept-eng"),
        allowedShiftIds = setOf("shift-pagi"),
      )
    var st = baseStateWith(restrictedLoc)
    st = engine.assignEmployeeToLocation(st, adminA, employeeOtherDept.employeeId!!, restrictedLoc.id).getOrThrow()

    val ok = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs, shiftId = "shift-pagi")
    assertEquals(SmartGeofenceResult.VERIFIED_INSIDE, ok.smartResult)

    val wrongShift = engine.evaluateLocation(st, employeeA, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs, shiftId = "shift-malam")
    assertEquals(SmartGeofenceResult.SHIFT_NOT_ELIGIBLE, wrongShift.smartResult)

    val wrongDept = engine.evaluateLocation(st, employeeOtherDept, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs, shiftId = "shift-pagi")
    assertFalse(wrongDept.accepted)
  }

  // 15. Tenant isolation & Platform Super Admin boundary
  @Test
  fun cat15_tenant_isolation_and_platform_super_admin_denied() {
    val st = baseStateWith(hqCircle)
    val crossTenant = engine.upsertWorkLocation(st, adminB, hqCircle.copy(name = "Hijacked"))
    assertTrue(crossTenant.isFailure)
    assertTrue(engine.listWorkLocations(st, adminB).getOrThrow().isEmpty())
    assertTrue(engine.listWorkLocations(st, platformOwner).isFailure)
    assertFalse(engine.canViewSensitiveCoordinates(platformOwner, employeeA.employeeId!!))
    val evalPlatform = engine.evaluateLocation(st, platformOwner, -6.2246, 106.8098, 10f, 3, serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.POLICY_RESTRICTED, evalPlatform.smartResult)
    assertFalse(evalPlatform.accepted)
  }

  // 16. SQL migration & RLS contract + zero background location permission
  @Test
  fun cat16_sql_rls_security_contract_and_foreground_only_manifest() {
    val sqlFile = File("supabase/migrations/20261230_enterprise_smart_geofencing.sql")
    assertTrue("Migration file must exist", sqlFile.exists())
    val sql = sqlFile.readText()
    assertTrue(sql.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(sql.contains("REVOKE ALL ON FUNCTION public.rpc_upsert_work_location_v2"))
    assertTrue(sql.contains("REVOKE ALL ON FUNCTION public.rpc_evaluate_attendance_location_v2"))
    assertTrue(sql.contains("DROP FUNCTION IF EXISTS public.rpc_evaluate_attendance_location_v2"))
    assertTrue(sql.contains("p_department_id"))
    assertTrue(sql.contains("p_employee_group"))
    assertTrue(sql.contains("idx_work_locations_tenant_active"))
    assertTrue(sql.contains("idx_attendance_location_events_emp_time"))
    assertTrue(sql.contains("idx_emp_work_locations_lookup"))
    val rpcDefCount = Regex("CREATE\\s+OR\\s+REPLACE\\s+FUNCTION\\s+public\\.rpc_evaluate_attendance_location_v2").findAll(sql).count()
    assertEquals("Must have single canonical rpc_evaluate_attendance_location_v2 definition (no ambiguous overload)", 1, rpcDefCount)
    assertTrue(sql.contains("SET search_path = public, auth"))
    assertFalse("Must never contain anon grant", sql.contains("GRANT EXECUTE ON FUNCTION") && sql.contains("TO anon"))

    val gateway = File("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    assertTrue(gateway.contains("p_department_id"))
    assertTrue(gateway.contains("p_employee_group"))

    val manifest = File("src/main/AndroidManifest.xml").readText()
    assertFalse("Must never declare ACCESS_BACKGROUND_LOCATION", manifest.contains("ACCESS_BACKGROUND_LOCATION"))
    assertTrue(manifest.contains("ACCESS_FINE_LOCATION"))
    assertTrue(manifest.contains("ACCESS_COARSE_LOCATION"))
  }

  // 17. RBAC denial for Employee managing locations or viewing audit/fraud logs
  @Test
  fun cat17_rbac_denies_employee_admin_actions() {
    val st = baseStateWith(hqCircle)
    assertFalse(engine.canManageWorkLocations(employeeA))
    assertTrue(engine.upsertWorkLocation(st, employeeA, hqCircle.copy(id = "loc-evil")).isFailure)
    assertTrue(engine.listAuditLogs(st, employeeA).isFailure)
    assertTrue(engine.listVersions(st, employeeA).isFailure)
    assertTrue(engine.listFraudEvents(st, employeeA).isFailure)
  }

  // 18. Check-in integration with selfie evidence reference
  @Test
  fun cat18_check_in_integration_with_selfie_ref() {
    val st = baseStateWith(hqCircle)
    val (nextGeo, attOutcome, eval) =
      engine.checkInWithLocation(
        geofenceState = st,
        attendanceState = AttendanceCoreDirectoryState(),
        actor = employeeA,
        assignedShift = shiftMorning,
        idempotencyKey = "ci-001",
        snapshot = validSnapshot(),
        serverNowEpochMs = nowMs,
        selfieEvidenceRef = "selfie-ev-123",
      ).getOrThrow()
    assertEquals(SmartGeofenceResult.VERIFIED_INSIDE, eval.smartResult)
    assertEquals("selfie-ev-123", nextGeo.locationEvents.first().selfieEvidenceRef)
    assertEquals(hqCircle.id, nextGeo.locationEvents.first().workLocationId)
    assertNotNull(attOutcome.record.recordId)
  }

  // 19. Check-out same-location enforcement & rejected check-out audit trail
  @Test
  fun cat19_check_out_same_location_enforcement_and_rejected_audit() {
    val policy =
      GeofencePolicy(
        id = "pol-same",
        tenantId = tenantA,
        requireGpsForCheckIn = true,
        requireGpsForCheckOut = true,
        requireSameLocationOnCheckOut = true,
      )
    val branch2 = hqCircle.copy(id = "loc-b2", name = "Cabang Bekasi", latitude = -6.2400, longitude = 107.0000)
    val st = baseStateWith(hqCircle, branch2, policy = policy)
    val (afterInGeo, afterInAtt, _) =
      engine.checkInWithLocation(st, AttendanceCoreDirectoryState(), employeeA, shiftMorning, "ci-same", validSnapshot(), serverNowEpochMs = nowMs).getOrThrow()

    // Try checking out at branch2 -> rejected
    val badOut =
      engine.checkOutWithLocation(
        afterInGeo,
        afterInAtt.state,
        employeeA,
        shiftMorning,
        "co-diff",
        validSnapshot(lat = -6.2400, lng = 107.0000),
        serverNowEpochMs = nowMs + 3600_000L,
      )
    assertTrue(badOut.isFailure)
    assertTrue(badOut.exceptionOrNull() is GeofenceRejectedException)

    // Checking out at HQ succeeds
    val goodOut =
      engine.checkOutWithLocation(
        afterInGeo,
        afterInAtt.state,
        employeeA,
        shiftMorning,
        "co-same",
        validSnapshot(),
        serverNowEpochMs = nowMs + 3600_000L,
      )
    assertTrue(goodOut.isSuccess)
  }

  // 20. Attendance correction reuses Smart Geofence validation engine
  @Test
  fun cat20_attendance_correction_reuses_smart_validation() {
    val st = baseStateWith(plantPolygon)
    val ok = engine.validateForCorrection(st, employeeA, validSnapshot(lat = -6.2250, lng = 106.8100), shiftId = "shift-pagi", serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_INSIDE, ok.smartResult)
    val bad = engine.validateForCorrection(st, employeeA, validSnapshot(lat = -6.2290, lng = 106.8100), shiftId = "shift-pagi", serverNowEpochMs = nowMs)
    assertEquals(SmartGeofenceResult.VERIFIED_OUTSIDE, bad.smartResult)
  }

  // 21. Encrypted offline queue respects policy & never auto-validates offline
  @Test
  fun cat21_offline_queue_encrypted_policy_and_status_lifecycle() = runBlocking {
    val repo = NexGeofenceRepository()
    repo.upsertWorkLocation(adminA, hqCircle).getOrThrow()
    repo.assignEmployeeLocation(adminA, employeeA.employeeId!!, hqCircle.id).getOrThrow()

    // Default policy forbids offline attendance
    val denied = repo.enqueueOfflineSubmission(employeeA, LocationEventType.CHECK_IN, validSnapshot(), "off-denied")
    assertTrue(denied.isFailure)

    // Enable offline attendance via policy
    repo.upsertPolicy(adminA, GeofencePolicy(id = "pol-off", tenantId = tenantA, allowOfflineAttendance = true)).getOrThrow()
    val queued = repo.enqueueOfflineSubmission(employeeA, LocationEventType.CHECK_IN, validSnapshot(), "off-001").getOrThrow()
    assertEquals(OfflineSubmissionStatus.PENDING_SYNC, queued.status)
    assertNull(queued.serverReceivedAtEpochMs)
    assertFalse("Encrypted payload must not leak plaintext coordinates", queued.encryptedPayloadBase64.contains("-6.2246"))

    val synced = repo.syncPendingOfflineSubmissions(employeeA, shiftMorning, serverNowEpochMs = nowMs + 10_000L)
    assertEquals(1, synced.size)
    assertEquals(OfflineSubmissionStatus.VERIFIED, synced.first().status)
    assertNotNull(synced.first().serverReceivedAtEpochMs)
  }

  // 22. Idempotency prevents duplicate offline & check-in submissions
  @Test
  fun cat22_idempotency_deduplication() = runBlocking {
    val queue = EncryptedOfflineGeofenceQueue(clockMs = { nowMs })
    val policy = GeofencePolicy(id = "p", tenantId = tenantA, allowOfflineAttendance = true)
    val first = queue.enqueue(tenantA, employeeA.employeeId!!, LocationEventType.CHECK_IN, validSnapshot(), policy, idempotencyKey = "dup-1").getOrThrow()
    val second = queue.enqueue(tenantA, employeeA.employeeId!!, LocationEventType.CHECK_IN, validSnapshot(), policy, idempotencyKey = "dup-1").getOrThrow()
    assertEquals(first.id, second.id)
  }

  // 23. Privacy-safe device reference hash never stores raw identifier
  @Test
  fun cat23_privacy_safe_device_hash_and_vpn_never_flagged() {
    val rawId = "android-hw-secret-987654"
    val hashed = GeofenceGeospatialEngine.hashDeviceReference(rawId)
    assertNotNull(hashed)
    assertNotEquals(rawId, hashed)
    assertEquals(16, hashed?.length)

    // Ensure VPN does NOT appear as a spoofing signal anywhere
    val signalNames = SpoofingRiskSignal.entries.map { it.name }
    assertFalse(signalNames.any { it.contains("VPN") })
  }

  // 24. Compose UI Tests: Upgraded Admin Dashboard Tabs + Polygon Editor + Employee Verification Smart Status
  @Test
  fun cat24_compose_ui_dashboard_tabs_and_employee_verification_screen() {
    val fraud =
      GeofenceFraudEvent(
        id = "frd-1",
        tenantId = tenantA,
        locationEventId = "evt-1",
        employeeId = employeeA.employeeId!!,
        workLocationId = hqCircle.id,
        riskScore = 50,
        riskLevel = RiskLevel.MEDIUM_RISK,
        signals = listOf(SpoofingRiskSignal.MOCK_LOCATION_FLAG),
        evidenceDetails = listOf("Flag lokasi tiruan aktif."),
        deviceRefHash = "a1b2c3d4e5f60718",
        reviewStatus = LocationReviewStatus.PENDING_REVIEW,
        serverRecordedAtEpochMs = nowMs,
      )
    val ver =
      GeofenceVersionRecord(
        id = "gver-1",
        tenantId = tenantA,
        workLocationId = hqCircle.id,
        version = 1,
        snapshotName = hqCircle.name,
        geometryType = GeofenceGeometryType.CIRCLE,
        latitude = hqCircle.latitude,
        longitude = hqCircle.longitude,
        radiusMeters = hqCircle.geofenceRadiusMeters,
        polygonPoints = emptyList(),
        priority = 10,
        isActive = true,
        changedByUserId = adminA.authUserId,
        changeSummary = "Initial v1",
        createdAtEpochMs = nowMs,
      )
    val log =
      GeofenceAuditLog(
        id = "gaud-1",
        tenantId = tenantA,
        action = "LOCATION_CREATED",
        entityType = "WORK_LOCATION",
        entityId = hqCircle.id,
        actorUserId = adminA.authUserId,
        actorRole = NexRole.TENANT_ADMIN.name,
        summary = "Menara Sudirman HQ dibuat",
        createdAtEpochMs = nowMs,
      )
    var reviewedId: String? = null
    composeTestRule.setContent {
      NexHRTheme {
        WorkLocationsManagementScreen(
          tenantId = tenantA,
          companyName = "PT NexHR",
          locations = listOf(hqCircle, plantPolygon),
          canManage = true,
          privacyNotice = "UU PDP Notice",
          onSaveLocation = { Result.success(Unit) },
          onToggleActive = { _, _ -> },
          onBack = {},
          fraudEvents = listOf(fraud),
          versions = listOf(ver),
          auditLogs = listOf(log),
          onReviewFraudEvent = { id, _, _ -> reviewedId = id },
        )
      }
    }
    composeTestRule.onNodeWithText("Menara Sudirman HQ").assertIsDisplayed()
    composeTestRule.onNodeWithText("Risiko (1)").performClick()
    composeTestRule.onNodeWithTag("fraud_approve_frd-1").performClick()
    assertEquals("frd-1", reviewedId)
    composeTestRule.onNodeWithText("Audit & Log").performClick()
    composeTestRule.onNodeWithText("Menara Sudirman HQ dibuat").assertIsDisplayed()
  }

  @Test
  fun cat24b_employee_verification_screen_renders_smart_status() {
    val state =
      GeofenceVerificationUiState(
        assignedLocations = listOf(plantPolygon),
        selectedLocationId = plantPolygon.id,
        hasAnyLocationPermission = true,
        hasPreciseLocationPermission = true,
        isGpsEnabled = true,
        snapshot = validSnapshot(lat = -6.2250, lng = 106.8100),
        evaluation =
          GeofenceEvaluationResult(
            decision = GeofenceDecision.INSIDE_GEOFENCE,
            accepted = true,
            requiresReview = false,
            reason = "Dalam area poligon pabrik.",
            matchedLocation = plantPolygon,
            distanceMeters = 5,
            configuredRadiusMeters = 150,
            accuracyMeters = 10f,
            smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
            confidenceLevel = GpsConfidenceLevel.HIGH_CONFIDENCE,
            riskEvaluation = SpoofingRiskEvaluation(riskScore = 0, signals = emptyList(), requiresReview = false, summary = "Aman", riskLevel = RiskLevel.LOW_RISK),
            serverRecordedAtEpochMs = nowMs,
          ),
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
    composeTestRule.onNodeWithText("Terverifikasi di Dalam Area").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_radar_canvas").performScrollTo().assertIsDisplayed()
  }

  // 25. Persistent encrypted offline queue file + offlineMaxQueueHours expiration rejection
  @Test
  fun cat25_offline_queue_persistent_storage_and_expiry_rejection() = runBlocking {
    val tmpDir = java.nio.file.Files.createTempDirectory("nex_geo_queue_test").toFile()
    try {
      val empId = requireNotNull(employeeA.employeeId)
      val storeFile = File(tmpDir, "offline_queue.json")
      val queue1 = EncryptedOfflineGeofenceQueue(clockMs = { nowMs }, storageFile = storeFile)
      val policy = GeofencePolicy(id = "pol-exp", tenantId = tenantA, allowOfflineAttendance = true, offlineMaxQueueHours = 12)
      val enq = queue1.enqueue(tenantA, empId, LocationEventType.CHECK_IN, validSnapshot(), policy, idempotencyKey = "persist-001").getOrThrow()

      assertTrue("Queue storage file must be persisted on disk", storeFile.exists())
      val raw = storeFile.readText(Charsets.UTF_8)
      assertFalse("Persisted file must never leak plaintext latitude", raw.contains("-6.2246"))
      assertFalse("Persisted file must never leak plaintext longitude", raw.contains("106.8098"))

      val queue2 = EncryptedOfflineGeofenceQueue(clockMs = { nowMs + 13L * 3_600_000L }, storageFile = storeFile)
      val reloaded = queue2.listForEmployee(tenantA, empId)
      assertEquals(1, reloaded.size)
      assertEquals(enq.id, reloaded.first().id)
      assertTrue(queue2.isExpired(reloaded.first(), policy.offlineMaxQueueHours, nowMs + 13L * 3_600_000L))

      // Sync after expiry -> REJECTED with retention message
      val repo = NexGeofenceRepository(offlineQueue = EncryptedOfflineGeofenceQueue(clockMs = { nowMs }, storageFile = File(tmpDir, "repo_q.json")))
      repo.upsertWorkLocation(adminA, hqCircle).getOrThrow()
      repo.assignEmployeeLocation(adminA, empId, hqCircle.id).getOrThrow()
      repo.upsertPolicy(adminA, policy).getOrThrow()
      repo.enqueueOfflineSubmission(employeeA, LocationEventType.CHECK_IN, validSnapshot(), "exp-001").getOrThrow()
      val synced = repo.syncPendingOfflineSubmissions(employeeA, shiftMorning, serverNowEpochMs = nowMs + 13L * 3_600_000L)
      assertEquals(1, synced.size)
      assertEquals(OfflineSubmissionStatus.REJECTED, synced.first().status)
      assertTrue(synced.first().lastError?.contains("batas retensi") == true)
    } finally {
      tmpDir.deleteRecursively()
    }
  }

  // 26. Admin Dashboard AssignLocationSheet callback & Validation Logs inside Audit & Log tab
  @Test
  fun cat26_work_locations_assign_sheet_and_validation_logs_tab() {
    var assignedLocId: String? = null
    var assignedEmpId: String? = null
    var assignedPrimary = false
    var assignedDept: String? = null
    var assignedShifts: Set<String> = emptySet()

    val locEvent =
      AttendanceLocationEvent(
        id = "evt-log-1",
        tenantId = tenantA,
        attendanceRecordId = null,
        employeeId = employeeA.employeeId!!,
        workLocationId = hqCircle.id,
        workLocationName = hqCircle.name,
        eventType = LocationEventType.CHECK_IN,
        latitude = -6.2246,
        longitude = 106.8098,
        accuracyMeters = 8f,
        distanceMeters = 5.0,
        configuredRadiusMeters = 100,
        provider = "fused",
        clientMockIndicator = false,
        locationAgeSeconds = 3,
        decision = GeofenceDecision.INSIDE_GEOFENCE,
        decisionReason = "Dalam radius Menara Sudirman HQ.",
        spoofingRiskScore = 0,
        riskSignals = emptyList(),
        reviewStatus = LocationReviewStatus.NOT_REQUIRED,
        serverRecordedAtEpochMs = nowMs,
        actorUserId = employeeA.authUserId,
        smartResult = SmartGeofenceResult.VERIFIED_INSIDE,
        confidenceLevel = GpsConfidenceLevel.HIGH_CONFIDENCE,
        riskLevel = RiskLevel.LOW_RISK,
        sampleCount = 3,
      )

    composeTestRule.setContent {
      NexHRTheme {
        WorkLocationsManagementScreen(
          tenantId = tenantA,
          companyName = "PT NexHR",
          locations = listOf(hqCircle),
          canManage = true,
          privacyNotice = "UU PDP Notice",
          onSaveLocation = { Result.success(Unit) },
          onToggleActive = { _, _ -> },
          onBack = {},
          locationEvents = listOf(locEvent),
          onAssignEmployee = { empId, locId, isPrimary, deptId, shifts ->
            assignedEmpId = empId
            assignedLocId = locId
            assignedPrimary = isPrimary
            assignedDept = deptId
            assignedShifts = shifts
            Result.success(Unit)
          },
        )
      }
    }

    composeTestRule.onNodeWithTag("work_location_assign_${hqCircle.id}").performClick()
    composeTestRule.onNodeWithTag("assign_employee_id_input").performTextInput("emp-a2")
    composeTestRule.onNodeWithTag("assign_dept_input").performTextInput("ops")
    composeTestRule.onNodeWithTag("assign_shifts_input").performTextInput("shift-pagi, shift-sore")
    composeTestRule.onNodeWithTag("confirm_assign_location_button").performClick()

    assertEquals(hqCircle.id, assignedLocId)
    assertEquals("emp-a2", assignedEmpId)
    assertTrue(assignedPrimary)
    assertEquals("ops", assignedDept)
    assertEquals(setOf("shift-pagi", "shift-sore"), assignedShifts)

    composeTestRule.onNodeWithText("Audit & Log").performClick()
    composeTestRule.onNodeWithText("Log Validasi Lokasi (1)").assertIsDisplayed()
    composeTestRule.onNodeWithTag("geofence_validation_log_evt-log-1").performScrollTo().assertIsDisplayed()
  }
}
