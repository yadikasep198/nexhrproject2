package com.example.feature.workflow.core.domain

data class WorkflowHubBundle(
  val instances: List<WorkflowInstance>,
  val definitions: List<WorkflowDefinition>,
  val templates: List<WorkflowTemplate>,
  val delegations: List<WorkflowDelegation>,
  val escalations: List<WorkflowEscalationEvent>,
  val monitoring: WorkflowMonitoringSummary?,
  val actorDirectory: List<WorkflowActorDirectoryEntry>,
)

interface WorkflowRepository {
  suspend fun loadHub(
    context: WorkflowContext,
    moduleFilter: WorkflowModule? = null,
    statusFilter: WorkflowInstanceStatus? = null,
  ): Result<WorkflowHubBundle>

  suspend fun startInstance(
    context: WorkflowContext,
    definitionCode: String,
    businessTransactionId: String,
    businessSummary: String,
    attributes: Map<String, String>,
    idempotencyKey: String,
    isHighImpactSensitive: Boolean = false,
  ): Result<WorkflowInstance>

  suspend fun performAction(
    context: WorkflowContext,
    instanceId: String,
    action: WorkflowActionType,
    comment: String,
    idempotencyKey: String,
    expectedRevision: Int,
    reassignToEmployeeId: String? = null,
  ): Result<WorkflowInstance>

  suspend fun createDraftVersion(
    context: WorkflowContext,
    definitionId: String,
    effectiveFromIso: String,
    changeSummary: String,
    removeApproverForValidationTest: Boolean = false,
  ): Result<WorkflowVersion>

  suspend fun publishVersion(
    context: WorkflowContext,
    definitionId: String,
    versionId: String,
  ): Result<WorkflowVersion>

  suspend fun createDelegation(
    context: WorkflowContext,
    delegateId: String,
    startDateIso: String,
    endDateIso: String,
    applicableModules: Set<WorkflowModule>,
    reason: String,
  ): Result<WorkflowDelegation>

  suspend fun revokeDelegation(
    context: WorkflowContext,
    delegationId: String,
    reason: String,
  ): Result<WorkflowDelegation>

  suspend fun runSlaEscalationCheck(
    context: WorkflowContext,
    simulatedElapsedHours: Long,
  ): Result<List<WorkflowEscalationEvent>>
}
