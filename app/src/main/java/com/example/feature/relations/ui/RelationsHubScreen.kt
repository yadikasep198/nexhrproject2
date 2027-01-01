package com.example.feature.relations.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.relations.ErAnalyticsFilter
import com.example.feature.relations.ErCapaStatus
import com.example.feature.relations.ErCaseItem
import com.example.feature.relations.ErCaseStatus
import com.example.feature.relations.ErCaseType
import com.example.feature.relations.ErDisciplinaryCaseItem
import com.example.feature.relations.ErDisciplinaryDecisionType
import com.example.feature.relations.ErFindingItem
import com.example.feature.relations.ErHubSnapshot
import com.example.feature.relations.ErInvestigationItem
import com.example.feature.relations.ErMediationStatus
import com.example.feature.relations.ErPolicySourceType
import com.example.feature.relations.ErPriority
import com.example.feature.relations.ErPrivacyMode
import com.example.feature.relations.ErRoleGuard
import com.example.feature.relations.ErSeverity
import com.example.feature.relations.ErSyncState
import com.example.feature.relations.ErTenantSettings
import com.example.feature.relations.NexRelationsRepository
import com.example.feature.relations.NexSharedRelationsRepositoryRegistry
import com.example.feature.relations.presentation.RelationsHubViewModel
import com.example.feature.relations.presentation.RelationsHubViewModelFactory
import com.example.feature.relations.presentation.RelationsUiEvent

@Composable
fun RelationsHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexRelationsRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedRelationsRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val factory = remember(repository) { RelationsHubViewModelFactory(repository) }
  val viewModel: RelationsHubViewModel = viewModel(key = "relations_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var toastFeedback by remember { mutableStateOf<RelationsUiEvent.Feedback?>(null) }
  var signedUrlBanner by remember { mutableStateOf<RelationsUiEvent.SignedUrlReady?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    signedUrlBanner = null
    viewModel.initialize(actor, accessTokenProvider)
  }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      when (ev) {
        is RelationsUiEvent.Feedback -> toastFeedback = ev
        is RelationsUiEvent.SignedUrlReady -> signedUrlBanner = ev
      }
    }
  }

  RelationsHubScreen(
    actor = actor,
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    transientFeedback = toastFeedback?.message,
    isErrorFeedback = toastFeedback?.isError == true,
    signedUrlBanner = signedUrlBanner,
    onDismissFeedback = { toastFeedback = null },
    onDismissSignedUrl = { signedUrlBanner = null },
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onClearFilters = { viewModel.clearFilters(actor) },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onSubmitCase = { title, sum, cat, type, priv, sev, prio, wb, ret, subj ->
      viewModel.submitCase(actor, title, sum, cat, type, priv, sev, prio, wb, ret, subj)
    },
    onTransitionCase = { item, target, sum -> viewModel.transitionCase(actor, item.id, item.status, target, sum) },
    onSubmitFeedback = { item, fb -> viewModel.submitResolutionFeedback(actor, item.id, fb) },
    onLinkPolicy = { item, refId, sType, title, clause, url ->
      viewModel.linkPolicyReference(actor, item.id, refId, sType, title, clause, url)
    },
    onCreateInvestigation = { cId, sc, alg -> viewModel.createInvestigation(actor, cId, sc, alg) },
    onAddFinding = { inv, sum, det -> viewModel.addFinding(actor, inv.caseId, inv.id, sum, det) },
    onFinalizeFinding = { f -> viewModel.finalizeFinding(actor, f.caseId, f.id) },
    onReviseFinding = { f, sum, det, rsn -> viewModel.reviseFinding(actor, f.caseId, f.id, sum, det, rsn) },
    onRequestUploadUrl = { cId, name, mime, size, desc -> viewModel.requestEvidenceUploadUrl(actor, cId, name, mime, size, desc) },
    onRequestDownloadUrl = { ev -> viewModel.requestEvidenceDownloadUrl(actor, ev.id) },
    onCreateMediation = { cId, iso, notes -> viewModel.createMediation(actor, cId, iso, notes) },
    onUpdateMediationStatus = { m, st -> viewModel.updateMediationStatus(actor, m.caseId, m.id, st, m.sessionNotes) },
    onCreateDisciplinary = { cId, eId, alg, pol, find, rec -> viewModel.createDisciplinaryCase(actor, cId, eId, alg, pol, find, rec) },
    onRecordDecision = { dc, dType, sum -> viewModel.recordDisciplinaryDecision(actor, dc.caseId, dc.id, dType, sum) },
    onCreateCapa = { kind, cId, title, desc -> viewModel.manageCapa(actor, kind, "CREATE", cId, null, title, desc, ErCapaStatus.OPEN, "") },
    onUpdateCapaStatus = { capa, st -> viewModel.manageCapa(actor, capa.kind, "UPDATE", capa.caseId, capa.id, capa.title, capa.description, st, capa.effectivenessNote) },
    onPostMessage = { item, body, internal -> viewModel.postMessage(actor, item.id, body, internal) },
    onBack = onBack,
  )
}

@Composable
fun RelationsHubScreen(
  actor: AttendanceActorContext,
  snapshot: ErHubSnapshot,
  syncState: ErSyncState,
  realtimeState: RealtimeConnectionState,
  isStale: Boolean,
  activeFilter: ErAnalyticsFilter,
  transientFeedback: String? = null,
  isErrorFeedback: Boolean = false,
  signedUrlBanner: RelationsUiEvent.SignedUrlReady? = null,
  onDismissFeedback: () -> Unit = {},
  onDismissSignedUrl: () -> Unit = {},
  onRefresh: () -> Unit,
  onApplyFilter: (ErAnalyticsFilter) -> Unit,
  onClearFilters: () -> Unit,
  onSaveSettings: (ErTenantSettings) -> Unit,
  onSubmitCase: (String, String, String, ErCaseType, ErPrivacyMode, ErSeverity, ErPriority, Boolean, Boolean, String?) -> Unit,
  onTransitionCase: (ErCaseItem, ErCaseStatus, String) -> Unit,
  onSubmitFeedback: (ErCaseItem, String) -> Unit,
  onLinkPolicy: (ErCaseItem, String?, ErPolicySourceType, String, String, String) -> Unit,
  onCreateInvestigation: (String, String, String) -> Unit,
  onAddFinding: (ErInvestigationItem, String, String) -> Unit,
  onFinalizeFinding: (ErFindingItem) -> Unit,
  onReviseFinding: (ErFindingItem, String, String, String) -> Unit,
  onRequestUploadUrl: (String, String, String, Long, String) -> Unit,
  onRequestDownloadUrl: (com.example.feature.relations.ErEvidenceItem) -> Unit,
  onCreateMediation: (String, String, String) -> Unit,
  onUpdateMediationStatus: (com.example.feature.relations.ErMediationItem, ErMediationStatus) -> Unit,
  onCreateDisciplinary: (String, String, String, String, String, String) -> Unit,
  onRecordDecision: (ErDisciplinaryCaseItem, ErDisciplinaryDecisionType, String) -> Unit,
  onCreateCapa: (String, String?, String, String) -> Unit,
  onUpdateCapaStatus: (com.example.feature.relations.ErCapaItem, ErCapaStatus) -> Unit,
  onPostMessage: (ErCaseItem, String, Boolean) -> Unit,
  onBack: () -> Unit,
) {
  BackHandler { onBack() }
  val safe = remember(actor.role, snapshot) { ErRoleGuard.redactSnapshot(actor.role, snapshot) }
  val perms = safe.permissions

  var selectedTab by remember { mutableIntStateOf(0) }
  var showSettings by remember { mutableStateOf(false) }
  var showSubmitCase by remember { mutableStateOf(false) }
  var transitionTarget by remember { mutableStateOf<ErCaseItem?>(null) }
  var messageTarget by remember { mutableStateOf<ErCaseItem?>(null) }
  var policyTarget by remember { mutableStateOf<ErCaseItem?>(null) }
  var feedbackTarget by remember { mutableStateOf<ErCaseItem?>(null) }
  var showCreateInvestigation by remember { mutableStateOf(false) }
  var addFindingTarget by remember { mutableStateOf<ErInvestigationItem?>(null) }
  var reviseFindingTarget by remember { mutableStateOf<ErFindingItem?>(null) }
  var showUploadEvidence by remember { mutableStateOf(false) }
  var showCreateMediation by remember { mutableStateOf(false) }
  var showCreateDisciplinary by remember { mutableStateOf(false) }
  var decisionTarget by remember { mutableStateOf<ErDisciplinaryCaseItem?>(null) }
  var showCreateCapa by remember { mutableStateOf(false) }

  // Reset all transient dialogs when tenant changes
  LaunchedEffect(actor.tenantId) {
    showSettings = false; showSubmitCase = false; transitionTarget = null; messageTarget = null
    policyTarget = null; feedbackTarget = null; showCreateInvestigation = false; addFindingTarget = null
    reviseFindingTarget = null; showUploadEvidence = false; showCreateMediation = false
    showCreateDisciplinary = false; decisionTarget = null; showCreateCapa = false
  }

  val tabs = remember(perms.canViewAnalytics) {
    buildList {
      add(NexTabItem(id = "cases", label = "Laporan"))
      add(NexTabItem(id = "investigation", label = "Investigasi"))
      add(NexTabItem(id = "mediation", label = "Mediasi"))
      add(NexTabItem(id = "regulatory", label = "Regulasi"))
      if (perms.canViewAnalytics) add(NexTabItem(id = "analytics", label = "Analitik"))
    }
  }
  if (selectedTab >= tabs.size) selectedTab = 0

  Surface(
    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      NexTopBar(title = "Relasi Karyawan & Kasus", onRefreshClick = onRefresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("relations_back_btn")) {
          Text("← Kembali")
        }
        Text(
          actor.companyName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (perms.isHrAdmin) {
          TextButton(onClick = { showSettings = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("relations_settings_btn")) {
            Text("Kebijakan")
          }
        }
      }

      if (syncState is ErSyncState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        NexStatusBadge(
          text = "Realtime: ${realtimeState.label}",
          style = if (realtimeState == RealtimeConnectionState.CONNECTED) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
        )
        if (isStale) NexStatusBadge(text = "Data perlu disegarkan", style = NexBadgeStyle.Warning)
      }

      if (syncState is ErSyncState.Error) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
          OutlinedButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) { Text("Coba Lagi") }
        }
      }

      if (!transientFeedback.isNullOrBlank()) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            transientFeedback,
            style = MaterialTheme.typography.bodySmall,
            color = if (isErrorFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onDismissFeedback, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
        }
      }

      if (signedUrlBanner != null) {
        SignedUrlNoticeBanner(banner = signedUrlBanner, onDismiss = onDismissSignedUrl)
      }

      NexTabRow(
        tabs = tabs,
        selectedTabId = tabs[selectedTab].id,
        onSelectTab = { id -> val idx = tabs.indexOfFirst { it.id == id }; if (idx >= 0) selectedTab = idx },
        modifier = Modifier.fillMaxWidth(),
      )

      when (tabs[selectedTab].id) {
        "cases" -> RelationsCasesTab(
          cases = safe.cases,
          communications = safe.communications,
          permissions = perms,
          settings = safe.settings,
          onSubmitCaseClick = { showSubmitCase = true },
          onTransitionClick = { transitionTarget = it },
          onFeedbackClick = { feedbackTarget = it },
          onMessageClick = { messageTarget = it },
          onLinkPolicyClick = { policyTarget = it },
        )
        "investigation" -> RelationsInvestigationTab(
          cases = safe.cases,
          investigations = safe.investigations,
          findings = safe.findings,
          evidenceItems = safe.evidenceItems,
          permissions = perms,
          signedUrlTtlSeconds = safe.settings.signedUrlTtlSeconds,
          onCreateInvestigationClick = { showCreateInvestigation = true },
          onAddFindingClick = { addFindingTarget = it },
          onFinalizeFinding = onFinalizeFinding,
          onReviseFindingClick = { reviseFindingTarget = it },
          onUploadEvidenceClick = { showUploadEvidence = true },
          onRequestDownloadUrl = onRequestDownloadUrl,
        )
        "mediation" -> RelationsMediationCapaTab(
          cases = safe.cases,
          mediations = safe.mediationSessions,
          disciplinaryCases = safe.disciplinaryCases,
          correctiveActions = safe.correctiveActions,
          preventiveActions = safe.preventiveActions,
          permissions = perms,
          onCreateMediationClick = { showCreateMediation = true },
          onUpdateMediationStatus = onUpdateMediationStatus,
          onCreateDisciplinaryClick = { showCreateDisciplinary = true },
          onRecordDecisionClick = { decisionTarget = it },
          onCreateCapaClick = { showCreateCapa = true },
          onUpdateCapaStatus = onUpdateCapaStatus,
        )
        "regulatory" -> RelationsRegulatoryTab(
          cases = safe.cases,
          policyLinks = safe.policyLinks,
          regulatoryReferences = safe.regulatoryReferences,
        )
        "analytics" -> RelationsAnalyticsTab(
          analytics = safe.analytics,
          departments = safe.departments,
          branches = safe.branches,
          activeFilter = activeFilter,
          onApplyFilter = onApplyFilter,
          onClearFilters = onClearFilters,
        )
      }
    }
  }

  if (showSettings) RelationsSettingsDialog(safe.settings, { showSettings = false }, onSaveSettings)
  if (showSubmitCase) SubmitCaseDialog(safe.settings, safe.categories, safe.employees, { showSubmitCase = false }, onSubmitCase)
  transitionTarget?.let { c -> CaseTransitionDialog(c, { transitionTarget = null }) { st, sum -> onTransitionCase(c, st, sum) } }
  messageTarget?.let { c ->
    CaseMessagesDialog(c, safe.communications.filter { it.caseId == c.id }, perms.canManageCases || perms.canInvestigate, { messageTarget = null }) { b, i -> onPostMessage(c, b, i) }
  }
  policyTarget?.let { c -> LinkPolicyDialog(safe.regulatoryReferences, { policyTarget = null }) { rId, sType, t, cl, u -> onLinkPolicy(c, rId, sType, t, cl, u) } }
  feedbackTarget?.let { c -> FeedbackDialog({ feedbackTarget = null }) { fb -> onSubmitFeedback(c, fb) } }
  if (showCreateInvestigation) CreateInvestigationDialog(safe.cases, { showCreateInvestigation = false }, onCreateInvestigation)
  addFindingTarget?.let { inv -> FindingDialog(false, { addFindingTarget = null }) { s, d, _ -> onAddFinding(inv, s, d) } }
  reviseFindingTarget?.let { f -> FindingDialog(true, { reviseFindingTarget = null }) { s, d, r -> onReviseFinding(f, s, d, r) } }
  if (showUploadEvidence) UploadEvidenceDialog(safe.cases, { showUploadEvidence = false }, onRequestUploadUrl)
  if (showCreateMediation) CreateMediationDialog(safe.cases, { showCreateMediation = false }, onCreateMediation)
  if (showCreateDisciplinary) CreateDisciplinaryDialog(safe.cases, safe.employees, { showCreateDisciplinary = false }, onCreateDisciplinary)
  decisionTarget?.let { dc -> RecordDisciplinaryDecisionDialog({ decisionTarget = null }) { dt, s -> onRecordDecision(dc, dt, s) } }
  if (showCreateCapa) CreateCapaDialog(safe.cases, { showCreateCapa = false }, onCreateCapa)
}

@Composable
private fun SignedUrlNoticeBanner(banner: RelationsUiEvent.SignedUrlReady, onDismiss: () -> Unit) {
  NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp).testTag("relations_signed_url_banner")) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Signed URL (${banner.purpose}) siap • TTL ${banner.result.ttlSeconds} detik", style = MaterialTheme.typography.labelMedium)
        Text(
          "ID Bukti: ${banner.result.evidenceId.ifBlank { "-" }} (tautan privat berbatas waktu & tercatat di audit log).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
    }
  }
}
