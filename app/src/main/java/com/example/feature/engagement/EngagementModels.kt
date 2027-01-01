package com.example.feature.engagement

import com.example.core.model.NexRole

enum class SurveyType(val label: String) {
  ENGAGEMENT("Engagement Karyawan"),
  SATISFACTION("Kepuasan Kerja"),
  EXPERIENCE("Pengalaman Karyawan"),
  ENPS("Survei eNPS"),
  PULSE("Pulse Berkala"),
  CULTURE("Budaya Organisasi"),
  WORKPLACE("Lingkungan Kerja"),
  CUSTOM("Kustom"),
}

enum class SurveyPrivacyMode(val label: String, val badge: String) {
  IDENTIFIED("Teridentifikasi", "Nama & identitas terlihat oleh HR"),
  CONFIDENTIAL("Rahasia", "Identitas dibatasi hanya untuk HR berwenang"),
  ANONYMOUS("Anonim", "Identitas dilepas & tidak ditautkan ke jawaban"),
}

enum class SurveyLifecycleStatus(val label: String) {
  DRAFT("Draf"),
  SCHEDULED("Terjadwal"),
  ACTIVE("Aktif"),
  PAUSED("Dijeda"),
  CLOSED("Ditutup"),
  ARCHIVED("Diarsipkan"),
}

enum class QuestionType(val label: String) {
  LIKERT_5("Skala Likert 1–5"),
  RATING_5("Rating Bintang 1–5"),
  NUMERIC_10("Skala 0–10"),
  NPS_0_10("eNPS 0–10"),
  YES_NO("Ya / Tidak"),
  SINGLE_CHOICE("Pilihan Tunggal"),
  MULTI_CHOICE("Pilihan Ganda"),
  OPEN_TEXT("Teks Terbuka"),
}

enum class PulseFrequency(val label: String) {
  NONE("Sekali Jalan"),
  WEEKLY("Mingguan"),
  BIWEEKLY("Dua Mingguan"),
  MONTHLY("Bulanan"),
  QUARTERLY("Triwulan"),
  CUSTOM("Kustom"),
}

enum class FeedbackCategory(val label: String) {
  GENERAL("Umum"),
  SUGGESTION("Saran Perbaikan"),
  CULTURE("Budaya Kerja"),
  WORKPLACE("Fasilitas & Lingkungan"),
  LEADERSHIP("Kepemimpinan"),
  BENEFIT("Kesejahteraan"),
  PROCESS("Proses Kerja"),
}

enum class FeedbackStatus(val label: String) {
  SUBMITTED("Dikirim"),
  IN_REVIEW("Ditinjau"),
  ACTION_PLANNED("Rencana Aksi"),
  RESOLVED("Selesai"),
  DECLINED("Ditolak"),
}

enum class RecognitionSource(val label: String) {
  PEER("Rekan Kerja"),
  MANAGER("Atasan"),
  HR("HR"),
}

enum class RecognitionVisibility(val label: String) {
  PUBLIC("Publik"),
  TEAM("Tim"),
  PRIVATE("Pribadi"),
}

enum class EngagementRiskStatus(val label: String) {
  OPEN("Terbuka"),
  ACKNOWLEDGED("Diakui"),
  FALSE_POSITIVE("False Positive"),
  RESOLVED("Ditangani"),
}

data class EngagementOptionItem(
  val id: String = "",
  val name: String = "",
)

data class EngagementTenantSettings(
  val minAggregationThreshold: Int = 5,
  val allowConfidentialFeedback: Boolean = true,
  val allowAnonymousFeedback: Boolean = true,
  val allowPeerRecognition: Boolean = true,
  val allowManagerRecognition: Boolean = true,
  val allowHrRecognition: Boolean = true,
  val allowPulseQuestionRotation: Boolean = true,
  val engagementRiskThreshold: Double = 55.0,
  val enpsRiskThreshold: Int = -10,
  val participationRiskThreshold: Double = 50.0,
  val noAutoDisciplinaryAction: Boolean = true,
)

data class EngagementPermissions(
  val canViewTeam: Boolean = false,
  val canManageSurveys: Boolean = false,
  val canManageFeedback: Boolean = false,
  val canManageRecognition: Boolean = false,
  val canViewAnalytics: Boolean = false,
  val canManageRisks: Boolean = false,
)

data class EngagementDimension(
  val id: String,
  val code: String,
  val name: String,
  val description: String = "",
  val weight: Double = 10.0,
  val displayOrder: Int = 0,
)

data class SurveyQuestionOption(
  val id: String,
  val label: String,
  val numericValue: Double? = null,
)

data class SurveyQuestion(
  val id: String,
  val questionText: String,
  val questionType: QuestionType = QuestionType.LIKERT_5,
  val isRequired: Boolean = true,
  val dimensionId: String? = null,
  val displayOrder: Int = 0,
  val options: List<SurveyQuestionOption> = emptyList(),
)

data class EngagementSurvey(
  val id: String,
  val surveyCode: String,
  val title: String,
  val description: String = "",
  val surveyType: SurveyType = SurveyType.ENGAGEMENT,
  val privacyMode: SurveyPrivacyMode = SurveyPrivacyMode.ANONYMOUS,
  val status: SurveyLifecycleStatus = SurveyLifecycleStatus.DRAFT,
  val pulseFrequency: PulseFrequency = PulseFrequency.NONE,
  val rotationEnabled: Boolean = false,
  val cycleKey: String = "BASE",
  val startAt: String? = null,
  val endAt: String? = null,
  val hasParticipated: Boolean = false,
  val participantCount: Int = 0,
  val questions: List<SurveyQuestion> = emptyList(),
)

data class SurveyAnswerDraft(
  val questionId: String,
  val answerNumeric: Double? = null,
  val answerText: String? = null,
  val answerBoolean: Boolean? = null,
  val selectedOptionIds: List<String> = emptyList(),
)

data class EmployeeFeedbackItem(
  val id: String,
  val category: FeedbackCategory = FeedbackCategory.GENERAL,
  val privacyMode: SurveyPrivacyMode = SurveyPrivacyMode.CONFIDENTIAL,
  val title: String,
  val content: String,
  val status: FeedbackStatus = FeedbackStatus.SUBMITTED,
  val resolutionNote: String = "",
  val internalHrNotes: String = "",
  val employeeName: String = "Anonim",
  val createdAt: String = "",
)

data class RecognitionCategory(
  val id: String,
  val code: String,
  val name: String,
)

data class EmployeeRecognitionItem(
  val id: String,
  val categoryCode: String,
  val sourceType: RecognitionSource = RecognitionSource.PEER,
  val visibility: RecognitionVisibility = RecognitionVisibility.PUBLIC,
  val message: String,
  val giverName: String,
  val recipientName: String,
  val giverEmployeeId: String,
  val recipientEmployeeId: String,
  val createdAt: String = "",
)

data class EngagementRiskIndicator(
  val id: String,
  val riskType: String,
  val severity: String,
  val metricValue: Double,
  val thresholdValue: Double,
  val explanation: String,
  val status: EngagementRiskStatus = EngagementRiskStatus.OPEN,
  val reviewNote: String = "",
  val autoActionBlocked: Boolean = true,
  val createdAt: String = "",
)

data class EngagementAnalyticsSummary(
  val dataKind: String = "ACTUAL_LIVE",
  val respondentCount: Int = 0,
  val activeEmployeeCount: Int = 0,
  val participationRatePct: Double = 0.0,
  val minAggregationThreshold: Int = 5,
  val suppressed: Boolean = false,
  val engagementScore: Double? = null,
  val satisfactionAvg: Double? = null,
  val enpsScore: Int? = null,
  val enpsRespondentCount: Int = 0,
  val promoterPct: Double? = null,
  val passivePct: Double? = null,
  val detractorPct: Double? = null,
  val privacyNotice: String = "",
)

data class EngagementAnalyticsFilter(
  val departmentId: String? = null,
  val divisionId: String? = null,
  val branchId: String? = null,
  val periodLabel: String? = null,
) {
  val hasActiveFilter: Boolean
    get() = !departmentId.isNullOrBlank() ||
      !divisionId.isNullOrBlank() ||
      !branchId.isNullOrBlank() ||
      !periodLabel.isNullOrBlank()
}

data class EngagementHubSnapshot(
  val syncedAt: String = "",
  val settings: EngagementTenantSettings = EngagementTenantSettings(),
  val permissions: EngagementPermissions = EngagementPermissions(),
  val surveys: List<EngagementSurvey> = emptyList(),
  val feedbackItems: List<EmployeeFeedbackItem> = emptyList(),
  val recognitions: List<EmployeeRecognitionItem> = emptyList(),
  val recognitionCategories: List<RecognitionCategory> = emptyList(),
  val dimensions: List<EngagementDimension> = emptyList(),
  val riskIndicators: List<EngagementRiskIndicator> = emptyList(),
  val departments: List<EngagementOptionItem> = emptyList(),
  val divisions: List<EngagementOptionItem> = emptyList(),
  val branches: List<EngagementOptionItem> = emptyList(),
  val employees: List<EngagementOptionItem> = emptyList(),
  val analytics: EngagementAnalyticsSummary = EngagementAnalyticsSummary(),
)

sealed interface EngagementSyncState {
  data object Idle : EngagementSyncState
  data object Loading : EngagementSyncState
  data class Success(val syncedAt: String) : EngagementSyncState
  data class Error(val message: String, val isBlocked: Boolean = false) : EngagementSyncState
}

object EngagementRoleGuard {
  fun canOpenHub(actorRole: NexRole): Boolean = actorRole != NexRole.PLATFORM_SUPER_ADMIN

  fun effectivePermissions(role: NexRole, server: EngagementPermissions): EngagementPermissions {
    if (role == NexRole.PLATFORM_SUPER_ADMIN) {
      return EngagementPermissions()
    }
    val isHrAdmin = role in setOf(
      NexRole.HR_ADMIN,
      NexRole.HR_MANAGER,
      NexRole.TENANT_OWNER,
      NexRole.TENANT_ADMIN,
    )
    val isLead = isHrAdmin || role in setOf(
      NexRole.DEPARTMENT_MANAGER,
      NexRole.BRANCH_MANAGER,
      NexRole.SUPERVISOR,
    )
    return EngagementPermissions(
      canViewTeam = server.canViewTeam || isLead,
      canManageSurveys = server.canManageSurveys || isHrAdmin,
      canManageFeedback = server.canManageFeedback || isHrAdmin,
      canManageRecognition = server.canManageRecognition || isHrAdmin,
      canViewAnalytics = server.canViewAnalytics || isLead,
      canManageRisks = server.canManageRisks || isHrAdmin,
    )
  }

  fun redactSnapshot(
    role: NexRole,
    snapshot: EngagementHubSnapshot,
  ): EngagementHubSnapshot {
    val perms = effectivePermissions(role, snapshot.permissions)
    val safeFeedback = if (perms.canManageFeedback) {
      snapshot.feedbackItems
    } else {
      snapshot.feedbackItems.map { it.copy(internalHrNotes = "") }
    }
    val safeRisks = if (perms.canManageRisks) snapshot.riskIndicators else emptyList()
    val safeAnalytics = if (perms.canViewAnalytics) {
      snapshot.analytics
    } else {
      EngagementAnalyticsSummary(
        minAggregationThreshold = snapshot.settings.minAggregationThreshold,
        suppressed = true,
        privacyNotice = "Akses analitik kelompok hanya tersedia bagi pimpinan atau HR berwenang.",
      )
    }
    return snapshot.copy(
      permissions = perms,
      feedbackItems = safeFeedback,
      riskIndicators = safeRisks,
      analytics = safeAnalytics,
    )
  }
}
