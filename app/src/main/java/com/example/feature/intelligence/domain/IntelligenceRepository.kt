package com.example.feature.intelligence.domain

import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.intelligence.ForecastMethod
import com.example.feature.intelligence.ForecastMetricCode
import com.example.feature.intelligence.InsightActionStatus
import com.example.feature.intelligence.IntelligenceDashboardSnapshot
import com.example.feature.intelligence.IntelligenceExportArtifact
import com.example.feature.intelligence.IntelligenceFilter
import com.example.feature.intelligence.IntelligenceSettings
import com.example.feature.intelligence.IntelligenceSyncState
import kotlinx.coroutines.flow.StateFlow

interface IntelligenceRepository {
  val snapshot: StateFlow<IntelligenceDashboardSnapshot>
  val syncState: StateFlow<IntelligenceSyncState>
  val realtimeState: StateFlow<RealtimeConnectionState>
  val lastSyncedAtEpochMs: StateFlow<Long?>
  val isStale: StateFlow<Boolean>

  fun attachSuspendTokenProvider(provider: (suspend () -> String?)?)
  fun updateRealtimeState(state: RealtimeConnectionState)
  fun clearForTenantSwitch(newTenantId: String)

  suspend fun refresh(
    actor: AttendanceActorContext,
    filter: IntelligenceFilter = IntelligenceFilter(),
    bearerJwt: String? = null,
    forceRefresh: Boolean = false,
  ): Result<IntelligenceDashboardSnapshot>

  suspend fun onRealtimeEvent(
    actor: AttendanceActorContext,
    table: String,
    eventKey: String,
    bearerJwt: String? = null,
  )

  suspend fun refreshMonthlySnapshots(
    actor: AttendanceActorContext,
    monthsBack: Int = 6,
    bearerJwt: String? = null,
  ): Result<Int>

  suspend fun runForecast(
    actor: AttendanceActorContext,
    metricCode: ForecastMetricCode,
    horizonMonths: Int,
    method: ForecastMethod,
    departmentId: String?,
    assumptionNote: String,
    bearerJwt: String? = null,
  ): Result<Boolean>

  suspend fun saveScenario(
    actor: AttendanceActorContext,
    scenarioName: String,
    planningPeriod: String,
    departmentId: String?,
    additionalHires: Int,
    attritionDeltaPct: Double,
    overtimeReductionPct: Double,
    salaryChangePct: Double,
    note: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun evaluateRisks(
    actor: AttendanceActorContext,
    bearerJwt: String? = null,
  ): Result<Int>

  suspend fun updateInsightAction(
    actor: AttendanceActorContext,
    insightId: String,
    actionStatus: InsightActionStatus,
    assignedEmployeeId: String?,
    actionPlan: String,
    dueDate: String?,
    followUpNote: String,
    resolutionNote: String,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun upsertSettings(
    actor: AttendanceActorContext,
    settings: IntelligenceSettings,
    bearerJwt: String? = null,
  ): Result<Unit>

  suspend fun recordExport(
    actor: AttendanceActorContext,
    artifact: IntelligenceExportArtifact,
    bearerJwt: String? = null,
  ): Result<Unit>
}
