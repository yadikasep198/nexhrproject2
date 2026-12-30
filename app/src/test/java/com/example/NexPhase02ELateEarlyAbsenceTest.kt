package com.example

import com.example.core.auth.AuthBackendMode
import com.example.core.auth.AuthHttpResponse
import com.example.core.auth.AuthHttpTransport
import com.example.core.model.NexRole
import com.example.core.network.SupabaseConfig
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.core.AttendanceCoreRecord
import com.example.feature.attendance.core.AttendanceDailyStatus
import com.example.feature.attendance.core.AttendancePolicyConfig
import com.example.feature.attendance.core.AttendanceSessionStatus
import com.example.feature.attendance.core.AttendanceTransactionStatus
import com.example.feature.attendance.core.SupabaseAttendanceCoreDataSource
import com.example.feature.attendance.exception.AbsenceCategory
import com.example.feature.attendance.exception.ApprovalDecision
import com.example.feature.attendance.exception.AttendanceExceptionEngine
import com.example.feature.attendance.exception.ClarificationKind
import com.example.feature.attendance.exception.ExceptionDirectoryState
import com.example.feature.attendance.exception.ExceptionDomain
import com.example.feature.attendance.exception.ExceptionFilter
import com.example.feature.attendance.exception.ExceptionWorkflowStatus
import com.example.feature.attendance.exception.LateCategory
import com.example.feature.attendance.exception.NexAttendanceExceptionRepository
import com.example.feature.attendance.shift.ShiftDefinition
import com.example.feature.attendance.shift.ShiftTimeTrackingEngine
import com.example.feature.attendance.shift.ShiftType
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NexPhase02ELateEarlyAbsenceTest {

  private val shiftEngine = ShiftTimeTrackingEngine()
  private val engine = AttendanceExceptionEngine(serverClockMs = { 1_798_500_000_000L })
  private val basePolicy = AttendancePolicyConfig(policyId = "pol-1", tenantId = "t-1", lateToleranceMinutes = 15, earlyDepartureToleranceMinutes = 0, timezoneId = "Asia/Jakarta")

  private fun regularShift(
    id: String = "sh-reg",
    startMin: Int = 8 * 60,
    endMin: Int = 17 * 60,
    tolIn: Int = 15,
    grace: Int = 5,
    tolOut: Int = 0,
    shiftType: ShiftType = ShiftType.REGULAR,
    isOvernight: Boolean = false,
  ) = ShiftDefinition(
    id = id,
    tenantId = "t-1",
    code = "REG",
    name = "Shift Reguler",
    shiftType = shiftType,
    startMinuteOfDay = startMin,
    endMinuteOfDay = endMin,
    checkInToleranceMinutes = tolIn,
    checkOutToleranceMinutes = tolOut,
    gracePeriodMinutes = grace,
    applicableDays = setOf(1, 2, 3, 4, 5),
    isOvernight = isOvernight,
    timezoneId = "Asia/Jakarta",
  )

  private fun empActor(
    empId: String = "emp-1",
    tenantId: String = "t-1",
    branchId: String = "br-jkt",
    deptId: String = "dept-eng",
    role: NexRole = NexRole.EMPLOYEE,
    name: String = "Budi Santoso",
  ) = AttendanceActorContext(
    authUserId = "uid-$empId",
    tenantId = tenantId,
    companyName = "PT Nusantara",
    role = role,
    fullName = name,
    employeeId = empId,
    branchId = branchId,
    departmentId = deptId,
  )

  private fun resolveRepoFile(rel: String): File =
    listOf(File(rel), File("app/$rel")).firstOrNull { it.exists() } ?: error("Missing $rel")

  @Test
  fun late_arrival_respects_tolerance_and_grace_period_and_classifies_categories() {
    val emp = empActor()
    val shift = regularShift(startMin = 8 * 60, endMin = 17 * 60, tolIn = 10, grace = 5)
    // 08:14 WIB is within 10+5=15m tolerance -> NOT late
    val onTimeCheckIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 8 * 60 + 14, "Asia/Jakarta")
    val checkOut = shiftEngine.dateTimeToEpochMs("2026-12-28", 17 * 60 + 5, "Asia/Jakarta")
    val recOnTime = AttendanceCoreRecord(
      recordId = "att-ok", tenantId = "t-1", employeeId = "emp-1", employeeName = "Budi",
      workDateIso = "2026-12-28", checkInAtEpochMs = onTimeCheckIn, checkOutAtEpochMs = checkOut,
      transactionStatus = AttendanceTransactionStatus.CHECKED_OUT, dailyStatus = AttendanceDailyStatus.PRESENT,
      sessionStatus = AttendanceSessionStatus.CLOSED,
    )
    val stOnTime = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = recOnTime,
    ).getOrThrow()
    assertTrue(stOnTime.exceptions.isEmpty())

    // 08:25 WIB is 25m > 15m -> LATE_ARRIVAL (MODERATE)
    val lateIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 8 * 60 + 25, "Asia/Jakarta")
    val recLate = recOnTime.copy(recordId = "att-late", checkInAtEpochMs = lateIn)
    val stLate = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = recLate,
    ).getOrThrow()
    val exc = stLate.exceptions.values.single()
    assertEquals(ExceptionDomain.LATE_ARRIVAL, exc.domain)
    assertEquals(25, exc.violationMinutes)
    assertEquals(LateCategory.MODERATE, exc.lateCategory)
    assertTrue(exc.isViolation)
  }

  @Test
  fun early_departure_detects_violation_and_supports_pre_approved_permit() {
    val emp = empActor()
    val shift = regularShift(tolOut = 10)
    val checkIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 8 * 60, "Asia/Jakarta")
    val earlyOut = shiftEngine.dateTimeToEpochMs("2026-12-28", 15 * 60 + 30, "Asia/Jakarta") // 90m early
    val rec = AttendanceCoreRecord(
      recordId = "att-early", tenantId = "t-1", employeeId = "emp-1", employeeName = "Budi",
      workDateIso = "2026-12-28", checkInAtEpochMs = checkIn, checkOutAtEpochMs = earlyOut,
      transactionStatus = AttendanceTransactionStatus.CHECKED_OUT, dailyStatus = AttendanceDailyStatus.EARLY_DEPARTURE,
      sessionStatus = AttendanceSessionStatus.CLOSED,
    )
    val stViolation = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = rec,
      preApprovedEarlyPermit = false,
    ).getOrThrow()
    val exc = stViolation.exceptions.values.single()
    assertEquals(ExceptionDomain.EARLY_DEPARTURE, exc.domain)
    assertEquals(90, exc.violationMinutes)
    assertTrue(exc.isViolation)
    assertEquals(ExceptionWorkflowStatus.DETECTED, exc.status)

    val stPermitted = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = rec,
      preApprovedEarlyPermit = true,
    ).getOrThrow()
    val permitted = stPermitted.exceptions.values.single()
    assertEquals(ExceptionWorkflowStatus.APPROVED, permitted.status)
    assertFalse(permitted.isViolation)
  }

  @Test
  fun overnight_shift_resolves_cross_date_end_without_false_early_departure() {
    val emp = empActor()
    val nightShift = regularShift(id = "sh-night", startMin = 22 * 60, endMin = 6 * 60, isOvernight = true)
    val checkIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 22 * 60 + 2, "Asia/Jakarta")
    val checkOutNextDay = shiftEngine.dateTimeToEpochMs("2026-12-29", 6 * 60 + 5, "Asia/Jakarta")
    val rec = AttendanceCoreRecord(
      recordId = "att-night", tenantId = "t-1", employeeId = "emp-1", employeeName = "Budi",
      workDateIso = "2026-12-28", checkInAtEpochMs = checkIn, checkOutAtEpochMs = checkOutNextDay,
      transactionStatus = AttendanceTransactionStatus.CHECKED_OUT, dailyStatus = AttendanceDailyStatus.PRESENT,
      sessionStatus = AttendanceSessionStatus.CLOSED,
    )
    val st = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = nightShift, policy = basePolicy, attendanceRecord = rec,
    ).getOrThrow()
    assertTrue("Overnight check-out at 06:05 next day must NOT trigger early departure", st.exceptions.isEmpty())
  }

  @Test
  fun flexible_shift_holidays_non_working_days_and_approved_leave_never_auto_violate() {
    val emp = empActor()
    val flexShift = regularShift(id = "sh-flex", shiftType = ShiftType.FLEXIBLE)
    val lateCheckIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 11 * 60, "Asia/Jakarta")
    val rec = AttendanceCoreRecord(
      recordId = "att-flex", tenantId = "t-1", employeeId = "emp-1", employeeName = "Budi",
      workDateIso = "2026-12-28", checkInAtEpochMs = lateCheckIn, checkOutAtEpochMs = null,
      transactionStatus = AttendanceTransactionStatus.CHECKED_IN, dailyStatus = AttendanceDailyStatus.INCOMPLETE,
      sessionStatus = AttendanceSessionStatus.OPEN,
    )
    // Flexible shift + incomplete session -> zero exceptions
    val stFlex = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = flexShift, policy = basePolicy, attendanceRecord = rec,
    ).getOrThrow()
    assertTrue(stFlex.exceptions.isEmpty())

    // Holiday & Sunday non-working day with null attendance -> zero Unexcused Absence
    val reg = regularShift()
    val stHoliday = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-25", shift = reg, policy = basePolicy, attendanceRecord = null, holidaysIso = setOf("2026-12-25"),
    ).getOrThrow()
    assertTrue(stHoliday.exceptions.isEmpty())

    val stSunday = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-27", shift = reg, policy = basePolicy, attendanceRecord = null,
    ).getOrThrow()
    assertTrue(stSunday.exceptions.isEmpty())

    // Existing approved leave_request -> APPROVED_LEAVE (RESOLVED, isViolation = false)
    val stLeave = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = reg, policy = basePolicy, attendanceRecord = null,
      approvedLeaveRequestId = "lr-approved-99",
    ).getOrThrow()
    val leaveExc = stLeave.exceptions.values.single()
    assertEquals(AbsenceCategory.APPROVED_LEAVE, leaveExc.absenceCategory)
    assertEquals("lr-approved-99", leaveExc.linkedLeaveRequestId)
    assertEquals(ExceptionWorkflowStatus.RESOLVED, leaveExc.status)
    assertFalse(leaveExc.isViolation)
  }

  @Test
  fun duplicate_sync_is_strictly_idempotent_and_incomplete_session_never_auto_absents() {
    val emp = empActor()
    val shift = regularShift()
    // Open session (checked in at 09:00, not checked out yet) -> detects LATE_ARRIVAL ONLY, never EARLY_DEPARTURE or ABSENCE
    val openIn = shiftEngine.dateTimeToEpochMs("2026-12-28", 9 * 60, "Asia/Jakarta")
    val recOpen = AttendanceCoreRecord(
      recordId = "att-open", tenantId = "t-1", employeeId = "emp-1", employeeName = "Budi",
      workDateIso = "2026-12-28", checkInAtEpochMs = openIn, checkOutAtEpochMs = null,
      transactionStatus = AttendanceTransactionStatus.CHECKED_IN, dailyStatus = AttendanceDailyStatus.INCOMPLETE,
      sessionStatus = AttendanceSessionStatus.OPEN,
    )
    val first = engine.detectAndSyncForEmployeeDay(
      state = ExceptionDirectoryState(), actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = recOpen, idempotencySeed = "s1",
    ).getOrThrow()
    assertEquals(1, first.exceptions.size)
    assertEquals(ExceptionDomain.LATE_ARRIVAL, first.exceptions.values.single().domain)

    val second = engine.detectAndSyncForEmployeeDay(
      state = first, actor = emp, targetEmployeeId = "emp-1", targetEmployeeName = "Budi",
      workDateIso = "2026-12-28", shift = shift, policy = basePolicy, attendanceRecord = recOpen, idempotencySeed = "s2",
    ).getOrThrow()
    assertEquals("Re-sync must not duplicate exception records", 1, second.exceptions.size)
  }

  @Test
  fun clarification_workflow_rbac_scope_anti_self_approval_and_hr_notes() {
    val emp = empActor(empId = "emp-1", branchId = "br-jkt", deptId = "dept-eng")
    val supSameDept = empActor(empId = "emp-sup", branchId = "br-jkt", deptId = "dept-eng", role = NexRole.SUPERVISOR, name = "Sup Andi")
    val supOtherDept = empActor(empId = "emp-sup2", branchId = "br-jkt", deptId = "dept-sales", role = NexRole.SUPERVISOR, name = "Sup Sales")
    val branchMgrOther = empActor(empId = "emp-bm", branchId = "br-bdg", deptId = "dept-eng", role = NexRole.BRANCH_MANAGER, name = "BM Bandung")
    val hrAdmin = empActor(empId = "emp-hr", branchId = "br-jkt", deptId = "dept-hr", role = NexRole.HR_ADMIN, name = "HR Dina")
    val otherTenantHr = empActor(empId = "emp-t2", tenantId = "t-2", role = NexRole.HR_MANAGER, name = "HR T2")

    // Employee submits Sick absence clarification
    val (s1, exc) = engine.submitClarification(
      state = ExceptionDirectoryState(), actor = emp, requestKind = ClarificationKind.ABSENCE_CLARIFICATION,
      absenceCategory = AbsenceCategory.SICK, reasonCategory = "SAKIT_MEDIS",
      reasonDetail = "Demam tinggi dan surat dokter terlampir.", workDateIso = "2026-12-28",
      idempotencyKey = "idem-1",
    ).getOrThrow()

    // Idempotent replay
    val (s1Replay, excReplay) = engine.submitClarification(
      state = s1, actor = emp, requestKind = ClarificationKind.ABSENCE_CLARIFICATION,
      absenceCategory = AbsenceCategory.SICK, reasonCategory = "SAKIT_MEDIS",
      reasonDetail = "Demam tinggi dan surat dokter terlampir.", workDateIso = "2026-12-28",
      idempotencyKey = "idem-1",
    ).getOrThrow()
    assertEquals(exc.id, excReplay.id)
    assertEquals(1, s1Replay.clarifications.size)

    // Self-approval blocked
    assertFalse(engine.canApproveRecord(emp, exc))
    assertTrue(engine.reviewException(s1, emp, exc.id, ApprovalDecision.APPROVED).isFailure)

    // Cross-dept supervisor, cross-branch manager, and cross-tenant HR blocked
    assertTrue(engine.reviewException(s1, supOtherDept, exc.id, ApprovalDecision.APPROVED).isFailure)
    assertTrue(engine.reviewException(s1, branchMgrOther, exc.id, ApprovalDecision.APPROVED).isFailure)
    assertTrue(engine.reviewException(s1, otherTenantHr, exc.id, ApprovalDecision.APPROVED).isFailure)
    assertFalse(engine.canViewRecord(supOtherDept, exc))
    assertFalse(engine.canViewRecord(otherTenantHr, exc))

    // Rejection without reason fails
    assertTrue(engine.reviewException(s1, supSameDept, exc.id, ApprovalDecision.REJECTED, reason = "").isFailure)

    // Same-dept supervisor approves
    val (s2, approved) = engine.reviewException(s1, supSameDept, exc.id, ApprovalDecision.APPROVED, reason = "Surat dokter valid").getOrThrow()
    assertEquals(ExceptionWorkflowStatus.APPROVED, approved.status)
    assertFalse(approved.isViolation)

    // Supervisor cannot add HR notes, HR Admin can
    assertTrue(engine.reviewException(s2, supSameDept, exc.id, ApprovalDecision.HR_NOTE_ADDED, hrNote = "test").isFailure)
    val (s3, noted) = engine.reviewException(s2, hrAdmin, exc.id, ApprovalDecision.HR_NOTE_ADDED, hrNote = "Arsip klaim medis terverifikasi HR.").getOrThrow()
    assertEquals("Arsip klaim medis terverifikasi HR.", noted.hrNote)
    assertTrue(s3.approvals.size == 2)
    assertTrue(s3.notifications.any { it.recipientEmployeeId == "emp-1" })
  }

  @Test
  fun supporting_document_enforces_mime_size_sha256_and_private_bucket_ownership() {
    val emp = empActor(empId = "emp-1")
    val stranger = empActor(empId = "emp-other")
    val (s1, exc) = engine.submitClarification(
      state = ExceptionDirectoryState(), actor = emp, requestKind = ClarificationKind.ABSENCE_CLARIFICATION,
      absenceCategory = AbsenceCategory.SICK, reasonDetail = "Istirahat sakit 1 hari.", workDateIso = "2026-12-28",
      idempotencyKey = "idem-doc-1",
    ).getOrThrow()

    assertTrue(engine.attachSupportingDocument(s1, stranger, exc.id, "surat.pdf", "application/pdf", 1024L, "a".repeat(64), "dk1").isFailure)
    assertTrue(engine.attachSupportingDocument(s1, emp, exc.id, "virus.exe", "application/x-msdownload", 1024L, "a".repeat(64), "dk2").isFailure)
    assertTrue(engine.attachSupportingDocument(s1, emp, exc.id, "huge.pdf", "application/pdf", 6_000_000L, "a".repeat(64), "dk3").isFailure)

    val (s2, doc) = engine.attachSupportingDocument(s1, emp, exc.id, "surat_dokter.pdf", "application/pdf", 120_000L, "b".repeat(64), "dk4").getOrThrow()
    assertEquals("attendance-exception-docs", doc.bucketId)
    assertTrue(doc.storageObjectPath.startsWith("t-1/emp-1/${exc.id}/"))
    assertEquals(1, s2.documents.size)
  }

  @Test
  fun repository_reports_honest_blocked_mode_and_parses_live_edge_gateway_when_configured() = runBlocking {
    val unconfiguredRepo = NexAttendanceExceptionRepository(configProvider = { SupabaseConfig("", "") })
    assertEquals(AuthBackendMode.BLOCKED_NOT_CONFIGURED, unconfiguredRepo.mode)

    val liveCalls = mutableListOf<String>()
    val transport = object : AuthHttpTransport {
      override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
        liveCalls.add(jsonBody.orEmpty())
        val payload = when {
          jsonBody?.contains("list_attendance_exceptions") == true ->
            """{"items":[{"id":"exc-live-1","tenant_id":"t-1","employee_id":"emp-1","employee_name":"Budi","exception_domain":"LATE_ARRIVAL","work_date":"2026-12-28","status":"DETECTED","violation_minutes":22,"is_violation":true}]}"""
          jsonBody?.contains("get_exception_summary") == true ->
            """{"total_exceptions":1,"late_count":1,"early_departure_count":0,"absence_count":0,"pending_review_count":1,"approved_count":0,"rejected_count":0,"total_late_minutes":22,"total_early_minutes":0}"""
          else -> "{}"
        }
        return AuthHttpResponse(200, payload)
      }
    }
    val liveRepo = NexAttendanceExceptionRepository(
      configProvider = { SupabaseConfig("https://example.supabase.co", "anon-key-placeholder") },
      remoteDataSource = SupabaseAttendanceCoreDataSource({ SupabaseConfig("https://example.supabase.co", "anon-key-placeholder") }, transport),
    )
    assertEquals(AuthBackendMode.LIVE_SUPABASE, liveRepo.mode)
    val actor = empActor()
    val list = liveRepo.listExceptions(actor, ExceptionFilter(), bearerJwt = "jwt-abc").getOrThrow()
    val sum = liveRepo.getSummary(actor, ExceptionFilter(), bearerJwt = "jwt-abc").getOrThrow()
    assertEquals(1, list.size)
    assertEquals(22, list.single().violationMinutes)
    assertEquals(1, sum.lateCount)
    assertNotNull(liveCalls.firstOrNull { it.contains("list_attendance_exceptions") })
  }

  @Test
  fun live_repository_parses_enriched_detail_clarifications_approvals_documents_and_audits() = runBlocking {
    val calls = mutableListOf<String>()
    val transport = object : AuthHttpTransport {
      override suspend fun request(method: String, url: String, headers: Map<String, String>, jsonBody: String?): AuthHttpResponse {
        calls.add(jsonBody.orEmpty())
        val payload = when {
          jsonBody?.contains("get_exception_detail") == true ->
            """{
              "exception":{
                "id":"exc-d-1","tenant_id":"t-1","employee_id":"emp-1","employee_name":"Budi",
                "branch_id":"br-jkt","branch_name":"Cabang Jakarta","department_id":"dept-eng","department_name":"Engineering",
                "exception_domain":"EARLY_DEPARTURE","work_date":"2026-12-28","status":"APPROVED","violation_minutes":45,
                "is_violation":false,"shift_label":"Shift Pagi (08:00-17:00)","is_pre_approved_permit":true,
                "reason_category":"URUSAN_KELUARGA_DARURAT","reason_detail":"Izin keluarga mendesak","hr_note":"Verified HR"
              },
              "clarifications":[{"id":"clr-1","tenant_id":"t-1","exception_record_id":"exc-d-1","employee_id":"emp-1","request_kind":"EARLY_LEAVE_PERMIT","reason_category":"URUSAN_KELUARGA_DARURAT","reason_detail":"Izin keluarga mendesak","status":"APPROVED","idempotency_key":"k1"}],
              "approvals":[{"id":"apr-1","tenant_id":"t-1","exception_record_id":"exc-d-1","employee_id":"emp-1","actor_user_id":"uid-sup","actor_role":"SUPERVISOR","decision":"APPROVED","previous_status":"SUBMITTED","new_status":"APPROVED","decision_reason":"Disetujui"}],
              "documents":[{"id":"doc-1","tenant_id":"t-1","exception_record_id":"exc-d-1","employee_id":"emp-1","bucket_id":"attendance-exception-docs","storage_object_path":"t-1/emp-1/exc-d-1/izin.pdf","file_name":"izin.pdf","mime_type":"application/pdf","file_size_bytes":2048,"sha256_hex":"${"c".repeat(64)}","upload_status":"UPLOADED","uploaded_by_user_id":"uid-1","idempotency_key":"dk-1"}],
              "audit_logs":[{"id":"aud-1","actor_user_id":"uid-sup","action_type":"EXCEPTION_APPROVED","reason":"Disetujui","before_state":{"status":"SUBMITTED"},"after_state":{"status":"APPROVED"}}]
            }"""
          jsonBody?.contains("confirm_exception_document") == true -> """{"confirmed":true}"""
          else -> "{}"
        }
        return AuthHttpResponse(200, payload)
      }
    }
    val liveRepo = NexAttendanceExceptionRepository(
      configProvider = { SupabaseConfig("https://example.supabase.co", "anon-key-placeholder") },
      remoteDataSource = SupabaseAttendanceCoreDataSource({ SupabaseConfig("https://example.supabase.co", "anon-key-placeholder") }, transport),
    )
    val actor = empActor()
    val detail = liveRepo.getDetail(actor, "exc-d-1", bearerJwt = "jwt-abc").getOrThrow()
    assertEquals("Cabang Jakarta", detail.record.branchName)
    assertEquals("Engineering", detail.record.departmentName)
    assertTrue(detail.record.isPreApprovedPermit)
    assertEquals("Verified HR", detail.record.hrNote)
    assertEquals(1, detail.clarifications.size)
    assertEquals(1, detail.approvals.size)
    assertEquals(1, detail.documents.size)
    assertEquals(1, detail.auditLogs.size)

    liveRepo.confirmDocumentUpload(actor, "doc-1", bearerJwt = "jwt-abc").getOrThrow()
    assertTrue(calls.any { it.contains("confirm_exception_document") })
  }

  @Test
  fun sql_migration_and_edge_gateway_meet_phase02e_security_and_contract_gates() {
    val sql = resolveRepoFile("supabase/migrations/20261229_phase02e_late_early_absence_engine.sql").readText()
    assertFalse("Must never reference m.auth_user_id", sql.contains("m.auth_user_id"))
    assertFalse("Must never reference m.scope_level", sql.contains("m.scope_level"))
    assertTrue(sql.contains("attendance-exception-docs"))
    assertTrue(sql.contains("WITH CHECK (false)"))
    assertTrue(sql.contains("SET search_path = public, auth"))
    assertTrue(sql.contains("FROM PUBLIC, anon"))
    assertTrue(sql.contains("REFERENCES public.leave_requests(id)"))
    assertTrue(sql.contains("v_emp.auth_user_id"))
    assertTrue(sql.contains("schedule_exceptions"))

    val gateway = resolveRepoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    val actions = listOf(
      "detect_attendance_exceptions",
      "list_attendance_exceptions",
      "submit_exception_clarification",
      "review_attendance_exception",
      "authorize_exception_document",
      "confirm_exception_document",
      "get_exception_summary",
      "get_exception_detail",
    )
    actions.forEach { act ->
      assertTrue("Edge gateway missing $act", gateway.contains("case \"$act\":"))
    }
    val allActions = Regex("""case\s+"([a-z0-9_]+)"\s*:""").findAll(gateway).map { it.groupValues[1] }.toList()
    assertTrue("Expected at least 64 distinct actions, got ${allActions.distinct().size}", allActions.distinct().size >= 64)
    assertTrue(gateway.contains("createSignedUrl"))
  }
}
