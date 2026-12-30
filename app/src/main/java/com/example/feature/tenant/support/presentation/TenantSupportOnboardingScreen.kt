package com.example.feature.tenant.support.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.tenant.support.domain.CustomerOnboardingStage
import com.example.feature.tenant.support.domain.FeedbackCategory
import com.example.feature.tenant.support.domain.ImportJobStatus
import com.example.feature.tenant.support.domain.IndustryTemplateType
import com.example.feature.tenant.support.domain.OnboardingSupportSnapshot
import com.example.feature.tenant.support.domain.OnboardingTaskStatus
import com.example.feature.tenant.support.domain.SupportTicketStatus
import com.example.feature.tenant.support.domain.TicketPriority

/**
 * Full-screen Customer Onboarding, CSV Migration, Help Center & Support Ticket hub
 * for Tenant Owner / Admin (Phase 10F). Scoped strictly to a single tenant —
 * zero internal NexHR notes, internal CSM profiles, or Platform Super Admin UI.
 */
@Composable
fun TenantSupportOnboardingScreen(
  snapshot: OnboardingSupportSnapshot?,
  canManageCompany: Boolean,
  canManageUsers: Boolean,
  initialTab: String = "onboarding",
  onToggleStage: (CustomerOnboardingStage, Boolean) -> Unit,
  onApplyTemplate: (IndustryTemplateType, List<String>) -> Unit,
  onCompleteTask: (String, OnboardingTaskStatus) -> Unit,
  onRunCsvImport: (String, String, String) -> Unit,
  onSearchKb: (String) -> Unit,
  onKbHelpful: (String, Boolean) -> Unit,
  onCreateTicket: (String, String, String, TicketPriority) -> Unit,
  onReplyTicket: (String, String) -> Unit,
  onCloseTicket: (String, Int) -> Unit,
  onSubmitFeedback: (FeedbackCategory, Int?, String) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)

  var selectedTab by remember { mutableStateOf(initialTab) }
  var showTip by remember { mutableStateOf(true) }
  var kbQuery by remember { mutableStateOf("") }
  var csvDraft by remember {
    mutableStateOf(
      "employee_code,full_name,email,department,join_date\n" +
        "EMP-102,Siti Rahmawati,siti.r@nexhr-demo.local,Operasional,2026-12-01\n" +
        "EMP-103,Dian Permata,email-salah,Keuangan,2026-12-01"
    )
  }
  var ticketSubject by remember { mutableStateOf("") }
  var ticketDesc by remember { mutableStateOf("") }
  var replyText by remember { mutableStateOf("") }
  var feedbackText by remember { mutableStateOf("") }

  Column(
    modifier = modifier.fillMaxSize().background(NexColors.Background).statusBarsPadding(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 4.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("onb_support_back_btn")) {
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
          contentDescription = "Kembali",
          tint = NexColors.TextPrimary,
        )
      }
      Text(
        text = "Onboarding & Bantuan",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
        modifier = Modifier.weight(1f),
      )
    }
    NexTabRow(
      tabs =
        listOf(
          NexTabItem("onboarding", "Onboarding"),
          NexTabItem("impor", "Impor Data"),
          NexTabItem("bantuan", "Bantuan"),
          NexTabItem("tiket", "Tiket", snapshot?.tickets?.count { it.status != SupportTicketStatus.CLOSED } ?: 0),
        ),
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
    )

    if (snapshot == null) {
      Column(modifier = Modifier.padding(NexSpacing.ScreenPadding)) {
        NexCard(
          backgroundColor = NexColors.InfoContainer,
          borderColor = NexColors.InfoBorder,
          contentPadding = PaddingValues(14.dp),
          modifier = Modifier.fillMaxWidth().testTag("onb_support_empty"),
        ) {
          Text(
            "Data onboarding & dukungan sedang dimuat.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
      }
      return@Column
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("onb_support_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (showTip) {
        val tip =
          snapshot.contextualTips.firstOrNull {
            when (selectedTab) {
              "impor" -> it.featureKey == "import"
              "tiket" -> it.featureKey == "permissions"
              else -> it.featureKey == "onboarding"
            }
          }
        if (tip != null) {
          item(key = "ctx_tip") {
            NexCard(
              backgroundColor = NexColors.InfoContainer,
              borderColor = NexColors.InfoBorder,
              contentPadding = PaddingValues(12.dp),
              modifier = Modifier.fillMaxWidth().testTag("ctx_help_banner"),
            ) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(tip.title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(tip.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                NexOutlinedButton("Tutup", { showTip = false })
              }
            }
          }
        }
      }

      when (selectedTab) {
        "onboarding" -> {
          item(key = "journey_summary") {
            NexCard(modifier = Modifier.fillMaxWidth().testTag("onb_journey_card"), contentPadding = PaddingValues(14.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("Perjalanan Onboarding (16 Tahap)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge("${snapshot.completionPercent}%", if (snapshot.completionPercent >= 100) NexBadgeStyle.Success else NexBadgeStyle.Info)
                }
                LinearProgressIndicator(
                  progress = { snapshot.completionPercent / 100f },
                  modifier = Modifier.fillMaxWidth(),
                  color = NexColors.Primary,
                  trackColor = NexColors.Border,
                )
                snapshot.nextActionStage?.let { next ->
                  Text("Langkah berikutnya: ${next.order}. ${next.label} — ${next.actionHint}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
                Text(snapshot.backendStatusNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }

          item { NexSectionHeader(title = "Tugas Perusahaan (Milik Tenant)") }
          items(snapshot.customerTasks, key = { it.id }) { task ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("onb_task_${task.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(task.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(task.status.label, if (task.status == OnboardingTaskStatus.COMPLETED) NexBadgeStyle.Success else NexBadgeStyle.Warning)
                }
                Text("${task.ownership.label} • ${task.ownerLabel} • Jatuh tempo: ${task.dueDateLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
                if (canManageCompany && task.status != OnboardingTaskStatus.COMPLETED) {
                  NexOutlinedButton(
                    text = "Tandai Selesai",
                    onClick = { onCompleteTask(task.id, OnboardingTaskStatus.COMPLETED) },
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }

          item { NexSectionHeader(title = "Template Industri Opsional (Dapat Diedit)") }
          items(snapshot.templates.take(4), key = { it.code }) { tpl ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("onb_tpl_${tpl.code}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(tpl.industryName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  if (snapshot.appliedTemplateCode == tpl.code) {
                    NexStatusBadge("Diterapkan", NexBadgeStyle.Success)
                  }
                }
                Text("Saran departemen: ${tpl.suggestedDepartments.joinToString(", ")}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                Text(tpl.legalDisclaimer, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                if (canManageCompany) {
                  NexSecondaryButton(
                    text = "Terapkan Selektif (Tanpa Timpa)",
                    onClick = { onApplyTemplate(tpl, tpl.suggestedDepartments.take(3)) },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "onb_apply_${tpl.code}",
                  )
                }
              }
            }
          }

          item { NexSectionHeader(title = "Checklist Tahap Onboarding") }
          items(CustomerOnboardingStage.entries.toList(), key = { it.name }) { stage ->
            val done = stage in snapshot.completedStages
            NexCard(modifier = Modifier.fillMaxWidth().testTag("onb_stage_${stage.name}"), contentPadding = PaddingValues(12.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text("${stage.order}. ${stage.label}${if (stage.isOptional) " (Opsional)" else ""}", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                  Text(stage.actionHint, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
                }
                if (canManageCompany) {
                  NexOutlinedButton(
                    text = if (done) "Selesai" else "Tandai",
                    onClick = { onToggleStage(stage, !done) },
                  )
                } else {
                  NexStatusBadge(if (done) "Selesai" else "Belum", if (done) NexBadgeStyle.Success else NexBadgeStyle.Neutral)
                }
              }
            }
          }
        }

        "impor" -> {
          item(key = "import_header") {
            NexCard(modifier = Modifier.fillMaxWidth().testTag("csv_import_card"), contentPadding = PaddingValues(14.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Impor Master Karyawan (CSV)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("Format XLSX biner belum didukung di build Android ini (memerlukan parser server/library). Gunakan CSV RFC-4180.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                if (canManageUsers) {
                  NexTextField(csvDraft, { csvDraft = it }, "Konten CSV Karyawan")
                  NexPrimaryButton(
                    text = "Validasi & Impor Batch CSV",
                    onClick = { onRunCsvImport("karyawan-batch.csv", "Spreadsheet Manual", csvDraft) },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "csv_run_import_btn",
                  )
                } else {
                  Text("Mode Baca-Saja: Diperlukan izin tenant.user.manage untuk menjalankan impor.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                }
              }
            }
          }

          items(snapshot.importJobs, key = { it.id }) { job ->
            val style =
              when (job.status) {
                ImportJobStatus.COMPLETED -> NexBadgeStyle.Success
                ImportJobStatus.PARTIAL_FAILURE -> NexBadgeStyle.Warning
                else -> NexBadgeStyle.Error
              }
            NexCard(modifier = Modifier.fillMaxWidth().testTag("import_job_${job.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(job.sourceFilename, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(job.status.label, style)
                }
                Text("Masuk: ${job.importedRows} • Duplikat: ${job.duplicateRows} • Gagal: ${job.errorRows} dari ${job.totalRows} baris", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                job.records.filter { it.errors.isNotEmpty() }.take(3).forEach { err ->
                  Text("Baris ${err.rowNumber}: ${err.errors.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
                }
              }
            }
          }
        }

        "bantuan" -> {
          item(key = "kb_search") {
            NexSearchField(
              query = kbQuery,
              onQueryChange = {
                kbQuery = it
                onSearchKb(it)
              },
              placeholder = "Cari panduan setup, CSV, atau keamanan...",
              modifier = Modifier.fillMaxWidth(),
            )
          }
          items(snapshot.publishedArticles, key = { it.id }) { art ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("kb_article_${art.slug}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(art.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge("v${art.version} • ${art.status.label}", NexBadgeStyle.Info)
                }
                Text(art.category.label, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                Text(art.body, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  NexOutlinedButton("Membantu (${art.helpfulCount})", { onKbHelpful(art.id, true) })
                  NexOutlinedButton("Kurang (${art.notHelpfulCount})", { onKbHelpful(art.id, false) })
                }
              }
            }
          }
        }

        "tiket" -> {
          item(key = "new_ticket_form") {
            NexCard(modifier = Modifier.fillMaxWidth().testTag("support_create_ticket_card"), contentPadding = PaddingValues(14.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Buat Tiket Dukungan", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexTextField(ticketSubject, { ticketSubject = it }, "Subjek tiket (min 5 karakter)")
                NexTextField(ticketDesc, { ticketDesc = it }, "Deskripsi kendala (min 10 karakter)")
                NexPrimaryButton(
                  text = "Kirim Tiket",
                  onClick = {
                    if (ticketSubject.isNotBlank() && ticketDesc.isNotBlank()) {
                      onCreateTicket("ONBOARDING", ticketSubject, ticketDesc, TicketPriority.MEDIUM)
                      ticketSubject = ""
                      ticketDesc = ""
                    }
                  },
                  modifier = Modifier.fillMaxWidth(),
                  testTag = "support_submit_ticket_btn",
                )
              }
            }
          }

          items(snapshot.tickets, key = { it.id }) { tkt ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("support_ticket_${tkt.ticketNumber}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text("${tkt.ticketNumber} • ${tkt.subject}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(tkt.status.label, if (tkt.status == SupportTicketStatus.CLOSED) NexBadgeStyle.Neutral else NexBadgeStyle.Warning)
                }
                Text(tkt.slaTargetSummary, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                tkt.messages.forEach { msg ->
                  Text("${msg.authorName}: ${msg.body}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
                }
                if (tkt.status != SupportTicketStatus.CLOSED) {
                  NexTextField(replyText, { replyText = it }, "Tulis balasan ke tim dukungan")
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexSecondaryButton(
                      text = "Balas",
                      onClick = {
                        if (replyText.isNotBlank()) {
                          onReplyTicket(tkt.id, replyText)
                          replyText = ""
                        }
                      },
                      modifier = Modifier.weight(1f),
                    )
                    NexOutlinedButton(
                      text = "Tutup Tiket",
                      onClick = { onCloseTicket(tkt.id, tkt.revisionNumber) },
                      modifier = Modifier.weight(1f),
                    )
                  }
                }
              }
            }
          }

          item(key = "feedback_form") {
            NexCard(modifier = Modifier.fillMaxWidth().testTag("support_feedback_card"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Masukan Onboarding & Produk", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                NexTextField(feedbackText, { feedbackText = it }, "Bagikan masukan Anda...")
                NexOutlinedButton(
                  text = "Kirim Masukan",
                  onClick = {
                    if (feedbackText.isNotBlank()) {
                      onSubmitFeedback(FeedbackCategory.ONBOARDING, 5, feedbackText)
                      feedbackText = ""
                    }
                  },
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }
      }
    }
  }
}
