package com.example.feature.engagement.ui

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
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.engagement.EmployeeFeedbackItem
import com.example.feature.engagement.EngagementAnalyticsFilter
import com.example.feature.engagement.EngagementHubSnapshot
import com.example.feature.engagement.EngagementRiskIndicator
import com.example.feature.engagement.EngagementRiskStatus
import com.example.feature.engagement.EngagementRoleGuard
import com.example.feature.engagement.EngagementSurvey
import com.example.feature.engagement.EngagementSyncState
import com.example.feature.engagement.EngagementTenantSettings
import com.example.feature.engagement.FeedbackCategory
import com.example.feature.engagement.NexEngagementRepository
import com.example.feature.engagement.NexSharedEngagementRepositoryRegistry
import com.example.feature.engagement.PulseFrequency
import com.example.feature.engagement.QuestionType
import com.example.feature.engagement.RecognitionSource
import com.example.feature.engagement.RecognitionVisibility
import com.example.feature.engagement.SurveyAnswerDraft
import com.example.feature.engagement.SurveyPrivacyMode
import com.example.feature.engagement.SurveyType
import com.example.feature.engagement.presentation.EngagementHubViewModel
import com.example.feature.engagement.presentation.EngagementHubViewModelFactory
import com.example.feature.engagement.presentation.EngagementUiEvent

@Composable
fun EngagementHubHost(
  actor: AttendanceActorContext,
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexEngagementRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedEngagementRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val factory = remember(repository) { EngagementHubViewModelFactory(repository) }
  val viewModel: EngagementHubViewModel = viewModel(key = "engagement_hub_${actor.tenantId}", factory = factory)
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  var toastFeedback by remember { mutableStateOf<EngagementUiEvent.Feedback?>(null) }

  LaunchedEffect(actor.tenantId, accessTokenProvider) {
    viewModel.initialize(actor, accessTokenProvider)
  }
  LaunchedEffect(viewModel) {
    viewModel.events.collect { ev ->
      if (ev is EngagementUiEvent.Feedback) toastFeedback = ev
    }
  }

  EngagementHubScreen(
    actor = actor,
    snapshot = uiState.snapshot,
    syncState = uiState.syncState,
    realtimeState = uiState.realtimeState,
    isStale = uiState.isStale,
    activeFilter = uiState.activeFilter,
    transientFeedback = toastFeedback?.message,
    onDismissFeedback = { toastFeedback = null },
    onRefresh = { viewModel.refresh(actor) },
    onApplyFilter = { viewModel.applyFilter(actor, it) },
    onClearFilters = { viewModel.clearFilters(actor) },
    onSaveSettings = { viewModel.saveSettings(actor, it) },
    onCreateSurvey = { title, desc, type, privacy, freq, rot, cycle ->
      viewModel.createSurvey(actor, title, desc, type, privacy, freq, rot, cycle)
    },
    onAddQuestion = { sId, txt, qType, dimId, req, tpl, pool, opts ->
      viewModel.addQuestion(actor, sId, txt, qType, dimId, req, tpl, pool, opts)
    },
    onTransitionSurvey = { survey, op ->
      viewModel.transitionSurvey(actor, survey.id, survey.status, op)
    },
    onSubmitSurvey = { sId, answers -> viewModel.submitSurvey(actor, sId, answers) },
    onSubmitFeedback = { cat, priv, title, content -> viewModel.submitFeedback(actor, cat, priv, title, content) },
    onTriageFeedback = { id, op, iNote, rNote -> viewModel.triageFeedback(actor, id, op, iNote, rNote) },
    onSendRecognition = { recId, cat, src, vis, msg -> viewModel.sendRecognition(actor, recId, cat, src, vis, msg) },
    onReviewRisk = { rk, st -> viewModel.reviewRisk(actor, rk.id, st, "") },
    onBack = onBack,
  )
}

@Composable
fun EngagementHubScreen(
  actor: AttendanceActorContext,
  snapshot: EngagementHubSnapshot,
  syncState: EngagementSyncState,
  realtimeState: RealtimeConnectionState,
  isStale: Boolean,
  activeFilter: EngagementAnalyticsFilter,
  transientFeedback: String? = null,
  onDismissFeedback: () -> Unit = {},
  onRefresh: () -> Unit,
  onApplyFilter: (EngagementAnalyticsFilter) -> Unit,
  onClearFilters: () -> Unit,
  onSaveSettings: (EngagementTenantSettings) -> Unit,
  onCreateSurvey: (String, String, SurveyType, SurveyPrivacyMode, PulseFrequency, Boolean, String?) -> Unit,
  onAddQuestion: (String, String, QuestionType, String?, Boolean, Boolean, String?, List<String>) -> Unit,
  onTransitionSurvey: (EngagementSurvey, String) -> Unit,
  onSubmitSurvey: (String, List<SurveyAnswerDraft>) -> Unit,
  onSubmitFeedback: (FeedbackCategory, SurveyPrivacyMode, String, String) -> Unit,
  onTriageFeedback: (String, String, String, String) -> Unit,
  onSendRecognition: (String, String, RecognitionSource, RecognitionVisibility, String) -> Unit,
  onReviewRisk: (EngagementRiskIndicator, EngagementRiskStatus) -> Unit,
  onBack: () -> Unit,
) {
  BackHandler { onBack() }
  val safeSnapshot = remember(actor.role, snapshot) {
    EngagementRoleGuard.redactSnapshot(actor.role, snapshot)
  }
  val perms = safeSnapshot.permissions

  var selectedTab by remember { mutableIntStateOf(0) }
  var takingSurvey by remember { mutableStateOf<EngagementSurvey?>(null) }
  var showSettingsDialog by remember { mutableStateOf(false) }
  var showCreateSurveyDialog by remember { mutableStateOf(false) }
  var questionTargetSurvey by remember { mutableStateOf<EngagementSurvey?>(null) }
  var showFeedbackDialog by remember { mutableStateOf(false) }
  var triageTarget by remember { mutableStateOf<EmployeeFeedbackItem?>(null) }
  var showRecognitionDialog by remember { mutableStateOf(false) }

  // Reset open dialogs / transient selections whenever tenant switches
  LaunchedEffect(actor.tenantId) {
    takingSurvey = null
    showSettingsDialog = false
    showCreateSurveyDialog = false
    questionTargetSurvey = null
    showFeedbackDialog = false
    triageTarget = null
    showRecognitionDialog = false
  }

  val tabs = remember(perms.canViewAnalytics) {
    buildList {
      add(NexTabItem(id = "surveys", label = "Survei"))
      add(NexTabItem(id = "feedback", label = "Saran"))
      add(NexTabItem(id = "recognition", label = "Apresiasi"))
      if (perms.canViewAnalytics) add(NexTabItem(id = "analytics", label = "Analitik"))
    }
  }
  if (selectedTab >= tabs.size) selectedTab = 0

  Surface(
    modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      NexTopBar(
        title = "Engagement & Pengalaman",
        onRefreshClick = onRefresh,
      )
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        TextButton(
          onClick = { if (takingSurvey != null) takingSurvey = null else onBack() },
          modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_back_btn"),
        ) { Text("← Kembali") }
        Text(
          actor.companyName,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
        )
        if (perms.canManageSurveys) {
          TextButton(
            onClick = { showSettingsDialog = true },
            modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_settings_btn"),
          ) { Text("Kebijakan") }
        }
      }

      if (syncState is EngagementSyncState.Loading) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexStatusBadge(
          text = "Realtime: ${realtimeState.label}",
          style = if (realtimeState == RealtimeConnectionState.CONNECTED) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
        )
        if (isStale) {
          NexStatusBadge(text = "Data perlu disegarkan", style = NexBadgeStyle.Warning)
        }
      }

      if (syncState is EngagementSyncState.Error) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.Large, vertical = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            syncState.message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.weight(1f),
          )
          OutlinedButton(
            onClick = onRefresh,
            modifier = Modifier.heightIn(min = 48.dp),
          ) { Text("Coba Lagi") }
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
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onDismissFeedback, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Tutup")
          }
        }
      }

      val activeTake = takingSurvey
      if (activeTake != null) {
        TakeSurveyScreen(
          survey = activeTake,
          onBack = { takingSurvey = null },
          onSubmit = { answers ->
            onSubmitSurvey(activeTake.id, answers)
            takingSurvey = null
          },
        )
      } else {
        NexTabRow(
          tabs = tabs,
          selectedTabId = tabs[selectedTab].id,
          onSelectTab = { id ->
            val idx = tabs.indexOfFirst { it.id == id }
            if (idx >= 0) selectedTab = idx
          },
          modifier = Modifier.fillMaxWidth(),
        )
        when (tabs[selectedTab].id) {
          "surveys" -> EngagementSurveysTab(
            surveys = safeSnapshot.surveys,
            permissions = perms,
            onCreateSurveyClick = { showCreateSurveyDialog = true },
            onOpenTakeSurvey = { takingSurvey = it },
            onAddQuestionClick = { questionTargetSurvey = it },
            onTransitionSurvey = onTransitionSurvey,
          )
          "feedback" -> EngagementFeedbackTab(
            items = safeSnapshot.feedbackItems,
            permissions = perms,
            onSubmitClick = { showFeedbackDialog = true },
            onTriageClick = { triageTarget = it },
          )
          "recognition" -> EngagementRecognitionTab(
            recognitions = safeSnapshot.recognitions,
            onSendClick = { showRecognitionDialog = true },
          )
          "analytics" -> EngagementAnalyticsAndRiskTab(
            analytics = safeSnapshot.analytics,
            risks = safeSnapshot.riskIndicators,
            permissions = perms,
            departments = safeSnapshot.departments,
            divisions = safeSnapshot.divisions,
            branches = safeSnapshot.branches,
            activeFilter = activeFilter,
            onApplyFilter = onApplyFilter,
            onClearFilters = onClearFilters,
            onReviewRisk = onReviewRisk,
          )
        }
      }
    }
  }

  if (showSettingsDialog) {
    EngagementSettingsDialog(
      initial = safeSnapshot.settings,
      onDismiss = { showSettingsDialog = false },
      onSave = onSaveSettings,
    )
  }
  if (showCreateSurveyDialog) {
    CreateSurveyDialog(
      onDismiss = { showCreateSurveyDialog = false },
      onCreate = onCreateSurvey,
    )
  }
  questionTargetSurvey?.let { s ->
    AddQuestionDialog(
      dimensions = safeSnapshot.dimensions,
      onDismiss = { questionTargetSurvey = null },
      onAdd = { txt, qType, dimId, req, tpl, pool, opts ->
        onAddQuestion(s.id, txt, qType, dimId, req, tpl, pool, opts)
      },
    )
  }
  if (showFeedbackDialog) {
    SubmitFeedbackDialog(
      settings = safeSnapshot.settings,
      onDismiss = { showFeedbackDialog = false },
      onSubmit = onSubmitFeedback,
    )
  }
  triageTarget?.let { fb ->
    TriageFeedbackDialog(
      item = fb,
      onDismiss = { triageTarget = null },
      onSave = { op, iNote, rNote -> onTriageFeedback(fb.id, op, iNote, rNote) },
    )
  }
  if (showRecognitionDialog) {
    SendRecognitionDialog(
      currentEmployeeId = actor.employeeId,
      employees = safeSnapshot.employees,
      categories = safeSnapshot.recognitionCategories,
      canSendAsHr = perms.canManageRecognition,
      onDismiss = { showRecognitionDialog = false },
      onSend = onSendRecognition,
    )
  }
}
