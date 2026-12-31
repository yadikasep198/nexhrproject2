package com.example.feature.regulatory.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexCheckbox
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.regulatory.core.data.RegulatoryEvidenceGateway
import com.example.feature.regulatory.core.domain.RegulatoryCategory
import com.example.feature.regulatory.core.domain.RegulatoryContext
import com.example.feature.regulatory.core.domain.RegulatoryPermissions
import com.example.feature.regulatory.core.domain.VerificationStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegulatoryIntelligenceScreen(
  context: RegulatoryContext,
  viewModel: RegulatoryViewModel,
  onBack: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  evidenceGateway: RegulatoryEvidenceGateway? = null,
) {
  LaunchedEffect(context) { viewModel.setContext(context) }
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val snackbarHostState = remember { SnackbarHostState() }

  var selectedTab by remember { mutableStateOf("ringkasan") }
  var searchQuery by remember { mutableStateOf("") }
  var showRegisterSheet by remember { mutableStateOf(false) }

  if (onBack != null) BackHandler(onBack = onBack)

  LaunchedEffect(state.feedbackMessage) {
    val msg = state.feedbackMessage
    if (msg != null) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearFeedback()
    }
  }

  Scaffold(
    modifier = modifier.fillMaxSize().background(NexColors.Background),
    containerColor = NexColors.Background,
    snackbarHost = { SnackbarHost(snackbarHostState) { data -> NexSnackbar(data) } },
  ) { padding ->
    Column(modifier = Modifier.fillMaxSize().padding(padding)) {
      NexTopBar(title = "Regulatory Intelligence ID", onRefreshClick = viewModel::refreshAll)
      if (onBack != null) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding), horizontalArrangement = Arrangement.Start) {
          NexSecondaryButton("<- Kembali", onBack, testTag = "reg_back_btn")
        }
      }

      if (state.accessDeniedMessage != null) {
        NexCard(
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("reg_access_denied_card"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(14.dp),
        ) {
          Text(state.accessDeniedMessage ?: "", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
        return@Column
      }

      NexTabRow(
        tabs =
          listOfNotNull(
            NexTabItem("ringkasan", "Ringkasan"),
            NexTabItem("registri", "Registri", state.sources.size),
            NexTabItem("dampak", "Dampak", state.impacts.size),
            NexTabItem("aksi", "Aksi & AI", state.actions.size),
            if (state.context.hasPermission(RegulatoryPermissions.IMPACT_VIEW_ALL) ||
              state.context.hasPermission(RegulatoryPermissions.IMPACT_MANAGE)) NexTabItem("bukti", "Bukti") else null,
            NexTabItem("riwayat", "Riwayat"),
          ),
        selectedTabId = selectedTab,
        onSelectTab = { selectedTab = it },
        modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
      )

      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("reg_main_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when (selectedTab) {
          "ringkasan" -> {
            item {
              NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
                Text(
                  "Bukan sertifikasi kepatuhan hukum. Seluruh sumber awal berstatus Menunggu Verifikasi & Monitoring Manual (otomatis belum aktif). Tidak ada persentase kepatuhan karangan.",
                  style = MaterialTheme.typography.bodySmall,
                  color = NexColors.TextPrimary,
                )
              }
            }
            state.metrics?.let { m ->
              item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  NexSectionHeader(title = "Metrik Riil Registri & Tinjauan")
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegMetricTile("Total Regulasi", "${m.totalRegistered}", Modifier.weight(1f)) { selectedTab = "registri" }
                    RegMetricTile("Terverifikasi", "${m.verifiedCount}", Modifier.weight(1f)) { selectedTab = "registri" }
                    RegMetricTile("Pending Verif.", "${m.pendingVerificationCount}", Modifier.weight(1f)) { selectedTab = "registri" }
                  }
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegMetricTile("Perubahan Baru", "${m.recentlyChangedCount}", Modifier.weight(1f)) { selectedTab = "riwayat" }
                    RegMetricTile("Perlu Review", "${m.requiringReviewCount}", Modifier.weight(1f)) { selectedTab = "dampak" }
                    RegMetricTile("Aksi Terbuka", "${m.openActionsCount}", Modifier.weight(1f)) { selectedTab = "aksi" }
                  }
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RegMetricTile("Review Selesai", "${m.completedReviewsCount}", Modifier.weight(1f)) { selectedTab = "dampak" }
                    RegMetricTile("Efektif Akan Datang", "${m.upcomingEffectiveCount}", Modifier.weight(1f)) { selectedTab = "registri" }
                  }
                }
              }
            }
          }

          "registri" -> {
            item {
              Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                NexSearchField(searchQuery, { searchQuery = it }, placeholder = "Cari nomor/judul regulasi...", modifier = Modifier.weight(1f))
                if (state.context.hasPermission(RegulatoryPermissions.REGISTRY_MANAGE) || state.context.hasPermission(RegulatoryPermissions.CHANGE_REGISTER)) {
                  NexPrimaryButton("+ Sumber", { showRegisterSheet = true }, testTag = "reg_add_source_btn")
                }
              }
            }
            val list = state.sources.filter {
              searchQuery.isBlank() || it.regulationNumber.contains(searchQuery, true) || it.title.contains(searchQuery, true)
            }
            items(list, key = { it.id }) { src ->
              val vStyle = when (src.verificationStatus) {
                VerificationStatus.VERIFIED -> NexBadgeStyle.Success
                VerificationStatus.MANUALLY_REVIEWED -> NexBadgeStyle.Info
                else -> NexBadgeStyle.Warning
              }
              NexCard(modifier = Modifier.fillMaxWidth().testTag("reg_src_${src.id}"), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(src.regulationNumber, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    NexStatusBadge(src.verificationStatus.label, vStyle)
                  }
                  Text(src.title, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("${src.category.label} • ${src.issuingInstitution} • Efektif ${src.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  Text("Versi: ${src.versionLabel} • Status: ${src.currentStatus.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                  Text("${src.monitoringMode.label} • Terakhir verifikasi: ${src.lastVerifiedAtIso ?: "Belum pernah"}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  if (src.relationships.isNotEmpty()) {
                    src.relationships.forEach { rel ->
                      Text("Relasi: ${rel.relationType.label} ${rel.relatedRegulationNumber}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                    }
                  }
                  if (src.versions.size > 1) {
                    Text("Riwayat versi tersimpan: ${src.versions.size} versi (historis tidak ditimpa)", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  }
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.context.canVerifySource && src.verificationStatus != VerificationStatus.VERIFIED) {
                      NexOutlinedButton("Tinjau Manual", { viewModel.verifySource(src.id, VerificationStatus.MANUALLY_REVIEWED) }, modifier = Modifier.weight(1f))
                    }
                    if (state.context.hasPermission(RegulatoryPermissions.AI_ANALYSIS_REQUEST)) {
                      NexSecondaryButton("Analisis AI", { viewModel.requestAiAnalysis(src) }, modifier = Modifier.weight(1f))
                    }
                  }
                }
              }
            }
          }

          "dampak" -> {
            if (state.impacts.isEmpty()) {
              item {
                NexCard(contentPadding = PaddingValues(14.dp)) {
                  Text("Tidak ada penilaian dampak yang tersedia untuk scope peran Anda.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
              }
            }
            items(state.impacts, key = { it.id }) { imp ->
              NexCard(modifier = Modifier.fillMaxWidth().testTag("reg_imp_${imp.id}"), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("${imp.regulationNumber} • ${imp.targetModule}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    NexStatusBadge(imp.status.label, NexBadgeStyle.Info)
                  }
                  Text(imp.affectedBusinessProcess, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                  Text("Kebijakan saat ini: ${imp.currentCompanyPolicyRef}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  Text("Catatan: ${imp.potentialDiscrepancy}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("Tindakan: ${imp.recommendedAction} • PIC: ${imp.responsibleRole}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                }
              }
            }
          }

          "aksi" -> {
            item { NexSectionHeader(title = "Analisis Awal AI (Traceable Provenance)") }
            items(state.analyses, key = { it.id }) { anl ->
              NexCard(
                modifier = Modifier.fillMaxWidth().testTag("reg_anl_${anl.id}"),
                backgroundColor = NexColors.InfoContainer,
                borderColor = NexColors.InfoBorder,
                contentPadding = PaddingValues(12.dp),
              ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text("${anl.regulationNumber} (${anl.regulationVersion})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  NexStatusBadge(anl.humanVerificationStatus.label, NexBadgeStyle.Warning)
                  Text(anl.summaryPlainLanguage, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                  Text("Sumber: ${anl.documentReference} • Pasal: ${anl.articleReference}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
                  Text("Keterbatasan: ${anl.limitations}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
            item { NexSectionHeader(title = "Action Center Review Regulasi") }
            items(state.actions, key = { it.id }) { act ->
              NexCard(modifier = Modifier.fillMaxWidth().testTag("reg_act_${act.id}"), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(act.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    NexStatusBadge(if (act.isApproved) "Disetujui" else act.priority.label, if (act.isApproved) NexBadgeStyle.Success else NexBadgeStyle.Warning)
                  }
                  Text("Tahap: ${act.stageLabel} • PIC: ${act.assignedReviewer} • Batas: ${act.dueDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                  act.checklist.forEachIndexed { idx, (label, checked) ->
                    NexCheckbox(checked, { viewModel.toggleChecklist(act.id, idx) }, label, enabled = state.context.hasPermission(RegulatoryPermissions.ACTION_MANAGE))
                  }
                  if (state.context.hasPermission(RegulatoryPermissions.REVIEW_APPROVE) && !act.isApproved) {
                    NexPrimaryButton("Setujui Internal", { viewModel.approveAction(act.id) }, modifier = Modifier.fillMaxWidth())
                  }
                }
              }
            }
          }

          "bukti" -> {
            item {
              if (evidenceGateway != null) {
                RegulatoryEvidencePanel(context = state.context, gateway = evidenceGateway)
              } else {
                NexCard(contentPadding = PaddingValues(14.dp)) {
                  Text("Layanan bukti kepatuhan belum tersedia.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
              }
            }
          }

          "riwayat" -> {
            item { NexSectionHeader(title = "Notifikasi Regulasi") }
            items(state.notifications, key = { it.id }) { n ->
              NexCard(contentPadding = PaddingValues(12.dp)) {
                Text(n.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text(n.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
            item { NexSectionHeader(title = "Perubahan Terdeteksi & Audit Log") }
            items(state.changeEvents, key = { it.id }) { ev ->
              NexCard(contentPadding = PaddingValues(12.dp)) {
                Text("${ev.regulationNumber} (${ev.detectedAtIso})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text(ev.changeSummary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Metode: ${ev.detectionSource}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
              }
            }
            items(state.auditLogs, key = { it.id }) { aud ->
              NexCard(contentPadding = PaddingValues(12.dp)) {
                Text("${aud.action} • ${aud.targetSummary}", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                Text("${aud.actorName} (${aud.actorRole}) • ${aud.timestampIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }
      }
    }
  }

  if (showRegisterSheet) {
    var num by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var inst by remember { mutableStateOf("") }
    var eff by remember { mutableStateOf("2026-12-27") }
    var url by remember { mutableStateOf("") }
    NexBottomSheet(onDismissRequest = { showRegisterSheet = false }) {
      Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Daftarkan Sumber Regulasi (Manual)", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexTextField(num, { num = it }, "Nomor Regulasi")
        NexTextField(title, { title = it }, "Judul Regulasi")
        NexTextField(inst, { inst = it }, "Instansi Penerbit")
        NexTextField(eff, { eff = it }, "Tanggal Efektif (YYYY-MM-DD)")
        NexTextField(url, { url = it }, "URL Resmi HTTPS (kosongkan jika belum ada)")
        NexPrimaryButton(
          "Simpan Sumber Manual",
          onClick = {
            viewModel.registerManualSource(num, title, inst, RegulatoryCategory.KETENAGAKERJAAN, eff, url.ifBlank { null }, "Registrasi Manual Reviewer")
            showRegisterSheet = false
          },
          modifier = Modifier.fillMaxWidth(),
        )
      }
    }
  }
}

@Composable
private fun RegMetricTile(label: String, value: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
  NexCard(modifier = modifier, contentPadding = PaddingValues(10.dp), onClick = onClick) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
      Text(value, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
      Text(label, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted, maxLines = 1)
    }
  }
}
