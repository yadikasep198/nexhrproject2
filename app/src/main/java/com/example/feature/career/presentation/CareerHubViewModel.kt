package com.example.feature.career.presentation

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerRequirementType
import com.example.feature.career.CareerSyncState
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.MobilityType
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory
import com.example.feature.career.domain.CareerAnalyticsConsistencyReport
import com.example.feature.career.domain.CareerRepository
import com.example.feature.career.domain.CareerUseCasesBundle
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class CareerHubUiState(
  val snapshot: CareerHubSnapshot = CareerHubSnapshot(),
  val syncState: CareerSyncState = CareerSyncState.Idle,
  val realtimeState: RealtimeConnectionState = RealtimeConnectionState.DISCONNECTED,
  val lastSyncedAtEpochMs: Long? = null,
  val isStale: Boolean = false,
  val activeFilter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  val consistencyReport: CareerAnalyticsConsistencyReport = CareerAnalyticsConsistencyReport(isConsistent = true),
)

sealed interface CareerUiEvent {
  data class Feedback(val message: String, val isError: Boolean = false) : CareerUiEvent
}

class CareerHubViewModel(
  private val useCases: CareerUseCasesBundle,
) : ViewModel() {

  private val repository: CareerRepository get() = useCases.repository

  private val _activeFilter = MutableStateFlow(CareerAnalyticsFilter())
  private val _uiState = MutableStateFlow(CareerHubUiState())
  val uiState: StateFlow<CareerHubUiState> = _uiState.asStateFlow()

  private val _events = MutableSharedFlow<CareerUiEvent>(extraBufferCapacity = 16)
  val events: SharedFlow<CareerUiEvent> = _events.asSharedFlow()

  @Volatile private var boundTenantId: String? = null

  init {
    viewModelScope.launch {
      combine(
        repository.snapshot,
        repository.syncState,
        repository.realtimeState,
        repository.lastSyncedAtEpochMs,
        repository.isStale,
      ) { snap, sync, rt, syncedAt, stale ->
        CareerHubUiState(
          snapshot = snap,
          syncState = sync,
          realtimeState = rt,
          lastSyncedAtEpochMs = syncedAt,
          isStale = stale,
          activeFilter = _activeFilter.value,
          consistencyReport = useCases.verifyConsistency(snap),
        )
      }.combine(_activeFilter) { base, filter ->
        base.copy(activeFilter = filter)
      }.collect { next ->
        _uiState.value = next
      }
    }
  }

  fun initialize(actor: AttendanceActorContext, tokenProvider: (suspend () -> String?)?) {
    if (boundTenantId != null && boundTenantId != actor.tenantId) {
      _activeFilter.value = CareerAnalyticsFilter()
      repository.clearForTenantSwitch(actor.tenantId)
    }
    boundTenantId = actor.tenantId
    repository.attachSuspendTokenProvider(tokenProvider)
    refresh(actor)
  }

  fun refresh(actor: AttendanceActorContext) {
    val currentFilter = _activeFilter.value
    viewModelScope.launch {
      useCases.loadHub(actor, currentFilter).onFailure { err ->
        _events.tryEmit(CareerUiEvent.Feedback(err.message ?: "Gagal memuat data Karier & Suksesi.", isError = true))
      }
    }
  }

  fun applyFilter(actor: AttendanceActorContext, filter: CareerAnalyticsFilter) {
    _activeFilter.value = filter
    viewModelScope.launch {
      useCases.loadHub(actor, filter).onFailure { err ->
        _events.tryEmit(CareerUiEvent.Feedback(err.message ?: "Gagal menerapkan filter analitik.", isError = true))
      }
    }
  }

  fun clearFilters(actor: AttendanceActorContext) {
    applyFilter(actor, CareerAnalyticsFilter())
  }

  fun onRealtimeEvent(table: String, eventKey: String, actor: AttendanceActorContext) {
    viewModelScope.launch {
      useCases.realtime(table, eventKey, actor, _activeFilter.value)
    }
  }

  fun saveSettings(actor: AttendanceActorContext, settings: CareerTenantSettings) {
    runMutation("Kebijakan karier & suksesi diperbarui.") {
      useCases.pathAndProgression.saveSettings(actor, settings)
    }
  }

  fun managePath(
    actor: AttendanceActorContext,
    op: String,
    pathId: String?,
    title: String,
    category: CareerPathCategory,
    desc: String,
    stage: String,
    req: String,
    reqType: CareerRequirementType,
    tenure: Int,
    srcPosId: String?,
    dstPosId: String?,
    summary: String,
  ) {
    runMutation("Jalur karier ($op) diperbarui.") {
      useCases.pathAndProgression.managePath(
        actor, op, pathId, title, category, desc, stage, req, reqType, tenure, srcPosId, dstPosId, summary,
      )
    }
  }

  fun manageProgression(
    actor: AttendanceActorContext,
    op: String,
    progId: String?,
    empId: String?,
    pathId: String?,
    posId: String?,
    goal: String,
    milestone: String,
    pct: Double,
    rating: Double,
    reason: String,
  ) {
    runMutation("Progres karier ($op) diperbarui.") {
      useCases.pathAndProgression.manageProgression(
        actor, op, progId, empId, pathId, posId, goal, milestone, pct, rating, reason,
      )
    }
  }

  fun evaluateReadiness(
    actor: AttendanceActorContext,
    op: String,
    assessmentId: String?,
    empId: String?,
    posId: String?,
    expScore: Double,
    managerNote: String,
    hrNote: String,
  ) {
    runMutation("Asesmen kesiapan promosi diperbarui.") {
      useCases.evaluateReadiness(actor, op, assessmentId, empId, posId, expScore, managerNote, hrNote)
    }
  }

  fun manageMobility(
    actor: AttendanceActorContext,
    op: String,
    oppId: String?,
    appId: String?,
    title: String,
    type: MobilityType,
    posId: String?,
    minTenure: Int,
    coverNote: String,
    reason: String,
  ) {
    runMutation("Mobilitas internal ($op) disimpan.") {
      useCases.mobility.manageOpportunityOrApply(
        actor, op, oppId, appId, title, type, posId, minTenure, coverNote, reason,
      )
    }
  }

  fun saveMobilityPreferences(
    actor: AttendanceActorContext,
    preferredDepartmentId: String?,
    preferredDivisionId: String?,
    preferredBranchId: String?,
    preferredPositionId: String?,
    preferredTrack: CareerPathCategory,
    isOpenToMobility: Boolean,
    careerNotes: String,
  ) {
    runMutation("Minat karier internal tersimpan.") {
      useCases.mobility.savePreferences(
        actor, preferredDepartmentId, preferredDivisionId, preferredBranchId,
        preferredPositionId, preferredTrack, isOpenToMobility, careerNotes,
      )
    }
  }

  fun reviewMobilityApplication(
    actor: AttendanceActorContext,
    applicationId: String,
    operation: String,
    screeningScore: Double?,
    conflictVerifiedClear: Boolean,
    assessorNotes: String,
    effectiveDate: String? = null,
    reason: String = "",
  ) {
    runMutation("Evaluasi mobilitas ($operation) tersimpan.") {
      useCases.mobility.reviewApplication(
        actor, applicationId, operation, screeningScore, conflictVerifiedClear, assessorNotes, effectiveDate, reason,
      )
    }
  }

  fun manageTalentPool(
    actor: AttendanceActorContext,
    op: String,
    poolId: String?,
    memberId: String?,
    empId: String?,
    title: String,
    category: TalentPoolCategory,
    desc: String,
    score: Double,
    reason: String,
  ) {
    runMutation("Talent pool ($op) diperbarui.") {
      useCases.talentAndSuccession.manageTalentPool(
        actor, op, poolId, memberId, empId, title, category, desc, score, reason,
      )
    }
  }

  fun manageCriticalPosition(
    actor: AttendanceActorContext,
    op: String,
    cpId: String?,
    posId: String?,
    impact: Double,
    dep: Double,
    scarcity: Double,
    vacancy: Double,
    rationale: String,
  ) {
    runMutation("Posisi kritis ($op) diperbarui.") {
      useCases.talentAndSuccession.manageCriticalPosition(
        actor, op, cpId, posId, impact, dep, scarcity, vacancy, rationale,
      )
    }
  }

  fun manageSuccession(
    actor: AttendanceActorContext,
    op: String,
    planId: String?,
    posId: String?,
    candId: String?,
    candEmpId: String?,
    title: String,
    horizon: String,
    band: ReadinessBand,
    perf: Double,
    comp: Double,
    exp: Double,
    lead: Double,
    actionType: SuccessionActionType,
    actionTitle: String,
    reason: String,
  ) {
    runMutation("Rencana suksesi ($op) diperbarui.") {
      useCases.talentAndSuccession.manageSuccession(
        actor, op, planId, posId, candId, candEmpId, title, horizon, band,
        perf, comp, exp, lead, actionType, actionTitle, reason,
      )
    }
  }

  private fun runMutation(defaultSuccessMsg: String, block: suspend () -> Result<Unit>) {
    viewModelScope.launch {
      block()
        .onSuccess { _events.tryEmit(CareerUiEvent.Feedback(defaultSuccessMsg, isError = false)) }
        .onFailure { err ->
          val msg = err.message ?: "Terjadi kesalahan saat menyimpan perubahan."
          _uiState.update { it.copy(syncState = CareerSyncState.Error(msg)) }
          _events.tryEmit(CareerUiEvent.Feedback(msg, isError = true))
        }
    }
  }
}

class CareerHubViewModelFactory(
  private val repository: CareerRepository,
) : ViewModelProvider.Factory {
  @Suppress("UNCHECKED_CAST")
  override fun <T : ViewModel> create(modelClass: Class<T>): T {
    if (modelClass.isAssignableFrom(CareerHubViewModel::class.java)) {
      return CareerHubViewModel(CareerUseCasesBundle(repository)) as T
    }
    throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
  }
}
