package com.example.feature.lnd

import androidx.compose.runtime.Immutable
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext

/**
 * NEXHR PHASE 03H — LEARNING & DEVELOPMENT MANAGEMENT DOMAIN MODELS
 *
 * Supabase PostgreSQL is the SINGLE source of truth.
 * Zero hardcoded catalog, enrollments, attendance, assessments, or certifications.
 * API 24+ compatible (ISO YYYY-MM-DD strings & epoch millis; zero java.time.*).
 */

enum class LndDeliveryType(val label: String) {
  INTERNAL("Internal"),
  EXTERNAL("Eksternal / Vendor"),
  ONLINE("Online"),
  OFFLINE("Tatap Muka"),
  HYBRID("Hybrid"),
  WORKSHOP("Workshop"),
  SEMINAR("Seminar"),
  BOOTCAMP("Bootcamp"),
  ON_THE_JOB("On-the-Job"),
  MENTORING("Mentoring"),
  COACHING("Coaching"),
  CERTIFICATION("Sertifikasi"),
}

enum class LndTrainingLevel(val label: String) {
  BASIC("Dasar"),
  INTERMEDIATE("Menengah"),
  ADVANCED("Lanjutan"),
  EXECUTIVE("Eksekutif"),
}

enum class LndNeedSourceScope(val label: String) {
  EMPLOYEE("Pengajuan Karyawan"),
  MANAGER("Usulan Atasan"),
  DEPARTMENT("Kebutuhan Departemen"),
  POSITION("Matriks Jabatan"),
  COMPETENCY_GAP("Kesenjangan Kompetensi"),
  PERFORMANCE_REVIEW("Tinjauan Kinerja"),
  MANDATORY_COMPLIANCE("Kepatuhan / K3 Wajib"),
}

enum class LndNeedPriority(val label: String) {
  LOW("Rendah"),
  MEDIUM("Sedang"),
  HIGH("Tinggi"),
  CRITICAL("Kritis / Wajib"),
}

enum class LndLocationMode(val label: String) {
  ONSITE("Lokasi Kantor / Ruang"),
  ONLINE("Daring / Meeting URL"),
  HYBRID("Hybrid"),
}

enum class LndAttendanceStatus(val label: String) {
  PRESENT("Hadir"),
  LATE("Terlambat"),
  EXCUSED("Izin Sesi"),
  ABSENT("Tidak Hadir"),
}

enum class LndAssessmentType(val label: String) {
  PRE_TRAINING("Pre-Training"),
  POST_TRAINING("Post-Training"),
  KNOWLEDGE_TEST("Uji Pengetahuan"),
  PRACTICAL("Praktik / Rubrik"),
  EVALUATION("Evaluasi"),
}

enum class LndCertificationOrigin(val label: String) {
  INTERNAL_COMPANY("Internal Perusahaan"),
  EXTERNAL_INSTITUTION("Lembaga Eksternal (BNSP/K3/Vendor)"),
}

enum class LndIdpActivityType(val label: String) {
  TRAINING("Pelatihan"),
  MENTORING("Mentoring"),
  COACHING("Coaching"),
  PROJECT_ASSIGNMENT("Penugasan Proyek"),
  JOB_ROTATION("Rotasi Kerja"),
  CERTIFICATION("Sertifikasi"),
  SELF_LEARNING("Belajar Mandiri"),
}

enum class LndBudgetScope(val label: String) {
  ANNUAL_COMPANY("Anggaran Tahunan Perusahaan"),
  DEPARTMENT("Anggaran Departemen"),
  PROGRAM("Anggaran Program Khusus"),
}

enum class LndExpenseCategory(val label: String) {
  TRAINER_FEE("Honor Instruktur"),
  VENDOR_FEE("Biaya Vendor"),
  VENUE("Sewa Tempat"),
  ACCOMMODATION("Akomodasi & Transport"),
  MATERIAL("Materi & Modul"),
  CERTIFICATION_EXAM("Ujian Sertifikasi"),
  OTHER("Biaya Lainnya"),
}

sealed interface LndSyncState {
  data object Idle : LndSyncState
  data object Loading : LndSyncState
  data class Success(val message: String? = null) : LndSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : LndSyncState
}

@Immutable
data class LndTenantSettings(
  val defaultPassingScore: Double = 75.0,
  val maxAssessmentRetakes: Int = 2,
  val scoringScaleMax: Double = 100.0,
  val allowEmployeeSelfEnrollment: Boolean = true,
  val requireManagerApproval: Boolean = true,
  val defaultCurrency: String = "IDR",
  val industryComplianceProfile: String = "UMUM_INDONESIA",
)

@Immutable
data class LndPermissions(
  val isInstructor: Boolean = false,
  val canViewTeam: Boolean = false,
  val canApproveEnrollment: Boolean = false,
  val canManageCatalog: Boolean = false,
  val canManageProgram: Boolean = false,
  val canTrainerSession: Boolean = false,
  val canVerifyAttendance: Boolean = false,
  val canManageAssessment: Boolean = false,
  val canManageCertification: Boolean = false,
  val canReviewIdp: Boolean = false,
  val canManageBudget: Boolean = false,
  val canViewAnalytics: Boolean = false,
)

@Immutable
data class LndTrainingNeed(
  val id: String,
  val needCode: String,
  val sourceScope: String,
  val employeeId: String? = null,
  val employeeName: String,
  val title: String,
  val gapDescription: String = "",
  val priority: String = "MEDIUM",
  val isMandatoryRegulation: Boolean = false,
  val status: String = "SUBMITTED",
  val createdAt: String = "",
)

@Immutable
data class LndCatalogCourse(
  val id: String,
  val courseCode: String,
  val title: String,
  val description: String = "",
  val categoryName: String = "Umum",
  val deliveryType: String = "INTERNAL",
  val trainingLevel: String = "INTERMEDIATE",
  val durationHours: Double = 4.0,
  val isK3Safety: Boolean = false,
  val isMandatoryCompliance: Boolean = false,
  val currentVersion: Int = 1,
  val status: String = "ACTIVE",
)

@Immutable
data class LndTrainingProgram(
  val id: String,
  val programCode: String,
  val title: String,
  val description: String = "",
  val deliveryType: String = "INTERNAL",
  val maxCapacity: Int = 25,
  val status: String = "DRAFT",
  val revisionNumber: Int = 1,
  val instructorName: String = "-",
  val locationName: String = "-",
  val enrolledCount: Int = 0,
  val waitlistCount: Int = 0,
)

@Immutable
data class LndTrainingSchedule(
  val id: String,
  val sessionId: String,
  val programId: String,
  val programTitle: String,
  val sessionDate: String,
  val startTime: String,
  val endTime: String,
  val timezoneId: String = "Asia/Jakarta",
  val locationName: String = "-",
  val onlineMeetingRef: String? = null,
  val conflictMessages: List<String> = emptyList(),
  val status: String = "SCHEDULED",
)

@Immutable
data class LndTrainingEnrollment(
  val id: String,
  val programId: String,
  val programTitle: String,
  val employeeId: String,
  val employeeName: String,
  val enrollmentSource: String = "EMPLOYEE_SELF",
  val status: String = "PENDING_APPROVAL",
  val requestNote: String = "",
  val decisionNote: String = "",
  val createdAt: String = "",
)

@Immutable
data class LndTrainingAttendance(
  val id: String,
  val programId: String,
  val sessionId: String,
  val employeeId: String,
  val employeeName: String,
  val attendanceStatus: String = "PRESENT",
  val trainerConfirmed: Boolean = false,
  val hrVerified: Boolean = false,
  val notes: String = "",
)

@Immutable
data class LndTrainingAssessment(
  val id: String,
  val programId: String,
  val programTitle: String,
  val assessmentType: String = "POST_TRAINING",
  val title: String,
  val passingScore: Double = 75.0,
  val maxRetakes: Int = 2,
  val latestScore: Double? = null,
  val latestPassed: Boolean? = null,
  val approvalStatus: String? = null,
)

@Immutable
data class LndAssessmentResult(
  val id: String,
  val assessmentId: String,
  val assessmentTitle: String,
  val programId: String,
  val employeeId: String,
  val employeeName: String,
  val finalScore: Double,
  val passed: Boolean,
  val approvalStatus: String,
  val updatedAt: String = "",
)

@Immutable
data class LndCertificationCatalog(
  val id: String,
  val certCode: String,
  val title: String,
  val origin: String = "INTERNAL_COMPANY",
  val issuerName: String = "Internal",
  val validityMonths: Int? = 24,
  val isMandatoryCompliance: Boolean = false,
)

@Immutable
data class LndEmployeeCertification(
  val id: String,
  val certificationId: String,
  val certTitle: String,
  val employeeId: String,
  val employeeName: String,
  val certificateNumber: String,
  val origin: String = "INTERNAL_COMPANY",
  val issuerName: String = "Internal",
  val issueDate: String,
  val expirationDate: String? = null,
  val verificationStatus: String = "PENDING_VERIFICATION",
)

@Immutable
data class LndDevelopmentPlan(
  val id: String,
  val planCode: String,
  val employeeId: String,
  val employeeName: String,
  val title: String,
  val periodStart: String,
  val periodEnd: String,
  val status: String = "PENDING_REVIEW",
  val progressPct: Double = 0.0,
)

@Immutable
data class LndTrainingBudget(
  val id: String,
  val budgetCode: String,
  val title: String,
  val fiscalYear: Int = 2026,
  val budgetScope: String = "ANNUAL_COMPANY",
  val currency: String = "IDR",
  val allocatedAmount: Double = 0.0,
  val spentAmount: Double = 0.0,
  val status: String = "DRAFT",
) {
  val remainingAmount: Double get() = (allocatedAmount - spentAmount).coerceAtLeast(0.0)
}

@Immutable
data class LndTrainingExpense(
  val id: String,
  val budgetId: String,
  val expenseCategory: String,
  val currency: String = "IDR",
  val amount: Double = 0.0,
  val expenseDate: String = "",
  val sourceReference: String = "",
  val description: String = "",
)

@Immutable
data class LndAuditLogEntry(
  val id: String,
  val entityType: String,
  val actionType: String,
  val reason: String,
  val createdAt: String = "",
)

@Immutable
data class LndTeamEmployee(
  val id: String,
  val fullName: String,
  val departmentId: String? = null,
)

@Immutable
data class LndEffectivenessSummary(
  val totalCourses: Int = 0,
  val publishedPrograms: Int = 0,
  val totalEnrollments: Int = 0,
  val verifiedCerts: Int = 0,
  val expiringCerts30d: Int = 0,
  val completionRatePct: Double = 0.0,
  val attendanceRatePct: Double = 0.0,
  val passRatePct: Double = 0.0,
  val formulaCompletion: String = "",
  val nonCausalNotice: String =
    "Perbandingan skor pre/post pelatihan tidak otomatis membuktikan hubungan sebab-akibat terhadap kinerja kerja.",
)

@Immutable
data class LndHubSnapshot(
  val syncedAt: String = "",
  val settings: LndTenantSettings = LndTenantSettings(),
  val permissions: LndPermissions = LndPermissions(),
  val needs: List<LndTrainingNeed> = emptyList(),
  val catalog: List<LndCatalogCourse> = emptyList(),
  val programs: List<LndTrainingProgram> = emptyList(),
  val schedules: List<LndTrainingSchedule> = emptyList(),
  val enrollments: List<LndTrainingEnrollment> = emptyList(),
  val attendance: List<LndTrainingAttendance> = emptyList(),
  val assessments: List<LndTrainingAssessment> = emptyList(),
  val assessmentResults: List<LndAssessmentResult> = emptyList(),
  val certifications: List<LndCertificationCatalog> = emptyList(),
  val employeeCertifications: List<LndEmployeeCertification> = emptyList(),
  val idps: List<LndDevelopmentPlan> = emptyList(),
  val budgets: List<LndTrainingBudget> = emptyList(),
  val expenses: List<LndTrainingExpense> = emptyList(),
  val teamEmployees: List<LndTeamEmployee> = emptyList(),
  val auditLogs: List<LndAuditLogEntry> = emptyList(),
  val analytics: LndEffectivenessSummary = LndEffectivenessSummary(),
)

object LndRoleGuard {
  fun canOpenHub(actor: AttendanceActorContext): Boolean =
    actor.tenantId.isNotBlank() && actor.role != NexRole.PLATFORM_SUPER_ADMIN

  fun canManageCatalogOrProgram(actor: AttendanceActorContext, perms: LndPermissions): Boolean =
    perms.canManageCatalog || perms.canManageProgram || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canApproveNeedsOrEnrollments(actor: AttendanceActorContext, perms: LndPermissions): Boolean =
    perms.canApproveEnrollment || perms.canManageProgram || actor.role in setOf(
      NexRole.SUPERVISOR,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canManageTrainingOperations(actor: AttendanceActorContext, perms: LndPermissions): Boolean =
    perms.isInstructor || perms.canTrainerSession || perms.canVerifyAttendance ||
      perms.canManageAssessment || actor.role in setOf(
      NexRole.SUPERVISOR,
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canVerifyCertifications(actor: AttendanceActorContext, perms: LndPermissions): Boolean =
    perms.canManageCertification || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )

  fun canManageBudget(actor: AttendanceActorContext, perms: LndPermissions): Boolean =
    perms.canManageBudget || actor.role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.FINANCE,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )
}
