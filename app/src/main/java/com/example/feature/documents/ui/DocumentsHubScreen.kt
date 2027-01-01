package com.example.feature.documents.ui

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
import com.example.feature.documents.ContractCategory
import com.example.feature.documents.ContractStatus
import com.example.feature.documents.DocVerificationStatus
import com.example.feature.documents.DocumentTemplateItem
import com.example.feature.documents.DocumentTenantSettings
import com.example.feature.documents.DocumentsFilter
import com.example.feature.documents.DocumentsHubSnapshot
import com.example.feature.documents.DocumentsRoleGuard
import com.example.feature.documents.DocumentsSyncState
import com.example.feature.documents.EmployeeDocumentItem
import com.example.feature.documents.EmploymentContractItem
import com.example.feature.documents.NexDocumentsRepository
import com.example.feature.documents.NexSharedDocumentsRepositoryRegistry
import com.example.feature.documents.RenewalRecommendation
import com.example.feature.documents.presentation.DocumentsHubViewModel
import com.example.feature.documents.presentation.DocumentsHubViewModelFactory
import com.example.feature.documents.presentation.DocumentsUiEvent

@Composable
fun DocumentsHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexDocumentsRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedDocumentsRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val factory = remember(repository) { DocumentsHubViewModelFactory(repository) }
  val viewModel: DocumentsHubViewModel = viewModel(key = "documents_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var toastFeedback by remember { mutableStateOf<DocumentsUiEvent.Feedback?>(null) }
  var signedUrlBanner by remember { mutableStateOf<DocumentsUiEvent.SignedUrlReady?>(null) }
  var templatePreviewBanner by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    signedUrlBanner = null
    templatePreviewBanner = null
    viewModel.initialize(actor, accessTokenProvider)
  }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      when (ev) {
        is DocumentsUiEvent.Feedback -> toastFeedback = ev
        is DocumentsUiEvent.SignedUrlReady -> signedUrlBanner = ev
        is DocumentsUiEvent.TemplatePreviewReady -> templatePreviewBanner = ev.previewText
      }
    }
  }

  DocumentsHubScreen(
    actor = actor,
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    transientFeedback = toastFeedback?.message,
    isErrorFeedback = toastFeedback?.isError == true,
    signedUrlBanner = signedUrlBanner,
    templatePreviewText = templatePreviewBanner,
    onDismissFeedback = { toastFeedback = null },
    onDismissSignedUrl = { signedUrlBanner = null },
    onDismissTemplatePreview = { templatePreviewBanner = null },
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onUploadUrl = { docId, ownerId, catId, title, desc, num, tags, exp, fn, mime, size, reason ->
      viewModel.requestUploadUrl(actor, docId, ownerId, catId, title, desc, num, tags, exp, fn, mime, size, reason)
    },
    onDownloadUrl = { entityType, entityId -> viewModel.requestDownloadUrl(actor, entityType, entityId) },
    onVerifyDoc = { doc, decision, notes -> viewModel.verifyDocument(actor, doc, decision, notes) },
    onRetentionAction = { doc, action, reason -> viewModel.retentionAction(actor, doc, action, reason) },
    onProcessReminders = { viewModel.processReminders(actor) },
    onCreateContract = { empId, num, cat, start, end, pos, loc, sum, dur, prob, seq, legal ->
      viewModel.upsertContract(actor, null, empId, num, cat, start, end, pos, loc, sum, dur, prob, seq, null, legal)
    },
    onTransitionContract = { c, target, dec, role, notes -> viewModel.transitionContract(actor, c, target, dec, role, notes) },
    onCreateAmendment = { c, num, rsn, cl, prev, nw, eff -> viewModel.createAmendment(actor, c.id, num, rsn, cl, prev, nw, eff) },
    onRequestSignature = { c, sigName, sigRole, prov -> viewModel.requestSignature(actor, c.id, sigName, sigRole, prov) },
    onRecordRenewal = { c, rec, note -> viewModel.recordRenewal(actor, c.id, rec, note) },
    onGenerateTemplate = { tpl, empId, num, eff, sig -> viewModel.generateFromTemplate(actor, tpl.id, empId, num, eff, sig) },
    onBack = onBack,
  )
}

@Composable
fun DocumentsHubScreen(
  actor: AttendanceActorContext,
  snapshot: DocumentsHubSnapshot,
  syncState: DocumentsSyncState,
  realtimeState: RealtimeConnectionState,
  isStale: Boolean,
  activeFilter: DocumentsFilter = DocumentsFilter(),
  transientFeedback: String? = null,
  isErrorFeedback: Boolean = false,
  signedUrlBanner: DocumentsUiEvent.SignedUrlReady? = null,
  templatePreviewText: String? = null,
  onDismissFeedback: () -> Unit = {},
  onDismissSignedUrl: () -> Unit = {},
  onDismissTemplatePreview: () -> Unit = {},
  onRefresh: () -> Unit = {},
  onApplyFilter: (DocumentsFilter) -> Unit = {},
  onSaveSettings: (DocumentTenantSettings) -> Unit = {},
  onUploadUrl: (String?, String?, String?, String, String, String, List<String>, String?, String, String, Long, String) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onDownloadUrl: (String, String) -> Unit = { _, _ -> },
  onVerifyDoc: (EmployeeDocumentItem, DocVerificationStatus, String) -> Unit = { _, _, _ -> },
  onRetentionAction: (EmployeeDocumentItem, String, String) -> Unit = { _, _, _ -> },
  onProcessReminders: () -> Unit = {},
  onCreateContract: (String, String, ContractCategory, String, String?, String, String, String, Int?, String?, Int, Boolean) -> Unit = { _, _, _, _, _, _, _, _, _, _, _, _ -> },
  onTransitionContract: (EmploymentContractItem, ContractStatus, String, String, String) -> Unit = { _, _, _, _, _ -> },
  onCreateAmendment: (EmploymentContractItem, String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onRequestSignature: (EmploymentContractItem, String, String, String) -> Unit = { _, _, _, _ -> },
  onRecordRenewal: (EmploymentContractItem, RenewalRecommendation, String) -> Unit = { _, _, _ -> },
  onGenerateTemplate: (DocumentTemplateItem, String, String, String, String) -> Unit = { _, _, _, _, _ -> },
  onBack: () -> Unit,
) {
  BackHandler { onBack() }
  val safe = remember(actor.role, actor.employeeId, snapshot) {
    DocumentsRoleGuard.redactSnapshot(actor.role, actor.employeeId, snapshot)
  }
  val perms = safe.permissions

  var selectedTab by remember { mutableIntStateOf(0) }
  var showSettings by remember { mutableStateOf(false) }
  var showUploadDialog by remember { mutableStateOf(false) }
  var newVersionDoc by remember { mutableStateOf<EmployeeDocumentItem?>(null) }
  var verifyTarget by remember { mutableStateOf<EmployeeDocumentItem?>(null) }
  var retentionTarget by remember { mutableStateOf<EmployeeDocumentItem?>(null) }
  var showCreateContract by remember { mutableStateOf(false) }
  var transitionTarget by remember { mutableStateOf<EmploymentContractItem?>(null) }
  var amendmentTarget by remember { mutableStateOf<EmploymentContractItem?>(null) }
  var signatureTarget by remember { mutableStateOf<EmploymentContractItem?>(null) }
  var renewalTarget by remember { mutableStateOf<EmploymentContractItem?>(null) }
  var generateTemplateTarget by remember { mutableStateOf<DocumentTemplateItem?>(null) }

  LaunchedEffect(actor.tenantId) {
    showSettings = false; showUploadDialog = false; newVersionDoc = null
    verifyTarget = null; retentionTarget = null; showCreateContract = false
    transitionTarget = null; amendmentTarget = null; signatureTarget = null
    renewalTarget = null; generateTemplateTarget = null
  }

  val tabs = remember(perms.isHrAdmin, perms.canViewAnalytics) {
    buildList {
      add(NexTabItem(id = "docs", label = "Dokumen"))
      add(NexTabItem(id = "contracts", label = "Kontrak"))
      if (perms.isHrAdmin) add(NexTabItem(id = "templates", label = "Template"))
      if (perms.canViewAnalytics) add(NexTabItem(id = "analytics", label = "Analitik"))
    }
  }
  if (selectedTab >= tabs.size) selectedTab = 0

  Surface(
    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      NexTopBar(title = "Dokumen & Kontrak Kerja", onRefreshClick = onRefresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("documents_back_btn")) {
          Text("← Kembali")
        }
        Text(
          actor.companyName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (perms.isHrAdmin) {
          TextButton(onClick = { showSettings = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("documents_settings_btn")) {
            Text("Kebijakan")
          }
        }
      }

      if (syncState is DocumentsSyncState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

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

      if (syncState is DocumentsSyncState.Error) {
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
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp)) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
              transientFeedback,
              style = MaterialTheme.typography.bodySmall,
              color = if (isErrorFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismissFeedback, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      if (signedUrlBanner != null) {
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp).testTag("documents_signed_url_banner")) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Signed URL (${signedUrlBanner.purpose}) • TTL ${signedUrlBanner.result.ttlSeconds} detik", style = MaterialTheme.typography.labelMedium)
              Text(signedUrlBanner.result.signedUrl.take(72) + "...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onDismissSignedUrl, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      if (!templatePreviewText.isNullOrBlank()) {
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp)) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Pratinjau Draf Template (DRAFT)", style = MaterialTheme.typography.labelMedium)
              Text(templatePreviewText.take(220), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismissTemplatePreview, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      NexTabRow(
        tabs = tabs,
        selectedTabId = tabs[selectedTab].id,
        onSelectTab = { id -> selectedTab = tabs.indexOfFirst { it.id == id }.coerceAtLeast(0) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
      )

      when (tabs[selectedTab].id) {
        "docs" -> DocumentsListTab(
          documents = safe.documents,
          permissions = perms,
          activeFilter = activeFilter,
          signedUrlTtlSeconds = safe.settings.signedUrlTtlSeconds,
          onApplyFilter = onApplyFilter,
          onUploadNewClick = { newVersionDoc = null; showUploadDialog = true },
          onNewVersionClick = { newVersionDoc = it; showUploadDialog = true },
          onDownloadClick = { onDownloadUrl("DOCUMENT", it.id) },
          onVerifyClick = { verifyTarget = it },
          onRetentionClick = { retentionTarget = it },
          onProcessRemindersClick = onProcessReminders,
        )
        "contracts" -> DocumentsContractsTab(
          contracts = safe.contracts,
          amendments = safe.amendments,
          signatures = safe.signatures,
          permissions = perms,
          settings = safe.settings,
          onCreateContractClick = { showCreateContract = true },
          onTransitionClick = { transitionTarget = it },
          onAmendmentClick = { amendmentTarget = it },
          onSignatureClick = { signatureTarget = it },
          onRenewalClick = { renewalTarget = it },
          onDownloadContractClick = { onDownloadUrl("CONTRACT", it.id) },
        )
        "templates" -> DocumentsTemplatesRetentionTab(
          templates = safe.templates,
          retentionPolicies = safe.retentionPolicies,
          regulatoryReferences = safe.regulatoryReferences,
          onGenerateClick = { generateTemplateTarget = it },
        )
        "analytics" -> DocumentsAnalyticsTab(analytics = safe.analytics)
      }
    }
  }

  if (showSettings) {
    DocumentSettingsDialog(initial = safe.settings, onDismiss = { showSettings = false }, onSave = onSaveSettings)
  }
  if (showUploadDialog) {
    UploadDocumentDialog(
      existingDoc = newVersionDoc,
      categories = safe.categories,
      employees = safe.employees,
      isHrAdmin = perms.isHrAdmin,
      onDismiss = { showUploadDialog = false; newVersionDoc = null },
      onSubmit = onUploadUrl,
    )
  }
  verifyTarget?.let { doc ->
    VerifyDocumentDialog(doc = doc, onDismiss = { verifyTarget = null }, onSubmit = { d, n -> onVerifyDoc(doc, d, n) })
  }
  retentionTarget?.let { doc ->
    RetentionActionDialog(doc = doc, onDismiss = { retentionTarget = null }, onSubmit = { a, r -> onRetentionAction(doc, a, r) })
  }
  if (showCreateContract) {
    CreateContractDialog(
      employees = safe.employees,
      defaultLegalReview = safe.settings.legalReviewRequiredForPkwt,
      onDismiss = { showCreateContract = false },
      onSubmit = onCreateContract,
    )
  }
  transitionTarget?.let { c ->
    ContractTransitionDialog(contract = c, onDismiss = { transitionTarget = null }, onSubmit = { st, d, role, n -> onTransitionContract(c, st, d, role, n) })
  }
  amendmentTarget?.let { c ->
    CreateAmendmentDialog(contract = c, onDismiss = { amendmentTarget = null }, onSubmit = { num, rsn, cl, prev, nw, eff -> onCreateAmendment(c, num, rsn, cl, prev, nw, eff) })
  }
  signatureTarget?.let { c ->
    RequestSignatureDialog(contract = c, defaultProvider = safe.settings.signatureProviderCode, onDismiss = { signatureTarget = null }, onSubmit = { nm, r, p -> onRequestSignature(c, nm, r, p) })
  }
  renewalTarget?.let { c ->
    RenewalProposalDialog(contract = c, onDismiss = { renewalTarget = null }, onSubmit = { rec, note -> onRecordRenewal(c, rec, note) })
  }
  generateTemplateTarget?.let { tpl ->
    GenerateTemplateDialog(template = tpl, employees = safe.employees, onDismiss = { generateTemplateTarget = null }, onSubmit = { emp, num, eff, sig -> onGenerateTemplate(tpl, emp, num, eff, sig) })
  }
}
