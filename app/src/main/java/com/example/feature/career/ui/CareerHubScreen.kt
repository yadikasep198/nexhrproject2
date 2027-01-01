package com.example.feature.career.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.career.CareerAnalyticsFilter
import com.example.feature.career.CareerHubSnapshot
import com.example.feature.career.CareerPathCategory
import com.example.feature.career.CareerRequirementType
import com.example.feature.career.CareerRoleGuard
import com.example.feature.career.CareerSyncState
import com.example.feature.career.CareerTenantSettings
import com.example.feature.career.MobilityApplicationItem
import com.example.feature.career.MobilityType
import com.example.feature.career.NexCareerRepository
import com.example.feature.career.NexSharedCareerRepositoryRegistry
import com.example.feature.career.ReadinessBand
import com.example.feature.career.SuccessionActionType
import com.example.feature.career.TalentPoolCategory
import com.example.feature.career.domain.CareerAnalyticsConsistencyReport
import com.example.feature.career.domain.VerifyCareerAnalyticsConsistencyUseCase
import com.example.feature.career.presentation.CareerHubViewModel
import com.example.feature.career.presentation.CareerHubViewModelFactory
import com.example.feature.career.presentation.CareerUiEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CareerHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexCareerRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedCareerRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val factory = remember(repository) { CareerHubViewModelFactory(repository) }
  val viewModel: CareerHubViewModel = viewModel(key = "career_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var toastFeedback by remember { mutableStateOf<CareerUiEvent.Feedback?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    viewModel.initialize(actor, accessTokenProvider)
  }

  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      if (ev is CareerUiEvent.Feedback) toastFeedback = ev
    }
  }

  CareerHubScreen(
    actor = actor,
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    lastSyncedAtEpochMs = uiState.lastSyncedAtEpochMs,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    consistencyReport = uiState.consistencyReport,
    transientFeedback = toastFeedback?.message,
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onClearFilters = { viewModel.clearFilters(actor) },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onManagePath = { op, pId, title, cat, desc, stage, req, reqType, tenure, sPos, tPos, sum ->
      viewModel.managePath(actor, op, pId, title, cat, desc, stage, req, reqType, tenure, sPos, tPos, sum)
    },
    onManageProgression = { op, prId, empId, pathId, posId, goal, milestone, pct, rating, rsn ->
      viewModel.manageProgression(actor, op, prId, empId, pathId, posId, goal, milestone, pct, rating, rsn)
    },
    onEvaluateReadiness = { op, aId, empId, posId, expScore, mNote, hNote ->
      viewModel.evaluateReadiness(actor, op, aId, empId, posId, expScore, mNote, hNote)
    },
    onManageMobility = { op, oppId, appId, title, type, posId, tenure, note, rsn ->
      viewModel.manageMobility(actor, op, oppId, appId, title, type, posId, tenure, note, rsn)
    },
    onSaveMobilityPreferences = { dId, dvId, bId, pId, trk, open, notes ->
      viewModel.saveMobilityPreferences(actor, dId, dvId, bId, pId, trk, open, notes)
    },
    onReviewMobilityApplication = { appId, op, score, clear, notes, effDate ->
      viewModel.reviewMobilityApplication(actor, appId, op, score, clear, notes, effDate)
    },
    onManageTalentPool = { op, poolId, memId, empId, title, cat, desc, score, rsn ->
      viewModel.manageTalentPool(actor, op, poolId, memId, empId, title, cat, desc, score, rsn)
    },
    onManageCriticalPosition = { op, cpId, posId, imp, dep, scar, vac, rsn ->
      viewModel.manageCriticalPosition(actor, op, cpId, posId, imp, dep, scar, vac, rsn)
    },
    onManageSuccession = { op, planId, posId, candId, empId, title, hor, band, perf, comp, exp, lead, actT, actTitle, rsn ->
      viewModel.manageSuccession(actor, op, planId, posId, candId, empId, title, hor, band, perf, comp, exp, lead, actT, actTitle, rsn)
    },
    onBack = onBack,
  )
}

@Composable
fun CareerHubScreen(
  actor: AttendanceActorContext,
  snapshot: CareerHubSnapshot,
  syncState: CareerSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  activeFilter: CareerAnalyticsFilter = CareerAnalyticsFilter(),
  consistencyReport: CareerAnalyticsConsistencyReport = remember(snapshot) { VerifyCareerAnalyticsConsistencyUseCase()(snapshot) },
  transientFeedback: String? = null,
  onRefresh: () -> Unit,
  onApplyFilter: (CareerAnalyticsFilter) -> Unit = {},
  onClearFilters: () -> Unit = {},
  onSaveSettings: (CareerTenantSettings) -> Unit = {},
  onManagePath: (String, String?, String, CareerPathCategory, String, String, String, CareerRequirementType, Int, String?, String?, String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onManageProgression: (String, String?, String?, String?, String?, String, String, Double, Double, String) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
  onEvaluateReadiness: (String, String?, String?, String?, Double, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onManageMobility: (String, String?, String?, String, MobilityType, String?, Int, String, String) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onSaveMobilityPreferences: (String?, String?, String?, String?, CareerPathCategory, Boolean, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onReviewMobilityApplication: (String, String, Double?, Boolean, String, String?) -> Unit = { _, _, _, _, _, _ -> },
  onManageTalentPool: (String, String?, String?, String?, String, TalentPoolCategory, String, Double, String) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onManageCriticalPosition: (String, String?, String?, Double, Double, Double, Double, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onManageSuccession: (String, String?, String?, String?, String?, String, String, ReadinessBand, Double, Double, Double, Double, SuccessionActionType, String, String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)

  val canOpen = CareerRoleGuard.canOpenHub(actor)
  val canManagePaths = CareerRoleGuard.canManagePaths(actor, snapshot.permissions)
  val canApproveProg = CareerRoleGuard.canApproveProgression(actor, snapshot.permissions)
  val canManageMobility = CareerRoleGuard.canManageMobility(actor, snapshot.permissions)
  val canViewTalent = CareerRoleGuard.canViewTalentPool(actor, snapshot.permissions)
  val canManageTalent = CareerRoleGuard.canManageTalentPool(actor, snapshot.permissions)
  val canViewSuccession = CareerRoleGuard.canViewCriticalOrSuccession(actor, snapshot.permissions)
  val canManageSuccession = CareerRoleGuard.canManageSuccession(actor, snapshot.permissions)
  val canViewAnalytics = CareerRoleGuard.canViewAnalytics(actor, snapshot.permissions)

  val tabs = remember(canViewTalent, canViewSuccession, canViewAnalytics) {
    buildList {
      add(NexTabItem("overview", "Ringkasan"))
      add(NexTabItem("paths_progression", "Jalur & Progres"))
      add(NexTabItem("mobility", "Mobilitas"))
      if (canViewTalent) add(NexTabItem("talent_pool", "Talent Pool"))
      if (canViewSuccession) add(NexTabItem("succession", "Posisi Kritis & Suksesi"))
      if (canViewAnalytics) add(NexTabItem("analytics", "Analitik"))
    }
  }
  var selectedTab by remember { mutableStateOf("overview") }
  LaunchedEffect(tabs) {
    if (tabs.none { it.id == selectedTab }) selectedTab = "overview"
  }

  var showSettingsDialog by remember { mutableStateOf(false) }
  var showPathDialog by remember { mutableStateOf(false) }
  var showProgressionDialog by remember { mutableStateOf(false) }
  var showReadinessDialog by remember { mutableStateOf(false) }
  var showOppDialog by remember { mutableStateOf(false) }
  var showApplyDialogForOpp by remember { mutableStateOf<String?>(null) }
  var showMobilityRequestDialog by remember { mutableStateOf(false) }
  var showPreferencesDialog by remember { mutableStateOf(false) }
  var reviewingApplication by remember { mutableStateOf<MobilityApplicationItem?>(null) }
  var showTalentPoolDialog by remember { mutableStateOf(false) }
  var showTalentNominatePoolId by remember { mutableStateOf<String?>(null) }
  var showCriticalDialog by remember { mutableStateOf(false) }
  var showSuccessionPlanDialog by remember { mutableStateOf(false) }
  var showSuccessionNominatePlanId by remember { mutableStateOf<String?>(null) }
  var showSuccessionDevCandId by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(actor.tenantId) {
    selectedTab = "overview"
    showSettingsDialog = false
    showPathDialog = false
    showProgressionDialog = false
    showReadinessDialog = false
    showOppDialog = false
    showApplyDialogForOpp = null
    showMobilityRequestDialog = false
    showPreferencesDialog = false
    reviewingApplication = null
    showTalentPoolDialog = false
    showTalentNominatePoolId = null
    showCriticalDialog = false
    showSuccessionPlanDialog = false
    showSuccessionNominatePlanId = null
    showSuccessionDevCandId = null
  }

  Column(
    modifier = Modifier.fillMaxSize().background(NexColors.Background).windowInsetsPadding(WindowInsets.safeDrawing),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("career_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Karier & Suksesi", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    if (!canOpen) {
      NexEmptyState(title = "Akses Dibatasi", message = "Modul Pengembangan Karier & Suksesi hanya tersedia untuk anggota tenant aktif.")
      return@Column
    }

    NexCard(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
      contentPadding = PaddingValues(12.dp),
    ) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          NexStatusBadge(
            text = "Realtime: ${realtimeState.label}",
            style = when (realtimeState) {
              RealtimeConnectionState.CONNECTED -> NexBadgeStyle.Success
              RealtimeConnectionState.CONNECTING,
              RealtimeConnectionState.RECONNECTING -> NexBadgeStyle.Warning
              RealtimeConnectionState.ERROR -> NexBadgeStyle.Error
              RealtimeConnectionState.DISCONNECTED -> NexBadgeStyle.Neutral
            },
            modifier = Modifier.testTag("career_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sync $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
        }
        if (canManagePaths || canManageSuccession) {
          OutlinedButton(
            onClick = { showSettingsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("career_settings_btn"),
          ) { Text("Kebijakan") }
        }
      }
    }

    if (isStale) {
      Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        Text(
          "Koneksi Realtime terputus/stale — ketuk segarkan saat online untuk data karier & suksesi terbaru.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.Warning,
          modifier = Modifier.padding(8.dp).testTag("career_stale_banner"),
        )
      }
    }

    when (syncState) {
      CareerSyncState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      is CareerSyncState.Error -> {
        Surface(color = NexColors.ErrorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
          Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.padding(10.dp).testTag("career_error_banner"))
        }
      }
      is CareerSyncState.Success -> {
        (syncState.message ?: transientFeedback)?.let { msg ->
          Surface(color = NexColors.PrimaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(10.dp))
          }
        }
      }
      CareerSyncState.Idle -> Unit
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("career_tabs"),
    )

    when (selectedTab) {
      "overview" -> CareerOverviewTab(snapshot = snapshot)
      "paths_progression" -> CareerPathsAndProgressionTab(
        snapshot = snapshot,
        actorEmployeeId = actor.employeeId.orEmpty(),
        canManagePaths = canManagePaths,
        canApproveProgression = canApproveProg,
        onOpenCreatePath = { showPathDialog = true },
        onPathAction = { op, pathId ->
          onManagePath(op, pathId, "", CareerPathCategory.SPECIALIST, "", "", "", CareerRequirementType.COMPETENCY, 12, null, null, op)
        },
        onOpenCreateProgression = { showProgressionDialog = true },
        onUpdateProgressionPct = { prId, pct ->
          onManageProgression("UPDATE_PROGRESS", prId, null, null, null, "", "", pct, 0.0, "Pembaruan progres karyawan")
        },
        onReviewProgression = { op, prId ->
          onManageProgression(op, prId, null, null, null, "", "", 0.0, 85.0, "Tinjauan $op oleh penilai")
        },
        onOpenEvaluateReadiness = { showReadinessDialog = true },
        onReviewReadiness = { op, assId ->
          onEvaluateReadiness(op, assId, null, null, 80.0, if (op == "RECOMMEND") "Direkomendasikan manajer" else "", if (op != "RECOMMEND") "Keputusan HR: $op" else "")
        },
      )
      "mobility" -> CareerMobilityTab(
        snapshot = snapshot,
        actorEmployeeId = actor.employeeId.orEmpty(),
        canManageMobility = canManageMobility,
        canApproveMobility = canManageMobility || canApproveProg,
        onOpenEditPreferences = { showPreferencesDialog = true },
        onOpenCreateOpportunity = { showOppDialog = true },
        onOpenCreateMobilityRequest = { showMobilityRequestDialog = true },
        onOpenApplyDialog = { oppId -> showApplyDialogForOpp = oppId },
        onOpenReviewDialog = { app -> reviewingApplication = app },
        onApplicationAction = { op, appId ->
          onManageMobility(op, null, appId, "", MobilityType.DEPARTMENT_TRANSFER, null, 0, "", "Keputusan $op")
        },
      )
      "talent_pool" -> if (canViewTalent) {
        CareerTalentPoolTab(
          snapshot = snapshot,
          actorEmployeeId = actor.employeeId.orEmpty(),
          canManageTalent = canManageTalent,
          onOpenCreatePool = { showTalentPoolDialog = true },
          onOpenNominateMember = { poolId -> showTalentNominatePoolId = poolId },
          onMemberAction = { op, memberId ->
            onManageTalentPool(op, null, memberId, null, "", TalentPoolCategory.HIGH_POTENTIAL, "", 85.0, "Review talent pool: $op")
          },
        )
      }
      "succession" -> if (canViewSuccession) {
        CareerCriticalAndSuccessionTab(
          snapshot = snapshot,
          actorEmployeeId = actor.employeeId.orEmpty(),
          canManageCritical = snapshot.permissions.canManageCritical || canManageSuccession,
          canManageSuccession = canManageSuccession,
          onOpenCriticalDialog = { showCriticalDialog = true },
          onApproveCritical = { cpId -> onManageCriticalPosition("APPROVE", cpId, null, 0.0, 0.0, 0.0, 0.0, "Posisi kritis disetujui") },
          onOpenSuccessionPlanDialog = { showSuccessionPlanDialog = true },
          onOpenNominateSuccessor = { planId -> showSuccessionNominatePlanId = planId },
          onAssessSuccessor = { candId, band ->
            onManageSuccession("ASSESS_READINESS", null, null, candId, null, "", "", band, 85.0, 82.0, 80.0, 84.0, SuccessionActionType.COMPETENCY_DEVELOPMENT, "", "Asesmen kesiapan suksesi")
          },
          onApproveSuccessor = { op, candId ->
            onManageSuccession(op, null, null, candId, null, "", "", ReadinessBand.DEVELOPMENT_REQUIRED, 0.0, 0.0, 0.0, 0.0, SuccessionActionType.COMPETENCY_DEVELOPMENT, "", "Review $op")
          },
          onOpenAddDevAction = { candId -> showSuccessionDevCandId = candId },
        )
      }
      "analytics" -> if (canViewAnalytics) {
        CareerAnalyticsTab(
          snapshot = snapshot,
          activeFilter = activeFilter,
          consistencyReport = consistencyReport,
          canViewTalent = canViewTalent,
          canViewSuccession = canViewSuccession,
          onApplyFilter = onApplyFilter,
          onClearFilters = onClearFilters,
        )
      }
    }
  }

  if (showSettingsDialog) {
    CareerSettingsDialog(initial = snapshot.settings, onDismiss = { showSettingsDialog = false }, onSave = { showSettingsDialog = false; onSaveSettings(it) })
  }
  if (showPathDialog) {
    CareerPathDialog(positions = snapshot.positions, onDismiss = { showPathDialog = false }, onSave = { t, c, d, s, r, rt, tn, tp ->
      showPathDialog = false; onManagePath("UPSERT_PATH", null, t, c, d, s, r, rt, tn, null, tp, "Buat/perbarui jalur karier")
    })
  }
  if (showProgressionDialog) {
    CareerProgressionDialog(paths = snapshot.careerPaths, positions = snapshot.positions, teamEmployees = snapshot.teamEmployees, actorEmployeeId = actor.employeeId.orEmpty(), canManageOthers = canApproveProg, onDismiss = { showProgressionDialog = false }, onSave = { e, p, pos, g, m ->
      showProgressionDialog = false; onManageProgression("CREATE", null, e, p, pos, g, m, 0.0, 0.0, "Rencana progres baru")
    })
  }
  if (showReadinessDialog) {
    PromotionReadinessDialog(positions = snapshot.positions, teamEmployees = snapshot.teamEmployees, actorEmployeeId = actor.employeeId.orEmpty(), canManageOthers = canApproveProg, onDismiss = { showReadinessDialog = false }, onEvaluate = { e, p, s, n ->
      showReadinessDialog = false; onEvaluateReadiness("EVALUATE", null, e, p, s, n, "")
    })
  }
  if (showOppDialog) {
    MobilityOpportunityDialog(positions = snapshot.positions, onDismiss = { showOppDialog = false }, onSave = { t, ty, p, tn ->
      showOppDialog = false; onManageMobility("CREATE_OPPORTUNITY", null, null, t, ty, p, tn, "", "")
    })
  }
  showApplyDialogForOpp?.let { oppId ->
    MobilityApplyDialog(title = "Lamar Peluang Mobilitas Internal", onDismiss = { showApplyDialogForOpp = null }, onSubmit = { note ->
      showApplyDialogForOpp = null; onManageMobility("APPLY", oppId, null, "", MobilityType.DEPARTMENT_TRANSFER, null, 0, note, "")
    })
  }
  if (showMobilityRequestDialog) {
    MobilityApplyDialog(title = "Ajukan Permintaan Mobilitas Internal", onDismiss = { showMobilityRequestDialog = false }, onSubmit = { mot ->
      showMobilityRequestDialog = false; onManageMobility("CREATE_REQUEST", null, null, "Permintaan Mobilitas Karyawan", MobilityType.CROSS_FUNCTIONAL, null, 0, mot, "")
    })
  }
  if (showPreferencesDialog) {
    MobilityPreferencesDialog(
      initial = snapshot.mobilityPreferences.firstOrNull { it.employeeId == actor.employeeId },
      departments = snapshot.departments,
      divisions = snapshot.divisions,
      branches = snapshot.branches,
      positions = snapshot.positions,
      onDismiss = { showPreferencesDialog = false },
      onSave = { d, dv, b, p, trk, open, n ->
        showPreferencesDialog = false
        onSaveMobilityPreferences(d, dv, b, p, trk, open, n)
      },
    )
  }
  reviewingApplication?.let { app ->
    MobilityReviewDialog(
      application = app,
      canHrFinalize = canManageMobility,
      onDismiss = { reviewingApplication = null },
      onSubmitReview = { op, score, clear, notes, eff ->
        reviewingApplication = null
        onReviewMobilityApplication(app.id, op, score, clear, notes, eff)
      },
    )
  }
  if (showTalentPoolDialog) {
    TalentPoolDialog(onDismiss = { showTalentPoolDialog = false }, onSave = { t, c, d ->
      showTalentPoolDialog = false; onManageTalentPool("CREATE_POOL", null, null, null, t, c, d, 0.0, "")
    })
  }
  showTalentNominatePoolId?.let { poolId ->
    TalentNominateDialog(employees = snapshot.teamEmployees, onDismiss = { showTalentNominatePoolId = null }, onSubmit = { empId, rsn ->
      showTalentNominatePoolId = null; onManageTalentPool("NOMINATE_MEMBER", poolId, null, empId, "", TalentPoolCategory.HIGH_POTENTIAL, "", 80.0, rsn)
    })
  }
  if (showCriticalDialog) {
    CriticalPositionDialog(positions = snapshot.positions, onDismiss = { showCriticalDialog = false }, onSave = { p, im, dep, sc, vac, r ->
      showCriticalDialog = false; onManageCriticalPosition("UPSERT", null, p, im, dep, sc, vac, r)
    })
  }
  if (showSuccessionPlanDialog) {
    SuccessionPlanDialog(positions = snapshot.positions, onDismiss = { showSuccessionPlanDialog = false }, onSave = { t, h, p ->
      showSuccessionPlanDialog = false; onManageSuccession("CREATE_PLAN", null, p, null, null, t, h, ReadinessBand.DEVELOPMENT_REQUIRED, 75.0, 75.0, 75.0, 75.0, SuccessionActionType.COMPETENCY_DEVELOPMENT, "", "")
    })
  }
  showSuccessionNominatePlanId?.let { planId ->
    SuccessionNominateDialog(positions = snapshot.positions, employees = snapshot.teamEmployees, onDismiss = { showSuccessionNominatePlanId = null }, onSubmit = { p, e, b, r ->
      showSuccessionNominatePlanId = null; onManageSuccession("NOMINATE_CANDIDATE", planId, p, null, e, "", "", b, 75.0, 75.0, 75.0, 75.0, SuccessionActionType.COMPETENCY_DEVELOPMENT, "", r)
    })
  }
  showSuccessionDevCandId?.let { candId ->
    SuccessionDevActionDialog(onDismiss = { showSuccessionDevCandId = null }, onSubmit = { at, title, r ->
      showSuccessionDevCandId = null; onManageSuccession("ADD_DEV_ACTION", null, null, candId, null, "", "", ReadinessBand.DEVELOPMENT_REQUIRED, 75.0, 75.0, 75.0, 75.0, at, title, r)
    })
  }
}
