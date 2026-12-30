package com.example.feature.experience.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.feature.experience.core.domain.*

@Composable
internal fun SmartSearchTab(
  state: ExperienceUiState,
  bundle: ExperienceHubBundle,
  onQueryChange: (String) -> Unit,
  onSelectCategory: (SearchScopeCategory) -> Unit,
  onNavigateTarget: (ExperienceRouteTarget) -> Unit,
  onAskCopilot: () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    OutlinedTextField(
      value = state.searchQuery,
      onValueChange = onQueryChange,
      label = { Text("Cari fitur, SOP, cuti, slip gaji, atau dokumen (mendukung toleransi typo)") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth().testTag("exp_search_input"),
    )
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      SearchScopeCategory.entries.forEach { cat ->
        FilterChip(
          selected = state.searchCategory == cat,
          onClick = { onSelectCategory(cat) },
          label = { Text(cat.label) },
          modifier = Modifier.minimumInteractiveComponentSize().testTag("exp_search_cat_${cat.name.lowercase()}"),
        )
      }
    }
    if (bundle.searchHistory.isNotEmpty()) {
      Text(
        "Riwayat Pencarian: ${bundle.searchHistory.joinToString(" • ")}",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
    }

    if (state.searchResults.isEmpty()) {
      NexCard(backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border, modifier = Modifier.testTag("exp_search_empty")) {
        Text("Tidak ada hasil terotorisasi yang cocok", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Text("Coba kata kunci lain atau tanyakan langsung ke AI Copilot (berdasarkan izin peran Anda).", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        TextButton(onClick = onAskCopilot, modifier = Modifier.minimumInteractiveComponentSize()) {
          Text("Tanya AI Copilot", color = NexColors.PrimaryDark)
        }
      }
    } else {
      state.searchResults.forEach { res ->
        NexCard(
          backgroundColor = NexColors.Surface,
          borderColor = NexColors.Border,
          modifier = Modifier.fillMaxWidth().testTag("exp_search_res_${res.id}"),
        ) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(res.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
            NexStatusBadge(res.category.label, NexBadgeStyle.Info)
          }
          Text(res.snippet, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          if (res.highlightedMatch.isNotBlank()) {
            Text("Cocok dengan: \"${res.highlightedMatch}\"", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
          }
          TextButton(
            onClick = { onNavigateTarget(res.routeTarget) },
            modifier = Modifier.minimumInteractiveComponentSize(),
          ) {
            Text("Buka ${res.routeTarget.label} ->", color = NexColors.Primary)
          }
        }
      }
    }
  }
}

@Composable
internal fun ProactiveNotificationsTab(
  bundle: ExperienceHubBundle,
  onUpdatePreference: (SmartNotificationPreference) -> Unit,
  onMarkRead: (String) -> Unit,
  onNavigateTarget: (ExperienceRouteTarget) -> Unit,
) {
  val pref = bundle.notificationPreference
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    NexCard(backgroundColor = NexColors.Surface, borderColor = NexColors.Border, modifier = Modifier.testTag("exp_notif_pref_card")) {
      Text("Preferensi Pengingat & Jam Tenang", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Jam Tenang (${pref.quietHoursStartHour}:00 - ${pref.quietHoursEndHour}:00 lokal)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Switch(
          checked = pref.quietHoursEnabled,
          onCheckedChange = { onUpdatePreference(pref.copy(quietHoursEnabled = it)) },
          modifier = Modifier.testTag("exp_quiet_hours_switch"),
        )
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text("Pengingat Absensi & Shift", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Switch(
          checked = pref.attendanceReminders,
          onCheckedChange = { onUpdatePreference(pref.copy(attendanceReminders = it)) },
          modifier = Modifier.testTag("exp_att_rem_switch"),
        )
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Notifikasi Wajib Kebijakan Perusahaan", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
          Text("Terkunci aktif sesuai aturan kepatuhan dan tidak dapat dimatikan diam-diam.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
        Switch(
          checked = true,
          enabled = false,
          onCheckedChange = {},
          modifier = Modifier.testTag("exp_mandatory_locked_switch"),
        )
      }
    }

    bundle.notifications.forEach { n ->
      NexCard(
        backgroundColor = if (n.isRead) NexColors.Surface else NexColors.PrimaryContainer,
        borderColor = if (n.isMandatoryPolicy) NexColors.Warning else NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("exp_notif_${n.id}"),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(n.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(
            text = n.priority.label,
            style = if (n.isMandatoryPolicy) NexBadgeStyle.Warning else NexBadgeStyle.Info,
          )
        }
        Text(n.message, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("${n.categoryLabel} • ${n.deliveryState.label} • ${n.createdAtIso}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          if (!n.isRead) {
            TextButton(onClick = { onMarkRead(n.id) }, modifier = Modifier.minimumInteractiveComponentSize()) {
              Text("Tandai Dibaca", color = NexColors.PrimaryDark)
            }
          }
          TextButton(onClick = { onNavigateTarget(n.deepLinkRoute) }, modifier = Modifier.minimumInteractiveComponentSize()) {
            Text("Buka ${n.deepLinkRoute.label} ->", color = NexColors.Primary)
          }
        }
      }
    }
  }
}

@Composable
internal fun DocumentsAndJourneyTab(
  bundle: ExperienceHubBundle,
  onRecordDocumentAccess: (String, String) -> Unit,
  onToggleMilestone: (String) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text(
      "Checklist & Masa Berlaku Dokumen Pribadi",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    bundle.documents.forEach { doc ->
      NexCard(
        backgroundColor = NexColors.Surface,
        borderColor = NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("exp_doc_${doc.id}"),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(doc.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge(
            text = doc.verificationStatus.label,
            style = when (doc.verificationStatus) {
              DocumentVerificationStatus.VERIFIED -> NexBadgeStyle.Success
              DocumentVerificationStatus.EXPIRING_SOON, DocumentVerificationStatus.EXPIRED -> NexBadgeStyle.Warning
              else -> NexBadgeStyle.Neutral
            },
          )
        }
        Text("${doc.categoryLabel} (${doc.versionLabel}) • ${if (doc.isRequiredForCurrentProfile) "Wajib Profil Ini" else "Opsional"}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
        Text(doc.requirementReason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        doc.daysUntilExpiry?.let { d ->
          Text("Masa berlaku: ${doc.expiryDateIso} ($d hari lagi)", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
        }
        Text("Penyimpanan: ${doc.storageBucket} (Privat) • ${doc.retentionPolicyLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        NexOutlinedButton(
          text = "Catat Akses / Unduh Aman",
          onClick = { onRecordDocumentAccess(doc.id, "SECURE_DOWNLOAD_REQUEST") },
          modifier = Modifier.testTag("exp_doc_access_${doc.id}"),
        )
      }
    }

    Text(
      "Otomasi Siklus Karyawan (Onboarding -> Offboarding)",
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    bundle.journeyMilestones.forEach { m ->
      NexCard(
        backgroundColor = NexColors.SurfaceVariant,
        borderColor = NexColors.Border,
        modifier = Modifier.fillMaxWidth().testTag("exp_jrn_${m.id}"),
      ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Column(modifier = Modifier.weight(1f)) {
            Text("${m.stage.label} • ${m.ownerLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
            Text(m.title, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
            Text(m.description, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          Checkbox(
            checked = m.isCompleted,
            onCheckedChange = { onToggleMilestone(m.id) },
            modifier = Modifier.minimumInteractiveComponentSize(),
          )
        }
      }
    }

    bundle.analytics?.let { metrics ->
      NexCard(backgroundColor = NexColors.PrimaryContainer, borderColor = NexColors.PrimaryBorder, modifier = Modifier.testTag("exp_analytics_card")) {
        Text("Analitik Pengalaman Karyawan (Agregat Tenant)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
        Text("Adopsi Self-Service: ${metrics.selfServiceAdoptionPercent}% • Penyelesaian Tugas: ${metrics.taskCompletionRatePercent.toInt()}%", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Keberhasilan Pencarian: ${metrics.searchSuccessRatePercent.toInt()}% • Resolusi FAQ: ${metrics.faqResolutionRatePercent.toInt()}% • Rata-rata Form: ${metrics.avgCompletionMinutes} menit", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text(metrics.methodologyNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
      }
    }
  }
}
