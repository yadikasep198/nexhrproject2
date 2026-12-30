package com.example

import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.location.GeofenceEvaluator
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreDirectoryState
import com.example.feature.attendance.core.AttendanceShiftSnapshot
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.geofence.GeofenceCoreEngine
import com.example.feature.attendance.geofence.GeofenceDecision
import com.example.feature.attendance.geofence.GeofenceDirectoryState
import com.example.feature.attendance.geofence.GeofencePolicy
import com.example.feature.attendance.geofence.GeofencePolicyAction
import com.example.feature.attendance.geofence.GeofenceRejectedException
import com.example.feature.attendance.geofence.LocationAcquisitionState
import com.example.feature.attendance.geofence.LocationReviewStatus
import com.example.feature.attendance.geofence.LocationSnapshot
import com.example.feature.attendance.geofence.NexGeofenceRepository
import com.example.feature.attendance.geofence.SpoofingRiskSignal
import com.example.feature.attendance.geofence.WorkLocation
import com.example.feature.attendance.geofence.WorkLocationType
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * NEXHR PHASE 02B — GPS & GEOFENCING ENGINE (LOOPS 1–3, SCENARIOS A–G, PRIVACY & SPOOFING RISK)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase02BGpsGeofencingTest {

  private val geo = GeofenceCoreEngine()
  private val tz = TimeZone.getTimeZone("Asia/Jakarta")

  private fun wibEpoch(year: Int, month1to12: Int, day: Int, hour: Int, minute: Int): Long =
    Calendar.getInstance(tz).apply {
      set(year, month1to12 - 1, day, hour, minute, 0)
      set(Calendar.MILLISECOND, 0)
    }.timeInMillis

  private val morningShift =
    AttendanceShiftSnapshot("shift-pagi", "tenant-a", "Shift Pagi", 8 * 60, 17 * 60)

  private val adminA =
    AttendanceActorContext(
      authUserId = "usr-admin-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.HR_ADMIN,
      fullName = "Siti HR",
      employeeId = "emp-admin-a",
      branchId = "br-jkt",
    )

  private val empA =
    AttendanceActorContext(
      authUserId = "usr-emp-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-a-001",
      branchId = "br-jkt",
    )

  private val peerA =
    AttendanceActorContext(
      authUserId = "usr-peer-a",
      tenantId = "tenant-a",
      companyName = "PT Alpha Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Rekan Kerja",
      employeeId = "emp-a-002",
      branchId = "br-jkt",
    )

  private val adminB =
    AttendanceActorContext(
      authUserId = "usr-admin-b",
      tenantId = "tenant-b",
      companyName = "PT Beta Logistik",
      role = NexRole.TENANT_ADMIN,
      fullName = "Admin Beta",
      employeeId = "emp-b-admin",
      branchId = "br-sby",
    )

  private val jktHq =
    WorkLocation(
      id = "loc-jkt-hq",
      tenantId = "tenant-a",
      branchId = "br-jkt",
      code = "HO-JKT",
      name = "Kantor Pusat Jakarta",
      type = WorkLocationType.HEAD_OFFICE,
      address = "Jl. Sudirman Kav 10, Jakarta",
      latitude = -6.224600,
      longitude = 106.809800,
      geofenceRadiusMeters = 120,
      maxAccuracyMeters = 50,
      timezoneId = "Asia/Jakarta",
    )

  private val mksWarehouse =
    WorkLocation(
      id = "loc-mks-wh",
      tenantId = "tenant-a",
      branchId = "br-mks",
      code = "WH-MKS",
      name = "Gudang Makassar",
      type = WorkLocationType.WAREHOUSE,
      address = "Kawasan Industri Makassar",
      latitude = -5.147665,
      longitude = 119.432732,
      geofenceRadiusMeters = 200,
      maxAccuracyMeters = 60,
      timezoneId = "Asia/Makassar",
    )

  private fun seedTenantAState(): GeofenceDirectoryState {
    var st = GeofenceDirectoryState()
    st = geo.upsertWorkLocation(st, adminA, jktHq).getOrThrow().first
    st = geo.upsertWorkLocation(st, adminA, mksWarehouse).getOrThrow().first
    st = geo.assignEmployeeToLocation(st, adminA, empA.employeeId!!, jktHq.id, isPrimary = true).getOrThrow()
    return st
  }

  private fun fixAt(lat: Double, lon: Double, acc: Float = 12f, ageSec: Int = 5, mock: Boolean = false) =
    LocationSnapshot(
      acquisitionState = LocationAcquisitionState.LOCATION_FOUND,
      latitude = lat,
      longitude = lon,
      accuracyMeters = acc,
      locationTimestampMs = System.currentTimeMillis() - ageSec * 1000L,
      ageSeconds = ageSec,
      provider = "fused",
      isPrecisePermission = true,
      isGpsEnabled = true,
      isMockSuspected = mock,
    )

  // ---- LOOP 1: CRUD, validation, timezone, safe last-known & manifest privacy ----

  @Test
  fun loop1_workplace_crud_validation_timezones_and_permission_guards() {
    var st = GeofenceDirectoryState()
    // Plain employee cannot create workplace
    assertTrue(geo.upsertWorkLocation(st, empA, jktHq).isFailure)
    // Invalid coordinates, radius, and timezone rejected
    assertTrue(geo.upsertWorkLocation(st, adminA, jktHq.copy(latitude = 120.0)).isFailure)
    assertTrue(geo.upsertWorkLocation(st, adminA, jktHq.copy(longitude = -200.0)).isFailure)
    assertTrue(geo.upsertWorkLocation(st, adminA, jktHq.copy(geofenceRadiusMeters = 5)).isFailure)
    assertTrue(geo.upsertWorkLocation(st, adminA, jktHq.copy(timezoneId = "America/New_York")).isFailure)

    // Indonesia timezones accepted
    st = geo.upsertWorkLocation(st, adminA, jktHq).getOrThrow().first
    st = geo.upsertWorkLocation(st, adminA, mksWarehouse).getOrThrow().first
    val jayapura = jktHq.copy(id = "loc-djj", name = "Cabang Jayapura", timezoneId = "Asia/Jayapura", type = WorkLocationType.BRANCH)
    st = geo.upsertWorkLocation(st, adminA, jayapura).getOrThrow().first

    assertEquals(3, geo.listWorkLocations(st, adminA).getOrThrow().size)
    st = geo.setWorkLocationActive(st, adminA, jayapura.id, false).getOrThrow()
    assertEquals(2, geo.listWorkLocations(st, adminA, includeInactive = false).getOrThrow().size)
    assertEquals(3, geo.listWorkLocations(st, adminA, includeInactive = true).getOrThrow().size)
  }

  @Test
  fun loop1_last_known_location_rejects_mock_stale_and_inaccurate_fixes() {
    val now = 1_700_000_000_000L
    assertTrue(GeofenceEvaluator.isFreshAndAccurateLastKnown(now - 30_000L, 15f, false, now))
    assertFalse(GeofenceEvaluator.isFreshAndAccurateLastKnown(now - 180_000L, 15f, false, now))
    assertFalse(GeofenceEvaluator.isFreshAndAccurateLastKnown(now - 10_000L, 120f, false, now))
    assertFalse(GeofenceEvaluator.isFreshAndAccurateLastKnown(now - 10_000L, 10f, true, now))
  }

  @Test
  fun loop1_manifest_never_requests_background_location() {
    val candidates = listOf(File("src/main/AndroidManifest.xml"), File("app/src/main/AndroidManifest.xml"))
    val manifest = candidates.firstOrNull { it.exists() } ?: error("AndroidManifest.xml not found")
    val xml = manifest.readText()
    assertTrue(xml.contains("ACCESS_FINE_LOCATION"))
    assertTrue(xml.contains("ACCESS_COARSE_LOCATION"))
    assertFalse("Must NOT request ACCESS_BACKGROUND_LOCATION", xml.contains("ACCESS_BACKGROUND_LOCATION"))
  }

  // ---- LOOP 2: Scenarios A–D, check-out policy, gateway contract & concurrency ----

  @Test
  fun scenario_a_normal_inside_geofence_check_in_creates_atomic_record_and_location_event() {
    val geoState = seedTenantAState()
    val now = wibEpoch(2026, 12, 29, 8, 5)
    val (nextGeo, outcome, eval) =
      geo.checkInWithLocation(
        geofenceState = geoState,
        attendanceState = AttendanceCoreDirectoryState(),
        actor = empA,
        assignedShift = morningShift,
        idempotencyKey = "geo-in-a",
        snapshot = fixAt(-6.22462, 106.80982, acc = 12f),
        serverNowEpochMs = now,
      ).getOrThrow()

    assertEquals(GeofenceDecision.INSIDE_GEOFENCE, eval.decision)
    assertTrue(eval.accepted)
    assertEquals(1, nextGeo.locationEvents.size)
    assertEquals(outcome.record.recordId, nextGeo.locationEvents.first().attendanceRecordId)
    assertEquals(jktHq.name, outcome.record.workplaceName)
  }

  @Test
  fun scenario_b_outside_geofence_rejected_and_c_inaccurate_gps_handled_by_policy() {
    val geoState = seedTenantAState()
    val now = wibEpoch(2026, 12, 29, 8, 5)

    // Scenario B: ~1 km away -> OUTSIDE_GEOFENCE rejected
    val outErr =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "geo-out-b",
        fixAt(-6.23400, 106.81900, acc = 10f), serverNowEpochMs = now,
      ).exceptionOrNull() as GeofenceRejectedException
    assertEquals(GeofenceDecision.OUTSIDE_GEOFENCE, outErr.evaluation.decision)
    assertEquals(LocationReviewStatus.REJECTED, outErr.updatedGeofenceState.locationEvents.first().reviewStatus)

    // Scenario C: accuracy 120m > 50m threshold -> LOCATION_INACCURATE
    val accErr =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "geo-acc-c",
        fixAt(-6.22460, 106.80980, acc = 120f), serverNowEpochMs = now,
      ).exceptionOrNull() as GeofenceRejectedException
    assertEquals(GeofenceDecision.LOCATION_INACCURATE, accErr.evaluation.decision)

    // Policy set to FLAG_FOR_REVIEW accepts low-accuracy fix for HR review instead of hard rejecting
    val reviewPolicy = GeofencePolicy(id = "pol-rev", tenantId = "tenant-a", inaccurateGpsAction = GeofencePolicyAction.FLAG_FOR_REVIEW)
    val reviewState = geo.upsertPolicy(geoState, adminA, reviewPolicy).getOrThrow()
    val flagged = geo.evaluateLocation(reviewState, empA, -6.22460, 106.80980, 95f, 5, serverNowEpochMs = now)
    assertEquals(GeofenceDecision.LOCATION_REQUIRES_REVIEW, flagged.decision)
    assertTrue(flagged.requiresReview)
  }

  @Test
  fun scenario_d_multiple_branches_and_checkout_same_location_policy() {
    var geoState = seedTenantAState()
    val nowIn = wibEpoch(2026, 12, 29, 8, 0)
    val nowOut = wibEpoch(2026, 12, 29, 17, 0)

    // empA is assigned ONLY to jktHq -> checking in at mksWarehouse is OUTSIDE_GEOFENCE of jktHq
    val wrongSite = geo.evaluateLocation(geoState, empA, mksWarehouse.latitude, mksWarehouse.longitude, 10f, 5, serverNowEpochMs = nowIn)
    assertFalse(wrongSite.accepted)

    // Unassigned employee without branch fallback -> LOCATION_NOT_ALLOWED
    val unassignedEmp = empA.copy(employeeId = "emp-unassigned", branchId = null)
    val noLoc = geo.evaluateLocation(geoState, unassignedEmp, jktHq.latitude, jktHq.longitude, 10f, 5, serverNowEpochMs = nowIn)
    assertEquals(GeofenceDecision.LOCATION_NOT_ALLOWED, noLoc.decision)

    // Assign mksWarehouse as second valid location & require same location on check-out
    geoState = geo.assignEmployeeToLocation(geoState, adminA, empA.employeeId!!, mksWarehouse.id, isPrimary = false).getOrThrow()
    geoState = geo.upsertPolicy(
      geoState, adminA,
      GeofencePolicy(id = "pol-same-out", tenantId = "tenant-a", requireGpsForCheckOut = true, requireSameLocationOnCheckOut = true),
    ).getOrThrow()

    val (afterInGeo, inOutcome, _) =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "multi-in",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f), serverNowEpochMs = nowIn,
      ).getOrThrow()

    // Check-out at mksWarehouse rejected because check-in was at jktHq
    val diffOut =
      geo.checkOutWithLocation(
        afterInGeo, inOutcome.state, empA, morningShift, "multi-out-diff",
        fixAt(mksWarehouse.latitude, mksWarehouse.longitude, acc = 10f), serverNowEpochMs = nowOut,
      ).exceptionOrNull() as GeofenceRejectedException
    assertEquals(GeofenceDecision.LOCATION_NOT_ALLOWED, diffOut.evaluation.decision)

    // Check-out at jktHq succeeds
    val okOut =
      geo.checkOutWithLocation(
        afterInGeo, inOutcome.state, empA, morningShift, "multi-out-ok",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f), serverNowEpochMs = nowOut,
      )
    assertTrue(okOut.isSuccess)
  }

  // ---- LOOP 3: Scenarios E, F, G, privacy, remote gateway & concurrency ----

  @Test
  fun scenario_e_spoofing_risk_flags_review_without_claiming_100_percent_certainty() {
    val geoState = seedTenantAState()
    val t1 = wibEpoch(2026, 12, 29, 8, 0)
    val t2 = t1 + 120_000L // 2 minutes later

    // First legitimate check-in in Jakarta
    val (afterFirst, _, _) =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "spk-1",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f), serverNowEpochMs = t1,
      ).getOrThrow()

    // Mock flag + zero accuracy -> risk >= threshold -> LOCATION_REQUIRES_REVIEW
    val mockEval = geo.evaluateLocation(afterFirst, empA, jktHq.latitude, jktHq.longitude, 0f, 3, clientMockIndicator = true, serverNowEpochMs = t2)
    assertEquals(GeofenceDecision.LOCATION_REQUIRES_REVIEW, mockEval.decision)
    assertTrue(mockEval.riskEvaluation.signals.contains(SpoofingRiskSignal.MOCK_LOCATION_FLAG))
    assertTrue(mockEval.riskEvaluation.signals.contains(SpoofingRiskSignal.ZERO_REPORTED_ACCURACY))
    assertTrue(mockEval.riskEvaluation.summary.contains("bukan bukti otomatis"))

    // Impossible movement speed (Jakarta -> Makassar in 2 minutes)
    val jumpRisk = geo.evaluateSpoofingRisk(
      afterFirst, empA, geo.resolvePolicy(afterFirst, "tenant-a"),
      mksWarehouse.latitude, mksWarehouse.longitude, 15f, false, t2,
    )
    assertTrue(jumpRisk.signals.contains(SpoofingRiskSignal.IMPOSSIBLE_MOVEMENT_SPEED))
    assertTrue(jumpRisk.requiresReview)
  }

  @Test
  fun scenario_f_cross_tenant_isolation_g_unavailable_and_location_privacy() {
    val geoState = seedTenantAState()
    val now = wibEpoch(2026, 12, 29, 8, 0)

    // Scenario F: Tenant B admin cannot see/edit Tenant A locations or assign across tenants
    assertTrue(geo.listWorkLocations(geoState, adminB).getOrThrow().isEmpty())
    assertTrue(geo.upsertWorkLocation(geoState, adminB, jktHq.copy(name = "Hijack")).isFailure)
    assertTrue(geo.assignEmployeeToLocation(geoState, adminB, "emp-b-001", jktHq.id).isFailure)

    // Scenario G: GPS unavailable & stale age
    val unavail = geo.evaluateLocation(geoState, empA, null, null, null, null, serverNowEpochMs = now)
    assertEquals(GeofenceDecision.LOCATION_UNAVAILABLE, unavail.decision)
    val stale = geo.evaluateLocation(geoState, empA, jktHq.latitude, jktHq.longitude, 10f, 240, serverNowEpochMs = now)
    assertEquals(GeofenceDecision.LOCATION_UNAVAILABLE, stale.decision)

    // Privacy: peerA cannot view empA raw coordinates; self & HR Admin A can
    val (afterIn, _, _) =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "priv-1",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f), serverNowEpochMs = now,
      ).getOrThrow()
    val empAId = empA.employeeId!!
    assertTrue(geo.listLocationEventsForEmployee(afterIn, empA, empAId).isSuccess)
    assertTrue(geo.listLocationEventsForEmployee(afterIn, adminA, empAId).isSuccess)
    assertTrue(geo.listLocationEventsForEmployee(afterIn, peerA, empAId).isFailure)
    assertTrue(geo.listLocationEventsForEmployee(afterIn, adminB, empAId).getOrThrow().isEmpty())
  }

  @Test
  fun concurrent_check_in_with_location_and_remote_gateway_never_send_client_verdict() = runBlocking {
    val bodies = mutableListOf<String>()
    val liveCfg =
      SupabaseConfig(
        projectUrl = "https://example-project.supabase.co",
        publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.publicsig",
      )
    val ds =
      SupabaseAttendanceCoreDataSource(
        configProvider = { liveCfg },
        transport =
          object : AuthHttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
              bodies += jsonBody.orEmpty()
              return AuthHttpResponse(200, """{"ok":true}""")
            }
          },
      )
    val repo = NexGeofenceRepository(configProvider = { liveCfg }, geofenceEngine = geo, remoteDataSource = ds)
    repo.upsertWorkLocation(adminA, jktHq).getOrThrow()
    repo.assignEmployeeLocation(adminA, empA.employeeId!!, jktHq.id, isPrimary = true).getOrThrow()

    val now = wibEpoch(2026, 12, 29, 8, 0)
    val res =
      listOf(
        async { repo.checkInWithLocation(empA, morningShift, "c-loc-1", fixAt(jktHq.latitude, jktHq.longitude), bearerJwt = "jwt", serverNowEpochMs = now) },
        async { repo.checkInWithLocation(empA, morningShift, "c-loc-2", fixAt(jktHq.latitude, jktHq.longitude), bearerJwt = "jwt", serverNowEpochMs = now) },
      ).awaitAll()

    assertEquals(1, res.count { it.isSuccess })
    assertEquals(1, res.count { it.isFailure })
    assertTrue(bodies.isNotEmpty())
    bodies.forEach { b ->
      assertFalse("Must NEVER send client is_inside_geofence verdict", b.contains("is_inside_geofence"))
      assertFalse("Must NEVER send client_timestamp", b.contains("client_timestamp"))
      assertFalse("Must NEVER send service_role", b.contains("service_role"))
    }
    // Check explicit gateway call using JSONObject
    ds.callAction("jwt", "evaluate_location", "tenant-a", JSONObject().put("latitude", -6.22).put("longitude", 106.80))
    assertTrue(bodies.last().contains("evaluate_location"))
  }

  @Test
  fun sql_migration_phase02b_contains_all_tables_haversine_rls_and_rpcs() {
    val candidates =
      listOf(
        File("supabase/migrations/20261229_phase02b_gps_geofencing_engine.sql"),
        File("app/supabase/migrations/20261229_phase02b_gps_geofencing_engine.sql"),
      )
    val file = candidates.firstOrNull { it.exists() } ?: error("Phase 02B SQL migration missing")
    val sql = file.readText()
    listOf(
      "fn_haversine_distance_meters",
      "work_locations",
      "geofence_policies",
      "employee_work_locations",
      "attendance_location_events",
      "rpc_list_work_locations",
      "rpc_upsert_work_location",
      "rpc_set_work_location_active",
      "rpc_upsert_geofence_policy",
      "rpc_list_location_events",
      "rpc_review_location_event",
      "ABNORMAL_DISTANCE_JUMP",
      "p_accuracy_meters < 0",
      "p_location_age_seconds < -30",
      "require_gps_for_check_in",
      "idempotent_replay",
      "ev.employee_id = v_membership.employee_id",
      "reviewed_by",
      "reviewed_at",
      "review_note",
      "WITH CHECK (false)",
      "FROM PUBLIC, anon",
      "Asia/Jakarta",
      "Asia/Makassar",
      "Asia/Jayapura",
      "require_same_location_on_check_out",
    ).forEach { token ->
      assertTrue("Missing SQL invariant: $token", sql.contains(token))
    }

    // Verify no unchecked round(p_latitude::numeric, 6) or round(p_longitude::numeric, 6) outside CASE WHEN guard
    val checkInStart = sql.indexOf("CREATE OR REPLACE FUNCTION public.rpc_check_in_with_location")
    val checkOutEnd = sql.indexOf("REVOKE ALL ON FUNCTION public.rpc_check_out_with_location")
    val checkInOutBlock = sql.substring(checkInStart, checkOutEnd)
    val latMatches = Regex("round\\(p_latitude::numeric,\\s*6\\)").findAll(checkInOutBlock).count()
    val guardedLatMatches = Regex("CASE WHEN p_latitude BETWEEN -90 AND 90 THEN round\\(p_latitude::numeric,\\s*6\\)").findAll(checkInOutBlock).count()
    assertTrue("Expected guarded latitude rounding in check-in/out RPCs", latMatches > 0)
    assertEquals("Every round(p_latitude::numeric, 6) in check-in/out must be NULL/range guarded", latMatches, guardedLatMatches)
  }

  @Test
  fun second_pass_review_workflow_and_authorization_guards() {
    val geoState = seedTenantAState()
    val now = wibEpoch(2026, 12, 29, 8, 10)
    val (flaggedGeo, _, eval) =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "rev-in-1",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f, mock = true), serverNowEpochMs = now,
      ).getOrThrow()

    assertEquals(GeofenceDecision.LOCATION_REQUIRES_REVIEW, eval.decision)
    val event = flaggedGeo.locationEvents.first()
    assertEquals(LocationReviewStatus.PENDING_REVIEW, event.reviewStatus)

    // Plain employee & cross-tenant admin denied
    assertTrue(geo.reviewLocationEvent(flaggedGeo, empA, event.id, LocationReviewStatus.APPROVED, "self", now + 60_000L).isFailure)
    assertTrue(geo.reviewLocationEvent(flaggedGeo, adminB, event.id, LocationReviewStatus.APPROVED, "cross", now + 60_000L).isFailure)
    // Invalid target status denied
    assertTrue(geo.reviewLocationEvent(flaggedGeo, adminA, event.id, LocationReviewStatus.PENDING_REVIEW, "bad", now + 60_000L).isFailure)

    // Authorized HR Admin approves event
    val (reviewedGeo, updated) =
      geo.reviewLocationEvent(flaggedGeo, adminA, event.id, LocationReviewStatus.APPROVED, "Terverifikasi supervisor", now + 60_000L).getOrThrow()
    assertEquals(LocationReviewStatus.APPROVED, updated.reviewStatus)
    assertEquals(adminA.authUserId, updated.reviewedByUserId)
    assertEquals("Terverifikasi supervisor", updated.reviewNote)

    // Re-reviewing already-reviewed event is rejected
    assertTrue(geo.reviewLocationEvent(reviewedGeo, adminA, event.id, LocationReviewStatus.REJECTED, "dup", now + 120_000L).isFailure)
  }

  @Test
  fun second_pass_abnormal_jump_negative_inputs_clock_skew_and_optional_checkin_gps() {
    var geoState = seedTenantAState()
    val t1 = wibEpoch(2026, 12, 29, 8, 0)
    val (afterFirst, _, _) =
      geo.checkInWithLocation(
        geoState, AttendanceCoreDirectoryState(), empA, morningShift, "jump-1",
        fixAt(jktHq.latitude, jktHq.longitude, acc = 10f), serverNowEpochMs = t1,
      ).getOrThrow()

    // ~30 km north-ish in 20 minutes (~90 km/h < 180 km/h limit) -> ABNORMAL_DISTANCE_JUMP
    val t2 = t1 + 20 * 60_000L
    val jumpRisk = geo.evaluateSpoofingRisk(
      afterFirst, empA, geo.resolvePolicy(afterFirst, "tenant-a"),
      jktHq.latitude + 0.27, jktHq.longitude, 15f, false, t2,
    )
    assertTrue("Expected ABNORMAL_DISTANCE_JUMP signal", jumpRisk.signals.contains(SpoofingRiskSignal.ABNORMAL_DISTANCE_JUMP))

    // Negative accuracy & future clock-skew age rejected
    val negAcc = geo.evaluateLocation(geoState, empA, jktHq.latitude, jktHq.longitude, -5f, 5, serverNowEpochMs = t1)
    assertEquals(GeofenceDecision.LOCATION_INACCURATE, negAcc.decision)

    val futureSkew = geo.evaluateLocation(geoState, empA, jktHq.latitude, jktHq.longitude, 10f, -120, serverNowEpochMs = t1)
    assertEquals(GeofenceDecision.LOCATION_UNAVAILABLE, futureSkew.decision)

    // Monotonic elapsedRealtime clock defeats wall-clock rollback
    val effectiveAge = GeofenceEvaluator.computeEffectiveAgeSeconds(
      wallClockNowMs = t1 - 500_000L, // user rolled device clock backward
      locationWallClockMs = t1,
      elapsedRealtimeNowNanos = 300_000_000_000L,
      locationElapsedRealtimeNanos = 100_000_000_000L,
    )
    assertEquals(200, effectiveAge)

    // requireGpsForCheckIn = false allows check-in with null GPS cleanly
    geoState = geo.upsertPolicy(
      geoState, adminA,
      GeofencePolicy(id = "pol-no-gps-in", tenantId = "tenant-a", requireGpsForCheckIn = false),
    ).getOrThrow()
    val noGpsRes = geo.checkInWithLocation(
      geoState, AttendanceCoreDirectoryState(), empA, morningShift, "opt-in-1",
      LocationSnapshot(acquisitionState = LocationAcquisitionState.LOCATION_UNAVAILABLE),
      serverNowEpochMs = t1,
    )
    assertTrue(noGpsRes.isSuccess)
    assertEquals(GeofenceDecision.INSIDE_GEOFENCE, noGpsRes.getOrThrow().third.decision)
  }

  @Test
  fun second_pass_repository_wires_all_new_gateway_actions() = runBlocking {
    val actions = mutableListOf<String>()
    val liveCfg =
      SupabaseConfig(
        projectUrl = "https://example-project.supabase.co",
        publishableAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJyb2xlIjoiYW5vbiJ9.publicsig",
      )
    val ds =
      SupabaseAttendanceCoreDataSource(
        configProvider = { liveCfg },
        transport =
          object : AuthHttpTransport {
            override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
              val action = JSONObject(jsonBody.orEmpty()).optString("action")
              actions += action
              return AuthHttpResponse(200, """{"ok":true}""")
            }
          },
      )
    val repo = NexGeofenceRepository(configProvider = { liveCfg }, geofenceEngine = geo, remoteDataSource = ds)
    val now = wibEpoch(2026, 12, 29, 8, 5)
    repo.upsertWorkLocation(adminA, jktHq, bearerJwt = "jwt").getOrThrow()
    repo.setWorkLocationActive(adminA, jktHq.id, true, bearerJwt = "jwt").getOrThrow()
    repo.upsertPolicy(adminA, GeofencePolicy(id = "pol-1", tenantId = "tenant-a"), bearerJwt = "jwt").getOrThrow()
    repo.assignEmployeeLocation(adminA, empA.employeeId!!, jktHq.id, isPrimary = true, bearerJwt = "jwt").getOrThrow()
    repo.evaluateLocation(empA, fixAt(jktHq.latitude, jktHq.longitude), bearerJwt = "jwt", serverNowEpochMs = now).getOrThrow()
    repo.checkInWithLocation(empA, morningShift, "gw-mock-1", fixAt(jktHq.latitude, jktHq.longitude, mock = true), bearerJwt = "jwt", serverNowEpochMs = now).getOrThrow()
    val evId = repo.listLocationEvents(adminA, empA.employeeId!!, bearerJwt = "jwt").getOrThrow().first().id
    repo.reviewLocationEvent(adminA, evId, LocationReviewStatus.APPROVED, "OK", bearerJwt = "jwt", serverNowEpochMs = now + 10_000L).getOrThrow()

    listOf(
      "upsert_work_location",
      "set_work_location_active",
      "upsert_geofence_policy",
      "assign_work_location",
      "evaluate_location",
      "check_in_with_location",
      "list_location_events",
      "review_location_event",
    ).forEach { expected ->
      assertTrue("Missing remote gateway action call: $expected (got $actions)", actions.contains(expected))
    }
  }
}
