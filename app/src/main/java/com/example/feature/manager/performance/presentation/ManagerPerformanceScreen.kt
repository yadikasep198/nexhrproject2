package com.example.feature.manager.performance.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.manager.core.domain.DepartmentObjective
import com.example.feature.manager.core.domain.GoalAlignmentLevel
import com.example.feature.manager.core.domain.GoalHealthStatus
import com.example.feature.manager.core.domain.ManagerPermissions
import com.example.feature.manager.core.domain.PerformanceReview
import com.example.feature.manager.core.domain.ReviewStatus
import com.example.feature.manager.presentation.ManagerUiState

private val perfTabs =
  listOf(
    NexTabItem("overview", "Overview"),
    NexTabItem("kpi", "KPI"),
    NexTabItem("okr", "OKR"),
    NexTabItem("reviews", "Reviews"),
    NexTabItem("goals", "Goals"),
  )

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagerPerformanceScreen(
  state: ManagerUiState,
  initialTab: String = "overview",
  onUpdateKeyResult: (String, String, Double, String) -> Unit,
  onCreateObjective: (String, String, GoalAlignmentLevel, String, () -> Unit) -> Unit,
  onSubmitReview: (String, String, String) -> Unit,
  onSelectObjective: (DepartmentObjective?) -> Unit,
  onSelectReview: (PerformanceReview?) -> Unit,
  onRefresh: () -> Unit,
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember(initialTab) { mutableStateOf(initialTab) }
  var showCreateGoalSheet by remember { mutableStateOf(false) }

  val canManageGoals = state.context.hasPermission(ManagerPermissions.PERFORMANCE_GOAL_MANAGE)
  val canManageReviews = state.context.hasPermission(ManagerPermissions.PERFORMANCE_REVIEW_MANAGE)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Kinerja Departemen", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(
        tabs = perfTabs,
        selectedTabId = selectedTab,
        onSelectTab = { selectedTab = it },
        modifier = Modifier.testTag("manager_perf_tabs"),
      )
    }

    Spacer(modifier = Modifier.height(6.dp))

    when (selectedTab) {
      "overview" -> PerfOverviewList(state)
      "kpi" -> KpiList(state)
      "okr", "goals" ->
        ObjectivesList(
          state = state,
          showAuditHints = selectedTab == "goals",
          canManageGoals = canManageGoals,
          onCreateGoalClick = { showCreateGoalSheet = true },
          onSelectObjective = onSelectObjective,
        )
      "reviews" -> ReviewsList(state = state, canManageReviews = canManageReviews, onSelectReview = onSelectReview)
    }
  }

  val objDetail = state.selectedObjective
  if (objDetail != null) {
    NexBottomSheet(onDismissRequest = { onSelectObjective(null) }) {
      ObjectiveDetailSheet(
        objective = objDetail,
        canManageGoals = canManageGoals,
        onUpdateKr = { krId, value, note -> onUpdateKeyResult(objDetail.id, krId, value, note) },
        onClose = { onSelectObjective(null) },
      )
    }
  }

  val revDetail = state.selectedReview
  if (revDetail != null) {
    NexBottomSheet(onDismissRequest = { onSelectReview(null) }) {
      ReviewDetailSheet(
        review = revDetail,
        canManageReviews = canManageReviews,
        onSubmit = { assess, feedback ->
          onSubmitReview(revDetail.id, assess, feedback)
          onSelectReview(null)
        },
        onClose = { onSelectReview(null) },
      )
    }
  }

  if (showCreateGoalSheet && canManageGoals) {
    NexBottomSheet(onDismissRequest = { showCreateGoalSheet = false }) {
      CreateGoalSheet(
        defaultOwner = state.context.managerName,
        onCancel = { showCreateGoalSheet = false },
        onConfirm = { title, owner, note ->
          onCreateObjective(title, owner, GoalAlignmentLevel.DEPARTMENT, note) { showCreateGoalSheet = false }
        },
      )
    }
  }
}

@Composable
private fun PerfOverviewList(state: ManagerUiState) {
  val overview = state.dashboard?.performanceOverview
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (overview != null) {
      item {
        NexCard(contentPadding = PaddingValues(16.dp)) {
          Text("Ringkasan Kinerja ${overview.periodLabel}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(8.dp))
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexStatusBadge("KPI: ${overview.kpiProgressPercent ?: 0}%", NexBadgeStyle.Success)
            NexStatusBadge("OKR: ${overview.okrProgressPercent?.let { "$it%" } ?: "N/A"}", NexBadgeStyle.Info)
            NexStatusBadge("Berisiko: ${overview.goalsAtRiskCount}", NexBadgeStyle.Warning)
          }
          Spacer(modifier = Modifier.height(8.dp))
          Text(overview.sourceNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
      item {
        NexCard(contentPadding = PaddingValues(14.dp)) {
          Text("Hierarki Penyelarasan (Alignment)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Spacer(modifier = Modifier.height(4.dp))
          Text("Company Goal → Department Goal → Team Goal → Individual Goal", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
        }
      }
    }
  }
}

@Composable
private fun KpiList(state: ManagerUiState) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("manager_kpi_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    items(state.kpis, key = { it.id }) { kpi ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(kpi.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${kpi.scopeLabel} • PIC: ${kpi.ownerName} • ${kpi.periodLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge(kpi.status.label, healthBadge(kpi.status))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = if (kpi.actualValue != null) "Realisasi ${kpi.actualValue}${kpi.unit} / Target ${kpi.targetValue}${kpi.unit}" else "Data belum terintegrasi (Not Available)",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        if (kpi.progressPercent != null) {
          Spacer(modifier = Modifier.height(6.dp))
          LinearProgressIndicator(
            progress = { (kpi.progressPercent!! / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = NexColors.Primary,
            trackColor = NexColors.SurfaceVariant,
          )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(kpi.definition, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }
  }
}

@Composable
private fun ObjectivesList(
  state: ManagerUiState,
  showAuditHints: Boolean,
  canManageGoals: Boolean,
  onCreateGoalClick: () -> Unit,
  onSelectObjective: (DepartmentObjective) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("manager_okr_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (canManageGoals) {
      item {
        NexPrimaryButton(
          text = "Buat Target Departemen",
          leadingIcon = Icons.Outlined.Add,
          onClick = onCreateGoalClick,
          modifier = Modifier.fillMaxWidth(),
          testTag = "create_goal_button",
        )
      }
    }
    items(state.objectives, key = { it.id }) { obj ->
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("objective_item_${obj.id}"),
        contentPadding = PaddingValues(14.dp),
        onClick = { onSelectObjective(obj) },
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(obj.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${obj.alignment.label} • ${obj.ownerName} • ${obj.periodLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
          NexStatusBadge("${obj.progressPercent ?: 0}%", healthBadge(obj.status))
        }
        if (obj.parentGoalTitle != null) {
          Spacer(modifier = Modifier.height(4.dp))
          Text("Selaras: ${obj.parentGoalTitle}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(obj.indicatorNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        if (showAuditHints && obj.auditHistory.isNotEmpty()) {
          Spacer(modifier = Modifier.height(4.dp))
          Text("Audit terbaru: ${obj.auditHistory.first().actorName} — ${obj.auditHistory.first().changeSummary}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }
  }
}

@Composable
private fun ReviewsList(
  state: ManagerUiState,
  canManageReviews: Boolean,
  onSelectReview: (PerformanceReview) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("manager_reviews_list"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(backgroundColor = NexColors.SurfaceVariant, contentPadding = PaddingValues(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextSecondary)
          Text("Hasil evaluasi bersifat rahasia dan hanya ditampilkan untuk anggota dalam cakupan departemen Anda.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
      }
    }
    items(state.reviews, key = { it.id }) { rev ->
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("review_item_${rev.id}"),
        contentPadding = PaddingValues(14.dp),
        onClick = { onSelectReview(rev) },
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Text(rev.employeeName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${rev.positionName} • ${rev.cycleLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
            Text("Goal Achievement: ${rev.goalAchievementPercent?.let { "$it%" } ?: "N/A"}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          NexStatusBadge(
            rev.status.label,
            when (rev.status) {
              ReviewStatus.COMPLETED -> NexBadgeStyle.Success
              ReviewStatus.MANAGER_REVIEW -> NexBadgeStyle.Warning
              else -> NexBadgeStyle.Info
            },
          )
        }
        if (canManageReviews && rev.status == ReviewStatus.MANAGER_REVIEW) {
          Spacer(modifier = Modifier.height(6.dp))
          NexOutlinedButton(text = "Isi Penilaian Manager", onClick = { onSelectReview(rev) }, modifier = Modifier.fillMaxWidth())
        }
      }
    }
  }
}

@Composable
private fun ObjectiveDetailSheet(
  objective: DepartmentObjective,
  canManageGoals: Boolean,
  onUpdateKr: (String, Double, String) -> Unit,
  onClose: () -> Unit,
) {
  var note by remember { mutableStateOf("") }
  Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(objective.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Text("${objective.alignment.label} • ${objective.ownerName}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    objective.keyResults.forEach { kr ->
      NexCard(contentPadding = PaddingValues(12.dp)) {
        Text(kr.title, style = MaterialTheme.typography.titleSmall, color = NexColors.TextPrimary)
        Text("${kr.currentValue} / ${kr.targetValue} ${kr.unit} (${kr.progressPercent}%)", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
        if (canManageGoals) {
          Spacer(modifier = Modifier.height(6.dp))
          NexOutlinedButton(
            text = "Tambah Progres (+5 ${kr.unit})",
            onClick = { onUpdateKr(kr.id, kr.currentValue + 5.0, note.ifBlank { "Update progres +5" }) },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }
    if (canManageGoals) {
      OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Catatan audit perubahan") }, modifier = Modifier.fillMaxWidth())
    }
    NexSecondaryButton(text = "Tutup", onClick = onClose, modifier = Modifier.fillMaxWidth())
  }
}

@Composable
private fun ReviewDetailSheet(
  review: PerformanceReview,
  canManageReviews: Boolean,
  onSubmit: (String, String) -> Unit,
  onClose: () -> Unit,
) {
  var assessment by remember { mutableStateOf(review.managerAssessmentNote.orEmpty()) }
  var feedback by remember { mutableStateOf(review.feedbackSummary.orEmpty()) }
  Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Evaluasi: ${review.employeeName}", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    Text("Self-assessment: ${review.selfAssessmentNote ?: "Belum diisi"}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
    Text("Riwayat: ${review.historyLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
    if (canManageReviews && review.status != ReviewStatus.COMPLETED) {
      OutlinedTextField(value = assessment, onValueChange = { assessment = it }, label = { Text("Penilaian Manager") }, modifier = Modifier.fillMaxWidth())
      OutlinedTextField(value = feedback, onValueChange = { feedback = it }, label = { Text("Umpan balik pengembangan") }, modifier = Modifier.fillMaxWidth())
      NexPrimaryButton(
        text = "Simpan Penilaian",
        enabled = assessment.isNotBlank(),
        onClick = { onSubmit(assessment, feedback) },
        modifier = Modifier.fillMaxWidth(),
        testTag = "submit_manager_review_button",
      )
    }
    NexSecondaryButton(text = "Tutup", onClick = onClose, modifier = Modifier.fillMaxWidth())
  }
}

@Composable
private fun CreateGoalSheet(
  defaultOwner: String,
  onCancel: () -> Unit,
  onConfirm: (String, String, String) -> Unit,
) {
  var title by remember { mutableStateOf("") }
  var owner by remember { mutableStateOf(defaultOwner) }
  var indicator by remember { mutableStateOf("") }
  Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Target Departemen Baru", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Judul Objective") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = owner, onValueChange = { owner = it }, label = { Text("Pemilik Target") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = indicator, onValueChange = { indicator = it }, label = { Text("Sumber Indikator") }, modifier = Modifier.fillMaxWidth())
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      NexSecondaryButton(text = "Batal", onClick = onCancel, modifier = Modifier.weight(1f))
      NexPrimaryButton(text = "Simpan", enabled = title.trim().length >= 5, onClick = { onConfirm(title, owner, indicator) }, modifier = Modifier.weight(1f))
    }
  }
}

private fun healthBadge(status: GoalHealthStatus): NexBadgeStyle =
  when (status) {
    GoalHealthStatus.ACHIEVED, GoalHealthStatus.ON_TRACK -> NexBadgeStyle.Success
    GoalHealthStatus.AT_RISK -> NexBadgeStyle.Warning
    GoalHealthStatus.BEHIND -> NexBadgeStyle.Error
    GoalHealthStatus.NOT_AVAILABLE -> NexBadgeStyle.Neutral
  }
