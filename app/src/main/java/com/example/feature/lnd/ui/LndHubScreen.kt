package com.example.feature.lnd.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import com.example.feature.lnd.LndAssessmentType
import com.example.feature.lnd.LndAttendanceStatus
import com.example.feature.lnd.LndDeliveryType
import com.example.feature.lnd.LndHubSnapshot
import com.example.feature.lnd.LndNeedPriority
import com.example.feature.lnd.LndNeedSourceScope
import com.example.feature.lnd.LndRoleGuard
import com.example.feature.lnd.LndSyncState
import com.example.feature.lnd.LndTenantSettings
import com.example.feature.lnd.LndTrainingLevel
import com.example.feature.lnd.NexLndRepository
import com.example.feature.lnd.NexSharedLndRepositoryRegistry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun LndHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexLndRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedLndRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val snapshot by repository.snapshot.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val realtimeState by repository.realtimeState.collectAsStateWithLifecycle()
  val lastSyncedAt by repository.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val isStale by repository.isStale.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    repository.loadAll(actor)
  }

  LndHubScreen(
    actor = actor,
    snapshot = snapshot,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadAll(actor) } },
    onSaveSettings = { s -> scope.launch { repository.upsertSettings(actor, s) } },
    onManageNeed = { op, id, sc, pr, title, gap, just, mand ->
      scope.launch { repository.manageTrainingNeed(actor, op, needId = id, sourceScope = sc, priority = pr, title = title, gapDescription = gap, justification = just, isMandatory = mand) }
    },
    onUpsertCourse = { code, title, desc, cat, del, lv, hrs, obj, k3, mand, arch ->
      scope.launch { repository.upsertCatalogCourse(actor, code, title, desc, cat, del, lv, hrs, obj, k3, mand, arch) }
    },
    onManageProgram = { op, pId, catId, title, del, cap, instr, loc, mode, dt, st, et, rsn ->
      scope.launch { repository.manageProgramAndSchedule(actor, op, pId, catId, title, "", del, cap, instr, loc, mode, dt, st, et, rsn) }
    },
    onManageEnrollment = { op, pId, enrId ->
      scope.launch { repository.manageEnrollment(actor, op, programId = pId, enrollmentId = enrId) }
    },
    onRecordAttendance = { sessId, empId, st, tConf, hVer ->
      scope.launch { repository.recordTrainingAttendance(actor, sessId, empId, st, tConf, hVer) }
    },
    onManageAssessment = { op, pId, aId, eId, type, title, practical ->
      scope.launch { repository.manageAssessment(actor, op, pId, aId, eId, type, title, practicalScore = practical) }
    },
    onManageCert = { op, cId, ecId, eId, code, title, orig, iss, valM, num, rsn ->
      scope.launch { repository.manageCertification(actor, op, cId, ecId, eId, code, title, orig, iss, valM, num, reason = rsn) }
    },
    onManageIdp = { op, idpId, title, obj, actT, actTitle, pct ->
      scope.launch { repository.manageIdp(actor, op, idpId, null, title, obj, actT, actTitle, pct) }
    },
    onManageBudget = { op, bId, title, sc, cur, amt, cat, ref, desc ->
      scope.launch { repository.manageBudgetAndExpense(actor, op, bId, title, 2026, sc, cur, amt, cat, ref, desc) }
    },
    onSubmitFeedback = { pId, ov, tr, rel, cmt ->
      scope.launch { repository.submitFeedback(actor, pId, ov, tr, rel, cmt) }
    },
    onComputeEffectiveness = { scope.launch { repository.computeEffectiveness(actor) } },
    onBack = onBack,
  )
}

@Composable
fun LndHubScreen(
  actor: AttendanceActorContext,
  snapshot: LndHubSnapshot,
  syncState: LndSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onSaveSettings: (LndTenantSettings) -> Unit = {},
  onManageNeed: (String, String?, LndNeedSourceScope, LndNeedPriority, String, String, String, Boolean) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onUpsertCourse: (String, String, String, String, LndDeliveryType, LndTrainingLevel, Double, String, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
  onManageProgram: (String, String?, String?, String, LndDeliveryType, Int, String, String, com.example.feature.lnd.LndLocationMode, String?, String, String, String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onManageEnrollment: (String, String?, String?) -> Unit = { _, _, _ -> },
  onRecordAttendance: (String, String, LndAttendanceStatus, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
  onManageAssessment: (String, String?, String?, String?, LndAssessmentType, String, Double?) -> Unit = { _, _, _, _, _, _, _ -> },
  onManageCert: (String, String?, String?, String?, String?, String, com.example.feature.lnd.LndCertificationOrigin, String, Int, String, String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _ -> },
  onManageIdp: (String, String?, String, String, com.example.feature.lnd.LndIdpActivityType, String, Double) -> Unit = { _, _, _, _, _, _, _ -> },
  onManageBudget: (String, String?, String, com.example.feature.lnd.LndBudgetScope, String, Double, com.example.feature.lnd.LndExpenseCategory, String, String) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onSubmitFeedback: (String, Int, Int, Int, String) -> Unit = { _, _, _, _, _ -> },
  onComputeEffectiveness: () -> Unit = {},
  onBack: () -> Unit,
) {
  BackHandler(onBack = onBack)

  val canOpen = LndRoleGuard.canOpenHub(actor)
  val canManageCatalog = LndRoleGuard.canManageCatalogOrProgram(actor, snapshot.permissions)
  val canApproveNeeds = LndRoleGuard.canApproveNeedsOrEnrollments(actor, snapshot.permissions)
  val canOperateTraining = LndRoleGuard.canManageTrainingOperations(actor, snapshot.permissions)
  val canVerifyCerts = LndRoleGuard.canVerifyCertifications(actor, snapshot.permissions)
  val canManageBudget = LndRoleGuard.canManageBudget(actor, snapshot.permissions)

  val tabs = remember {
    listOf(
      NexTabItem("overview", "Ringkasan"),
      NexTabItem("catalog_needs", "TNA & Katalog"),
      NexTabItem("programs", "Program & Daftar"),
      NexTabItem("operations", "Hadir & Ujian"),
      NexTabItem("certs_idp", "Sertifikat & IDP"),
      NexTabItem("budget", "Budget & Analitik"),
    )
  }
  var selectedTab by remember { mutableStateOf("overview") }
  var showSettingsDialog by remember { mutableStateOf(false) }
  var showCourseDialog by remember { mutableStateOf(false) }
  var showNeedDialog by remember { mutableStateOf(false) }
  var showProgramDialog by remember { mutableStateOf(false) }
  var showCertDialog by remember { mutableStateOf(false) }
  var showIdpDialog by remember { mutableStateOf(false) }
  var showBudgetDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Pelatihan & L&D", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    if (!canOpen) {
      NexEmptyState(title = "Akses Dibatasi", message = "Modul Pembelajaran & Pengembangan hanya tersedia untuk anggota tenant aktif.")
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
            modifier = Modifier.testTag("lnd_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sync $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          }
        }
        if (canManageCatalog) {
          OutlinedButton(
            onClick = { showSettingsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_settings_btn"),
          ) { Text("Kebijakan") }
        }
      }
    }

    if (isStale) {
      Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        Text(
          "Koneksi Realtime terputus/stale — ketuk segarkan saat online untuk data L&D terbaru.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.Warning,
          modifier = Modifier.padding(8.dp).testTag("lnd_stale_banner"),
        )
      }
    }

    when (syncState) {
      LndSyncState.Loading -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      is LndSyncState.Error -> {
        Surface(color = NexColors.ErrorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
          Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.padding(10.dp).testTag("lnd_error_banner"))
        }
      }
      is LndSyncState.Success -> {
        syncState.message?.let { msg ->
          Surface(color = NexColors.PrimaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 4.dp)) {
            Text(msg, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark, modifier = Modifier.padding(10.dp))
          }
        }
      }
      LndSyncState.Idle -> Unit
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("lnd_tabs"),
    )

    when (selectedTab) {
      "overview" -> LndOverviewTab(snapshot = snapshot)
      "catalog_needs" -> LndCatalogAndNeedsTab(
        snapshot = snapshot,
        canManageCatalog = canManageCatalog,
        canApproveNeeds = canApproveNeeds,
        onOpenCreateNeed = { showNeedDialog = true },
        onApproveNeed = { needId, ok ->
          onManageNeed(if (ok) "APPROVE" else "REJECT", needId, LndNeedSourceScope.EMPLOYEE, LndNeedPriority.MEDIUM, "", "", if (ok) "Disetujui" else "Ditolak", false)
        },
        onOpenCreateCourse = { showCourseDialog = true },
        onArchiveCourse = { code, title ->
          onUpsertCourse(code, title, "", "Umum", LndDeliveryType.INTERNAL, LndTrainingLevel.INTERMEDIATE, 1.0, "", false, false, true)
        },
      )
      "programs" -> LndProgramsAndEnrollmentsTab(
        snapshot = snapshot,
        canManageProgram = canManageCatalog,
        canApproveEnrollment = canApproveNeeds,
        onOpenCreateProgram = { showProgramDialog = true },
        onProgramAction = { op, pId, rsn ->
          onManageProgram(op, pId, null, "", LndDeliveryType.INTERNAL, 25, "", "", com.example.feature.lnd.LndLocationMode.ONSITE, null, "09:00", "12:00", rsn)
        },
        onSelfEnroll = { pId -> onManageEnrollment("REQUEST", pId, null) },
        onEnrollmentAction = { op, enrId -> onManageEnrollment(op, null, enrId) },
      )
      "operations" -> LndAttendanceAndAssessmentsTab(
        snapshot = snapshot,
        actorEmployeeId = actor.employeeId.orEmpty(),
        canOperateTraining = canOperateTraining,
        canVerifyAttendance = snapshot.permissions.canVerifyAttendance || canManageCatalog,
        canManageAssessments = snapshot.permissions.canManageAssessment || canManageCatalog,
        onRecordAttendance = onRecordAttendance,
        onCreateAssessment = { pId, title, type ->
          onManageAssessment("CREATE_ASSESSMENT", pId, null, null, type, title, null)
        },
        onGradeAssessment = { assId, empId, score ->
          onManageAssessment("SUBMIT_ATTEMPT", null, assId, empId, LndAssessmentType.PRACTICAL, "", score)
        },
        onApproveAssessmentResult = { assId, empId ->
          onManageAssessment("APPROVE_RESULT", null, assId, empId, LndAssessmentType.POST_TRAINING, "", null)
        },
        onSubmitFeedback = onSubmitFeedback,
      )
      "certs_idp" -> LndCertificationsAndIdpTab(
        snapshot = snapshot,
        canVerifyCertifications = canVerifyCerts,
        canReviewIdp = canApproveNeeds || snapshot.permissions.canReviewIdp,
        onOpenCertDialog = { showCertDialog = true },
        onVerifyOrRevokeCert = { op, ecId, rsn ->
          onManageCert(op, null, ecId, null, null, "", com.example.feature.lnd.LndCertificationOrigin.INTERNAL_COMPANY, "", 24, "", rsn)
        },
        onOpenIdpDialog = { showIdpDialog = true },
        onUpdateIdpProgress = { idpId, pct ->
          onManageIdp("LOG_PROGRESS", idpId, "", "", com.example.feature.lnd.LndIdpActivityType.TRAINING, "", pct)
        },
        onApproveIdp = { idpId ->
          onManageIdp("APPROVE", idpId, "", "", com.example.feature.lnd.LndIdpActivityType.TRAINING, "", 0.0)
        },
      )
      "budget" -> LndBudgetAndAnalyticsTab(
        snapshot = snapshot,
        canManageBudget = canManageBudget,
        onOpenBudgetDialog = { showBudgetDialog = true },
        onApproveBudget = { bId ->
          onManageBudget("APPROVE_BUDGET", bId, "", com.example.feature.lnd.LndBudgetScope.ANNUAL_COMPANY, snapshot.settings.defaultCurrency, 0.0, com.example.feature.lnd.LndExpenseCategory.OTHER, "", "")
        },
        onComputeEffectiveness = onComputeEffectiveness,
      )
    }
  }

  if (showSettingsDialog) {
    LndSettingsDialog(
      initial = snapshot.settings,
      onDismiss = { showSettingsDialog = false },
      onSave = { next -> showSettingsDialog = false; onSaveSettings(next) },
    )
  }
  if (showCourseDialog) {
    LndCatalogDialog(
      onDismiss = { showCourseDialog = false },
      onSave = { code, title, desc, cat, del, lv, hrs, obj, k3, mand ->
        showCourseDialog = false
        onUpsertCourse(code, title, desc, cat, del, lv, hrs, obj, k3, mand, false)
      },
    )
  }
  if (showNeedDialog) {
    LndTrainingNeedDialog(
      onDismiss = { showNeedDialog = false },
      onSubmit = { title, sc, pr, gap, just, mand ->
        showNeedDialog = false
        onManageNeed("SUBMIT", null, sc, pr, title, gap, just, mand)
      },
    )
  }
  if (showProgramDialog) {
    LndProgramScheduleDialog(
      catalog = snapshot.catalog,
      onDismiss = { showProgramDialog = false },
      onSave = { catId, title, del, cap, instr, loc, mode, dt, st, et ->
        showProgramDialog = false
        onManageProgram("CREATE_PROGRAM", null, catId, title, del, cap, instr, loc, mode, dt, st, et, "Buat program")
      },
    )
  }
  if (showCertDialog) {
    LndCertificationDialog(
      catalog = snapshot.certifications,
      teamEmployees = snapshot.teamEmployees,
      canIssueInternal = canVerifyCerts,
      onDismiss = { showCertDialog = false },
      onSubmitExternalOrInternal = { op, certId, empId, code, title, orig, iss, num, valM ->
        showCertDialog = false
        onManageCert(op, certId, null, empId, code.ifBlank { null }, title, orig, iss, valM, num, op)
      },
    )
  }
  if (showIdpDialog) {
    LndIdpDialog(
      onDismiss = { showIdpDialog = false },
      onSave = { title, obj, actT, actTitle ->
        showIdpDialog = false
        onManageIdp("CREATE", null, title, obj, actT, actTitle, 0.0)
      },
    )
  }
  if (showBudgetDialog) {
    LndBudgetOrExpenseDialog(
      approvedBudgets = snapshot.budgets.filter { it.status == "APPROVED" },
      defaultCurrency = snapshot.settings.defaultCurrency,
      onDismiss = { showBudgetDialog = false },
      onCreateBudget = { title, sc, cur, amt ->
        showBudgetDialog = false
        onManageBudget("UPSERT_BUDGET", null, title, sc, cur, amt, com.example.feature.lnd.LndExpenseCategory.OTHER, "", "")
      },
      onRecordExpense = { bId, cat, cur, amt, ref, desc ->
        showBudgetDialog = false
        onManageBudget("RECORD_EXPENSE", bId, "", com.example.feature.lnd.LndBudgetScope.ANNUAL_COMPANY, cur, amt, cat, ref, desc)
      },
    )
  }
}
