package com.example.feature.engagement.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.engagement.EngagementPermissions
import com.example.feature.engagement.EngagementSurvey
import com.example.feature.engagement.QuestionType
import com.example.feature.engagement.SurveyAnswerDraft
import com.example.feature.engagement.SurveyLifecycleStatus
import com.example.feature.engagement.SurveyPrivacyMode

@Composable
internal fun EngagementSurveysTab(
  surveys: List<EngagementSurvey>,
  permissions: EngagementPermissions,
  onCreateSurveyClick: () -> Unit,
  onOpenTakeSurvey: (EngagementSurvey) -> Unit,
  onAddQuestionClick: (EngagementSurvey) -> Unit,
  onTransitionSurvey: (EngagementSurvey, String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("engagement_surveys_list"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Small),
  ) {
    if (permissions.canManageSurveys) {
      item {
        Button(
          onClick = onCreateSurveyClick,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("engagement_new_survey_btn"),
        ) {
          Text("Buat Survei / Pulse Baru")
        }
      }
    }

    if (surveys.isEmpty()) {
      item {
        NexEmptyState(
          title = "Belum Ada Survei Tersedia",
          message = "Survei engagement, eNPS, atau pulse berkala yang dipublikasikan HR akan muncul di sini secara real-time.",
        )
      }
    } else {
      items(surveys, key = { it.id }) { survey ->
        SurveyCard(
          survey = survey,
          canManage = permissions.canManageSurveys,
          onTake = { onOpenTakeSurvey(survey) },
          onAddQuestion = { onAddQuestionClick(survey) },
          onTransition = { op -> onTransitionSurvey(survey, op) },
        )
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SurveyCard(
  survey: EngagementSurvey,
  canManage: Boolean,
  onTake: () -> Unit,
  onAddQuestion: () -> Unit,
  onTransition: (String) -> Unit,
) {
  val statusStyle = when (survey.status) {
    SurveyLifecycleStatus.ACTIVE -> NexBadgeStyle.Success
    SurveyLifecycleStatus.DRAFT, SurveyLifecycleStatus.SCHEDULED -> NexBadgeStyle.Info
    SurveyLifecycleStatus.PAUSED -> NexBadgeStyle.Warning
    SurveyLifecycleStatus.CLOSED, SurveyLifecycleStatus.ARCHIVED -> NexBadgeStyle.Neutral
  }
  val privacyStyle = when (survey.privacyMode) {
    SurveyPrivacyMode.ANONYMOUS -> NexBadgeStyle.Info
    SurveyPrivacyMode.CONFIDENTIAL -> NexBadgeStyle.Warning
    SurveyPrivacyMode.IDENTIFIED -> NexBadgeStyle.Neutral
  }

  NexCard(modifier = Modifier.fillMaxWidth().testTag("engagement_survey_card_${survey.id}")) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(survey.title, style = MaterialTheme.typography.titleMedium)
          Text(
            "${survey.surveyType.label} • Siklus ${survey.cycleKey}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        NexStatusBadge(text = survey.status.label, style = statusStyle)
      }

      if (survey.description.isNotBlank()) {
        Text(survey.description, style = MaterialTheme.typography.bodyMedium)
      }

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        NexStatusBadge(text = survey.privacyMode.label, style = privacyStyle)
        NexStatusBadge(text = "${survey.questions.size} pertanyaan", style = NexBadgeStyle.Neutral)
        NexStatusBadge(text = "${survey.participantCount} partisipan", style = NexBadgeStyle.Neutral)
      }

      if (survey.status == SurveyLifecycleStatus.ACTIVE && !survey.hasParticipated && survey.questions.isNotEmpty()) {
        Button(
          onClick = onTake,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("engagement_take_survey_${survey.id}"),
        ) { Text("Isi Survei Sekarang") }
      } else if (survey.hasParticipated) {
        Text(
          "Anda sudah berpartisipasi pada siklus ini.",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }

      if (canManage) {
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
          OutlinedButton(
            onClick = onAddQuestion,
            modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_add_q_${survey.id}"),
          ) { Text("+ Pertanyaan") }

          if (survey.status == SurveyLifecycleStatus.DRAFT || survey.status == SurveyLifecycleStatus.PAUSED) {
            OutlinedButton(
              onClick = { onTransition("PUBLISH") },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Publikasikan") }
          }
          if (survey.status == SurveyLifecycleStatus.ACTIVE) {
            OutlinedButton(
              onClick = { onTransition("PAUSE") },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Jeda") }
            OutlinedButton(
              onClick = { onTransition("CLOSE") },
              modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Tutup") }
          }
          if (survey.rotationEnabled) {
            OutlinedButton(
              onClick = { onTransition("GENERATE_PULSE_CYCLE") },
              modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_gen_pulse_${survey.id}"),
            ) { Text("Siklus Pulse Baru") }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TakeSurveyScreen(
  survey: EngagementSurvey,
  onBack: () -> Unit,
  onSubmit: (List<SurveyAnswerDraft>) -> Unit,
) {
  BackHandler { onBack() }
  val numericAnswers = remember(survey.id) { mutableStateMapOf<String, Double>() }
  val textAnswers = remember(survey.id) { mutableStateMapOf<String, String>() }
  val boolAnswers = remember(survey.id) { mutableStateMapOf<String, Boolean>() }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("engagement_take_survey_screen"),
    contentPadding = PaddingValues(NexSpacing.Large),
    verticalArrangement = Arrangement.spacedBy(NexSpacing.Medium),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(survey.title, style = MaterialTheme.typography.titleLarge)
          NexStatusBadge(
            text = "${survey.privacyMode.label}: ${survey.privacyMode.badge}",
            style = if (survey.privacyMode == SurveyPrivacyMode.ANONYMOUS) NexBadgeStyle.Info else NexBadgeStyle.Warning,
          )
        }
      }
    }

    items(survey.questions, key = { it.id }) { q ->
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "${q.questionText}${if (q.isRequired) " *" else ""}",
            style = MaterialTheme.typography.titleSmall,
          )
          when (q.questionType) {
            QuestionType.NPS_0_10, QuestionType.NUMERIC_10 -> {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (0..10).forEach { score ->
                  FilterChip(
                    selected = numericAnswers[q.id]?.toInt() == score,
                    onClick = { numericAnswers[q.id] = score.toDouble() },
                    label = { Text(score.toString()) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("engagement_nps_${q.id}_$score"),
                  )
                }
              }
            }
            QuestionType.LIKERT_5, QuestionType.RATING_5 -> {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..5).forEach { score ->
                  FilterChip(
                    selected = numericAnswers[q.id]?.toInt() == score,
                    onClick = { numericAnswers[q.id] = score.toDouble() },
                    label = { Text("$score/5") },
                    modifier = Modifier.heightIn(min = 48.dp),
                  )
                }
              }
            }
            QuestionType.YES_NO -> {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                  selected = boolAnswers[q.id] == true,
                  onClick = { boolAnswers[q.id] = true },
                  label = { Text("Ya") },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
                FilterChip(
                  selected = boolAnswers[q.id] == false,
                  onClick = { boolAnswers[q.id] = false },
                  label = { Text("Tidak") },
                  modifier = Modifier.heightIn(min = 48.dp),
                )
              }
            }
            QuestionType.OPEN_TEXT -> {
              OutlinedTextField(
                value = textAnswers[q.id].orEmpty(),
                onValueChange = { textAnswers[q.id] = it },
                label = { Text("Tuliskan jawaban Anda") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
              )
            }
            QuestionType.SINGLE_CHOICE, QuestionType.MULTI_CHOICE -> {
              FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                q.options.forEach { opt ->
                  val score = opt.numericValue ?: 0.0
                  FilterChip(
                    selected = textAnswers[q.id] == opt.label,
                    onClick = {
                      textAnswers[q.id] = opt.label
                      numericAnswers[q.id] = score
                    },
                    label = { Text(opt.label) },
                    modifier = Modifier.heightIn(min = 48.dp),
                  )
                }
              }
            }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(NexSpacing.Small),
      ) {
        OutlinedButton(
          onClick = onBack,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp),
        ) { Text("Kembali") }
        Button(
          onClick = {
            val drafts = survey.questions.mapNotNull { q ->
              val num = numericAnswers[q.id]
              val txt = textAnswers[q.id]
              val b = boolAnswers[q.id]
              if (num != null || !txt.isNullOrBlank() || b != null) {
                SurveyAnswerDraft(
                  questionId = q.id,
                  answerNumeric = num,
                  answerText = txt,
                  answerBoolean = b,
                )
              } else null
            }
            onSubmit(drafts)
          },
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("engagement_submit_survey_btn"),
        ) { Text("Kirim Jawaban") }
      }
    }
  }
}
