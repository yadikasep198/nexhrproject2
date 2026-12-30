package com.example.feature.hr.corehr.domain

import com.example.core.model.NexRole
import com.example.feature.hr.core.domain.DocumentVerificationStatus
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.core.domain.HrDomainRules
import com.example.feature.profile.domain.ProfileSecurityRules
import com.example.feature.tenant.orgbuilder.domain.EmployeeLifecycleState
import com.example.feature.tenant.orgbuilder.domain.OrgBuilderEngine
import com.example.feature.tenant.orgbuilder.domain.OrgEmployeeRecord
import com.example.feature.tenant.orgbuilder.domain.TenantOrganizationState
import com.example.feature.tenant.support.domain.OnboardingSupportRules

/**
 * Pure Kotlin Phase 01 Core HR & Employee Lifecycle Engine.
 * Integrates strictly with Phase 00 (`TenantOrganizationState`) without duplicating organization entities.
 * Enforces:
 * - Strict tenant_id isolation.
 * - 11-state Employee Lifecycle state machine.
 * - Effective-dated organizational assignment history (never overwrites past moves).
 * - Role-based profile visibility & field restrictions (no `PLATFORM_SUPER_ADMIN` in Android).
 * - Private Supabase bucket path enforcement (zero public URLs).
 */
object CoreHrLifecycleEngine {

  private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
  private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

  val PROHIBITED_SELF_SERVICE_FIELDS: Set<String> =
    setOf(
      "employee_code",
      "nip",
      "employment_status",
      "lifecycle_state",
      "payroll_config",
      "salary",
      "application_role",
      "permissions",
      "contract_status",
      "employment_history",
    )

  private val ALLOWED_LIFECYCLE_TRANSITIONS: Map<CoreHrLifecycleState, Set<CoreHrLifecycleState>> =
    mapOf(
      CoreHrLifecycleState.DRAFT to setOf(CoreHrLifecycleState.PENDING_REVIEW, CoreHrLifecycleState.ARCHIVED),
      CoreHrLifecycleState.PENDING_REVIEW to setOf(CoreHrLifecycleState.APPROVED, CoreHrLifecycleState.DRAFT, CoreHrLifecycleState.ARCHIVED),
      CoreHrLifecycleState.APPROVED to setOf(CoreHrLifecycleState.ACTIVE, CoreHrLifecycleState.ARCHIVED),
      CoreHrLifecycleState.ACTIVE to setOf(
        CoreHrLifecycleState.ON_LEAVE,
        CoreHrLifecycleState.SUSPENDED,
        CoreHrLifecycleState.RESIGNATION_SUBMITTED,
        CoreHrLifecycleState.TERMINATED,
      ),
      CoreHrLifecycleState.ON_LEAVE to setOf(
        CoreHrLifecycleState.ACTIVE,
        CoreHrLifecycleState.RESIGNATION_SUBMITTED,
        CoreHrLifecycleState.TERMINATED,
      ),
      CoreHrLifecycleState.SUSPENDED to setOf(CoreHrLifecycleState.ACTIVE, CoreHrLifecycleState.TERMINATED),
      CoreHrLifecycleState.RESIGNATION_SUBMITTED to setOf(
        CoreHrLifecycleState.NOTICE_PERIOD,
        CoreHrLifecycleState.ACTIVE,
        CoreHrLifecycleState.RESIGNED,
      ),
      CoreHrLifecycleState.NOTICE_PERIOD to setOf(CoreHrLifecycleState.RESIGNED, CoreHrLifecycleState.ACTIVE),
      CoreHrLifecycleState.RESIGNED to setOf(CoreHrLifecycleState.ARCHIVED),
      CoreHrLifecycleState.TERMINATED to setOf(CoreHrLifecycleState.ARCHIVED),
      CoreHrLifecycleState.ARCHIVED to emptySet(),
    )

  private val HR_ADMIN_ROLES = setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER, NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)

  fun seedFromPhase00Org(org: TenantOrganizationState): CoreHrDomainStoreState {
    val masters =
      org.employees.map { e ->
        val role = org.roleAssignments.firstOrNull { it.employeeId == e.id }?.applicationRole
        CoreHrEmployeeMaster(
          id = e.id,
          tenantId = org.tenantId,
          employeeCode = e.employeeCode,
          fullLegalName = e.fullName,
          preferredName = e.fullName.substringBefore(" "),
          workEmail = e.workEmail,
          phoneNumber = e.phone,
          employmentStatusLabel = e.employmentStatus,
          employmentCategory = if (e.employmentStatus.equals("PKWT", true)) EmploymentCategoryOption.PKWT else EmploymentCategoryOption.PKWTT,
          hireDateIso = e.hireDateIso,
          employmentStartDateIso = e.hireDateIso,
          contractStartDateIso = e.hireDateIso,
          branchId = e.branchId,
          departmentId = e.departmentId,
          divisionId = e.divisionId,
          positionId = e.positionId,
          jobLevelId = e.jobLevelId,
          managerEmployeeId = e.managerEmployeeId,
          workScheduleCode = e.workScheduleCode,
          lifecycleState = mapPhase00Lifecycle(e.lifecycleState),
          authAccountStatus = if (role != null) AuthAccountLinkState.ACTIVE else AuthAccountLinkState.UNLINKED,
          authUserId = if (role != null) "auth-${e.id}" else null,
          linkedApplicationRole = role,
          isSyntheticDemo = e.isSyntheticDemo,
        )
      }
    val initialAssignments =
      masters.map { m ->
        OrgAssignmentSnapshot(
          id = "asg-init-${m.id}",
          tenantId = m.tenantId,
          employeeId = m.id,
          changeType = OrgAssignmentChangeType.INITIAL,
          branchId = m.branchId,
          departmentId = m.departmentId,
          divisionId = m.divisionId,
          positionId = m.positionId,
          jobLevelId = m.jobLevelId,
          managerEmployeeId = m.managerEmployeeId,
          workScheduleCode = m.workScheduleCode,
          effectiveFromIso = m.hireDateIso,
          effectiveToIso = null,
          isCurrent = true,
          reason = "Penempatan awal organisasi",
          requesterActorId = "system-seed",
          approverActorId = "system-seed",
          approvedAtIso = m.hireDateIso,
        )
      }
    return CoreHrDomainStoreState(
      tenantId = org.tenantId,
      employees = masters,
      assignmentHistory = initialAssignments,
    )
  }

  private fun mapPhase00Lifecycle(s: EmployeeLifecycleState): CoreHrLifecycleState =
    when (s) {
      EmployeeLifecycleState.DRAFT -> CoreHrLifecycleState.DRAFT
      EmployeeLifecycleState.ACTIVE -> CoreHrLifecycleState.ACTIVE
      EmployeeLifecycleState.ON_LEAVE -> CoreHrLifecycleState.ON_LEAVE
      EmployeeLifecycleState.SUSPENDED -> CoreHrLifecycleState.SUSPENDED
      EmployeeLifecycleState.RESIGNED -> CoreHrLifecycleState.RESIGNED
      EmployeeLifecycleState.TERMINATED -> CoreHrLifecycleState.TERMINATED
      EmployeeLifecycleState.ARCHIVED -> CoreHrLifecycleState.ARCHIVED
    }

  /** Calculates seniority cleanly on API 24+ without `java.time`. */
  fun calculateSeniorityLabel(hireDateIso: String, referenceDateIso: String = "2026-12-28"): String {
    if (!ISO_DATE_REGEX.matches(hireDateIso) || !ISO_DATE_REGEX.matches(referenceDateIso)) return "Tidak tersedia"
    val (y1, m1, d1) = hireDateIso.split("-").map { it.toInt() }
    val (y2, m2, d2) = referenceDateIso.split("-").map { it.toInt() }
    var totalMonths = (y2 - y1) * 12 + (m2 - m1)
    if (d2 < d1) totalMonths -= 1
    if (totalMonths < 0) return "Belum mulai"
    val years = totalMonths / 12
    val months = totalMonths % 12
    return when {
      years > 0 && months > 0 -> "$years tahun $months bulan"
      years > 0 -> "$years tahun"
      else -> "$months bulan"
    }
  }

  // ---------------------------------------------------------------------------
  // 1. Master Data Create & Update (Tenant & Role Guarded)
  // ---------------------------------------------------------------------------

  fun createEmployeeDraft(
    store: CoreHrDomainStoreState,
    org: TenantOrganizationState,
    actorId: String,
    actorRole: NexRole,
    employee: CoreHrEmployeeMaster,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Akses ditolak: hanya HR/Tenant Admin yang dapat membuat data karyawan."))
    }
    if (employee.tenantId != store.tenantId || org.tenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant employee creation rejected."))
    }
    val nip = employee.employeeCode.trim().uppercase()
    if (nip.length < 3 || employee.fullLegalName.trim().length < 2) {
      return Result.failure(IllegalArgumentException("NIP dan nama legal lengkap wajib diisi."))
    }
    if (!EMAIL_REGEX.matches(employee.workEmail.trim())) {
      return Result.failure(IllegalArgumentException("Format email kerja tidak valid."))
    }
    if (store.employees.any { it.employeeCode.equals(nip, ignoreCase = true) }) {
      return Result.failure(IllegalStateException("NIP/Kode karyawan $nip sudah terdaftar di tenant ini."))
    }
    if (org.branches.none { it.id == employee.branchId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Cabang tidak ditemukan pada organisasi tenant."))
    }
    if (org.departments.none { it.id == employee.departmentId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Departemen tidak ditemukan pada organisasi tenant."))
    }
    if (org.positions.none { it.id == employee.positionId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Jabatan tidak ditemukan pada organisasi tenant."))
    }
    if (org.jobLevels.none { it.id == employee.jobLevelId && !it.isArchived }) {
      return Result.failure(IllegalArgumentException("Job level tidak ditemukan pada organisasi tenant."))
    }
    if (employee.managerEmployeeId == employee.id) {
      return Result.failure(IllegalArgumentException("Karyawan tidak dapat menjadi atasan diri sendiri."))
    }
    if (employee.managerEmployeeId != null && store.employees.none { it.id == employee.managerEmployeeId }) {
      return Result.failure(IllegalArgumentException("Atasan rujukan tidak ditemukan pada tenant ini."))
    }

    val normalized =
      employee.copy(
        employeeCode = nip,
        fullLegalName = employee.fullLegalName.trim(),
        workEmail = employee.workEmail.trim().lowercase(),
        lifecycleState = CoreHrLifecycleState.DRAFT,
      )
    val initAssignment =
      OrgAssignmentSnapshot(
        id = "asg-${normalized.id}-1",
        tenantId = store.tenantId,
        employeeId = normalized.id,
        changeType = OrgAssignmentChangeType.INITIAL,
        branchId = normalized.branchId,
        departmentId = normalized.departmentId,
        divisionId = normalized.divisionId,
        positionId = normalized.positionId,
        jobLevelId = normalized.jobLevelId,
        managerEmployeeId = normalized.managerEmployeeId,
        workScheduleCode = normalized.workScheduleCode,
        workLocationName = normalized.workLocationName,
        effectiveFromIso = normalized.employmentStartDateIso,
        reason = "Onboarding draft karyawan baru",
        requesterActorId = actorId,
        approverActorId = actorId,
        approvedAtIso = todayIso,
      )
    val audit =
      CoreHrAuditEntry(
        id = "aud-create-${normalized.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = normalized.id,
        actorId = actorId,
        actorRole = actorRole,
        eventType = "EMPLOYEE_CREATED",
        previousSummary = "-",
        newSummary = "${normalized.fullLegalName} (${normalized.employeeCode}) [DRAFT]",
        effectiveDateIso = todayIso,
        reason = "Pembuatan draf karyawan baru",
      )
    return Result.success(
      store.copy(
        employees = store.employees + normalized,
        assignmentHistory = store.assignmentHistory + initAssignment,
        auditTrail = store.auditTrail + audit,
      )
    )
  }

  fun updatePermittedPersonalFields(
    store: CoreHrDomainStoreState,
    actorEmployeeId: String?,
    actorRole: NexRole,
    targetEmployeeId: String,
    preferredName: String? = null,
    phoneNumber: String? = null,
    personalEmail: String? = null,
    emergencyContactName: String? = null,
    emergencyContactPhone: String? = null,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    val idx = store.employees.indexOfFirst { it.id == targetEmployeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ini."))
    val isSelf = actorEmployeeId == targetEmployeeId
    val isHr = actorRole in HR_ADMIN_ROLES
    if (!isSelf && !isHr) {
      return Result.failure(SecurityException("Akses ditolak: tidak berwenang memperbarui profil karyawan lain."))
    }
    if (personalEmail != null && personalEmail.isNotBlank() && !EMAIL_REGEX.matches(personalEmail.trim())) {
      return Result.failure(IllegalArgumentException("Format email pribadi tidak valid."))
    }
    val cur = store.employees[idx]
    val next =
      cur.copy(
        preferredName = preferredName?.trim() ?: cur.preferredName,
        phoneNumber = phoneNumber?.trim() ?: cur.phoneNumber,
        personalEmail = personalEmail?.trim()?.lowercase() ?: cur.personalEmail,
        emergencyContactName = emergencyContactName?.trim() ?: cur.emergencyContactName,
        emergencyContactPhone = emergencyContactPhone?.trim() ?: cur.emergencyContactPhone,
      )
    val list = store.employees.toMutableList().also { it[idx] = next }
    val audit =
      CoreHrAuditEntry(
        id = "aud-pers-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.id,
        actorId = actorEmployeeId ?: actorRole.name,
        actorRole = actorRole,
        eventType = "PERSONAL_DATA_UPDATED",
        previousSummary = "Telp=${cur.phoneNumber}, Preferred=${cur.preferredName}",
        newSummary = "Telp=${next.phoneNumber}, Preferred=${next.preferredName}",
        effectiveDateIso = todayIso,
        reason = if (isSelf) "Pembaruan self-service diizinkan" else "Pembaruan oleh HR",
      )
    return Result.success(store.copy(employees = list, auditTrail = store.auditTrail + audit))
  }

  // ---------------------------------------------------------------------------
  // 2. 11-State Lifecycle Machine & Onboarding
  // ---------------------------------------------------------------------------

  fun transitionLifecycle(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    employeeId: String,
    nextState: CoreHrLifecycleState,
    effectiveDateIso: String = "2026-12-28",
    reason: String,
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Akses ditolak: hanya HR/Tenant Admin yang dapat mengubah status lifecycle."))
    }
    if (!ISO_DATE_REGEX.matches(effectiveDateIso)) {
      return Result.failure(IllegalArgumentException("Format tanggal efektif harus YYYY-MM-DD."))
    }
    if (reason.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Alasan transisi lifecycle minimal 3 karakter."))
    }
    val idx = store.employees.indexOfFirst { it.id == employeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ini."))
    val cur = store.employees[idx]
    val allowed = ALLOWED_LIFECYCLE_TRANSITIONS[cur.lifecycleState].orEmpty()
    if (nextState !in allowed) {
      return Result.failure(IllegalStateException("Transisi lifecycle tidak valid: ${cur.lifecycleState.label} → ${nextState.label}."))
    }

    val updated =
      cur.copy(
        lifecycleState = nextState,
        resignationDateIso = if (nextState == CoreHrLifecycleState.RESIGNED) effectiveDateIso else cur.resignationDateIso,
        terminationDateIso = if (nextState == CoreHrLifecycleState.TERMINATED) effectiveDateIso else cur.terminationDateIso,
        terminationReason = if (nextState == CoreHrLifecycleState.TERMINATED) reason.trim() else cur.terminationReason,
      )
    val list = store.employees.toMutableList().also { it[idx] = updated }
    val audit =
      CoreHrAuditEntry(
        id = "aud-lc-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.id,
        actorId = actorId,
        actorRole = actorRole,
        eventType = "LIFECYCLE_${nextState.name}",
        previousSummary = cur.lifecycleState.label,
        newSummary = nextState.label,
        effectiveDateIso = effectiveDateIso,
        reason = reason.trim(),
      )
    // Note: ARCHIVED never removes assignmentHistory or auditTrail.
    return Result.success(store.copy(employees = list, auditTrail = store.auditTrail + audit))
  }

  fun buildOnboardingChecklist(
    store: CoreHrDomainStoreState,
    org: TenantOrganizationState,
    employeeId: String,
  ): Result<CoreHrOnboardingChecklist> {
    val emp = store.employees.firstOrNull { it.id == employeeId && it.tenantId == store.tenantId }
      ?: return Result.failure(SecurityException("Karyawan tidak ditemukan di tenant ini."))

    val docs = store.documents.filter { it.ownerEmployeeId == emp.id }
    val verifiedDocs = docs.count { it.verificationStatus == DocumentVerificationStatus.VERIFIED }
    val missing = mutableListOf<String>()
    if (emp.phoneNumber.isBlank()) missing += "Nomor Telepon"
    if (emp.emergencyContactName.isNullOrBlank()) missing += "Kontak Darurat"
    if (docs.isEmpty()) missing += "Dokumen Wajib"

    val hasBranch = org.branches.any { it.id == emp.branchId }
    val hasDept = org.departments.any { it.id == emp.departmentId }
    val hasDiv = emp.divisionId == null || org.divisions.any { it.id == emp.divisionId }
    val hasPos = org.positions.any { it.id == emp.positionId }
    val hasLvl = org.jobLevels.any { it.id == emp.jobLevelId }
    val isApproved = emp.lifecycleState in setOf(CoreHrLifecycleState.APPROVED, CoreHrLifecycleState.ACTIVE)
    val isActive = emp.lifecycleState == CoreHrLifecycleState.ACTIVE

    val stages =
      listOf(
        OnboardingStageStatus(1, "Draft karyawan dibuat", true, emp.employeeCode),
        OnboardingStageStatus(2, "Informasi pribadi lengkap", emp.fullLegalName.isNotBlank() && emp.phoneNumber.isNotBlank(), if (emp.phoneNumber.isBlank()) "Lengkapi telepon" else "Lengkap"),
        OnboardingStageStatus(3, "Informasi kepegawaian", emp.employmentStatusLabel.isNotBlank(), emp.employmentCategory.label),
        OnboardingStageStatus(4, "Penempatan cabang", hasBranch, emp.branchId),
        OnboardingStageStatus(5, "Penempatan departemen & divisi", hasDept && hasDiv, emp.departmentId),
        OnboardingStageStatus(6, "Penetapan jabatan & job level", hasPos && hasLvl, emp.positionId),
        OnboardingStageStatus(7, "Penetapan atasan pelaporan", emp.managerEmployeeId != null, emp.managerEmployeeId ?: "Top-level / opsional"),
        OnboardingStageStatus(8, "Penetapan jadwal kerja", emp.workScheduleCode.isNotBlank(), emp.workScheduleCode),
        OnboardingStageStatus(9, "Unggah dokumen terotorisasi", docs.isNotEmpty(), "${docs.size} dokumen"),
        OnboardingStageStatus(10, "Tautan akun autentikasi", emp.authAccountStatus == AuthAccountLinkState.ACTIVE, emp.authAccountStatus.label),
        OnboardingStageStatus(11, "Penetapan role aplikasi (eksplisit)", emp.linkedApplicationRole != null, emp.linkedApplicationRole?.displayName ?: "Belum ditetapkan"),
        OnboardingStageStatus(12, "Review data karyawan", emp.lifecycleState != CoreHrLifecycleState.DRAFT, emp.lifecycleState.label),
        OnboardingStageStatus(13, "Persetujuan onboarding", isApproved, if (isApproved) "Disetujui" else "Menunggu approval"),
        OnboardingStageStatus(14, "Aktivasi karyawan", isActive, if (isActive) "Aktif" else "Belum aktif"),
      )

    return Result.success(
      CoreHrOnboardingChecklist(
        employeeId = emp.id,
        tenantId = store.tenantId,
        stages = stages,
        missingFields = missing,
        verifiedDocCount = verifiedDocs,
        requiredDocCount = 2,
        isApprovedForActivation = isApproved,
      )
    )
  }

  // ---------------------------------------------------------------------------
  // 3. Employee Transfer & Effective-Dated Assignment Preservation
  // ---------------------------------------------------------------------------

  fun executeTransfer(
    store: CoreHrDomainStoreState,
    org: TenantOrganizationState,
    actorId: String,
    actorRole: NexRole,
    employeeId: String,
    changeType: OrgAssignmentChangeType,
    newBranchId: String? = null,
    newDepartmentId: String? = null,
    newDivisionId: String? = null,
    newPositionId: String? = null,
    newJobLevelId: String? = null,
    newManagerEmployeeId: String? = null,
    newWorkScheduleCode: String? = null,
    newWorkLocationName: String? = null,
    effectiveDateIso: String,
    todayIso: String = "2026-12-28",
    reason: String,
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES && actorRole != NexRole.DEPARTMENT_MANAGER) {
      return Result.failure(SecurityException("Akses ditolak: peran ${actorRole.displayName} tidak berwenang memproses mutasi."))
    }
    if (!ISO_DATE_REGEX.matches(effectiveDateIso)) {
      return Result.failure(IllegalArgumentException("Tanggal efektif mutasi harus format YYYY-MM-DD."))
    }
    if (reason.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Alasan mutasi/perubahan organisasi wajib diisi."))
    }
    if (org.tenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant organization mismatch."))
    }

    val idx = store.employees.indexOfFirst { it.id == employeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ini."))
    val cur = store.employees[idx]

    val targetBranch = newBranchId ?: cur.branchId
    val targetDept = newDepartmentId ?: cur.departmentId
    val targetDiv = newDivisionId ?: cur.divisionId
    val targetPos = newPositionId ?: cur.positionId
    val targetLvl = newJobLevelId ?: cur.jobLevelId
    val targetMgr = newManagerEmployeeId ?: cur.managerEmployeeId
    val targetSched = newWorkScheduleCode ?: cur.workScheduleCode
    val targetLoc = newWorkLocationName ?: cur.workLocationName

    if (org.branches.none { it.id == targetBranch && it.tenantId == store.tenantId && !it.isArchived }) {
      return Result.failure(SecurityException("Cabang tujuan tidak valid atau lintas tenant."))
    }
    if (org.departments.none { it.id == targetDept && it.tenantId == store.tenantId && !it.isArchived }) {
      return Result.failure(SecurityException("Departemen tujuan tidak valid atau lintas tenant."))
    }
    if (org.positions.none { it.id == targetPos && it.tenantId == store.tenantId && !it.isArchived }) {
      return Result.failure(SecurityException("Jabatan tujuan tidak valid atau lintas tenant."))
    }
    if (org.jobLevels.none { it.id == targetLvl && it.tenantId == store.tenantId && !it.isArchived }) {
      return Result.failure(SecurityException("Job level tujuan tidak valid atau lintas tenant."))
    }
    if (targetMgr != null) {
      if (targetMgr == cur.id) return Result.failure(IllegalArgumentException("Self-reporting dilarang."))
      if (store.employees.none { it.id == targetMgr && it.tenantId == store.tenantId }) {
        return Result.failure(SecurityException("Atasan tujuan lintas tenant atau tidak ditemukan."))
      }
      // Verify anti-cycle using Phase 00 graph check if org contains those employees
      if (org.employees.any { it.id == cur.id } && org.employees.any { it.id == targetMgr }) {
        val cycleCheck = OrgBuilderEngine.assignReportingLine(org, cur.id, targetMgr, effectiveDateIso)
        if (cycleCheck.isFailure) return Result.failure(cycleCheck.exceptionOrNull()!!)
      }
    }

    val isScheduledFuture = effectiveDateIso > todayIso

    // Close current assignment without overwriting historical rows
    val closedHistory =
      store.assignmentHistory.map { h ->
        if (h.employeeId == cur.id && h.isCurrent && !isScheduledFuture) {
          h.copy(isCurrent = false, effectiveToIso = effectiveDateIso)
        } else {
          h
        }
      }

    val nextSnapshot =
      OrgAssignmentSnapshot(
        id = "asg-${cur.id}-${store.assignmentHistory.size + 1}",
        tenantId = store.tenantId,
        employeeId = cur.id,
        changeType = changeType,
        branchId = targetBranch,
        departmentId = targetDept,
        divisionId = targetDiv,
        positionId = targetPos,
        jobLevelId = targetLvl,
        managerEmployeeId = targetMgr,
        workScheduleCode = targetSched,
        workLocationName = targetLoc,
        effectiveFromIso = effectiveDateIso,
        effectiveToIso = null,
        isCurrent = !isScheduledFuture,
        isScheduledFuture = isScheduledFuture,
        reason = reason.trim(),
        requesterActorId = actorId,
        approverActorId = actorId,
        approvedAtIso = todayIso,
      )

    val updatedEmployees =
      if (isScheduledFuture) {
        store.employees
      } else {
        store.employees.toMutableList().also {
          it[idx] =
            cur.copy(
              branchId = targetBranch,
              departmentId = targetDept,
              divisionId = targetDiv,
              positionId = targetPos,
              jobLevelId = targetLvl,
              managerEmployeeId = targetMgr,
              workScheduleCode = targetSched,
              workLocationName = targetLoc,
            )
        }
      }

    val audit =
      CoreHrAuditEntry(
        id = "aud-tr-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.id,
        actorId = actorId,
        actorRole = actorRole,
        eventType = "ORG_${changeType.name}",
        previousSummary = "Branch=${cur.branchId}, Dept=${cur.departmentId}, Pos=${cur.positionId}",
        newSummary = "Branch=$targetBranch, Dept=$targetDept, Pos=$targetPos (efektif $effectiveDateIso)",
        effectiveDateIso = effectiveDateIso,
        reason = reason.trim(),
      )

    return Result.success(
      store.copy(
        employees = updatedEmployees,
        assignmentHistory = closedHistory + nextSnapshot,
        auditTrail = store.auditTrail + audit,
      )
    )
  }

  // ---------------------------------------------------------------------------
  // 4. Document Management (Private Bucket + Access Control + Expiry)
  // ---------------------------------------------------------------------------

  fun uploadEmployeeDocument(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    document: CoreHrDocumentItem,
    fileSizeBytes: Long,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (document.tenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant document upload rejected."))
    }
    if (actorRole !in HR_ADMIN_ROLES && document.ownerEmployeeId != actorId) {
      return Result.failure(SecurityException("Akses ditolak: tidak berwenang mengunggah dokumen karyawan lain."))
    }
    if (!document.isPrivate || document.privateStoragePath.startsWith("http") || document.privateStoragePath.contains("/public/")) {
      return Result.failure(SecurityException("Dokumen wajib disimpan di private Supabase Storage bucket (bukan URL publik)."))
    }
    val ext = document.privateStoragePath.substringAfterLast(".", "").lowercase()
    if (ext !in HrDomainRules.ALLOWED_DOCUMENT_EXTENSIONS) {
      return Result.failure(IllegalArgumentException("Ekstensi .$ext tidak didukung (PDF/JPG/PNG)."))
    }
    if (fileSizeBytes <= 0 || fileSizeBytes > HrDomainRules.MAX_DOCUMENT_BYTES) {
      return Result.failure(IllegalArgumentException("Ukuran file harus 1 byte – 5 MB."))
    }

    val existing = store.documents.firstOrNull { it.id == document.id }
    val nextVerNum = (existing?.versions?.maxOfOrNull { it.versionNumber } ?: 0) + 1
    val verEntry =
      DocumentVersionEntry(
        versionNumber = nextVerNum,
        privateBucket = document.privateBucket,
        privateStoragePath = document.privateStoragePath,
        fileSizeBytes = fileSizeBytes,
        uploadedByActorId = actorId,
        uploadedAtIso = todayIso,
      )
    val savedDoc = document.copy(versions = (existing?.versions ?: emptyList()) + verEntry)
    val updatedDocs = store.documents.filterNot { it.id == savedDoc.id } + savedDoc
    val audit =
      CoreHrAuditEntry(
        id = "aud-doc-${savedDoc.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = savedDoc.ownerEmployeeId ?: "TENANT",
        actorId = actorId,
        actorRole = actorRole,
        eventType = "DOCUMENT_UPLOADED",
        previousSummary = existing?.let { "v${existing.versions.size}" } ?: "-",
        newSummary = "${savedDoc.title} (v$nextVerNum, ${savedDoc.privateBucket})",
        effectiveDateIso = todayIso,
        reason = "Unggah dokumen ke bucket privat",
      )
    return Result.success(store.copy(documents = updatedDocs, auditTrail = store.auditTrail + audit))
  }

  fun requestDocumentDownload(
    store: CoreHrDomainStoreState,
    actorTenantId: String,
    actorEmployeeId: String?,
    actorRole: NexRole,
    documentId: String,
  ): Result<String> {
    if (actorTenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant document access denied."))
    }
    val doc = store.documents.firstOrNull { it.id == documentId && it.tenantId == store.tenantId }
      ?: return Result.failure(NoSuchElementException("Dokumen tidak ditemukan di tenant ini."))

    val isOwner = actorEmployeeId != null && doc.ownerEmployeeId == actorEmployeeId
    val isPublicPolicy = doc.ownerEmployeeId == null && !doc.isPrivate
    val isHr = actorRole in setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER)
    // Payroll/Finance should NOT access personal KTP/IJAZAH/RESIGN docs automatically
    val isPayrollDoc = actorRole in setOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE) &&
      doc.category in setOf(HrDocumentCategory.NPWP, HrDocumentCategory.BPJS_KESEHATAN, HrDocumentCategory.BPJS_KETENAGAKERJAAN, HrDocumentCategory.KONTRAK)

    if (!(isOwner || isPublicPolicy || isHr || isPayrollDoc)) {
      return Result.failure(SecurityException("Akses dokumen pribadi ditolak untuk peran ${actorRole.displayName}."))
    }
    return Result.success("private-signed-path://${doc.privateBucket}/${doc.privateStoragePath}?ttl=120s")
  }

  fun findExpiringDocuments(store: CoreHrDomainStoreState, warningCutoffIso: String): List<CoreHrDocumentItem> =
    store.documents.filter { doc ->
      val exp = doc.expiryDateIso
      exp != null && exp <= warningCutoffIso
    }

  fun verifyEmployeeDocument(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    documentId: String,
    approve: Boolean,
    note: String = "",
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Hanya HR/Tenant Admin yang dapat memverifikasi dokumen karyawan."))
    }
    val idx = store.documents.indexOfFirst { it.id == documentId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Dokumen tidak ditemukan pada tenant ini."))
    val cur = store.documents[idx]
    val nextStatus = if (approve) DocumentVerificationStatus.VERIFIED else DocumentVerificationStatus.REJECTED
    val nextDoc = cur.copy(verificationStatus = nextStatus)
    val updatedDocs = store.documents.toMutableList().also { it[idx] = nextDoc }
    val audit =
      CoreHrAuditEntry(
        id = "aud-doc-ver-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.ownerEmployeeId ?: "TENANT",
        actorId = actorId,
        actorRole = actorRole,
        eventType = if (approve) "DOCUMENT_VERIFIED" else "DOCUMENT_REJECTED",
        previousSummary = cur.verificationStatus.label,
        newSummary = "${cur.title}: ${nextStatus.label}",
        effectiveDateIso = todayIso,
        reason = note.ifBlank { if (approve) "Dokumen tervalidasi oleh HR" else "Dokumen ditolak HR" },
      )
    return Result.success(store.copy(documents = updatedDocs, auditTrail = store.auditTrail + audit))
  }

  // ---------------------------------------------------------------------------
  // 5. Directory, Role-Based Profile Visibility & Controlled Self-Service
  // ---------------------------------------------------------------------------

  fun searchDirectory(
    store: CoreHrDomainStoreState,
    callerTenantId: String,
    query: String = "",
    departmentId: String? = null,
    branchId: String? = null,
    positionId: String? = null,
    lifecycleState: CoreHrLifecycleState? = null,
    page: Int = 0,
    pageSize: Int = 20,
  ): Result<List<CoreHrEmployeeMaster>> {
    if (callerTenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant directory search denied."))
    }
    val q = query.trim().lowercase()
    val filtered =
      store.employees
        .filter { emp ->
          val qOk =
            q.isEmpty() ||
              emp.fullLegalName.lowercase().contains(q) ||
              emp.preferredName.lowercase().contains(q) ||
              emp.employeeCode.lowercase().contains(q)
          val deptOk = departmentId == null || emp.departmentId == departmentId
          val branchOk = branchId == null || emp.branchId == branchId
          val posOk = positionId == null || emp.positionId == positionId
          val statusOk = lifecycleState == null || emp.lifecycleState == lifecycleState
          qOk && deptOk && branchOk && posOk && statusOk
        }
        .sortedBy { it.fullLegalName }

    val from = (page.coerceAtLeast(0) * pageSize.coerceAtLeast(1)).coerceAtMost(filtered.size)
    val to = (from + pageSize.coerceAtLeast(1)).coerceAtMost(filtered.size)
    return Result.success(filtered.subList(from, to))
  }

  fun buildAuthorizedProfileView(
    store: CoreHrDomainStoreState,
    viewerTenantId: String,
    viewerEmployeeId: String?,
    viewerRole: NexRole,
    targetEmployeeId: String,
    viewerDirectReportIds: Set<String> = emptySet(),
    viewerManagedDeptIds: Set<String> = emptySet(),
  ): Result<CoreHrAuthorizedProfileView> {
    if (viewerTenantId != store.tenantId) {
      return Result.failure(SecurityException("Cross-tenant profile read rejected."))
    }
    if (viewerRole == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("PLATFORM_SUPER_ADMIN tidak beroperasi di aplikasi Android."))
    }
    val target = store.employees.firstOrNull { it.id == targetEmployeeId && it.tenantId == store.tenantId }
      ?: return Result.failure(NoSuchElementException("Profil karyawan tidak ditemukan."))

    val isSelf = viewerEmployeeId == target.id
    val inSupervisorScope = viewerRole == NexRole.SUPERVISOR && target.id in viewerDirectReportIds
    val inManagerScope = viewerRole == NexRole.DEPARTMENT_MANAGER && target.departmentId in viewerManagedDeptIds
    val isHr = viewerRole in setOf(NexRole.HR_ADMIN, NexRole.HR_MANAGER)
    val isOwnerOrAdmin = viewerRole in setOf(NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN)
    val isPayroll = viewerRole in setOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE)

    if (!(isSelf || inSupervisorScope || inManagerScope || isHr || isOwnerOrAdmin || isPayroll)) {
      return Result.failure(SecurityException("Akses ditolak: karyawan di luar cakupan otorisasi Anda."))
    }

    val sections =
      when {
        isHr || isOwnerOrAdmin -> EmployeeProfileSectionType.entries
        isSelf -> EmployeeProfileSectionType.entries // Self sees own sections (Payroll gated to own summary)
        isPayroll -> listOf(
          EmployeeProfileSectionType.OVERVIEW,
          EmployeeProfileSectionType.EMPLOYMENT_INFO,
          EmployeeProfileSectionType.ORGANIZATION,
          EmployeeProfileSectionType.WORK_SCHEDULE,
          EmployeeProfileSectionType.ATTENDANCE_SUMMARY,
          EmployeeProfileSectionType.PAYROLL_SUMMARY,
        )
        inSupervisorScope || inManagerScope -> listOf(
          EmployeeProfileSectionType.OVERVIEW,
          EmployeeProfileSectionType.ORGANIZATION,
          EmployeeProfileSectionType.WORK_SCHEDULE,
          EmployeeProfileSectionType.ATTENDANCE_SUMMARY,
          EmployeeProfileSectionType.LEAVE_SUMMARY,
        )
        else -> listOf(EmployeeProfileSectionType.OVERVIEW)
      }

    val canSeePrivatePersonal = isSelf || isHr
    return Result.success(
      CoreHrAuthorizedProfileView(
        employeeId = target.id,
        tenantId = store.tenantId,
        viewerRole = viewerRole,
        visibleSections = sections,
        canEditPermittedSelfService = isSelf || isHr,
        canApproveOrMutateHr = isHr,
        canViewPayrollFields = isSelf || isPayroll || viewerRole == NexRole.TENANT_OWNER,
        maskedPhone = if (canSeePrivatePersonal) target.phoneNumber else ProfileSecurityRules.maskSensitiveIdentifier(target.phoneNumber),
        personalEmailVisible = if (canSeePrivatePersonal) target.personalEmail else null,
        addressVisible = if (canSeePrivatePersonal) target.addressRestricted else null,
      )
    )
  }

  fun submitSelfServiceCorrection(
    store: CoreHrDomainStoreState,
    actorEmployeeId: String,
    fieldName: String,
    requestedValue: String,
    reason: String,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    val normField = fieldName.trim().lowercase()
    if (normField in PROHIBITED_SELF_SERVICE_FIELDS) {
      return Result.failure(SecurityException("Karyawan dilarang mengubah langsung field terkontrol '$fieldName'."))
    }
    if (requestedValue.isBlank() || reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Nilai baru dan alasan (min 5 karakter) wajib diisi."))
    }
    if (store.employees.none { it.id == actorEmployeeId && it.tenantId == store.tenantId }) {
      return Result.failure(SecurityException("Karyawan tidak ditemukan di tenant ini."))
    }
    val req =
      CoreHrProfileCorrectionRequest(
        id = "pcr-${actorEmployeeId}-${store.correctionRequests.size + 1}",
        tenantId = store.tenantId,
        employeeId = actorEmployeeId,
        fieldName = normField,
        requestedValue = requestedValue.trim(),
        reason = reason.trim(),
        createdAtIso = todayIso,
      )
    return Result.success(store.copy(correctionRequests = store.correctionRequests + req))
  }

  // ---------------------------------------------------------------------------
  // 6. Staged Bulk Import (CSV / Validations / Partial Failure / Safe Retry)
  // ---------------------------------------------------------------------------

  fun stageAndImportBulkCsv(
    store: CoreHrDomainStoreState,
    org: TenantOrganizationState,
    actorId: String,
    actorRole: NexRole,
    csvContent: String,
    batchId: String = "batch-${System.currentTimeMillis()}",
    todayIso: String = "2026-12-28",
  ): Result<Pair<CoreHrDomainStoreState, CoreHrBulkImportResult>> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Hanya HR/Tenant Admin yang dapat mengimpor karyawan massal."))
    }
    val lines = csvContent.replace("\r\n", "\n").replace("\r", "\n").split("\n").filter { it.isNotBlank() }
    if (lines.size < 2) {
      return Result.failure(IllegalArgumentException("Berkas impor wajib berisi header dan minimal 1 baris data."))
    }
    val headers = OnboardingSupportRules.parseCsvLine(lines.first()).map { it.trim().lowercase() }
    val codeIdx = headers.indexOf("employee_code")
    val nameIdx = headers.indexOf("full_name")
    val emailIdx = headers.indexOf("email")
    val deptIdx = headers.indexOf("department")
    val branchIdx = headers.indexOf("branch")
    val posIdx = headers.indexOf("position")
    val lvlIdx = headers.indexOf("job_level")
    val mgrIdx = headers.indexOf("manager_code")
    val joinIdx = headers.indexOf("join_date")
    if (codeIdx < 0 || nameIdx < 0 || emailIdx < 0 || deptIdx < 0) {
      return Result.failure(IllegalArgumentException("Header wajib: employee_code, full_name, email, department."))
    }

    var nextStore = store
    val seenCodes = nextStore.employees.map { it.employeeCode.uppercase() }.toMutableSet()
    val failedRows = mutableListOf<CoreHrStagedImportRow>()
    var imported = 0
    var duplicates = 0

    lines.drop(1).forEachIndexed { i, line ->
      val cells = OnboardingSupportRules.parseCsvLine(line)
      val code = cells.getOrNull(codeIdx).orEmpty().trim().uppercase()
      val name = cells.getOrNull(nameIdx).orEmpty().trim()
      val email = cells.getOrNull(emailIdx).orEmpty().trim().lowercase()
      val deptKey = cells.getOrNull(deptIdx).orEmpty().trim()
      val branchKey = if (branchIdx >= 0) cells.getOrNull(branchIdx).orEmpty().trim() else org.branches.firstOrNull()?.code.orEmpty()
      val posKey = if (posIdx >= 0) cells.getOrNull(posIdx).orEmpty().trim() else org.positions.firstOrNull()?.code.orEmpty()
      val lvlKey = if (lvlIdx >= 0) cells.getOrNull(lvlIdx).orEmpty().trim() else org.jobLevels.firstOrNull()?.code.orEmpty()
      val mgrCode = if (mgrIdx >= 0) cells.getOrNull(mgrIdx)?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } else null
      val joinDate = if (joinIdx >= 0) cells.getOrNull(joinIdx).orEmpty().trim().ifBlank { todayIso } else todayIso

      val rowErrors = mutableListOf<String>()
      if (code.length < 3) rowErrors += "NIP minimal 3 karakter"
      if (name.length < 2) rowErrors += "Nama wajib diisi"
      if (!EMAIL_REGEX.matches(email)) rowErrors += "Email tidak valid"
      if (!ISO_DATE_REGEX.matches(joinDate)) rowErrors += "Tanggal masuk harus YYYY-MM-DD"
      if (code in seenCodes) {
        rowErrors += "Duplikat NIP $code di tenant ini"
        duplicates++
      }

      val branch = org.branches.firstOrNull { !it.isArchived && (it.code.equals(branchKey, true) || it.name.equals(branchKey, true)) }
        ?: run { rowErrors += "Cabang '$branchKey' tidak ditemukan"; null }
      val dept = org.departments.firstOrNull { !it.isArchived && (it.code.equals(deptKey, true) || it.name.equals(deptKey, true)) }
        ?: run { rowErrors += "Departemen '$deptKey' tidak ditemukan"; null }
      val pos = org.positions.firstOrNull { !it.isArchived && (it.code.equals(posKey, true) || it.title.equals(posKey, true)) }
        ?: run { rowErrors += "Jabatan '$posKey' tidak ditemukan"; null }
      val lvl = org.jobLevels.firstOrNull { !it.isArchived && (it.code.equals(lvlKey, true) || it.name.equals(lvlKey, true)) }
        ?: run { rowErrors += "Job level '$lvlKey' tidak ditemukan"; null }
      val mgr =
        if (mgrCode == null) null
        else nextStore.employees.firstOrNull { it.employeeCode.equals(mgrCode, true) }
          ?: run { rowErrors += "Atasan '$mgrCode' tidak ditemukan"; null }

      if (rowErrors.isNotEmpty() || branch == null || dept == null || pos == null || lvl == null) {
        failedRows +=
          CoreHrStagedImportRow(
            rowNumber = i + 2,
            employeeCode = code,
            fullName = name,
            workEmail = email,
            departmentKey = deptKey,
            branchKey = branchKey,
            positionKey = posKey,
            jobLevelKey = lvlKey,
            managerCode = mgrCode,
            joinDateIso = joinDate,
            rawLine = line,
            errors = rowErrors,
          )
      } else {
        val emp =
          CoreHrEmployeeMaster(
            id = "emp-imp-${nextStore.tenantId}-${code.lowercase()}",
            tenantId = nextStore.tenantId,
            employeeCode = code,
            fullLegalName = name,
            preferredName = name.substringBefore(" "),
            workEmail = email,
            hireDateIso = joinDate,
            employmentStartDateIso = joinDate,
            branchId = branch.id,
            departmentId = dept.id,
            divisionId = dept.divisionId,
            positionId = pos.id,
            jobLevelId = lvl.id,
            managerEmployeeId = mgr?.id,
          )
        val created = createEmployeeDraft(nextStore, org, actorId, actorRole, emp, todayIso)
        if (created.isSuccess) {
          nextStore = created.getOrThrow()
          seenCodes += code
          imported++
        } else {
          failedRows += CoreHrStagedImportRow(i + 2, code, name, email, deptKey, branchKey, posKey, lvlKey, mgrCode, joinDate, line, listOf(created.exceptionOrNull()?.message ?: "Gagal impor"))
        }
      }
    }

    return Result.success(
      nextStore to
        CoreHrBulkImportResult(
          batchId = batchId,
          totalRows = lines.size - 1,
          importedCount = imported,
          duplicateCount = duplicates,
          failedCount = failedRows.size,
          failedRows = failedRows,
        )
    )
  }

  /** Safely retries only failed/corrected staged import rows without duplicating prior succeeded records. */
  fun retryFailedImportRows(
    store: CoreHrDomainStoreState,
    org: TenantOrganizationState,
    actorId: String,
    actorRole: NexRole,
    correctedRows: List<CoreHrStagedImportRow>,
    batchId: String = "retry-${System.currentTimeMillis()}",
    todayIso: String = "2026-12-28",
  ): Result<Pair<CoreHrDomainStoreState, CoreHrBulkImportResult>> {
    if (correctedRows.isEmpty()) {
      return Result.failure(IllegalArgumentException("Tidak ada baris gagal yang perlu dicoba ulang."))
    }
    val rebuiltCsv =
      buildString {
        appendLine("employee_code,full_name,email,department,branch,position,job_level,manager_code,join_date")
        correctedRows.forEach { r ->
          appendLine(
            listOf(
              r.employeeCode,
              r.fullName,
              r.workEmail,
              r.departmentKey,
              r.branchKey,
              r.positionKey,
              r.jobLevelKey,
              r.managerCode.orEmpty(),
              r.joinDateIso,
            ).joinToString(",")
          )
        }
      }
    return stageAndImportBulkCsv(store, org, actorId, actorRole, rebuiltCsv, batchId, todayIso)
  }

  // ---------------------------------------------------------------------------
  // 7. Offboarding & Account Linkage Separation
  // ---------------------------------------------------------------------------

  fun initiateOffboarding(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    employeeId: String,
    exitType: OffboardingExitType,
    reason: String,
    submittedDateIso: String,
    finalEmploymentDateIso: String,
    noticePeriodDays: Int,
  ): Result<CoreHrDomainStoreState> {
    val idx = store.employees.indexOfFirst { it.id == employeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan di tenant ini."))
    val cur = store.employees[idx]
    val isSelfResign = exitType == OffboardingExitType.VOLUNTARY_RESIGNATION && actorId == cur.id
    val isHr = actorRole in HR_ADMIN_ROLES
    if (!isSelfResign && !isHr) {
      return Result.failure(SecurityException("Akses ditolak untuk memulai proses offboarding."))
    }
    if (reason.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Alasan penghentian/resign minimal 5 karakter."))
    }

    val nextLifecycle =
      when (exitType) {
        OffboardingExitType.VOLUNTARY_RESIGNATION -> CoreHrLifecycleState.RESIGNATION_SUBMITTED
        OffboardingExitType.EMPLOYER_TERMINATION, OffboardingExitType.CONTRACT_END -> CoreHrLifecycleState.TERMINATED
      }
    val transitioned =
      if (isHr) transitionLifecycle(store, actorId, actorRole, cur.id, nextLifecycle, finalEmploymentDateIso, reason)
      else {
        // Self resignation starts RESIGNATION_SUBMITTED via workflow
        val updatedEmp = cur.copy(lifecycleState = CoreHrLifecycleState.RESIGNATION_SUBMITTED)
        val list = store.employees.toMutableList().also { it[idx] = updatedEmp }
        Result.success(store.copy(employees = list))
      }
    if (transitioned.isFailure) return transitioned

    val offboarding =
      CoreHrOffboardingRecord(
        id = "off-${cur.id}-${store.offboardingRecords.size + 1}",
        tenantId = store.tenantId,
        employeeId = cur.id,
        exitType = exitType,
        reason = reason.trim(),
        submittedDateIso = submittedDateIso,
        finalEmploymentDateIso = finalEmploymentDateIso,
        noticePeriodDays = noticePeriodDays,
        isApproved = exitType != OffboardingExitType.VOLUNTARY_RESIGNATION && isHr,
        approvedByActorId = if (isHr) actorId else null,
        clearanceItems =
          listOf(
            OffboardingClearanceItem("clr-1", "Handover", "Serah terima pekerjaan & dokumentasi"),
            OffboardingClearanceItem("clr-2", "Asset", "Pengembalian perangkat/ID perusahaan"),
            OffboardingClearanceItem("clr-3", "Document", "Dokumen keluar & paklaring"),
            OffboardingClearanceItem("clr-4", "Access", "Pencabutan akses akun & SSO"),
            OffboardingClearanceItem("clr-5", "Final Payroll", "Integrasi perhitungan final payroll"),
          ),
      )
    val base = transitioned.getOrThrow()
    return Result.success(base.copy(offboardingRecords = base.offboardingRecords + offboarding))
  }

  fun completeOffboardingAndRevokeAccess(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    offboardingId: String,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Hanya HR/Tenant Admin yang dapat menyelesaikan offboarding."))
    }
    val offIdx = store.offboardingRecords.indexOfFirst { it.id == offboardingId && it.tenantId == store.tenantId }
    if (offIdx < 0) return Result.failure(NoSuchElementException("Proses offboarding tidak ditemukan."))
    val off = store.offboardingRecords[offIdx]
    if (!off.allClearanceCompleted) {
      return Result.failure(IllegalStateException("Seluruh item checklist handover/aset/akses wajib diselesaikan terlebih dahulu."))
    }
    val revoked = deactivateOrRevokeEmployeeAccount(store, actorId, actorRole, off.employeeId, revokeCompletely = true, reason = "Offboarding selesai", todayIso = todayIso)
    if (revoked.isFailure) return revoked

    var nextStore = revoked.getOrThrow()
    val emp = nextStore.employees.first { it.id == off.employeeId }
    if (emp.lifecycleState == CoreHrLifecycleState.RESIGNATION_SUBMITTED || emp.lifecycleState == CoreHrLifecycleState.NOTICE_PERIOD) {
      nextStore = transitionLifecycle(nextStore, actorId, actorRole, emp.id, CoreHrLifecycleState.RESIGNED, off.finalEmploymentDateIso, "Offboarding selesai disetujui").getOrThrow()
    }
    val updatedOff = off.copy(isApproved = true, approvedByActorId = actorId, finalPayrollSynced = true, accountRevoked = true)
    val nextOffs = nextStore.offboardingRecords.toMutableList().also { it[offIdx] = updatedOff }
    return Result.success(nextStore.copy(offboardingRecords = nextOffs))
  }

  fun linkEmployeeAuthAccount(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    employeeId: String,
    authUserId: String,
    applicationRole: NexRole,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Hanya HR/Tenant Owner/Admin yang dapat menautkan akun."))
    }
    if (applicationRole == NexRole.PLATFORM_SUPER_ADMIN) {
      return Result.failure(SecurityException("PLATFORM_SUPER_ADMIN dilarang ditautkan pada tenant Android."))
    }
    if (store.employees.any { it.authUserId == authUserId && it.id != employeeId }) {
      return Result.failure(SecurityException("Akun Auth $authUserId sudah tertaut ke karyawan lain."))
    }
    val idx = store.employees.indexOfFirst { it.id == employeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ini."))
    val cur = store.employees[idx]
    val next =
      cur.copy(
        authUserId = authUserId,
        authAccountStatus = AuthAccountLinkState.ACTIVE,
        linkedApplicationRole = applicationRole,
      )
    val list = store.employees.toMutableList().also { it[idx] = next }
    val audit =
      CoreHrAuditEntry(
        id = "aud-link-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.id,
        actorId = actorId,
        actorRole = actorRole,
        eventType = "ACCOUNT_LINKED",
        previousSummary = cur.authAccountStatus.label,
        newSummary = "Auth=$authUserId, Role=${applicationRole.displayName}",
        effectiveDateIso = todayIso,
        reason = "Penautan akun & role aplikasi eksplisit",
      )
    return Result.success(store.copy(employees = list, auditTrail = store.auditTrail + audit))
  }

  /** Account deactivation/revocation NEVER deletes or auto-archives employee records. */
  fun deactivateOrRevokeEmployeeAccount(
    store: CoreHrDomainStoreState,
    actorId: String,
    actorRole: NexRole,
    employeeId: String,
    revokeCompletely: Boolean,
    reason: String,
    todayIso: String = "2026-12-28",
  ): Result<CoreHrDomainStoreState> {
    if (actorRole !in HR_ADMIN_ROLES) {
      return Result.failure(SecurityException("Akses ditolak untuk menonaktifkan akun karyawan."))
    }
    val idx = store.employees.indexOfFirst { it.id == employeeId && it.tenantId == store.tenantId }
    if (idx < 0) return Result.failure(SecurityException("Karyawan tidak ditemukan pada tenant ini."))
    val cur = store.employees[idx]
    val nextStatus = if (revokeCompletely) AuthAccountLinkState.REVOKED else AuthAccountLinkState.DEACTIVATED
    val next = cur.copy(authAccountStatus = nextStatus)
    val list = store.employees.toMutableList().also { it[idx] = next }
    val audit =
      CoreHrAuditEntry(
        id = "aud-acc-${cur.id}-${store.auditTrail.size + 1}",
        tenantId = store.tenantId,
        targetEmployeeId = cur.id,
        actorId = actorId,
        actorRole = actorRole,
        eventType = if (revokeCompletely) "ACCOUNT_REVOKED" else "ACCOUNT_DEACTIVATED",
        previousSummary = cur.authAccountStatus.label,
        newSummary = nextStatus.label,
        effectiveDateIso = todayIso,
        reason = reason,
      )
    return Result.success(store.copy(employees = list, auditTrail = store.auditTrail + audit))
  }

  // ---------------------------------------------------------------------------
  // 8. Deduplicated Reminders (No Notification Storms)
  // ---------------------------------------------------------------------------

  fun generateDeduplicatedReminders(
    store: CoreHrDomainStoreState,
    warningCutoffIso: String = "2027-01-31",
  ): Pair<CoreHrDomainStoreState, List<CoreHrNotificationReminder>> {
    val candidates = mutableListOf<CoreHrNotificationReminder>()

    store.employees.forEach { emp ->
      if (emp.lifecycleState == CoreHrLifecycleState.PENDING_REVIEW) {
        candidates += CoreHrNotificationReminder("onb-apv:${emp.id}", store.tenantId, emp.id, "ONBOARDING_APPROVAL", "Onboarding Menunggu Approval", "${emp.fullLegalName} siap ditinjau.")
      }
      if (emp.phoneNumber.isBlank() || emp.emergencyContactName.isNullOrBlank()) {
        candidates += CoreHrNotificationReminder("prof-inc:${emp.id}", store.tenantId, emp.id, "INCOMPLETE_PROFILE", "Profil Karyawan Belum Lengkap", "Lengkapi telepon/kontak darurat ${emp.fullLegalName}.")
      }
      val end = emp.contractEndDateIso
      if (end != null && end <= warningCutoffIso && emp.lifecycleState.countsAsActiveEmployment) {
        candidates += CoreHrNotificationReminder("ctr-exp:${emp.id}:$end", store.tenantId, emp.id, "CONTRACT_EXPIRY", "Kontrak Akan Berakhir", "Kontrak ${emp.fullLegalName} berakhir $end.")
      }
    }
    findExpiringDocuments(store, warningCutoffIso).forEach { doc ->
      candidates += CoreHrNotificationReminder("doc-exp:${doc.id}:${doc.expiryDateIso}", store.tenantId, doc.ownerEmployeeId ?: "TENANT", "DOCUMENT_EXPIRY", "Dokumen Mendekati Kedaluwarsa", "${doc.title} kedaluwarsa ${doc.expiryDateIso}.")
    }

    val newOnly = candidates.filter { it.dedupKey !in store.sentNotificationKeys }
    val nextKeys = store.sentNotificationKeys + newOnly.map { it.dedupKey }
    return store.copy(sentNotificationKeys = nextKeys) to newOnly
  }
}
