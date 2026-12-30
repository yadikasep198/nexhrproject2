package com.example.feature.tenant.localization.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.localization.CutiBersamaPolicy
import com.example.core.localization.IndonesianLocalization
import com.example.core.localization.IndonesianTimezone
import com.example.core.localization.SupportedLanguage
import com.example.core.localization.TenantLocalizationConfig
import java.math.BigDecimal

/**
 * Indonesian Business Readiness & Multi-Tenant Localization Panel (Phase 10G).
 * Lets Tenant Owner inspect/switch WIB/WITA/WIT, primary language, cuti bersama policy,
 * IDR formatting preview, 12 HR document templates (marked unverified), and regulatory source status.
 */
@Composable
fun TenantLocalizationPanel(
  config: TenantLocalizationConfig,
  canManageCompany: Boolean,
  onSelectTimezone: (IndonesianTimezone) -> Unit,
  onSelectLanguage: (SupportedLanguage) -> Unit,
  onSelectCutiBersama: (CutiBersamaPolicy) -> Unit,
  modifier: Modifier = Modifier,
) {
  val sampleAmount = BigDecimal("12500000")
  val sampleNegative = BigDecimal("-750000")
  val sampleUtc = 1798441200L // Deterministic UTC timestamp for preview

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    NexSectionHeader(title = "Preferensi Lokalisasi Tenant")
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("loc_settings_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text("Bahasa: ${config.primaryLanguage.displayLabel}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
          NexStatusBadge("v${config.revisionNumber}", NexBadgeStyle.Info)
        }
        Text("Zona waktu: ${config.timezone.shortLabel} (${config.timezone.tzId})", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Mata uang default: ${config.currencyCode} • Hari kerja: ${IndonesianLocalization.formatWorkingDays(config.weeklyWorkingDays)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        Text("Cuti bersama: ${config.cutiBersamaPolicy.label}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)

        Text(
          "Pratinjau: ${IndonesianLocalization.formatCurrency(sampleAmount, config.currencyCode, config.primaryLanguage)} • Negatif: ${IndonesianLocalization.formatCurrency(sampleNegative, config.currencyCode, config.primaryLanguage)}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.PrimaryDark,
        )
        Text(
          "Waktu UTC terkonversi: ${IndonesianLocalization.formatUtcDateTime(sampleUtc, config.timezone, config.primaryLanguage)}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )

        if (canManageCompany) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IndonesianTimezone.entries.forEach { tz ->
              NexOutlinedButton(
                text = tz.name,
                onClick = { onSelectTimezone(tz) },
                modifier = Modifier.weight(1f),
                testTag = "loc_tz_${tz.name}",
              )
            }
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            NexOutlinedButton(
              text = "Indonesia",
              onClick = { onSelectLanguage(SupportedLanguage.INDONESIAN) },
              modifier = Modifier.weight(1f),
              testTag = "loc_lang_id",
            )
            NexOutlinedButton(
              text = "English",
              onClick = { onSelectLanguage(SupportedLanguage.ENGLISH) },
              modifier = Modifier.weight(1f),
              testTag = "loc_lang_en",
            )
          }
          NexOutlinedButton(
            text = "Ubah Kebijakan Cuti Bersama",
            onClick = {
              val next =
                when (config.cutiBersamaPolicy) {
                  CutiBersamaPolicy.TENANT_OPTIONAL -> CutiBersamaPolicy.DEDUCT_ANNUAL_LEAVE
                  CutiBersamaPolicy.DEDUCT_ANNUAL_LEAVE -> CutiBersamaPolicy.PAID_COMPANY_LEAVE
                  CutiBersamaPolicy.PAID_COMPANY_LEAVE -> CutiBersamaPolicy.TENANT_OPTIONAL
                }
              onSelectCutiBersama(next)
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "loc_cuti_bersama_btn",
          )
        }
      }
    }

    NexSectionHeader(title = "Kalender Kerja & Cuti Bersama")
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(12.dp),
      modifier = Modifier.fillMaxWidth().testTag("loc_calendar_notice_card"),
    ) {
      Text(
        IndonesianLocalization.sampleCalendarNotice,
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }

    NexSectionHeader(title = "Register Sumber Regulasi Indonesia")
    IndonesianLocalization.ruleSourceRegister.forEach { src ->
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("loc_reg_${src.code.take(10)}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(src.code, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
            NexStatusBadge("Perlu Verifikasi Legal", NexBadgeStyle.Warning)
          }
          Text(src.title, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          Text("Efektif ${src.effectiveDate} • ${src.statusNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }

    NexSectionHeader(title = "Template Dokumen Ketenagakerjaan (12 Jenis)")
    NexCard(
      backgroundColor = NexColors.WarningContainer,
      borderColor = NexColors.WarningBorder,
      contentPadding = PaddingValues(12.dp),
      modifier = Modifier.fillMaxWidth().testTag("loc_docs_disclaimer_card"),
    ) {
      Text(
        "Seluruh 12 template dokumen (PKWT/PKWTT, perpanjangan, mutasi, SP, surat keterangan kerja, dll.) bersifat draf perusahaan dan belum dinyatakan sah secara hukum tanpa peninjauan konsultan hukum.",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
  }
}
