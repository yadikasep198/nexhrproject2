package com.example.feature.experience.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.feature.experience.core.domain.*

@Composable
internal fun SelfServiceAndFormsTab(
  state: ExperienceUiState,
  bundle: ExperienceHubBundle,
  onSelectCategory: (SelfServiceCategory) -> Unit,
  onUpdateField: (String, String) -> Unit,
  onAttachFile: (String) -> Unit,
  onSaveDraft: () -> Unit,
  onSubmitForm: () -> Unit,
  onCancelSubmission: (String) -> Unit,
  onOpenCopilotDraft: () -> Unit,
) {
  val activeSchema = bundle.formSchemas.firstOrNull { it.category == state.activeCategory }

  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(
      text = "Pusat Layanan Mandiri & Formulir Pintar",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      SelfServiceCategory.entries.forEach { cat ->
        val selected = state.activeCategory == cat
        FilterChip(
          selected = selected,
          onClick = { onSelectCategory(cat) },
          label = { Text(cat.label) },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_form_cat_${cat.name.lowercase()}"),
        )
      }
    }

    if (activeSchema != null) {
      val visibleFields = ExperienceEngine.visibleFieldsForSchema(activeSchema, state.formValues)
      NexCard(
        backgroundColor = NexColors.Surface,
        borderColor = NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("exp_smart_form_card"),
      ) {
        Text(activeSchema.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text(activeSchema.subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        if (!activeSchema.allowsOfflineQueue) {
          Text(
            "Memerlukan koneksi online untuk validasi Workflow & persetujuan resmi.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.PrimaryDark,
          )
        }
        Spacer(Modifier.height(6.dp))

        visibleFields.forEach { field ->
          val err = state.formErrors[field.key]
          val currentVal = state.formValues[field.key].orEmpty()
          when (field.type) {
            FormFieldType.SELECT -> {
              Text(field.label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
              Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                field.options.forEach { opt ->
                  FilterChip(
                    selected = currentVal == opt,
                    onClick = { onUpdateField(field.key, opt) },
                    label = { Text(opt) },
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_opt_${field.key}_${opt.replace(" ", "_")}"),
                  )
                }
              }
            }
            FormFieldType.ATTACHMENT -> {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(field.label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
                  Text(
                    state.attachmentName ?: (field.helperText ?: "Belum ada berkas terlampir"),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (err != null) NexColors.Error else NexColors.TextMuted,
                  )
                }
                NexOutlinedButton(
                  text = if (state.attachmentName != null) "Ganti Berkas" else "Lampirkan",
                  onClick = { onAttachFile("lampiran_${field.key}_2026.pdf") },
                  modifier = Modifier.testTag("exp_attach_${field.key}_btn"),
                )
              }
            }
            else -> {
              OutlinedTextField(
                value = currentVal,
                onValueChange = { onUpdateField(field.key, it) },
                label = { Text(field.label) },
                isError = err != null,
                supportingText = err?.let { msg -> { Text(msg, color = NexColors.Error) } },
                minLines = if (field.type == FormFieldType.MULTILINE_TEXT) 2 else 1,
                modifier = Modifier.fillMaxWidth().testTag("exp_input_${field.key}"),
              )
            }
          }
          Spacer(Modifier.height(4.dp))
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          NexOutlinedButton(
            text = "Simpan Draf",
            onClick = onSaveDraft,
            modifier = Modifier.weight(1f).testTag("exp_save_draft_btn"),
          )
          NexPrimaryButton(
            text = "Kirim Pengajuan",
            onClick = onSubmitForm,
            modifier = Modifier.weight(1f).testTag("exp_submit_form_btn"),
          )
        }
        Spacer(Modifier.height(4.dp))
        TextButton(
          onClick = onOpenCopilotDraft,
          modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_copilot_draft_btn"),
        ) {
          Text("Minta AI Copilot Bantu Susun Draf (Perlu Konfirmasi Anda)", color = NexColors.PrimaryDark)
        }
      }
    }

    Text(
      text = "Riwayat & Pelacakan Pengajuan (${bundle.submissions.size})",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    bundle.submissions.forEach { sub ->
      NexCard(
        backgroundColor = NexColors.Surface,
        borderColor = NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("exp_sub_${sub.id}"),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(sub.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(
            text = sub.status.label,
            style = when (sub.status) {
              SelfServiceSubmissionStatus.APPROVED -> NexBadgeStyle.Success
              SelfServiceSubmissionStatus.CANCELLED -> NexBadgeStyle.Neutral
              SelfServiceSubmissionStatus.QUEUED_OFFLINE -> NexBadgeStyle.Warning
              else -> NexBadgeStyle.Info
            },
          )
        }
        Text(sub.summary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        sub.workflowInstanceId?.let {
          Text("Workflow 09D: $it", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
        if (sub.canCancel && sub.status != SelfServiceSubmissionStatus.CANCELLED && sub.status != SelfServiceSubmissionStatus.APPROVED) {
          TextButton(
            onClick = { onCancelSubmission(sub.id) },
            modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_cancel_${sub.id}"),
          ) {
            Text("Batalkan Pengajuan", color = NexColors.Error)
          }
        }
      }
    }

    Text(
      text = "Pusat Bantuan & FAQ HR",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    bundle.faqs.forEach { faq ->
      NexCard(backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border) {
        Text("${faq.categoryLabel} • ${faq.policyReference}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        Text(faq.question, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
        Text(faq.answer, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    }
  }
}
