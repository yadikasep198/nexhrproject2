package com.example.feature.leave.engine

import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.exception.AbsenceCategory
import com.example.feature.attendance.exception.AttendanceExceptionRecord
import com.example.feature.attendance.exception.ExceptionDirectoryState
import com.example.feature.attendance.exception.ExceptionDomain
import com.example.feature.attendance.exception.ExceptionWorkflowStatus
import com.example.feature.attendance.overtime.OvertimeRequest
import com.example.feature.attendance.overtime.OvertimeStatus
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import java.util.UUID

/**
 * NEXHR PHASE 03A — LEAVE MANAGEMENT ENGINE
 *
 * Covers:
 * - Leave Type CRUD & safe deactivation (prevents duplicate codes & hard deletes)
 * - Versioned Leave Policy Foundation (explicit NEEDS_LEGAL_CONFIGURATION safety, notice, tenure, half-day, holiday/weekend rules)
 * - Full Leave Request Lifecycle (DRAFT -> SUBMITTED -> PENDING_APPROVAL -> NEEDS_REVISION -> APPROVED/REJECTED;
 *   APPROVED -> CANCEL_REQUESTED -> CANCELLED; DRAFT/SUBMITTED/PENDING_APPROVAL/NEEDS_REVISION -> WITHDRAWN)
 * - Multi-level approval workflow with strict self-approval block, org scope & active delegation rules
 * - Balance reservation/consumption/release contract (delegates to Phase 03B adapter)
 * - Attendance reconciliation (approved != unexcused absence; cancelled triggers reconcile; idempotent)
 * - Overtime conflict guard (blocks full-day leave overlapping active overtime)
 * - Private document security (MIME/ext/size/SHA-256, safe replacement/soft-deactivation, no public URLs, access audit)
 * - Privacy-safe calendar projection (monthly/weekly × employee/dept/branch/company + type/dept/branch filters)
 * - Deduplicated notifications & immutable audit logs
 */
class LeavePhase03AEngine(
  private val balanceContract: LeaveBalanceServiceContract = LedgerBalanceContractAdapter(),
) {

  private val hrRoles = setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)
  private val managerRoles = setOf(NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER)
  private val approverRoles = setOf(
    NexRole.SUPERVISOR,
    NexRole.DEPARTMENT_MANAGER,
    NexRole.BRANCH_MANAGER,
    NexRole.HR_ADMIN,
    NexRole.HR_MANAGER,
    NexRole.TENANT_OWNER,
    NexRole.TENANT_ADMIN,
  )
  private val allowedExtensions = setOf("pdf", "jpg", "jpeg", "png")
  private val allowedMimeTypes = setOf("application/pdf", "image/jpeg", "image/png")
  private val maxDocumentBytes = 5L * 1024L * 1024L

  fun canManageTypesOrPolicies(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in hrRoles

  fun canApprove(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in approverRoles

  fun canViewCompanyCalendar(actor: AttendanceActorContext): Boolean =
    actor.isSessionValid && actor.role in hrRoles

  fun isTransitionAllowed(from: LeaveLifecycleStatus, to: LeaveLifecycleStatus): Boolean =
    when (from) {
      LeaveLifecycleStatus.DRAFT -> to in setOf(
        LeaveLifecycleStatus.DRAFT,
        LeaveLifecycleStatus.SUBMITTED,
        LeaveLifecycleStatus.PENDING_APPROVAL,
        LeaveLifecycleStatus.AWAITING_DOCUMENT,
        LeaveLifecycleStatus.APPROVED,
        LeaveLifecycleStatus.WITHDRAWN,
      )
      LeaveLifecycleStatus.AWAITING_DOCUMENT -> to in setOf(
        LeaveLifecycleStatus.PENDING_APPROVAL,
        LeaveLifecycleStatus.APPROVED,
        LeaveLifecycleStatus.WITHDRAWN,
      )
      LeaveLifecycleStatus.SUBMITTED -> to in setOf(
        LeaveLifecycleStatus.PENDING_APPROVAL,
        LeaveLifecycleStatus.NEEDS_REVISION,
        LeaveLifecycleStatus.APPROVED,
        LeaveLifecycleStatus.REJECTED,
        LeaveLifecycleStatus.WITHDRAWN,
      )
      LeaveLifecycleStatus.PENDING_APPROVAL -> to in setOf(
        LeaveLifecycleStatus.PENDING_APPROVAL,
        LeaveLifecycleStatus.NEEDS_REVISION,
        LeaveLifecycleStatus.APPROVED,
        LeaveLifecycleStatus.REJECTED,
        LeaveLifecycleStatus.WITHDRAWN,
      )
      LeaveLifecycleStatus.NEEDS_REVISION -> to in setOf(
        LeaveLifecycleStatus.PENDING_APPROVAL,
        LeaveLifecycleStatus.AWAITING_DOCUMENT,
        LeaveLifecycleStatus.APPROVED,
        LeaveLifecycleStatus.WITHDRAWN,
      )
      LeaveLifecycleStatus.APPROVED -> to == LeaveLifecycleStatus.CANCEL_REQUESTED
      LeaveLifecycleStatus.CANCEL_REQUESTED -> to in setOf(LeaveLifecycleStatus.CANCELLED, LeaveLifecycleStatus.APPROVED)
      LeaveLifecycleStatus.REJECTED, LeaveLifecycleStatus.CANCELLED, LeaveLifecycleStatus.WITHDRAWN -> false
    }

  private fun isWithinScope(actor: AttendanceActorContext, branchId: String?, departmentId: String?): Boolean =
    when (actor.role) {
      NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN -> true
      NexRole.BRANCH_MANAGER -> actor.branchId == null || branchId == null || actor.branchId == branchId
      NexRole.DEPARTMENT_MANAGER -> actor.departmentId == null || departmentId == null || actor.departmentId == departmentId
      NexRole.SUPERVISOR ->
        (actor.branchId == null || branchId == null || actor.branchId == branchId) &&
          (actor.departmentId == null || departmentId == null || actor.departmentId == departmentId)
      else -> false
    }

  // --- 1. Leave Type Management ---
  fun upsertLeaveType(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    config: LeaveTypeConfig,
  ): Result<Pair<LeaveEngineState, LeaveTypeConfig>> = runCatching {
    require(canManageTypesOrPolicies(actor)) { "Hanya HR/Admin yang dapat mengelola jenis cuti." }
    require(config.tenantId == actor.tenantId) { "Pelanggaran isolasi tenant." }
    val normalizedCode = config.code.trim().uppercase()
    require(normalizedCode.isNotEmpty() && config.name.trim().isNotEmpty()) { "Kode dan nama jenis cuti wajib diisi." }
    val duplicate = state.leaveTypes.any { it.tenantId == actor.tenantId && it.code.equals(normalizedCode, ignoreCase = true) && it.id != config.id }
    require(!duplicate) { "Kode jenis cuti $normalizedCode sudah digunakan pada tenant ini." }
    if (config.effectiveTo != null) {
      require(config.effectiveTo >= config.effectiveFrom) { "Tanggal berakhir tidak boleh lebih awal dari tanggal berlaku." }
    }

    val existing = state.leaveTypes.firstOrNull { it.id == config.id && it.tenantId == actor.tenantId }
    val saved = config.copy(
      id = existing?.id ?: config.id.ifBlank { "lt-${UUID.randomUUID()}" },
      code = normalizedCode,
      name = config.name.trim(),
      referencedByTransactionsCount = existing?.referencedByTransactionsCount ?: config.referencedByTransactionsCount,
    )
    val nextTypes = if (existing == null) state.leaveTypes + saved else state.leaveTypes.map { if (it.id == saved.id) saved else it }
    val action = if (existing == null) "LEAVE_TYPE_CREATED" else if (saved.isActive) "LEAVE_TYPE_UPDATED" else "LEAVE_TYPE_DEACTIVATED"
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_TYPE",
      entityId = saved.id,
      action = action,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "$action: ${saved.code} (${saved.name})",
      createdAtEpochMs = System.currentTimeMillis(),
    )
    state.copy(leaveTypes = nextTypes, auditLogs = state.auditLogs + audit) to saved
  }

  fun deleteLeaveType(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    leaveTypeId: String,
  ): Result<LeaveEngineState> = runCatching {
    require(canManageTypesOrPolicies(actor)) { "Hanya HR/Admin yang dapat menghapus jenis cuti." }
    val target = state.leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
      ?: error("Jenis cuti tidak ditemukan.")
    val isReferenced = target.referencedByTransactionsCount > 0 ||
      state.requests.any { it.tenantId == actor.tenantId && it.leaveTypeId == leaveTypeId } ||
      state.legacyTransactions.any { it.tenantId == actor.tenantId && it.leaveTypeId == leaveTypeId }
    require(!isReferenced) { "Jenis cuti '${target.name}' sudah memiliki riwayat transaksi. Gunakan penonaktifan aman." }
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_TYPE",
      entityId = target.id,
      action = "LEAVE_TYPE_DELETED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "Hapus jenis cuti tanpa transaksi: ${target.code}",
      createdAtEpochMs = System.currentTimeMillis(),
    )
    state.copy(leaveTypes = state.leaveTypes.filterNot { it.id == leaveTypeId }, auditLogs = state.auditLogs + audit)
  }

  // --- 2. Policy Foundation ---
  fun upsertPolicy(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    policy: LeavePolicyFoundation,
  ): Result<Pair<LeaveEngineState, LeavePolicyFoundation>> = runCatching {
    require(canManageTypesOrPolicies(actor)) { "Hanya HR/Admin yang dapat mengelola kebijakan cuti." }
    require(policy.tenantId == actor.tenantId) { "Pelanggaran isolasi tenant." }
    require(state.leaveTypes.any { it.id == policy.leaveTypeId && it.tenantId == actor.tenantId }) {
      "Jenis cuti tidak ditemukan pada tenant ini."
    }
    if (policy.effectiveTo != null) {
      require(policy.effectiveTo >= policy.effectiveFrom) { "Tanggal berakhir kebijakan tidak boleh lebih awal dari tanggal berlaku." }
    }
    val nextVersion = (state.policies.filter { it.tenantId == actor.tenantId && it.leaveTypeId == policy.leaveTypeId }.maxOfOrNull { it.version } ?: 0) + 1
    val saved = policy.copy(
      id = policy.id.ifBlank { "lp-${UUID.randomUUID()}" },
      version = nextVersion,
    )
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_POLICY",
      entityId = saved.id,
      action = "LEAVE_POLICY_VERSION_CREATED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "${saved.policyName} v$nextVersion (${saved.legalVerificationStatus.name})",
      createdAtEpochMs = System.currentTimeMillis(),
    )
    state.copy(policies = state.policies + saved, auditLogs = state.auditLogs + audit) to saved
  }

  fun activePolicyFor(state: LeaveEngineState, tenantId: String, leaveTypeId: String, date: AttendanceDate): LeavePolicyFoundation? =
    state.policies
      .filter { it.tenantId == tenantId && it.leaveTypeId == leaveTypeId && it.effectiveFrom <= date && (it.effectiveTo == null || it.effectiveTo >= date) }
      .maxByOrNull { it.version }

  // --- 3. Working Day & Duration Calculation ---
  fun calculateEffectiveDays(
    startDate: AttendanceDate,
    endDate: AttendanceDate,
    halfDayPeriod: HalfDayPeriod,
    policy: LeavePolicyFoundation?,
    holidays: Set<AttendanceDate>,
  ): Pair<Int, Double> {
    if (endDate < startDate) return 0 to 0.0
    var days = 0
    var cursor = startDate
    var guard = 0
    while (cursor <= endDate && guard < 366) {
      val dow = AttendanceTimeCalculator.dayOfWeekIso(cursor)
      val weekendOk = (policy?.includeWeekends == true) || dow < 6
      val holidayOk = (policy?.includePublicHolidays == true) || cursor !in holidays
      if (weekendOk && holidayOk) days++
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      guard++
    }
    val units = if (halfDayPeriod != HalfDayPeriod.FULL_DAY) {
      if (days > 0) 0.5 else 0.0
    } else {
      days.toDouble()
    }
    return days to units
  }

  // --- 4. Document Security ---
  fun validateDocument(
    tenantId: String,
    employeeId: String,
    requestId: String,
    fileName: String,
    extension: String,
    mimeType: String,
    sizeBytes: Long,
    storagePath: String,
    sha256Hash: String,
  ): Result<Unit> = runCatching {
    val ext = extension.trim().lowercase()
    val mime = mimeType.trim().lowercase()
    require(ext in allowedExtensions) { "Ekstensi file .$ext tidak didukung (hanya pdf, jpg, jpeg, png)." }
    require(mime in allowedMimeTypes) { "MIME type file tidak valid." }
    val mimeMatches =
      (ext == "pdf" && mime == "application/pdf") ||
        (ext in setOf("jpg", "jpeg") && mime == "image/jpeg") ||
        (ext == "png" && mime == "image/png")
    require(mimeMatches) { "MIME type $mime tidak sesuai dengan ekstensi .$ext." }
    require(sizeBytes in 1..maxDocumentBytes) { "Ukuran dokumen harus antara 1 byte dan 5 MB." }
    require(fileName.isNotBlank() && !fileName.contains("..") && !fileName.contains("\\")) { "Nama file tidak valid." }
    require(!storagePath.contains("..") && !storagePath.contains("\\") && !storagePath.startsWith("http://") && !storagePath.startsWith("https://")) {
      "Dokumen cuti tidak boleh disimpan pada URL publik atau jalur tidak aman."
    }
    val expectedPrefix = "leave-attachments/$tenantId/$employeeId/$requestId/"
    require(storagePath.startsWith(expectedPrefix)) { "Jalur storage privat harus diawali $expectedPrefix." }
    require(sha256Hash.length == 64 && sha256Hash.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
      "Checksum SHA-256 dokumen tidak valid."
    }
  }

  fun attachDocument(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    fileName: String,
    extension: String,
    mimeType: String,
    sizeBytes: Long,
    storagePath: String,
    sha256Hash: String,
    replacesDocumentId: String? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveDocumentRecord>> = runCatching {
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    val isOwner = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
    require(isOwner || canManageTypesOrPolicies(actor)) { "Tidak berwenang mengunggah dokumen untuk pengajuan ini." }
    validateDocument(actor.tenantId, req.employeeId, req.id, fileName, extension, mimeType, sizeBytes, storagePath, sha256Hash).getOrThrow()

    val doc = LeaveDocumentRecord(
      id = "ldoc-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      leaveRequestId = req.id,
      employeeId = req.employeeId,
      fileName = fileName.trim(),
      extension = extension.trim().lowercase(),
      mimeType = mimeType.trim().lowercase(),
      sizeBytes = sizeBytes,
      storagePath = storagePath,
      sha256Hash = sha256Hash.lowercase(),
      isPrivate = true,
      isActive = true,
      uploadedByUserId = actor.authUserId,
      uploadedAtEpochMs = nowEpochMs,
    )
    val updatedDocs = req.documents.map {
      if (replacesDocumentId != null && it.id == replacesDocumentId) it.copy(isActive = false, replacedByDocumentId = doc.id) else it
    } + doc
    val updatedReq = req.copy(documents = updatedDocs, version = req.version + 1, updatedAtEpochMs = nowEpochMs)
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_DOCUMENT",
      entityId = doc.id,
      action = if (replacesDocumentId != null) "LEAVE_DOCUMENT_REPLACED" else "LEAVE_DOCUMENT_UPLOADED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "Dokumen privat ${doc.fileName} (${doc.extension}, ${doc.sizeBytes}B)",
      createdAtEpochMs = nowEpochMs,
    )
    state.copy(
      requests = state.requests.map { if (it.id == req.id) updatedReq else it },
      auditLogs = state.auditLogs + audit,
    ) to doc
  }

  fun deactivateDocument(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    documentId: String,
    reason: String = "Dinonaktifkan oleh pemilik",
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<LeaveEngineState> = runCatching {
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    val isOwner = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
    val canDeleteAsOwner = isOwner && req.status in setOf(
      LeaveLifecycleStatus.DRAFT,
      LeaveLifecycleStatus.AWAITING_DOCUMENT,
      LeaveLifecycleStatus.NEEDS_REVISION,
      LeaveLifecycleStatus.PENDING_APPROVAL,
    )
    require(canDeleteAsOwner || canManageTypesOrPolicies(actor)) {
      "Dokumen yang sudah diarsipkan/disetujui tidak dapat dihapus."
    }
    require(req.documents.any { it.id == documentId && it.isActive }) { "Dokumen aktif tidak ditemukan." }
    val updatedReq = req.copy(
      documents = req.documents.map { if (it.id == documentId) it.copy(isActive = false) else it },
      version = req.version + 1,
      updatedAtEpochMs = nowEpochMs,
    )
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_DOCUMENT",
      entityId = documentId,
      action = "LEAVE_DOCUMENT_DEACTIVATED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = reason.ifBlank { "Dokumen dinonaktifkan" },
      createdAtEpochMs = nowEpochMs,
    )
    state.copy(
      requests = state.requests.map { if (it.id == req.id) updatedReq else it },
      auditLogs = state.auditLogs + audit,
    )
  }

  fun canViewDocument(actor: AttendanceActorContext, request: LeaveManagedRequest): Boolean {
    if (!actor.isSessionValid || actor.tenantId != request.tenantId) return false
    if (request.employeeId == actor.employeeId || request.createdByUserId == actor.authUserId) return true
    if (actor.role in hrRoles) return true
    return actor.role in (managerRoles + NexRole.SUPERVISOR) && isWithinScope(actor, request.branchId, request.departmentId)
  }

  fun recordDocumentAccessAudit(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, List<LeaveDocumentRecord>>> = runCatching {
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    require(canViewDocument(actor, req)) { "Akses ditolak: Anda tidak berwenang melihat dokumen pengajuan cuti ini." }
    val activeDocs = req.documents.filter { it.isActive }
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_DOCUMENT",
      entityId = req.id,
      action = "LEAVE_DOCUMENT_VIEWED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "Akses dokumen privat (${activeDocs.size} berkas) untuk ${req.requestNumber}",
      createdAtEpochMs = nowEpochMs,
    )
    state.copy(auditLogs = state.auditLogs + audit) to activeDocs
  }

  // --- 5. Submit / Save Draft Leave Request ---
  fun submitLeaveRequest(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    leaveTypeId: String,
    startDate: AttendanceDate,
    endDate: AttendanceDate,
    halfDayPeriod: HalfDayPeriod = HalfDayPeriod.FULL_DAY,
    reason: String,
    additionalNote: String = "",
    delegateName: String = "",
    employmentStatus: String = "PKWTT",
    saveAsDraft: Boolean = false,
    documents: List<LeaveDocumentRecord> = emptyList(),
    idempotencyKey: String = UUID.randomUUID().toString(),
    today: AttendanceDate,
    hireDate: AttendanceDate? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveManagedRequest>> = runCatching {
    require(actor.isSessionValid) { "Sesi autentikasi berakhir." }
    val empId = actor.employeeId ?: error("Identitas karyawan tidak ditemukan pada sesi.")
    val replay = state.requests.firstOrNull { it.tenantId == actor.tenantId && it.idempotencyKey == idempotencyKey }
    if (replay != null) return@runCatching state to replay

    val type = state.leaveTypes.firstOrNull { it.id == leaveTypeId && it.tenantId == actor.tenantId }
      ?: error("Jenis cuti tidak ditemukan.")
    require(type.isActive) { "Jenis cuti '${type.name}' sedang tidak aktif." }
    require(startDate >= type.effectiveFrom && (type.effectiveTo == null || startDate <= type.effectiveTo)) {
      "Jenis cuti '${type.name}' tidak berlaku pada tanggal ${startDate.toIsoString()}."
    }
    require(employmentStatus in type.eligibleEmploymentStatuses) { "Status kepegawaian $employmentStatus tidak memenuhi syarat untuk ${type.name}." }
    require(endDate >= startDate) { "Tanggal selesai tidak boleh lebih awal dari tanggal mulai." }

    val policy = activePolicyFor(state, actor.tenantId, type.id, startDate)
    val effectiveAllowHalfDay = policy?.allowHalfDay ?: type.allowHalfDay
    val effectiveRequiresApproval = policy?.requiresApproval ?: type.requiresApproval
    val effectiveRequiresAttachment = type.requiresAttachment || (policy?.requiresAttachment == true)

    if (halfDayPeriod != HalfDayPeriod.FULL_DAY) {
      require(startDate == endDate && effectiveAllowHalfDay) { "Pengajuan setengah hari tidak diizinkan untuk jenis cuti atau rentang tanggal ini." }
    }

    if (!saveAsDraft) {
      if (startDate < today) {
        val allowedPast = policy?.allowPastDateRequests == true
        val pastDays = daysBetweenApprox(startDate, today)
        require(allowedPast && pastDays <= (policy?.maxPastDays ?: 0)) {
          "Pengajuan tanggal lampau tidak diizinkan oleh kebijakan tenant."
        }
      } else if (policy != null && policy.minNoticeDays > 0) {
        val noticeDays = daysBetweenApprox(today, startDate)
        require(noticeDays >= policy.minNoticeDays) {
          "Pengajuan wajib dilakukan minimal ${policy.minNoticeDays} hari sebelum tanggal mulai."
        }
      }
      if (policy != null && policy.minTenureMonths > 0 && hireDate != null) {
        val tenureMonths = monthsBetweenApprox(hireDate, startDate)
        require(tenureMonths >= policy.minTenureMonths) {
          "Masa kerja ($tenureMonths bulan) belum memenuhi syarat minimum (${policy.minTenureMonths} bulan)."
        }
      }
    }

    val (workingDays, durationUnits) = calculateEffectiveDays(startDate, endDate, halfDayPeriod, policy, state.holidays.keys)
    require(workingDays > 0 && durationUnits > 0.0) { "Rentang tanggal terpilih tidak memiliki hari kerja efektif." }
    if (policy?.maxConsecutiveDays != null) {
      require(workingDays <= policy.maxConsecutiveDays) { "Durasi melebihi batas maksimal ${policy.maxConsecutiveDays} hari berturut-turut." }
    }

    // Overlap check against active leave requests
    val overlaps = state.requests.any {
      it.tenantId == actor.tenantId &&
        it.employeeId == empId &&
        it.status in setOf(
          LeaveLifecycleStatus.SUBMITTED,
          LeaveLifecycleStatus.PENDING_APPROVAL,
          LeaveLifecycleStatus.NEEDS_REVISION,
          LeaveLifecycleStatus.APPROVED,
          LeaveLifecycleStatus.CANCEL_REQUESTED,
        ) &&
        startDate <= it.endDate && endDate >= it.startDate
    }
    require(!overlaps) { "Rentang tanggal bertabrakan dengan pengajuan cuti aktif lainnya." }

    // Overtime conflict check for full-day non-draft leave requests
    if (!saveAsDraft && halfDayPeriod == HalfDayPeriod.FULL_DAY) {
      require(!hasOvertimeOverlap(state, actor.tenantId, empId, startDate, endDate)) {
        "Rentang tanggal bertabrakan dengan pengajuan lembur aktif pada tanggal tersebut."
      }
    }

    if (!saveAsDraft) {
      require(reason.trim().length >= 5) { "Alasan pengajuan cuti wajib diisi minimal 5 karakter." }
      val requiresDoc = effectiveRequiresAttachment ||
        (type.attachmentRequiredAfterDays != null && workingDays > type.attachmentRequiredAfterDays)
      require(!requiresDoc || documents.any { it.isActive }) { "Dokumen pendukung wajib dilampirkan untuk ${type.name}." }
    }

    val levels = state.approvalLevelsByTenant[actor.tenantId] ?: listOf("MANAGER", "HR_ADMIN")
    val initialStatus = when {
      saveAsDraft -> LeaveLifecycleStatus.DRAFT
      effectiveRequiresApproval -> LeaveLifecycleStatus.PENDING_APPROVAL
      else -> LeaveLifecycleStatus.APPROVED
    }
    val reqId = "lr-${UUID.randomUUID()}"
    val steps = if (!saveAsDraft && effectiveRequiresApproval) {
      levels.mapIndexed { idx, role -> LeaveApprovalStepRecord(levelNo = idx + 1, approverRole = role) }
    } else emptyList()

    val normalizedDocs = documents.map { doc ->
      val cleanPath = doc.storagePath.replace("/pending-upload/", "/$reqId/")
      if (doc.isActive) {
        validateDocument(actor.tenantId, empId, reqId, doc.fileName, doc.extension, doc.mimeType, doc.sizeBytes, cleanPath, doc.sha256Hash).getOrThrow()
      }
      doc.copy(leaveRequestId = reqId, storagePath = cleanPath)
    }

    val req = LeaveManagedRequest(
      id = reqId,
      requestNumber = "LV-${today.toIsoString().replace("-", "")}-${reqId.takeLast(6).uppercase()}",
      tenantId = actor.tenantId,
      employeeId = empId,
      employeeName = actor.fullName,
      employmentStatus = employmentStatus,
      branchId = actor.branchId,
      departmentId = actor.departmentId,
      departmentName = actor.departmentId ?: "Umum",
      leaveTypeId = type.id,
      leaveTypeCode = type.code,
      leaveTypeName = type.name,
      startDate = startDate,
      endDate = endDate,
      halfDayPeriod = halfDayPeriod,
      durationUnits = durationUnits,
      workingDaysCount = workingDays,
      reason = reason.trim(),
      additionalNote = additionalNote.trim(),
      delegateName = delegateName.trim(),
      status = initialStatus,
      currentApprovalLevel = 1,
      requiredApprovalLevels = levels,
      approvalSteps = steps,
      documents = normalizedDocs,
      attendanceSyncStatus = if (initialStatus == LeaveLifecycleStatus.APPROVED) LeaveAttendanceSyncStatus.APPROVED_EXCUSED else LeaveAttendanceSyncStatus.NOT_APPLICABLE,
      attendanceSyncedAtEpochMs = if (initialStatus == LeaveLifecycleStatus.APPROVED) nowEpochMs else null,
      revisionNumber = 1,
      version = 1,
      idempotencyKey = idempotencyKey,
      createdByUserId = actor.authUserId,
      submittedAtEpochMs = nowEpochMs,
      updatedAtEpochMs = nowEpochMs,
    )

    var nextTx = state.legacyTransactions
    var nextBalanceRefs = state.balanceRefs
    var finalReq = req
    if (!saveAsDraft) {
      val balRes = balanceContract.reserveOnSubmit(state, req, type, policy, actor.authUserId, today).getOrThrow()
      nextBalanceRefs = nextBalanceRefs + (req.id to balRes.reference)
      nextTx = nextTx + balRes.appendedTransactions
      finalReq = req.copy(balanceRefId = balRes.reference.id)
    }

    val history = LeaveStatusHistoryEntry(
      id = "lh-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      leaveRequestId = finalReq.id,
      previousStatus = null,
      newStatus = initialStatus,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      comment = reason.trim(),
      idempotencyKey = idempotencyKey,
      transitionedAtEpochMs = nowEpochMs,
    )
    var nextExcused = state.attendanceExcusedDates
    if (initialStatus == LeaveLifecycleStatus.APPROVED) {
      nextExcused = markExcusedDates(nextExcused, finalReq)
    }
    var nextNotifs = state.notifications
    if (!saveAsDraft) {
      nextNotifs = appendNotificationIdempotent(
        nextNotifs,
        LeaveNotificationEvent(
          dedupKey = "${actor.tenantId}|${finalReq.id}|SUBMITTED|$empId",
          tenantId = actor.tenantId,
          recipientEmployeeId = empId,
          requestId = finalReq.id,
          eventType = "SUBMITTED",
          title = "Pengajuan Cuti Terkirim",
          body = "${type.name} (${startDate.toIsoString()} s.d. ${endDate.toIsoString()}) menunggu proses.",
          createdAtEpochMs = nowEpochMs,
        ),
      )
    }

    state.copy(
      requests = state.requests + finalReq,
      statusHistory = state.statusHistory + history,
      balanceRefs = nextBalanceRefs,
      legacyTransactions = nextTx,
      notifications = nextNotifs,
      attendanceExcusedDates = nextExcused,
    ) to finalReq
  }

  /** Transitions an existing DRAFT request into PENDING_APPROVAL (or APPROVED if no approval needed). */
  fun submitDraftRequest(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    today: AttendanceDate,
    hireDate: AttendanceDate? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveManagedRequest>> {
    val existing = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: return Result.failure(IllegalStateException("Draft pengajuan cuti tidak ditemukan."))
    if (existing.status != LeaveLifecycleStatus.DRAFT) {
      return Result.failure(IllegalArgumentException("Hanya pengajuan berstatus DRAFT yang dapat dikirim."))
    }
    return editDraftOrResubmitRevision(
      state = state,
      actor = actor,
      requestId = requestId,
      expectedVersion = expectedVersion,
      keepAsDraft = false,
      today = today,
      hireDate = hireDate,
      nowEpochMs = nowEpochMs,
    )
  }

  /** Edit DRAFT or resubmit NEEDS_REVISION request cleanly with optimistic locking & revision increment. */
  fun editDraftOrResubmitRevision(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    newLeaveTypeId: String? = null,
    newStartDate: AttendanceDate? = null,
    newEndDate: AttendanceDate? = null,
    newHalfDayPeriod: HalfDayPeriod? = null,
    newReason: String? = null,
    newAdditionalNote: String? = null,
    newDelegateName: String? = null,
    newDocuments: List<LeaveDocumentRecord>? = null,
    keepAsDraft: Boolean = false,
    today: AttendanceDate,
    hireDate: AttendanceDate? = null,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveManagedRequest>> = runCatching {
    require(actor.isSessionValid) { "Sesi autentikasi berakhir." }
    val existing = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    require(existing.version == expectedVersion) { "Konflik konkuren terdeteksi pada pengajuan cuti." }
    require(existing.status in setOf(LeaveLifecycleStatus.DRAFT, LeaveLifecycleStatus.AWAITING_DOCUMENT, LeaveLifecycleStatus.NEEDS_REVISION)) {
      "Hanya pengajuan berstatus DRAFT atau NEEDS_REVISION yang dapat diperbarui."
    }
    require(existing.employeeId == actor.employeeId || existing.createdByUserId == actor.authUserId) {
      "Tidak berwenang mengirim atau merevisi pengajuan milik karyawan lain."
    }

    val typeId = newLeaveTypeId ?: existing.leaveTypeId
    val startDate = newStartDate ?: existing.startDate
    val endDate = newEndDate ?: existing.endDate
    val halfDay = newHalfDayPeriod ?: existing.halfDayPeriod
    val reason = (newReason ?: existing.reason).trim()
    val note = (newAdditionalNote ?: existing.additionalNote).trim()
    val delegate = (newDelegateName ?: existing.delegateName).trim()
    val docs = (newDocuments ?: existing.documents).map { doc ->
      val cleanPath = doc.storagePath.replace("/pending-upload/", "/${existing.id}/")
      if (doc.isActive) {
        validateDocument(actor.tenantId, existing.employeeId, existing.id, doc.fileName, doc.extension, doc.mimeType, doc.sizeBytes, cleanPath, doc.sha256Hash).getOrThrow()
      }
      doc.copy(leaveRequestId = existing.id, storagePath = cleanPath)
    }

    val type = state.leaveTypes.firstOrNull { it.id == typeId && it.tenantId == actor.tenantId }
      ?: error("Jenis cuti tidak ditemukan.")
    require(type.isActive) { "Jenis cuti '${type.name}' sedang tidak aktif." }
    require(startDate >= type.effectiveFrom && (type.effectiveTo == null || startDate <= type.effectiveTo)) {
      "Jenis cuti '${type.name}' tidak berlaku pada tanggal ${startDate.toIsoString()}."
    }
    require(endDate >= startDate) { "Tanggal selesai tidak boleh lebih awal dari tanggal mulai." }

    val policy = activePolicyFor(state, actor.tenantId, type.id, startDate)
    val effectiveAllowHalfDay = policy?.allowHalfDay ?: type.allowHalfDay
    val effectiveRequiresApproval = policy?.requiresApproval ?: type.requiresApproval
    val effectiveRequiresAttachment = type.requiresAttachment || (policy?.requiresAttachment == true)

    if (halfDay != HalfDayPeriod.FULL_DAY) {
      require(startDate == endDate && effectiveAllowHalfDay) { "Pengajuan setengah hari tidak diizinkan." }
    }

    val (workingDays, durationUnits) = calculateEffectiveDays(startDate, endDate, halfDay, policy, state.holidays.keys)
    require(workingDays > 0 && durationUnits > 0.0) { "Rentang tanggal terpilih tidak memiliki hari kerja efektif." }

    val stayDraft = keepAsDraft && existing.status == LeaveLifecycleStatus.DRAFT
    if (!stayDraft) {
      if (startDate < today) {
        val allowedPast = policy?.allowPastDateRequests == true
        val pastDays = daysBetweenApprox(startDate, today)
        require(allowedPast && pastDays <= (policy?.maxPastDays ?: 0)) {
          "Pengajuan tanggal lampau tidak diizinkan oleh kebijakan tenant."
        }
      } else if (policy != null && policy.minNoticeDays > 0) {
        val noticeDays = daysBetweenApprox(today, startDate)
        require(noticeDays >= policy.minNoticeDays) {
          "Pengajuan wajib dilakukan minimal ${policy.minNoticeDays} hari sebelum tanggal mulai."
        }
      }
      if (policy != null && policy.minTenureMonths > 0 && hireDate != null) {
        val tenureMonths = monthsBetweenApprox(hireDate, startDate)
        require(tenureMonths >= policy.minTenureMonths) {
          "Masa kerja ($tenureMonths bulan) belum memenuhi syarat minimum (${policy.minTenureMonths} bulan)."
        }
      }
      if (policy?.maxConsecutiveDays != null) {
        require(workingDays <= policy.maxConsecutiveDays) { "Durasi melebihi batas maksimal ${policy.maxConsecutiveDays} hari." }
      }
      require(reason.length >= 5) { "Alasan pengajuan cuti wajib diisi minimal 5 karakter." }
      val requiresDoc = effectiveRequiresAttachment ||
        (type.attachmentRequiredAfterDays != null && workingDays > type.attachmentRequiredAfterDays)
      require(!requiresDoc || docs.any { it.isActive }) { "Dokumen pendukung wajib dilampirkan untuk ${type.name}." }
      val overlaps = state.requests.any {
        it.tenantId == actor.tenantId &&
          it.employeeId == existing.employeeId &&
          it.id != existing.id &&
          it.status in setOf(
            LeaveLifecycleStatus.SUBMITTED,
            LeaveLifecycleStatus.PENDING_APPROVAL,
            LeaveLifecycleStatus.NEEDS_REVISION,
            LeaveLifecycleStatus.APPROVED,
            LeaveLifecycleStatus.CANCEL_REQUESTED,
          ) &&
          startDate <= it.endDate && endDate >= it.startDate
      }
      require(!overlaps) { "Rentang tanggal bertabrakan dengan pengajuan cuti aktif lainnya." }
      if (halfDay == HalfDayPeriod.FULL_DAY) {
        require(!hasOvertimeOverlap(state, actor.tenantId, existing.employeeId, startDate, endDate)) {
          "Rentang tanggal bertabrakan dengan pengajuan lembur aktif."
        }
      }
    }

    val nextStatus = when {
      stayDraft -> LeaveLifecycleStatus.DRAFT
      effectiveRequiresApproval -> LeaveLifecycleStatus.PENDING_APPROVAL
      else -> LeaveLifecycleStatus.APPROVED
    }
    val nextSteps = if (!stayDraft && effectiveRequiresApproval) {
      existing.requiredApprovalLevels.mapIndexed { idx, role -> LeaveApprovalStepRecord(levelNo = idx + 1, approverRole = role) }
    } else emptyList()

    val candidate = existing.copy(
      leaveTypeId = type.id,
      leaveTypeCode = type.code,
      leaveTypeName = type.name,
      startDate = startDate,
      endDate = endDate,
      halfDayPeriod = halfDay,
      durationUnits = durationUnits,
      workingDaysCount = workingDays,
      reason = reason,
      additionalNote = note,
      delegateName = delegate,
      documents = docs,
      status = nextStatus,
      currentApprovalLevel = 1,
      approvalSteps = nextSteps,
      revisionNumber = if (existing.status == LeaveLifecycleStatus.NEEDS_REVISION) existing.revisionNumber + 1 else existing.revisionNumber,
      version = existing.version + 1,
      updatedAtEpochMs = nowEpochMs,
    )

    var nextBalanceRefs = state.balanceRefs
    var nextTx = state.legacyTransactions
    var finalReq = candidate
    if (!stayDraft) {
      val balRes = balanceContract.reserveOnSubmit(state, candidate, type, policy, actor.authUserId, today).getOrThrow()
      nextBalanceRefs = nextBalanceRefs + (candidate.id to balRes.reference)
      nextTx = nextTx + balRes.appendedTransactions
      finalReq = candidate.copy(
        balanceRefId = balRes.reference.id,
        attendanceSyncStatus = if (nextStatus == LeaveLifecycleStatus.APPROVED) LeaveAttendanceSyncStatus.APPROVED_EXCUSED else LeaveAttendanceSyncStatus.NOT_APPLICABLE,
        attendanceSyncedAtEpochMs = if (nextStatus == LeaveLifecycleStatus.APPROVED) nowEpochMs else null,
      )
    }

    val history = LeaveStatusHistoryEntry(
      id = "lh-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      leaveRequestId = finalReq.id,
      previousStatus = existing.status,
      newStatus = nextStatus,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      comment = reason,
      transitionedAtEpochMs = nowEpochMs,
    )
    val nextExcused = if (nextStatus == LeaveLifecycleStatus.APPROVED) markExcusedDates(state.attendanceExcusedDates, finalReq) else state.attendanceExcusedDates
    val auditAction = if (existing.status == LeaveLifecycleStatus.NEEDS_REVISION) "LEAVE_RESUBMITTED" else "LEAVE_DRAFT_UPDATED"
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_REQUEST",
      entityId = finalReq.id,
      action = auditAction,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "${finalReq.requestNumber} rev-${finalReq.revisionNumber} -> ${nextStatus.name}",
      createdAtEpochMs = nowEpochMs,
    )
    state.copy(
      requests = state.requests.map { if (it.id == finalReq.id) finalReq else it },
      statusHistory = state.statusHistory + history,
      balanceRefs = nextBalanceRefs,
      legacyTransactions = nextTx,
      attendanceExcusedDates = nextExcused,
      auditLogs = state.auditLogs + audit,
    ) to finalReq
  }

  // --- 6. Multi-Level Approval / Rejection / Revision / Cancellation Decision ---
  fun decideLeaveRequest(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    decision: String, // APPROVED, REJECTED, NEEDS_REVISION, CANCEL_APPROVED, CANCEL_REJECTED
    expectedVersion: Int,
    comment: String = "",
    delegatedFromUserId: String? = null,
    today: AttendanceDate,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveManagedRequest>> = runCatching {
    require(canApprove(actor)) { "Anda tidak memiliki kewenangan memutus pengajuan cuti." }
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    require(req.version == expectedVersion) { "Konflik konkuren terdeteksi: data pengajuan telah berubah." }
    require(req.createdByUserId != actor.authUserId && req.employeeId != actor.employeeId) {
      "Self-approval dilarang: karyawan tidak dapat memutus pengajuannya sendiri."
    }
    require(isWithinScope(actor, req.branchId, req.departmentId)) {
      "Pengajuan ini berada di luar cakupan organisasi Anda."
    }

    val requiredRole = req.requiredApprovalLevels.getOrNull(req.currentApprovalLevel - 1)
    val resolvedDelegator = delegatedFromUserId ?: state.delegations.firstOrNull { del ->
      del.tenantId == actor.tenantId &&
        del.isActive &&
        del.delegateUserId == actor.authUserId &&
        today in del.startDate..del.endDate &&
        (del.applicableModules.isEmpty() || "LEAVE" in del.applicableModules) &&
        (requiredRole == null || del.delegatorRoleCode.equals(requiredRole, ignoreCase = true) || requiredRole == "MANAGER")
    }?.delegatorUserId

    val targetStatus = when (decision) {
      "APPROVED" -> {
        require(req.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL)) { "Status ${req.status} tidak dapat disetujui." }
        if (requiredRole == "HR_ADMIN" && resolvedDelegator == null) {
          require(actor.role in hrRoles) { "Tahap persetujuan HR_ADMIN hanya dapat diputuskan oleh HR/Admin." }
        }
        val prevApprover = req.approvalSteps.firstOrNull { it.levelNo == req.currentApprovalLevel - 1 }?.approverUserId
        if (req.currentApprovalLevel > 1 && prevApprover != null && prevApprover == actor.authUserId && resolvedDelegator == null) {
          error("Tahap persetujuan berjenjang berikutnya harus diputuskan oleh approver berbeda.")
        }
        if (req.currentApprovalLevel < req.requiredApprovalLevels.size) LeaveLifecycleStatus.PENDING_APPROVAL else LeaveLifecycleStatus.APPROVED
      }
      "REJECTED" -> {
        require(req.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL)) { "Status ${req.status} tidak dapat ditolak." }
        require(comment.trim().isNotEmpty()) { "Alasan penolakan wajib diisi." }
        LeaveLifecycleStatus.REJECTED
      }
      "NEEDS_REVISION" -> {
        require(req.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL)) { "Status ${req.status} tidak dapat dikembalikan untuk revisi." }
        require(comment.trim().isNotEmpty()) { "Catatan revisi wajib diisi agar karyawan mengetahui bagian yang perlu diperbaiki." }
        LeaveLifecycleStatus.NEEDS_REVISION
      }
      "CANCEL_APPROVED" -> {
        require(actor.role in hrRoles) { "Hanya HR/Admin yang dapat menyetujui pembatalan cuti final." }
        require(req.status == LeaveLifecycleStatus.CANCEL_REQUESTED) { "Hanya CANCEL_REQUESTED yang dapat diputus." }
        LeaveLifecycleStatus.CANCELLED
      }
      "CANCEL_REJECTED" -> {
        require(actor.role in hrRoles) { "Hanya HR/Admin yang dapat menolak pembatalan cuti final." }
        require(req.status == LeaveLifecycleStatus.CANCEL_REQUESTED) { "Hanya CANCEL_REQUESTED yang dapat diputus." }
        LeaveLifecycleStatus.APPROVED
      }
      else -> error("Keputusan tidak valid: $decision")
    }
    require(isTransitionAllowed(req.status, targetStatus)) { "Transisi status tidak valid: ${req.status} -> $targetStatus." }

    val nextLevel = when {
      decision == "APPROVED" && targetStatus == LeaveLifecycleStatus.PENDING_APPROVAL -> req.currentApprovalLevel + 1
      targetStatus == LeaveLifecycleStatus.NEEDS_REVISION -> 1
      else -> req.currentApprovalLevel
    }

    // Preserve prior approval steps on cancellation decisions (audit integrity)
    val updatedSteps = if (decision in setOf("APPROVED", "REJECTED", "NEEDS_REVISION")) {
      req.approvalSteps.map { step ->
        if (step.levelNo == req.currentApprovalLevel) {
          step.copy(
            approverUserId = actor.authUserId,
            delegatedFromUserId = resolvedDelegator,
            decision = decision,
            comment = comment.trim(),
            decidedAtEpochMs = nowEpochMs,
          )
        } else step
      }
    } else req.approvalSteps

    var nextBalanceRefs = state.balanceRefs
    var nextTx = state.legacyTransactions
    var nextExcused = state.attendanceExcusedDates
    var syncStatus = req.attendanceSyncStatus
    var syncedAt = req.attendanceSyncedAtEpochMs

    when (targetStatus) {
      LeaveLifecycleStatus.APPROVED -> {
        val confirm = balanceContract.confirmOnFinalApproval(state, req, actor.authUserId, today).getOrThrow()
        if (confirm != null) {
          nextBalanceRefs = nextBalanceRefs + (req.id to confirm.reference)
          nextTx = nextTx + confirm.appendedTransactions
        }
        nextExcused = markExcusedDates(nextExcused, req)
        syncStatus = LeaveAttendanceSyncStatus.APPROVED_EXCUSED
        syncedAt = nowEpochMs
      }
      LeaveLifecycleStatus.REJECTED, LeaveLifecycleStatus.NEEDS_REVISION, LeaveLifecycleStatus.CANCELLED -> {
        val rel = balanceContract.releaseOnRejectOrCancel(state, req, actor.authUserId, today, "Pelepasan saldo (${targetStatus.name})").getOrThrow()
        if (rel != null) {
          nextBalanceRefs = nextBalanceRefs + (req.id to rel.reference)
          nextTx = nextTx + rel.appendedTransactions
        }
        if (targetStatus == LeaveLifecycleStatus.CANCELLED) {
          nextExcused = unmarkExcusedDates(nextExcused, req)
          syncStatus = LeaveAttendanceSyncStatus.RECONCILED_CANCELLED
          syncedAt = nowEpochMs
        }
      }
      else -> Unit
    }

    val updatedReq = req.copy(
      status = targetStatus,
      currentApprovalLevel = nextLevel,
      approvalSteps = updatedSteps,
      decisionNote = comment.trim(),
      rejectionReason = if (decision == "REJECTED") comment.trim() else req.rejectionReason,
      attendanceSyncStatus = syncStatus,
      attendanceSyncedAtEpochMs = syncedAt,
      version = req.version + 1,
      updatedAtEpochMs = nowEpochMs,
    )
    val history = LeaveStatusHistoryEntry(
      id = "lh-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      leaveRequestId = req.id,
      previousStatus = req.status,
      newStatus = targetStatus,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      comment = comment.trim(),
      transitionedAtEpochMs = nowEpochMs,
    )
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_REQUEST",
      entityId = req.id,
      action = "LEAVE_$decision",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "${req.requestNumber}: ${req.status.name} -> ${targetStatus.name}" + (if (resolvedDelegator != null) " (Delegated)" else ""),
      createdAtEpochMs = nowEpochMs,
    )
    val notifs = appendNotificationIdempotent(
      state.notifications,
      LeaveNotificationEvent(
        dedupKey = "${actor.tenantId}|${req.id}|${targetStatus.name}|v${updatedReq.version}|${req.employeeId}",
        tenantId = actor.tenantId,
        recipientEmployeeId = req.employeeId,
        requestId = req.id,
        eventType = targetStatus.name,
        title = "Status Cuti Diperbarui",
        body = "${req.leaveTypeName} (${req.requestNumber}): ${targetStatus.label}.",
        createdAtEpochMs = nowEpochMs,
      ),
    )

    state.copy(
      requests = state.requests.map { if (it.id == req.id) updatedReq else it },
      statusHistory = state.statusHistory + history,
      balanceRefs = nextBalanceRefs,
      legacyTransactions = nextTx,
      notifications = notifs,
      auditLogs = state.auditLogs + audit,
      attendanceExcusedDates = nextExcused,
    ) to updatedReq
  }

  // --- 7. Withdraw / Request Cancellation ---
  fun cancelOrWithdraw(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    requestId: String,
    expectedVersion: Int,
    reason: String,
    today: AttendanceDate,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): Result<Pair<LeaveEngineState, LeaveManagedRequest>> = runCatching {
    require(actor.isSessionValid) { "Sesi autentikasi berakhir." }
    val req = state.requests.firstOrNull { it.id == requestId && it.tenantId == actor.tenantId }
      ?: error("Pengajuan cuti tidak ditemukan.")
    require(req.version == expectedVersion) { "Konflik konkuren terdeteksi: data pengajuan telah berubah." }
    val isOwner = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
    require(isOwner || actor.role in hrRoles) { "Tidak berwenang membatalkan pengajuan cuti ini." }

    val nextStatus = when (req.status) {
      LeaveLifecycleStatus.DRAFT,
      LeaveLifecycleStatus.AWAITING_DOCUMENT,
      LeaveLifecycleStatus.SUBMITTED,
      LeaveLifecycleStatus.PENDING_APPROVAL,
      LeaveLifecycleStatus.NEEDS_REVISION -> LeaveLifecycleStatus.WITHDRAWN
      LeaveLifecycleStatus.APPROVED -> LeaveLifecycleStatus.CANCEL_REQUESTED
      else -> error("Pengajuan berstatus ${req.status} tidak dapat dibatalkan.")
    }

    var nextBalanceRefs = state.balanceRefs
    var nextTx = state.legacyTransactions
    if (nextStatus == LeaveLifecycleStatus.WITHDRAWN) {
      val rel = balanceContract.releaseOnRejectOrCancel(state, req, actor.authUserId, today, "Pengajuan ditarik").getOrThrow()
      if (rel != null) {
        nextBalanceRefs = nextBalanceRefs + (req.id to rel.reference)
        nextTx = nextTx + rel.appendedTransactions
      }
    }

    val updatedReq = req.copy(
      status = nextStatus,
      cancellationReason = reason.trim().ifEmpty { "Dibatalkan oleh pengguna." },
      version = req.version + 1,
      updatedAtEpochMs = nowEpochMs,
    )
    val history = LeaveStatusHistoryEntry(
      id = "lh-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      leaveRequestId = req.id,
      previousStatus = req.status,
      newStatus = nextStatus,
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      comment = updatedReq.cancellationReason,
      transitionedAtEpochMs = nowEpochMs,
    )
    val audit = LeaveAuditLogEntry(
      id = "la-${UUID.randomUUID()}",
      tenantId = actor.tenantId,
      entityType = "LEAVE_REQUEST",
      entityId = req.id,
      action = if (nextStatus == LeaveLifecycleStatus.WITHDRAWN) "LEAVE_WITHDRAWN" else "LEAVE_CANCEL_REQUESTED",
      actorUserId = actor.authUserId,
      actorRole = actor.role.name,
      summary = "${req.requestNumber}: ${req.status.name} -> ${nextStatus.name}",
      createdAtEpochMs = nowEpochMs,
    )
    state.copy(
      requests = state.requests.map { if (it.id == req.id) updatedReq else it },
      statusHistory = state.statusHistory + history,
      balanceRefs = nextBalanceRefs,
      legacyTransactions = nextTx,
      auditLogs = state.auditLogs + audit,
    ) to updatedReq
  }

  // --- 8. Cross-Module Synchronization (Phase 02E Attendance Exceptions & Phase 02F Overtime) ---
  fun syncOvertimeRequests(
    state: LeaveEngineState,
    overtimeRequests: List<OvertimeRequest>,
  ): LeaveEngineState {
    val activeDates = overtimeRequests
      .filter { it.status !in setOf(OvertimeStatus.REJECTED, OvertimeStatus.CANCELLED) }
      .map { "${it.tenantId}|${it.employeeId}|${it.workDateIso}" }
      .toSet()
    return state.copy(activeOvertimeConflictDates = activeDates)
  }

  fun reconcileWithAttendanceExceptions(
    exceptionState: ExceptionDirectoryState,
    request: LeaveManagedRequest,
    actorUserId: String,
    nowEpochMs: Long = System.currentTimeMillis(),
  ): ExceptionDirectoryState {
    val dateRange = buildList {
      var cursor = request.startDate
      var guard = 0
      while (cursor <= request.endDate && guard < 366) {
        add(cursor.toIsoString())
        cursor = AttendanceTimeCalculator.addDays(cursor, 1)
        guard++
      }
    }.toSet()
    val updatedMap = exceptionState.exceptions.toMutableMap()
    if (request.status == LeaveLifecycleStatus.APPROVED) {
      dateRange.forEach { dateIso ->
        val match = updatedMap.values.firstOrNull {
          it.tenantId == request.tenantId &&
            it.employeeId == request.employeeId &&
            it.domain == ExceptionDomain.ABSENCE &&
            it.workDateIso == dateIso &&
            it.absenceCategory == AbsenceCategory.UNEXCUSED_ABSENCE
        }
        if (match != null) {
          updatedMap[match.id] = match.copy(
            status = ExceptionWorkflowStatus.RESOLVED,
            isViolation = false,
            absenceCategory = AbsenceCategory.APPROVED_LEAVE,
            linkedLeaveRequestId = request.id,
            hrNote = match.hrNote.ifBlank { "Diselesaikan otomatis oleh cuti disetujui (${request.requestNumber})." },
            resolvedByUserId = actorUserId,
            resolvedAtEpochMs = nowEpochMs,
            updatedAtEpochMs = nowEpochMs,
          )
        }
      }
    } else if (request.status == LeaveLifecycleStatus.CANCELLED) {
      updatedMap.values
        .filter { it.tenantId == request.tenantId && it.linkedLeaveRequestId == request.id }
        .forEach { rec: AttendanceExceptionRecord ->
          updatedMap[rec.id] = rec.copy(
            status = ExceptionWorkflowStatus.DETECTED,
            isViolation = true,
            absenceCategory = AbsenceCategory.UNEXCUSED_ABSENCE,
            linkedLeaveRequestId = null,
            resolvedByUserId = null,
            resolvedAtEpochMs = null,
            hrNote = "Cuti ${request.requestNumber} dibatalkan; memerlukan pemeriksaan kehadiran ulang.",
            updatedAtEpochMs = nowEpochMs,
          )
        }
    }
    return exceptionState.copy(exceptions = updatedMap)
  }

  private fun hasOvertimeOverlap(
    state: LeaveEngineState,
    tenantId: String,
    employeeId: String,
    startDate: AttendanceDate,
    endDate: AttendanceDate,
  ): Boolean {
    var cursor = startDate
    var guard = 0
    while (cursor <= endDate && guard < 366) {
      if ("$tenantId|$employeeId|${cursor.toIsoString()}" in state.activeOvertimeConflictDates) {
        return true
      }
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      guard++
    }
    return false
  }

  // --- 9. Privacy-Safe Queries, Balance Snapshots & Calendar ---
  fun listVisibleRequests(state: LeaveEngineState, actor: AttendanceActorContext): List<LeaveManagedRequest> =
    if (!actor.isSessionValid) emptyList()
    else state.requests.filter { req ->
      req.tenantId == actor.tenantId && (
        req.employeeId == actor.employeeId ||
          req.createdByUserId == actor.authUserId ||
          (actor.role in hrRoles) ||
          (actor.role in (managerRoles + NexRole.SUPERVISOR) && isWithinScope(actor, req.branchId, req.departmentId))
        )
    }

  fun buildBalanceSummaries(state: LeaveEngineState, actor: AttendanceActorContext): List<LeaveBalanceSummarySnapshot> {
    val empId = actor.employeeId ?: return emptyList()
    return state.leaveTypes
      .filter { it.tenantId == actor.tenantId && it.isActive && it.usesBalance }
      .map { lt -> balanceContract.getBalanceSummarySnapshot(state, lt, empId) }
  }

  fun isDateExcusedByApprovedLeave(state: LeaveEngineState, tenantId: String, employeeId: String, date: AttendanceDate): Boolean =
    "$tenantId|$employeeId|${date.toIsoString()}" in state.attendanceExcusedDates

  fun buildCalendarItems(
    state: LeaveEngineState,
    actor: AttendanceActorContext,
    startDate: AttendanceDate,
    endDate: AttendanceDate,
    scope: LeaveCalendarScope = LeaveCalendarScope.EMPLOYEE,
    filterLeaveTypeId: String? = null,
    filterDepartmentId: String? = null,
    filterBranchId: String? = null,
  ): List<LeaveCalendarViewItem> {
    if (!actor.isSessionValid) return emptyList()
    val items = mutableListOf<LeaveCalendarViewItem>()
    state.holidays.filter { (d, _) -> d in startDate..endDate }.forEach { (d, name) ->
      items.add(LeaveCalendarViewItem(id = "hol-${d.toIsoString()}", date = d, leaveRequestId = null, employeeId = null, leaveTypeId = null, branchId = null, departmentId = null, status = null, displayLabel = name, isHoliday = true, isPrivacyMasked = false, isOwn = false))
    }

    val activeStatuses = setOf(LeaveLifecycleStatus.PENDING_APPROVAL, LeaveLifecycleStatus.APPROVED, LeaveLifecycleStatus.CANCEL_REQUESTED)
    state.requests
      .filter { it.tenantId == actor.tenantId && it.status in activeStatuses }
      .filter { filterLeaveTypeId == null || it.leaveTypeId == filterLeaveTypeId }
      .filter { filterDepartmentId == null || it.departmentId == filterDepartmentId }
      .filter { filterBranchId == null || it.branchId == filterBranchId }
      .filter { req ->
        val isOwn = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
        when (scope) {
          LeaveCalendarScope.EMPLOYEE -> isOwn
          LeaveCalendarScope.DEPARTMENT -> isOwn || (actor.role in hrRoles) || (actor.role in (managerRoles + NexRole.SUPERVISOR) && actor.departmentId == req.departmentId)
          LeaveCalendarScope.BRANCH -> isOwn || (actor.role in hrRoles) || (actor.role in setOf(NexRole.BRANCH_MANAGER, NexRole.SUPERVISOR) && actor.branchId == req.branchId)
          LeaveCalendarScope.COMPANY -> isOwn || canViewCompanyCalendar(actor)
        }
      }
      .forEach { req ->
        val isOwn = req.employeeId == actor.employeeId || req.createdByUserId == actor.authUserId
        val label = when {
          isOwn -> "${req.leaveTypeName} (${req.status.label})"
          actor.role in hrRoles -> "${req.employeeName} — ${req.leaveTypeName}"
          else -> "Rekan Tidak Hadir (${req.status.label})" // Strict privacy mask: no medical/reason leak!
        }
        var cursor = maxOf(startDate, req.startDate)
        val stop = minOf(endDate, req.endDate)
        var guard = 0
        while (cursor <= stop && guard < 90) {
          items.add(
            LeaveCalendarViewItem(
              id = "cal-${req.id}-${cursor.toIsoString()}",
              date = cursor,
              leaveRequestId = if (isOwn || actor.role in approverRoles) req.id else null,
              employeeId = if (isOwn || actor.role in approverRoles) req.employeeId else null,
              leaveTypeId = if (isOwn || actor.role in hrRoles) req.leaveTypeId else null,
              branchId = req.branchId,
              departmentId = req.departmentId,
              status = req.status,
              displayLabel = label,
              isPrivacyMasked = !isOwn && actor.role !in hrRoles,
              isOwn = isOwn,
            ),
          )
          cursor = AttendanceTimeCalculator.addDays(cursor, 1)
          guard++
        }
      }
    return items.sortedBy { it.date }
  }

  fun buildDashboardSummary(state: LeaveEngineState, actor: AttendanceActorContext, today: AttendanceDate): LeaveDashboardSummary {
    val visible = listVisibleRequests(state, actor)
    return LeaveDashboardSummary(
      totalRequests = visible.size,
      draftCount = visible.count { it.status == LeaveLifecycleStatus.DRAFT },
      pendingCount = visible.count { it.status in setOf(LeaveLifecycleStatus.SUBMITTED, LeaveLifecycleStatus.PENDING_APPROVAL, LeaveLifecycleStatus.CANCEL_REQUESTED) },
      needsRevisionCount = visible.count { it.status == LeaveLifecycleStatus.NEEDS_REVISION },
      approvedCount = visible.count { it.status == LeaveLifecycleStatus.APPROVED },
      rejectedCount = visible.count { it.status == LeaveLifecycleStatus.REJECTED },
      cancelledOrWithdrawnCount = visible.count { it.status in setOf(LeaveLifecycleStatus.CANCELLED, LeaveLifecycleStatus.WITHDRAWN) },
      upcomingApprovedCount = visible.count { it.status == LeaveLifecycleStatus.APPROVED && it.endDate >= today },
      requestsByType = visible.groupingBy { it.leaveTypeName }.eachCount(),
      requestsByDepartment = visible.groupingBy { it.departmentName }.eachCount(),
      needsLegalConfigCount = state.policies.count { it.tenantId == actor.tenantId && it.legalVerificationStatus == LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION },
    )
  }

  private fun markExcusedDates(existing: Set<String>, req: LeaveManagedRequest): Set<String> {
    val next = existing.toMutableSet()
    var cursor = req.startDate
    var guard = 0
    while (cursor <= req.endDate && guard < 366) {
      next.add("${req.tenantId}|${req.employeeId}|${cursor.toIsoString()}")
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      guard++
    }
    return next
  }

  private fun unmarkExcusedDates(existing: Set<String>, req: LeaveManagedRequest): Set<String> {
    val next = existing.toMutableSet()
    var cursor = req.startDate
    var guard = 0
    while (cursor <= req.endDate && guard < 366) {
      next.remove("${req.tenantId}|${req.employeeId}|${cursor.toIsoString()}")
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      guard++
    }
    return next
  }

  private fun appendNotificationIdempotent(list: List<LeaveNotificationEvent>, event: LeaveNotificationEvent): List<LeaveNotificationEvent> =
    if (list.any { it.dedupKey == event.dedupKey }) list else list + event

  private fun daysBetweenApprox(start: AttendanceDate, end: AttendanceDate): Int {
    var count = 0
    var cursor = start
    while (cursor < end && count < 4000) {
      cursor = AttendanceTimeCalculator.addDays(cursor, 1)
      count++
    }
    return count
  }

  private fun monthsBetweenApprox(start: AttendanceDate, end: AttendanceDate): Int {
    if (end <= start) return 0
    return (end.year - start.year) * 12 + (end.month - start.month) - (if (end.day < start.day) 1 else 0)
  }

  companion object {
    /**
     * Seeds tenant-configurable leave type categories keeping statutory vs company benefits distinct.
     * Legal policy numbers are NOT hardcoded as final legal facts (marked NEEDS_LEGAL_CONFIGURATION).
     */
    fun defaultLeaveTypes(tenantId: String, effectiveDate: AttendanceDate): List<LeaveTypeConfig> = listOf(
      LeaveTypeConfig("lt-annual", tenantId, "ANNUAL", "Cuti Tahunan", "Cuti tahunan karyawan sesuai kebijakan perusahaan & peraturan berlaku.", LeaveCategoryTier.STATUTORY, true, usesBalance = true, allowHalfDay = true, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-sick", tenantId, "SICK", "Cuti Sakit", "Izin sakit dengan surat keterangan dokter bila melebihi batas kebijakan.", LeaveCategoryTier.STATUTORY, true, usesBalance = false, requiresAttachment = true, attachmentRequiredAfterDays = 1, accentColorKey = "amber", effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-maternity", tenantId, "MATERNITY", "Cuti Melahirkan", "Cuti melahirkan (verifikasi ketentuan hukum terbaru pada kebijakan).", LeaveCategoryTier.STATUTORY, true, usesBalance = false, requiresAttachment = true, accentColorKey = "purple", effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-paternity", tenantId, "PATERNITY", "Cuti Ayah", "Izin pendampingan istri melahirkan/keguguran.", LeaveCategoryTier.STATUTORY, true, usesBalance = false, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-marriage", tenantId, "MARRIAGE", "Cuti Menikah", "Izin pernikahan karyawan sesuai aturan perusahaan & regulasi.", LeaveCategoryTier.STATUTORY, true, usesBalance = false, requiresAttachment = true, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-bereave", tenantId, "BEREAVEMENT", "Cuti Kedukaan", "Izin duka cita keluarga.", LeaveCategoryTier.STATUTORY, true, usesBalance = false, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-emergency", tenantId, "EMERGENCY", "Cuti Darurat", "Keadaan darurat mendadak yang memerlukan persetujuan atasan.", LeaveCategoryTier.COMPANY_BENEFIT, true, usesBalance = false, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-personal", tenantId, "PERSONAL", "Cuti Pribadi", "Keperluan pribadi di luar hak statutori.", LeaveCategoryTier.COMPANY_BENEFIT, true, usesBalance = true, allowHalfDay = true, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-special", tenantId, "SPECIAL", "Cuti Khusus", "Benefit cuti khusus perusahaan.", LeaveCategoryTier.COMPANY_BENEFIT, true, usesBalance = false, effectiveFrom = effectiveDate),
      LeaveTypeConfig("lt-unpaid", tenantId, "UNPAID", "Cuti Tanpa Tanggungan", "Cuti tidak berbayar sesuai persetujuan HR & manajemen.", LeaveCategoryTier.COMPANY_BENEFIT, false, usesBalance = false, accentColorKey = "slate", effectiveFrom = effectiveDate),
    )

    fun defaultPolicyFoundations(tenantId: String, effectiveDate: AttendanceDate): List<LeavePolicyFoundation> =
      defaultLeaveTypes(tenantId, effectiveDate).map { lt ->
        LeavePolicyFoundation(
          id = "lp-${lt.code.lowercase()}",
          tenantId = tenantId,
          leaveTypeId = lt.id,
          version = 1,
          policyName = "Fondasi Kebijakan ${lt.name}",
          sourceTier = if (lt.categoryTier == LeaveCategoryTier.STATUTORY) LeavePolicySourceTier.STATUTORY_MINIMUM else LeavePolicySourceTier.COMPANY_POLICY,
          sourceReference = "Konfigurasi awal — wajib verifikasi Legal & HR sebelum go-live produksi",
          effectiveFrom = effectiveDate,
          allowHalfDay = lt.allowHalfDay,
          requiresAttachment = lt.requiresAttachment,
          requiresApproval = lt.requiresApproval,
          legalVerificationStatus = LeaveLegalVerificationStatus.NEEDS_LEGAL_CONFIGURATION,
        )
      }
  }
}
