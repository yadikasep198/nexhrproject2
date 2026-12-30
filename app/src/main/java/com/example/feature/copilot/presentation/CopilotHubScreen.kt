package com.example.feature.copilot.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexSnackbar
import com.example.core.designsystem.components.state.NexLoadingState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.copilot.core.domain.*

@Composable
fun CopilotHubScreen(
  context: CopilotContext,
  onBack: () -> Unit,
  initialTab: String = "chat",
  viewModel: CopilotViewModel = remember { CopilotViewModel() },
) {
  BackHandler(onBack = onBack)

  LaunchedEffect(context.tenantId, context.actorEmployeeId, context.role, context.pageContext) {
    viewModel.load(context)
  }

  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val tabs =
    remember(context.role) {
      buildList {
        add(NexTabItem("chat", "Asisten AI"))
        add(NexTabItem("sumber", "Sumber & RAG"))
        if (context.canViewGovernance) add(NexTabItem("tatakelola", "Tata Kelola AI"))
      }
    }
  var selectedTab by remember(initialTab, tabs) {
    mutableStateOf(if (tabs.any { it.id == initialTab }) initialTab else tabs.first().id)
  }
  val snackbarHostState = remember { SnackbarHostState() }

  LaunchedEffect(state.feedbackMessage) {
    state.feedbackMessage?.let {
      snackbarHostState.showSnackbar(it)
      viewModel.clearFeedback()
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize().background(NexColors.Surface).statusBarsPadding(),
    containerColor = NexColors.Background,
    snackbarHost = { SnackbarHost(snackbarHostState) { data -> NexSnackbar(data) } },
  ) { innerPadding ->
    Column(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
      NexTopBar(title = "NexHR AI Copilot", onRefreshClick = viewModel::refresh)
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(onClick = onBack, modifier = Modifier.testTag("cop_back_btn")) {
          Text("<- Kembali", color = NexColors.PrimaryDark, fontWeight = FontWeight.SemiBold)
        }
        NexStatusBadge("${context.role.displayName} • ${context.pageContext.label}", NexBadgeStyle.Info)
      }

      if (state.accessDeniedMessage != null || !context.canUseCopilot) {
        NexCard(
          backgroundColor = NexColors.ErrorContainer,
          borderColor = NexColors.Error,
          modifier = Modifier.fillMaxWidth().padding(NexSpacing.ScreenPadding).testTag("cop_access_denied_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Text("Akses Ditolak", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
          Text(state.accessDeniedMessage ?: "Peran tidak diizinkan menggunakan AI Copilot.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        }
        return@Column
      }

      Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
        NexTabRow(tabs = tabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("cop_tabs"))
      }
      Spacer(Modifier.height(6.dp))

      when (selectedTab) {
        "chat" -> ConversationTab(context, state, viewModel)
        "sumber" -> RagSourcesTab(state.bundle)
        else -> GovernanceTab(context, state.bundle, viewModel)
      }
    }
  }
}

@Composable
private fun ConversationTab(
  context: CopilotContext,
  state: CopilotUiState,
  viewModel: CopilotViewModel,
) {
  var inputPrompt by remember { mutableStateOf("") }
  val clipboard = LocalClipboardManager.current
  val bundle = state.bundle
  val activeConv = state.activeConversation

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("cop_chat_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Status Provider AI Eksternal", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          NexStatusBadge("BLOCKED", NexBadgeStyle.Warning)
        }
        Text(
          "Provider LLM eksternal & Supabase Edge Function belum dikonfigurasi pada environment ini (BLOCKED). " +
            "Saat ini berjalan menggunakan Grounding Lokal Terotorisasi (tanpa koneksi model eksternal dan tanpa API key di APK).",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
      }
    }

    // Conversation history selector & actions
    item {
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = false,
          onClick = viewModel::startNewConversation,
          label = { Text("+ Percakapan Baru") },
          modifier = Modifier.testTag("cop_new_conv_btn"),
        )
        bundle?.conversations.orEmpty().forEach { c ->
          FilterChip(
            selected = c.id == activeConv?.id,
            onClick = { viewModel.selectConversation(c.id) },
            label = { Text(c.title.take(18)) },
          )
        }
        if (activeConv != null) {
          TextButton(onClick = viewModel::clearActiveConversation, modifier = Modifier.testTag("cop_clear_btn")) {
            Text("Bersihkan", color = NexColors.TextSecondary)
          }
          TextButton(onClick = viewModel::deleteActiveConversation, modifier = Modifier.testTag("cop_delete_btn")) {
            Text("Hapus", color = NexColors.Error)
          }
        }
      }
    }

    // Suggested prompts for active role & page context
    if (bundle?.suggestedPrompts.orEmpty().isNotEmpty()) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          bundle!!.suggestedPrompts.forEachIndexed { idx, suggestion ->
            FilterChip(
              selected = false,
              onClick = { viewModel.sendPrompt(suggestion) },
              label = { Text(suggestion) },
              modifier = Modifier.testTag("cop_suggest_$idx"),
            )
          }
        }
      }
    }

    if (state.isGenerating) {
      item {
        NexCard(contentPadding = PaddingValues(12.dp)) {
          NexLoadingState(message = "Memeriksa izin, meminimalkan PII (UU PDP 27/2022), dan mengambil sumber terotorisasi...")
          Spacer(Modifier.height(6.dp))
          NexOutlinedButton("Hentikan Generasi", viewModel::stopGeneration, Modifier.fillMaxWidth().testTag("cop_stop_btn"))
        }
      }
    }

    if (state.errorMessage != null) {
      item {
        NexCard(backgroundColor = NexColors.ErrorContainer, borderColor = NexColors.Error, contentPadding = PaddingValues(12.dp)) {
          Text(state.errorMessage, style = MaterialTheme.typography.bodySmall, color = NexColors.Error)
          if (state.lastPrompt != null) {
            Spacer(Modifier.height(6.dp))
            NexOutlinedButton("Coba Lagi", viewModel::retryLastPrompt, Modifier.fillMaxWidth().testTag("cop_retry_btn"))
          }
        }
      }
    }

    items(activeConv?.messages.orEmpty(), key = { it.id }) { msg ->
      NexCard(
        backgroundColor = if (msg.isFromUser) NexColors.PrimaryContainer else NexColors.Surface,
        borderColor = if (msg.confidence == AiResponseConfidence.BLOCKED_SAFETY) NexColors.Error else NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag(if (msg.isFromUser) "cop_msg_user" else "cop_msg_ai"),
        contentPadding = PaddingValues(14.dp),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(if (msg.isFromUser) context.actorName else "NexHR AI Copilot", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
          if (!msg.isFromUser && msg.confidence != null) {
            val badgeStyle =
              when (msg.confidence) {
                AiResponseConfidence.FACT_GROUNDED -> NexBadgeStyle.Success
                AiResponseConfidence.PRELIMINARY_INTERPRETATION -> NexBadgeStyle.Warning
                AiResponseConfidence.BLOCKED_SAFETY -> NexBadgeStyle.Error
                else -> NexBadgeStyle.Info
              }
            NexStatusBadge(msg.confidence.label, badgeStyle)
          }
        }
        Spacer(Modifier.height(4.dp))
        Text(msg.content, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)

        if (!msg.isFromUser) {
          if (msg.redactionReport != null) {
            Spacer(Modifier.height(4.dp))
            Text("Perlindungan UU PDP 27/2022: ${msg.redactionReport.totalMaskedCount} data sensitif disamarkan sebelum diproses.", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          }
          if (msg.citations.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = NexColors.Border)
            Spacer(Modifier.height(4.dp))
            Text("Sumber Terkait:", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            msg.citations.forEach { c ->
              Text("• ${c.title} (${c.versionLabel} • ${c.sectionRef}) [${c.verificationStatusLabel}]", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
            }
          }
          if (msg.dataTimestampIso != null) {
            Text("Timestamp data: ${msg.dataTimestampIso} • Tool: ${msg.toolsUsed.joinToString()}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          msg.disclaimer?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          msg.suggestedNavigation?.let { nav ->
            Spacer(Modifier.height(4.dp))
            Text("Arahkan ke: ${nav.label} (${nav.targetRoute})", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.Primary)
          }
          Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            TextButton(onClick = {
              clipboard.setText(AnnotatedString(msg.content))
              viewModel.notifyMessage("Jawaban disalin.")
            }, modifier = Modifier.testTag("cop_copy_btn")) {
              Text("Salin")
            }
            TextButton(onClick = { viewModel.submitFeedback(msg.id, AiFeedbackType.HELPFUL) }, modifier = Modifier.testTag("cop_fb_up")) {
              Text(if (msg.feedback == AiFeedbackType.HELPFUL) "Membantu ✓" else "Membantu")
            }
            TextButton(onClick = { viewModel.submitFeedback(msg.id, AiFeedbackType.NOT_HELPFUL) }) {
              Text(if (msg.feedback == AiFeedbackType.NOT_HELPFUL) "Kurang ✓" else "Kurang")
            }
            TextButton(onClick = { viewModel.submitFeedback(msg.id, AiFeedbackType.REPORT_INACCURATE) }) {
              Text(if (msg.feedback == AiFeedbackType.REPORT_INACCURATE) "Dilaporkan ✓" else "Laporkan", color = NexColors.Error)
            }
          }
        }
      }
    }

    // Prompt composer
    item {
      NexCard(contentPadding = PaddingValues(12.dp)) {
        OutlinedTextField(
          value = inputPrompt,
          onValueChange = { inputPrompt = it },
          label = { Text("Tanya tentang data, kebijakan, atau regulasi Anda...") },
          modifier = Modifier.fillMaxWidth().testTag("cop_prompt_input"),
        )
        Spacer(Modifier.height(8.dp))
        NexPrimaryButton(
          text = "Kirim ke AI Copilot",
          onClick = {
            val q = inputPrompt
            inputPrompt = ""
            viewModel.sendPrompt(q)
          },
          modifier = Modifier.fillMaxWidth(),
          testTag = "cop_send_btn",
        )
      }
    }
  }
}

@Composable
private fun RagSourcesTab(bundle: CopilotHubBundle?) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("cop_sources_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
        Text("Retrieval Terisolasi Tenant & Izin", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("Hanya dokumen yang sesuai tenant dan izin peran Anda yang dapat diambil. Instruksi tersembunyi di dalam teks dokumen otomatis disaring.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
    items(bundle?.visibleDocuments.orEmpty(), key = { it.id }) { doc ->
      NexCard(modifier = Modifier.fillMaxWidth().testTag("cop_doc_${doc.id}"), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(doc.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(doc.verificationStatusLabel, if (doc.isVerified) NexBadgeStyle.Success else NexBadgeStyle.Warning)
        }
        Text("${doc.classification.label} • Versi ${doc.versionLabel} • Berlaku ${doc.effectiveDateIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Text(doc.sectionRef, style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
      }
    }
  }
}

@Composable
private fun GovernanceTab(context: CopilotContext, bundle: CopilotHubBundle?, viewModel: CopilotViewModel) {
  val gov = bundle?.governance
  val usage = bundle?.usageMetrics
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("cop_governance_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 8.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (gov != null) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth().testTag("cop_gov_card"), contentPadding = PaddingValues(14.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("Konfigurasi AI Tenant", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Switch(
              checked = gov.aiEnabled,
              onCheckedChange = { enabled -> if (context.canManageGovernance) viewModel.updateGovernance(enabled, gov.conversationRetentionDays) },
              enabled = context.canManageGovernance,
              modifier = Modifier.testTag("cop_enable_switch"),
            )
          }
          Text("Provider: ${gov.providerType.label}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Secret API Key: ${gov.apiKeyConfiguredStatus}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          Text("Kuota: ${gov.dailyUserRequestLimit}/pengguna/hari • ${gov.dailyTenantRequestLimit}/tenant/hari • Retensi ${gov.conversationRetentionDays} hari", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
          Text("Privasi: ${gov.legalPrivacyReviewStatus}", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
        }
      }
    }
    if (usage != null) {
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Observabilitas & Biaya", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text("Permintaan Hari Ini: ${usage.totalRequestsToday} • Token: ${usage.totalTokensUsed} • Rata Latency: ${usage.avgLatencyMs} ms", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Text("Insiden Keamanan Diblokir: ${usage.blockedSafetyEventsCount} • Eksekusi Tool: ${usage.toolExecutionsCount}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }
    items(bundle?.safetyEvents.orEmpty(), key = { it.id }) { ev ->
      NexCard(backgroundColor = NexColors.ErrorContainer, borderColor = NexColors.Error, contentPadding = PaddingValues(12.dp)) {
        Text("Safety Event (${ev.severity}): ${ev.category}", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.Error)
        Text(ev.detail, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
      }
    }
  }
}
