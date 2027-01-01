package com.example.feature.compliance.ui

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
import androidx.compose.ui.platform.LocalContext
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
import com.example.feature.compliance.AuditSeverity
import com.example.feature.compliance.AuditStatus
import com.example.feature.compliance.CapaStatus
import com.example.feature.compliance.ComplianceAuditItem
import com.example.feature.compliance.ComplianceCapaItem
import com.example.feature.compliance.ComplianceDomainCategory
import com.example.feature.compliance.ComplianceFilter
import com.example.feature.compliance.ComplianceHubSnapshot
import com.example.feature.compliance.ComplianceObligationItem
import com.example.feature.compliance.ComplianceObligationStatus
import com.example.feature.compliance.ComplianceRecurrence
import com.example.feature.compliance.ComplianceReportType
import com.example.feature.compliance.ComplianceRoleGuard
import com.example.feature.compliance.ComplianceSyncState
import com.example.feature.compliance.ComplianceTenantSettings
import com.example.feature.compliance.HrPolicyVersionItem
import com.example.feature.compliance.NexComplianceRepository
import com.example.feature.compliance.NexSharedComplianceRepositoryRegistry
import com.example.feature.compliance.PolicyAudienceScope
import com.example.feature.compliance.PolicyCategory
import com.example.feature.compliance.PolicyVersionStatus
import com.example.feature.compliance.RegulatoryImpactItem
import com.example.feature.compliance.domain.ComplianceExportResult
import com.example.feature.compliance.domain.ExportFormat
import com.example.feature.compliance.presentation.ComplianceHubViewModel
import com.example.feature.compliance.presentation.ComplianceHubViewModelFactory
import com.example.feature.compliance.presentation.ComplianceUiEvent
import java.io.File

@Composable
fun ComplianceHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexComplianceRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedComplianceRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val exportDir = remember(context) { File(context.cacheDir, "compliance_reports") }
  val factory = remember(repository) { ComplianceHubViewModelFactory(repository) }
  val viewModel: ComplianceHubViewModel = viewModel(key = "compliance_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var toastFeedback by remember { mutableStateOf<ComplianceUiEvent.Feedback?>(null) }
  var signedUrlBanner by remember { mutableStateOf<ComplianceUiEvent.SignedUrlReady?>(null) }
  var exportBanner by remember { mutableStateOf<ComplianceExportResult?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    signedUrlBanner = null
    exportBanner = null
    viewModel.initialize(actor, accessTokenProvider)
  }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      when (ev) {
        is ComplianceUiEvent.Feedback -> toastFeedback = ev
        is ComplianceUiEvent.SignedUrlReady -> signedUrlBanner = ev
        is ComplianceUiEvent.ReportExportReady -> exportBanner = ev.export
      }
    }
  }

  ComplianceHubScreen(
    actor = actor,
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    transientFeedback = toastFeedback?.message,
    isErrorFeedback = toastFeedback?.isError == true,
    signedUrlBanner = signedUrlBanner,
    exportBanner = exportBanner,
    onDismissFeedback = { toastFeedback = null },
    onDismissSignedUrl = { signedUrlBanner = null },
    onDismissExportBanner = { exportBanner = null },
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onCreateObligation = { code, title, desc, dom, ref, scope, empId, rec, due, sev ->
      viewModel.upsertObligation(actor, null, code, title, desc, dom, ref, scope, actor.departmentId, actor.branchId, empId, rec, due, 14, sev)
    },
    onUpdateObligationStatus = { ob, st, notes -> viewModel.updateObligationStatus(actor, ob, st, notes) },
    onUploadEvidence = { ob, title, fn, mime, sz -> viewModel.requestEvidenceUploadUrl(actor, "OBLIGATION", ob.id, title, fn, mime, sz) },
    onDownloadEvidence = { ev -> viewModel.requestEvidenceDownloadUrl(actor, ev.id) },
    onCreatePolicy = { code, title, cat, scope, sum, body, eff ->
      viewModel.upsertPolicy(actor, null, code, title, cat, scope, null, null, true, 12, sum, body, "Versi awal", eff, null)
    },
    onPublishPolicy = { pol, target -> viewModel.publishPolicyVersion(actor, pol.versionId, target) },
    onAcknowledgePolicy = { pol -> viewModel.acknowledgePolicyVersion(actor, pol.versionId) },
    onRegisterRegulatoryChange = { num, title, inst, sum, proc, act ->
      viewModel.registerRegulatoryChange(actor, num, title, inst, "KETENAGAKERJAAN", null, null, sum, proc, "HR", sum, act, null)
    },
    onUpdateRegulatoryImpact = { imp, st, note, act -> viewModel.updateRegulatoryImpact(actor, imp.id, st, note, act) },
    onCreateAudit = { code, title, scope, date ->
      viewModel.upsertAudit(actor, null, code, title, "INTERNAL_HR", scope, actor.departmentId, actor.branchId, date, AuditStatus.PLANNED, "")
    },
    onCreateFindingCapa = { aud, title, desc, sev, cTitle, cPlan ->
      viewModel.createFindingAndCapa(actor, aud.id, title, desc, sev, actor.employeeId, null, cTitle, cPlan)
    },
    onTransitionCapa = { capa, st, notes -> viewModel.transitionCapa(actor, capa, st, notes) },
    onProcessAlerts = { viewModel.processAlerts(actor) },
    onExportReport = { rt, fmt -> viewModel.exportReport(actor, rt, fmt, exportDir) },
    onBack = onBack,
  )
}

@Composable
fun ComplianceHubScreen(
  actor: AttendanceActorContext,
  snapshot: ComplianceHubSnapshot,
  syncState: ComplianceSyncState,
  realtimeState: RealtimeConnectionState,
  isStale: Boolean,
  activeFilter: ComplianceFilter = ComplianceFilter(),
  transientFeedback: String? = null,
  isErrorFeedback: Boolean = false,
  signedUrlBanner: ComplianceUiEvent.SignedUrlReady? = null,
  exportBanner: ComplianceExportResult? = null,
  onDismissFeedback: () -> Unit = {},
  onDismissSignedUrl: () -> Unit = {},
  onDismissExportBanner: () -> Unit = {},
  onRefresh: () -> Unit = {},
  onApplyFilter: (ComplianceFilter) -> Unit = {},
  onSaveSettings: (ComplianceTenantSettings) -> Unit = {},
  onCreateObligation: (String, String, String, ComplianceDomainCategory, String, String, String?, ComplianceRecurrence, String, String) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
  onUpdateObligationStatus: (ComplianceObligationItem, ComplianceObligationStatus, String) -> Unit = { _, _, _ -> },
  onUploadEvidence: (ComplianceObligationItem, String, String, String, Long) -> Unit = { _, _, _, _, _ -> },
  onDownloadEvidence: (com.example.feature.compliance.ComplianceEvidenceItem) -> Unit = {},
  onCreatePolicy: (String, String, PolicyCategory, PolicyAudienceScope, String, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onPublishPolicy: (HrPolicyVersionItem, PolicyVersionStatus) -> Unit = { _, _ -> },
  onAcknowledgePolicy: (HrPolicyVersionItem) -> Unit = {},
  onRegisterRegulatoryChange: (String, String, String, String, String, String) -> Unit = { _, _, _, _, _, _ -> },
  onUpdateRegulatoryImpact: (RegulatoryImpactItem, String, String, String) -> Unit = { _, _, _, _ -> },
  onCreateAudit: (String, String, String, String) -> Unit = { _, _, _, _ -> },
  onCreateFindingCapa: (ComplianceAuditItem, String, String, AuditSeverity, String, String) -> Unit = { _, _, _, _, _, _ -> },
  onTransitionCapa: (ComplianceCapaItem, CapaStatus, String) -> Unit = { _, _, _ -> },
  onProcessAlerts: () -> Unit = {},
  onExportReport: (ComplianceReportType, ExportFormat) -> Unit = { _, _ -> },
  onBack: () -> Unit,
) {
  BackHandler { onBack() }
  val safe = remember(actor.role, actor.employeeId, actor.departmentId, actor.branchId, snapshot) {
    ComplianceRoleGuard.redactSnapshot(actor.role, actor.employeeId, actor.departmentId, actor.branchId, snapshot)
  }
  val perms = safe.permissions

  var selectedTab by remember { mutableIntStateOf(0) }
  var showSettings by remember { mutableStateOf(false) }
  var showCreateObligation by remember { mutableStateOf(false) }
  var statusObligationTarget by remember { mutableStateOf<ComplianceObligationItem?>(null) }
  var uploadEvidenceTarget by remember { mutableStateOf<ComplianceObligationItem?>(null) }
  var showCreatePolicy by remember { mutableStateOf(false) }
  var showRegisterReg by remember { mutableStateOf(false) }
  var impactTarget by remember { mutableStateOf<RegulatoryImpactItem?>(null) }
  var showCreateAudit by remember { mutableStateOf(false) }
  var findingAuditTarget by remember { mutableStateOf<ComplianceAuditItem?>(null) }
  var capaTarget by remember { mutableStateOf<ComplianceCapaItem?>(null) }

  LaunchedEffect(actor.tenantId) {
    showSettings = false; showCreateObligation = false; statusObligationTarget = null
    uploadEvidenceTarget = null; showCreatePolicy = false; showRegisterReg = false
    impactTarget = null; showCreateAudit = false; findingAuditTarget = null; capaTarget = null
  }

  val tabs = remember(perms.canViewDashboard, perms.isHrStaff, perms.canManageRegulatory, perms.canManageAudits) {
    buildList {
      if (perms.canViewDashboard) add(NexTabItem(id = "dashboard", label = "Dasbor"))
      add(NexTabItem(id = "obligations", label = "Kewajiban"))
      add(NexTabItem(id = "policies", label = "Kebijakan HR"))
      if (perms.isHrStaff || perms.canManageRegulatory) add(NexTabItem(id = "regulatory", label = "Regulasi"))
      if (perms.isHrStaff || perms.canManageAudits || safe.capas.isNotEmpty()) add(NexTabItem(id = "audits", label = "Audit & CAPA"))
    }
  }
  if (selectedTab >= tabs.size) selectedTab = 0

  Surface(
    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      NexTopBar(title = "Kepatuhan & Tata Kelola HR", onRefreshClick = onRefresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_back_btn")) {
          Text("← Kembali")
        }
        Text(
          actor.companyName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (perms.isComplianceOfficer) {
          TextButton(onClick = { showSettings = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("compliance_settings_btn")) {
            Text("Pengaturan")
          }
        }
      }

      if (syncState is ComplianceSyncState.Loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        NexStatusBadge(
          text = "Realtime: ${realtimeState.label}",
          style = if (realtimeState == RealtimeConnectionState.CONNECTED) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
        )
        if (perms.isComplianceOfficer) NexStatusBadge(text = "Compliance Officer", style = NexBadgeStyle.Info)
        if (isStale) NexStatusBadge(text = "Data perlu disegarkan", style = NexBadgeStyle.Warning)
      }

      if (syncState is ComplianceSyncState.Error) {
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
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp).testTag("compliance_signed_url_banner")) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Signed URL (${signedUrlBanner.purpose}) • TTL ${signedUrlBanner.result.ttlSeconds} detik", style = MaterialTheme.typography.labelMedium)
              Text(signedUrlBanner.result.signedUrl.take(72) + "...", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismissSignedUrl, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
          }
        }
      }

      if (exportBanner != null) {
        NexCard(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp).testTag("compliance_export_banner")) {
          Row(horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
              Text("Ekspor ${exportBanner.format.name} Berhasil: ${exportBanner.fileName}", style = MaterialTheme.typography.labelMedium)
              Text("${exportBanner.rowCount} baris • ${exportBanner.byteCount} bytes • ${exportBanner.absolutePath}", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onDismissExportBanner, modifier = Modifier.heightIn(min = 48.dp)) { Text("Tutup") }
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
        "dashboard" -> ComplianceDashboardTab(
          metrics = safe.metrics,
          settings = safe.settings,
          permissions = perms,
          alerts = safe.alerts,
          onProcessAlertsClick = onProcessAlerts,
          onExportReportClick = onExportReport,
        )
        "obligations" -> ComplianceObligationsTab(
          obligations = safe.obligations,
          evidence = safe.evidence,
          permissions = perms,
          activeFilter = activeFilter,
          signedUrlTtlSeconds = safe.settings.signedUrlTtlSeconds,
          onApplyFilter = onApplyFilter,
          onCreateObligationClick = { showCreateObligation = true },
          onUpdateStatusClick = { statusObligationTarget = it },
          onUploadEvidenceClick = { uploadEvidenceTarget = it },
          onDownloadEvidenceClick = onDownloadEvidence,
        )
        "policies" -> CompliancePoliciesTab(
          policies = safe.policies,
          permissions = perms,
          onCreatePolicyClick = { showCreatePolicy = true },
          onPublishPolicyClick = onPublishPolicy,
          onAcknowledgePolicyClick = onAcknowledgePolicy,
        )
        "regulatory" -> ComplianceRegulatoryTab(
          impacts = safe.regulatoryImpacts,
          permissions = perms,
          onRegisterChangeClick = { showRegisterReg = true },
          onUpdateImpactClick = { impactTarget = it },
        )
        "audits" -> ComplianceAuditCapaTab(
          audits = safe.audits,
          findings = safe.findings,
          capas = safe.capas,
          permissions = perms,
          onCreateAuditClick = { showCreateAudit = true },
          onAddFindingClick = { findingAuditTarget = it },
          onTransitionCapaClick = { capaTarget = it },
        )
      }
    }
  }

  if (showSettings) ComplianceSettingsDialog(initial = safe.settings, onDismiss = { showSettings = false }, onSave = onSaveSettings)
  if (showCreateObligation) {
    CreateObligationDialog(
      employees = safe.employees,
      onDismiss = { showCreateObligation = false },
      onSubmit = onCreateObligation,
    )
  }
  statusObligationTarget?.let { ob ->
    UpdateObligationStatusDialog(
      obligation = ob,
      canVerify = perms.canVerifyObligations,
      onDismiss = { statusObligationTarget = null },
      onSubmit = { st, n -> onUpdateObligationStatus(ob, st, n) },
    )
  }
  uploadEvidenceTarget?.let { ob ->
    UploadComplianceEvidenceDialog(
      obligation = ob,
      onDismiss = { uploadEvidenceTarget = null },
      onSubmit = { t, fn, mime, sz -> onUploadEvidence(ob, t, fn, mime, sz) },
    )
  }
  if (showCreatePolicy) CreatePolicyDialog(onDismiss = { showCreatePolicy = false }, onSubmit = onCreatePolicy)
  if (showRegisterReg) RegisterRegulatoryChangeDialog(onDismiss = { showRegisterReg = false }, onSubmit = onRegisterRegulatoryChange)
  impactTarget?.let { imp ->
    UpdateRegulatoryImpactDialog(
      impact = imp,
      onDismiss = { impactTarget = null },
      onSubmit = { st, note, act -> onUpdateRegulatoryImpact(imp, st, note, act) },
    )
  }
  if (showCreateAudit) CreateAuditDialog(onDismiss = { showCreateAudit = false }, onSubmit = onCreateAudit)
  findingAuditTarget?.let { aud ->
    CreateFindingCapaDialog(
      audit = aud,
      onDismiss = { findingAuditTarget = null },
      onSubmit = { t, d, sev, cT, cP -> onCreateFindingCapa(aud, t, d, sev, cT, cP) },
    )
  }
  capaTarget?.let { capa ->
    TransitionCapaDialog(
      capa = capa,
      canClose = perms.isComplianceOfficer || perms.canManageAudits,
      onDismiss = { capaTarget = null },
      onSubmit = { st, n -> onTransitionCapa(capa, st, n) },
    )
  }
}
