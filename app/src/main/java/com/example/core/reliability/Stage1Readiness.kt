package com.example.core.reliability

import com.example.core.network.SupabaseConfig

/**
 * Stage 1 — Internal Readiness & Launch Gate Evaluator.
 * Pure Kotlin & API-24 safe. Explicitly distinguishes local preview builds
 * from live commercial readiness without fabricating infrastructure status.
 */

enum class Stage1GateStatus {
  READY,
  READY_WITH_CONDITIONS,
  BLOCKED,
  NOT_READY,
}

data class Stage1ClientReadinessReport(
  val overallStatus: Stage1GateStatus,
  val environmentValid: Boolean,
  val supabaseKeySafe: Boolean,
  val liveNetworkWired: Boolean,
  val livePersistenceWired: Boolean,
  val releaseMinifyEnabled: Boolean,
  val blockingReasons: List<String>,
)

object Stage1ReadinessChecker {
  fun evaluateClientLaunchGate(
    environment: AppEnvironment,
    supabaseConfig: SupabaseConfig,
    isDebugBuild: Boolean,
    isPreviewModeActive: Boolean,
    isLiveHttpLayerWired: Boolean,
    isRoomOfflineSyncWired: Boolean,
    isReleaseMinifyEnabled: Boolean,
    knownProductionProjectHost: String? = null,
  ): Stage1ClientReadinessReport {
    val envCheck =
      EnvironmentGuard.validate(
        environment = environment,
        supabaseConfig = supabaseConfig,
        isDebugBuild = isDebugBuild,
        isPreviewModeActive = isPreviewModeActive,
        knownProductionProjectHost = knownProductionProjectHost,
      )
    val blockers = mutableListOf<String>()
    blockers += envCheck.violations

    if (!isLiveHttpLayerWired) {
      blockers += "Klien HTTP/Auth live (OkHttp/Retrofit + Supabase) belum dihubungkan."
    }
    if (!isRoomOfflineSyncWired) {
      blockers += "Antrean sinkronisasi offline persisten (Room + WorkManager) belum aktif."
    }
    if (!isReleaseMinifyEnabled && (environment == AppEnvironment.STAGING || environment == AppEnvironment.PRODUCTION)) {
      blockers += "R8 shrinking/obfuscation (isMinifyEnabled = true) belum aktif untuk build rilis."
    }

    val status =
      when {
        !supabaseConfig.isSafePublishableKey && supabaseConfig.publishableAnonKey.isNotBlank() ->
          Stage1GateStatus.NOT_READY
        !envCheck.isValid || !isLiveHttpLayerWired || !isRoomOfflineSyncWired ->
          Stage1GateStatus.BLOCKED
        !isReleaseMinifyEnabled ->
          Stage1GateStatus.READY_WITH_CONDITIONS
        else ->
          Stage1GateStatus.READY
      }

    return Stage1ClientReadinessReport(
      overallStatus = status,
      environmentValid = envCheck.isValid,
      supabaseKeySafe = supabaseConfig.isSafePublishableKey,
      liveNetworkWired = isLiveHttpLayerWired,
      livePersistenceWired = isRoomOfflineSyncWired,
      releaseMinifyEnabled = isReleaseMinifyEnabled,
      blockingReasons = blockers.distinct(),
    )
  }
}

enum class RehearsalScenario {
  TENANT_DATA_EXPOSURE_SEV1,
  FAILED_DB_MIGRATION_SEV2,
  PAYROLL_CALCULATION_HOLD_SEV2,
  PAYMENT_WEBHOOK_FAILURE_SEV2,
}

data class IncidentRehearsalChecklist(
  val scenario: RehearsalScenario,
  val severity: IncidentSeverity,
  val runbookCode: String,
  val containmentVerified: Boolean,
  val escalationChannelAssigned: Boolean,
  val evidencePreserved: Boolean,
  val nonDestructiveRollbackEnforced: Boolean,
  val logger: StructuredRedactedLogger? = null,
)

data class IncidentRehearsalOutcome(
  val scenario: RehearsalScenario,
  val passed: Boolean,
  val missingControls: List<String>,
)

object Stage1IncidentRehearsalRunner {
  fun evaluateDrill(checklist: IncidentRehearsalChecklist): IncidentRehearsalOutcome {
    val missing = mutableListOf<String>()
    if (!checklist.containmentVerified) {
      missing += "Langkah containment belum terverifikasi (${checklist.runbookCode})."
    }
    if (!checklist.escalationChannelAssigned) {
      missing += "Pemilik/jalur eskalasi ${checklist.severity.code} belum ditetapkan."
    }
    if (!checklist.evidencePreserved) {
      missing += "Preservasi bukti audit & log teredaksi belum dilakukan."
    }
    if (!checklist.nonDestructiveRollbackEnforced) {
      missing += "Aturan rollback non-destruktif (snapshot/forward-fix) belum ditegakkan."
    }

    checklist.logger?.log(
      severity = if (missing.isEmpty()) LogSeverity.INFO else LogSeverity.WARN,
      component = "Stage1Rehearsal",
      event = "DRILL_${checklist.scenario.name}",
      message = "Rehearsal ${checklist.runbookCode} (${checklist.severity.code}) completed passed=${missing.isEmpty()}",
      metadata = mapOf("runbook" to checklist.runbookCode, "missing_count" to missing.size.toString()),
    )

    return IncidentRehearsalOutcome(
      scenario = checklist.scenario,
      passed = missing.isEmpty(),
      missingControls = missing,
    )
  }
}
