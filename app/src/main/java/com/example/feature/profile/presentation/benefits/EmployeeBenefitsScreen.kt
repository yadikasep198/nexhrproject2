package com.example.feature.profile.presentation.benefits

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.profile.domain.EmployeeBenefit
import com.example.feature.profile.presentation.ProfileUiState

/**
 * Employee Benefits screen covering BPJS Kesehatan, BPJS Ketenagakerjaan,
 * Health Insurance, Allowances, and Work Facilities with masked sensitive IDs.
 */
@Composable
fun EmployeeBenefitsScreen(
  state: ProfileUiState,
  onBack: () -> Unit,
  onSelectBenefit: (EmployeeBenefit?) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("benefits_back_button")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Column(modifier = Modifier.weight(1f)) {
        Text("Tunjangan & Benefit", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
        Text("BPJS, asuransi, tunjangan, dan fasilitas", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("benefits_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      items(state.benefits, key = { it.id }) { benefit ->
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("benefit_item_${benefit.id}"),
          contentPadding = PaddingValues(14.dp),
          onClick = { onSelectBenefit(benefit) },
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = benefit.title,
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
              modifier = Modifier.weight(1f),
            )
            NexStatusBadge(text = benefit.statusLabel, style = NexBadgeStyle.Success)
          }
          Spacer(modifier = Modifier.height(4.dp))
          Text(
            text = "${benefit.providerName} • ${benefit.coverageLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          if (!benefit.maskedMembershipNumber.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = "No. Kepesertaan: ${benefit.maskedMembershipNumber}",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = NexColors.Primary,
            )
          }
          if (!benefit.remainingBalanceLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(2.dp))
            Text(benefit.remainingBalanceLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }

      item {
        NexCard(
          backgroundColor = NexColors.SurfaceVariant,
          borderColor = NexColors.Border,
          contentPadding = PaddingValues(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "Catatan Integrasi: Nomor BPJS dan polis disamarkan demi perlindungan privasi (UU PDP). Integrasi klaim BPJS secara real-time belum terhubung pada tahap UI-01F.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }
  }

  val selected = state.selectedBenefit
  if (selected != null) {
    BenefitDetailSheet(benefit = selected, onDismiss = { onSelectBenefit(null) })
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BenefitDetailSheet(benefit: EmployeeBenefit, onDismiss: () -> Unit) {
  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .padding(horizontal = NexSpacing.ScreenPadding)
          .padding(bottom = 24.dp)
          .testTag("benefit_detail_sheet"),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        NexStatusBadge(benefit.category.label, NexBadgeStyle.Info)
        NexStatusBadge(benefit.statusLabel, NexBadgeStyle.Success)
      }
      Text(benefit.title, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      HorizontalDivider(color = NexColors.Border)
      BenefitDetailRow("Penyedia", benefit.providerName)
      BenefitDetailRow("Cakupan", benefit.coverageLabel)
      if (!benefit.maskedMembershipNumber.isNullOrBlank()) {
        BenefitDetailRow("No. Peserta (Disamarkan)", benefit.maskedMembershipNumber)
      }
      if (!benefit.remainingBalanceLabel.isNullOrBlank()) {
        BenefitDetailRow("Saldo / Status Klaim", benefit.remainingBalanceLabel)
      }
      BenefitDetailRow("Sinkronisasi Provider", if (benefit.isLiveProviderSynced) "Aktif" else "Pratinjau Lokal")
      Text(benefit.notes, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      Spacer(modifier = Modifier.height(4.dp))
      NexSecondaryButton(text = "Tutup", onClick = onDismiss, modifier = Modifier.fillMaxWidth())
    }
  }
}

@Composable
private fun BenefitDetailRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}
