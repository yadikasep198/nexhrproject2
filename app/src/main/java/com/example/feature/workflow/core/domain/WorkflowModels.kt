package com.example.feature.workflow.core.domain

import com.example.core.model.NexRole

enum class WorkflowModule(val label: String) {
  LEAVE("Cuti & Izin"),
  ATTENDANCE("Absensi"),
  OVERTIME("Lembur"),
  SHIFT("Shift"),
  REIMBURSEMENT("Reimbursement"),
  EMPLOYEE_DATA("Data Karyawan"),
  CONTRACT("Kontrak"),
  RECRUITMENT("Rekrutmen"),
  WORKFORCE("Workforce"),
  PAYROLL("Payroll"),
  FINANCE("Keuangan"),
  POLICY("Kebijakan"),
  TENANT_GOVERNANCE("Tata Kelola Tenant"),
}

enum class WorkflowVersionStatus(val label: String) {
  DRAFT("Draf"),
  PUBLISHED("Terbit (Immutabel)"),
  ARCHIVED("Diarsipkan"),
}

enum class WorkflowInstanceStatus(val label: String) {
  PENDING("Menunggu Persetujuan"),
  REVISION_REQUESTED("Perlu Revisi"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  CANCELLED("Dibatalkan"),
  WITHDRAWN("Ditarik Kembali"),
}

enum class WorkflowTaskStatus(val label: String) {
  PENDING("Menunggu"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
  REVISION_REQUESTED("Perlu Revisi"),
  CANCELLED("Dibatalkan"),
  ESCALATED("Dieskalasi"),
  SKIPPED("Dilewati (Kondisional)"),
}

enum class ApprovalMode(val label: String) {
  SEQUENTIAL("Berurutan"),
  PARALLEL("Paralel"),
}

enum class ParallelCompletionRule(val label: String) {
  ALL_MUST_APPROVE("Semua Wajib Setuju"),
  ANY_ONE_APPROVES("Salah Satu Cukup"),
  MIN_COUNT("Jumlah Minimum"),
}

enum class DynamicApproverSource(val label: String) {
  DIRECT_SUPERVISOR("Atasan Langsung"),
  DEPARTMENT_MANAGER("Manajer Departemen"),
  HR_ROLE("Peran HR"),
  PAYROLL_ROLE("Peran Payroll/Finance"),
  TENANT_ADMIN("Admin / Owner Tenant"),
  EXPLICIT_USER("Pengguna Tertentu"),
  ORG_RELATIONSHIP("Relasi Organisasi"),
}

enum class ConditionField(val key: String, val label: String) {
  LEAVE_DURATION_DAYS("leave_duration_days", "Durasi Cuti (hari)"),
  OVERTIME_HOURS("overtime_hours", "Jam Lembur"),
  AMOUNT_IDR("amount_idr", "Nominal (Rp)"),
  DEPARTMENT_ID("department_id", "Departemen"),
  BRANCH_ID("branch_id", "Cabang"),
  EMPLOYEE_CATEGORY("employee_category", "Kategori Karyawan"),
  REQUEST_TYPE("request_type", "Tipe Pengajuan"),
}

enum class ConditionOperator(val symbol: String) {
  EQ("=="),
  NEQ("!="),
  GT(">"),
  GTE(">="),
  LT("<"),
  LTE("<="),
  IN("IN"),
}

enum class WorkflowActionType(val label: String) {
  APPROVE("Setujui"),
  REJECT("Tolak"),
  REQUEST_REVISION("Minta Revisi"),
  RESUBMIT("Ajukan Ulang"),
  CANCEL("Batalkan"),
  WITHDRAW("Tarik Kembali"),
  REASSIGN("Alihkan"),
  DELEGATE("Delegasikan"),
}

enum class SlaCalendarMode(val label: String) {
  CALENDAR_HOURS("Jam Kalender"),
  WORKING_HOURS("Jam Kerja Tenant"),
}

enum class EscalationPolicyAction(val label: String) {
  REMIND_AND_ESCALATE("Pengingat & Eskalasi"),
  REMIND_ONLY("Pengingat Saja"),
}

enum class WorkflowNodeType {
  START,
  APPROVAL,
  CONDITION,
  END_APPROVED,
  END_REJECTED,
}

data class WorkflowCondition(
  val id: String,
  val field: ConditionField,
  val operator: ConditionOperator,
  val expectedValue: String,
)

data class WorkflowApproverRule(
  val id: String,
  val source: DynamicApproverSource,
  val roleCode: NexRole? = null,
  val explicitUserId: String? = null,
  val explicitUserName: String? = null,
)

data class WorkflowSlaPolicy(
  val targetDurationHours: Int,
  val calendarMode: SlaCalendarMode = SlaCalendarMode.WORKING_HOURS,
  val workScheduleCode: String = "MON_FRI_08_17",
  val holidayCalendarCode: String = "ID_NATIONAL_2026",
  val reminderBeforeHours: Int = 4,
  val escalationThresholdHours: Int = 24,
  val escalateToRole: NexRole = NexRole.DEPARTMENT_MANAGER,
  val timeoutAction: EscalationPolicyAction = EscalationPolicyAction.REMIND_AND_ESCALATE,
  val autoApproveOrRejectAllowed: Boolean = false,
)

data class WorkflowNode(
  val id: String,
  val label: String,
  val type: WorkflowNodeType,
  val approvalMode: ApprovalMode = ApprovalMode.SEQUENTIAL,
  val parallelRule: ParallelCompletionRule = ParallelCompletionRule.ALL_MUST_APPROVE,
  val parallelMinCount: Int = 1,
  val approverRules: List<WorkflowApproverRule> = emptyList(),
  val slaPolicy: WorkflowSlaPolicy? = null,
  val allowDelegation: Boolean = true,
  val requireMakerChecker: Boolean = false,
  val rejectStopsWorkflow: Boolean = true,
)

data class WorkflowTransition(
  val id: String,
  val fromNodeId: String,
  val toNodeId: String,
  val condition: WorkflowCondition? = null,
  val isFallbackBranch: Boolean = false,
)

data class WorkflowVersion(
  val id: String,
  val definitionId: String,
  val tenantId: String,
  val versionNumber: Int,
  val status: WorkflowVersionStatus,
  val effectiveFromIso: String,
  val nodes: List<WorkflowNode>,
  val transitions: List<WorkflowTransition>,
  val publishedAtIso: String? = null,
  val publishedBy: String? = null,
  val changeSummary: String = "",
)

data class WorkflowDefinition(
  val id: String,
  val tenantId: String,
  val code: String,
  val name: String,
  val description: String,
  val module: WorkflowModule,
  val triggerEvent: String,
  val category: String,
  val applicablePopulation: String = "Seluruh Karyawan",
  val branchScope: String = "Semua Cabang",
  val departmentScope: String = "Semua Departemen",
  val isActive: Boolean = true,
  val versions: List<WorkflowVersion> = emptyList(),
) {
  val latestPublishedVersion: WorkflowVersion?
    get() = versions.filter { it.status == WorkflowVersionStatus.PUBLISHED }.maxByOrNull { it.versionNumber }
}

data class WorkflowAssignment(
  val id: String,
  val taskId: String,
  val originalApproverId: String,
  val originalApproverName: String,
  val effectiveApproverId: String,
  val effectiveApproverName: String,
  val approverRole: NexRole,
  val delegatedFromId: String? = null,
  val delegationId: String? = null,
  val status: WorkflowTaskStatus = WorkflowTaskStatus.PENDING,
  val decidedAtIso: String? = null,
  val decisionComment: String? = null,
)

data class WorkflowTask(
  val id: String,
  val instanceId: String,
  val nodeId: String,
  val nodeLabel: String,
  val stepOrder: Int,
  val approvalMode: ApprovalMode,
  val parallelRule: ParallelCompletionRule,
  val parallelMinCount: Int,
  val status: WorkflowTaskStatus,
  val assignments: List<WorkflowAssignment>,
  val dueAtEpochHours: Long,
  val slaHours: Int,
  val isOverdue: Boolean = false,
  val reminderSent: Boolean = false,
  val escalationCount: Int = 0,
  val requireMakerChecker: Boolean = false,
)

data class WorkflowEvent(
  val id: String,
  val tenantId: String,
  val instanceId: String,
  val timestampIso: String,
  val actorId: String,
  val actorName: String,
  val actorRole: NexRole,
  val action: String,
  val nodeLabel: String?,
  val comment: String?,
  val delegatedFromName: String? = null,
  val isConfidentialRedacted: Boolean = false,
)

data class WorkflowInstance(
  val id: String,
  val tenantId: String,
  val definitionId: String,
  val definitionCode: String,
  val versionId: String,
  val versionNumber: Int,
  val module: WorkflowModule,
  val businessTransactionId: String,
  val businessSummary: String,
  val requesterEmployeeId: String,
  val requesterName: String,
  val departmentId: String,
  val departmentName: String,
  val branchId: String,
  val branchName: String,
  val status: WorkflowInstanceStatus,
  val currentNodeId: String?,
  val isHighImpactSensitive: Boolean = false,
  val attributes: Map<String, String> = emptyMap(),
  val tasks: List<WorkflowTask> = emptyList(),
  val events: List<WorkflowEvent> = emptyList(),
  val createdAtIso: String,
  val updatedAtIso: String,
  val revisionNumber: Int = 1,
  val isFromCachedOffline: Boolean = false,
)

data class WorkflowDelegation(
  val id: String,
  val tenantId: String,
  val delegatorId: String,
  val delegatorName: String,
  val delegatorRole: NexRole,
  val delegateId: String,
  val delegateName: String,
  val delegateRole: NexRole,
  val startDateIso: String,
  val endDateIso: String,
  val applicableModules: Set<WorkflowModule>,
  val scopeLabel: String,
  val reason: String,
  val isActive: Boolean = true,
  val revokedAtIso: String? = null,
  val revokedReason: String? = null,
)

data class WorkflowEscalationEvent(
  val id: String,
  val tenantId: String,
  val instanceId: String,
  val taskId: String,
  val triggeredAtIso: String,
  val escalatedToRole: NexRole,
  val reason: String,
  val reminderOnly: Boolean,
)

data class WorkflowTemplate(
  val id: String,
  val code: String,
  val name: String,
  val module: WorkflowModule,
  val category: String,
  val description: String,
  val recommendedMode: ApprovalMode,
  val defaultStepsSummary: String,
  val defaultSlaHours: Int,
)

data class WorkflowMonitoringSummary(
  val totalInstances: Int,
  val pendingCount: Int,
  val revisionCount: Int,
  val approvedCount: Int,
  val rejectedCount: Int,
  val cancelledCount: Int,
  val overdueTasksCount: Int,
  val escalatedTasksCount: Int,
  val avgCompletionHours: Double?,
  val slaAchievementPercent: Double?,
  val volumeByModule: Map<WorkflowModule, Int>,
  val bottleneckByNodeLabel: Map<String, Int>,
  val workloadByApprover: Map<String, Int>,
)

data class WorkflowValidationError(
  val code: String,
  val message: String,
)

data class WorkflowActorDirectoryEntry(
  val employeeId: String,
  val name: String,
  val role: NexRole,
  val departmentId: String,
  val isActive: Boolean = true,
  val supervisorId: String? = null,
)
