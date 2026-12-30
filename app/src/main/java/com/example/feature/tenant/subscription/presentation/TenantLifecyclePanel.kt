package com.example.feature.tenant.subscription.presentation

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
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
import com.example.core.designsystem.components.input.NexSwitch
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.feature.tenant.lifecycle.domain.ClosureRequestStatus
import com.example.feature.tenant.lifecycle.domain.OnboardingStepCode
import com.example.feature.tenant.lifecycle.domain.TenantCapability
import com.example.feature.tenant.lifecycle.domain.TenantExportCategory
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleSnapshot
import com.example.feature.tenant.lifecycle.domain.TenantLifecycleState

/**
 * Tenant-side SaaS Lifecycle Management panel (Phase 10C).
 * Strictly scoped to Tenant Owner / Tenant Admin capabilities.
 * Platform Super Admin (web-only) overrides are intentionally excluded from Android.
 */
@Composable
fun TenantLifecyclePanel(
  snapshot: TenantLifecycleSnapshot?,
  canManageCompany: Boolean,
  canRequestExport: Boolean,
  canExportPayroll: Boolean,
  canManageClosure: Boolean,
  onToggleOnboardingStep: (OnboardingStepCode, Boolean) -> Unit,
  onApplyTemplate: (String) -> Unit,
  onRequestOwnerRecovery: (String, String, String?) -> Unit,
  onRequestTenantClosure: (String, Boolean) -> Unit,
  onCancelClosure: (String, String) -> Unit,
  onCreateExportJob: (TenantExportCategory) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (snapshot == null) {
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(14.dp),
      modifier = modifier.fillMaxWidth().testTag("lifecycle_loading_card"),
    ) {
      Text(
        "Status siklus hidup tenant belum dimuat. Tarik atau ketuk segarkan.",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
    return
  }

  var selectedCategory by remember { mutableStateOf(TenantExportCategory.COMPANY_PROFILE) }
  var recoveryEmail by remember { mutableStateOf("") }
  var recoveryReason by remember { mutableStateOf("") }
  var closureReason by remember { mutableStateOf("") }
  var showClosureDialog by remember { mutableStateOf(false) }

  val stateBadgeStyle =
    when (snapshot.currentState) {
      TenantLifecycleState.ACTIVE,
      TenantLifecycleState.TRIAL -> NexBadgeStyle.Success
      TenantLifecycleState.PAYMENT_RESTRICTED,
      TenantLifecycleState.REACTIVATION_PENDING,
      TenantLifecycleState.CLOSURE_PENDING,
      TenantLifecycleState.SUSPENDED -> NexBadgeStyle.Warning
      TenantLifecycleState.CLOSED,
      TenantLifecycleState.ARCHIVED -> NexBadgeStyle.Neutral
      else -> NexBadgeStyle.Info
    }

  val activeClosure =
    snapshot.closureRequests.firstOrNull {
      it.status == ClosureRequestStatus.CONFIRMED_GRACE_PERIOD ||
        it.status == ClosureRequestStatus.REQUESTED
    }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. State Machine Status Card
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("lifecycle_state_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "Siklus Hidup Tenant",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            modifier = Modifier.weight(1f),
          )
          NexStatusBadge(snapshot.currentState.label, stateBadgeStyle)
        }
        Text(
          "Tenant ID: ${snapshot.tenantId} • Revisi v${snapshot.revisionNumber}",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        if (snapshot.activeSuspensionReason != null) {
          Text(
            "Alasan pembatasan: ${snapshot.activeSuspensionReason.label}. Data historis tetap utuh dan tidak dihapus.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.PrimaryDark,
          )
        }
        Text(
          snapshot.backendStatusNote,
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        Text(
          "Panel Platform Super Admin bersifat web-only dan tidak tersedia di aplikasi Android ini.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }

    // 2. Capability Restrictions Card
    if (snapshot.restrictedCapabilities.isNotEmpty()) {
      NexCard(
        backgroundColor = NexColors.WarningContainer,
        borderColor = NexColors.WarningBorder,
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("lifecycle_restrictions_card"),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            "Pembatasan Kapabilitas Aktif",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            snapshot.restrictedCapabilities.joinToString(" • ") { it.label },
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          Text(
            "Baca riwayat data & log audit tetap terjaga sesuai kebijakan retensi.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }

    // 3. Owner != Employee Separation & Recovery
    NexSectionHeader(title = "Kepemilikan & Pemulihan Owner")
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(12.dp),
      modifier = Modifier.fillMaxWidth().testTag("lifecycle_owner_separation_card"),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          "Pemisahan Owner vs Karyawan Aktif",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          "Primary Owner (${snapshot.primaryOwner.userId}): Tertaut Profil Karyawan = ${if (snapshot.primaryOwner.isEmployeeProfileLinked) "Ya" else "Tidak"} • Wajib Absensi = ${if (snapshot.primaryOwner.requiresAttendanceObligation) "Ya" else "Tidak"}.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        NexTextField(recoveryEmail, { recoveryEmail = it }, "Email Pemulihan Owner")
        NexTextField(recoveryReason, { recoveryReason = it }, "Alasan Pemulihan (min 8 karakter)")
        NexOutlinedButton(
          text = "Ajukan Tiket Pemulihan Owner",
          onClick = {
            onRequestOwnerRecovery(recoveryEmail, recoveryReason, null)
            recoveryEmail = ""
            recoveryReason = ""
          },
          modifier = Modifier.fillMaxWidth().testTag("lifecycle_recovery_button"),
        )
        snapshot.recoveryRequests.forEach { req ->
          Text(
            "• ${req.requestedByEmail} (${req.status.label}) — ${req.reason}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextPrimary,
          )
        }
      }
    }

    // 4. 10-Step Onboarding & Optional Editable Templates
    NexSectionHeader(title = "Onboarding Perusahaan (10 Langkah)")
    val onboarding = snapshot.onboarding
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("lifecycle_onboarding_progress"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "${onboarding.completedCount} / ${onboarding.totalCount} selesai (${onboarding.completionPercent}%)",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          NexStatusBadge(
            onboarding.appliedTemplateCode ?: "Custom",
            NexBadgeStyle.Info,
          )
        }
        LinearProgressIndicator(
          progress = { onboarding.completionPercent / 100f },
          modifier = Modifier.fillMaxWidth(),
          color = NexColors.PrimaryDark,
        )
        Text(
          "Template industri bersifat opsional dan bebas diubah sesuai kebutuhan perusahaan.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          snapshot.templates.forEach { tpl ->
            val selected = onboarding.appliedTemplateCode == tpl.code
            val btnModifier = Modifier.testTag("lifecycle_template_chip_${tpl.code}")
            if (selected) {
              NexPrimaryButton(tpl.name, { onApplyTemplate(tpl.code) }, modifier = btnModifier)
            } else {
              NexSecondaryButton(tpl.name, { onApplyTemplate(tpl.code) }, modifier = btnModifier)
            }
          }
        }
        val canEditConfig =
          canManageCompany && TenantCapability.CONFIGURATION_EDIT !in snapshot.restrictedCapabilities
        onboarding.steps.forEach { step ->
          NexSwitch(
            checked = step.isCompleted,
            onCheckedChange = { onToggleOnboardingStep(step.code, it) },
            label = step.code.label,
            subtitle = step.note ?: "Belum dilengkapi • diperbarui ${step.updatedAtLabel}",
            enabled = canEditConfig,
            modifier = Modifier.testTag("lifecycle_onboarding_step_${step.code.name.lowercase()}"),
          )
        }
      }
    }

    // 5. 9-Category Isolated Data Export
    NexSectionHeader(title = "Ekspor Data Tenant (9 Kategori)")
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("lifecycle_export_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "Setiap job ekspor diisolasi per tenant, dicatat SHA-256 checksum, dan diarahkan ke path privat. Unduhan signed URL live menunggu Supabase Storage (BLOCKED).",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          TenantExportCategory.entries.forEach { cat ->
            val mod = Modifier.testTag("lifecycle_export_category_${cat.name.lowercase()}")
            if (selectedCategory == cat) {
              NexPrimaryButton(cat.label, { selectedCategory = cat }, modifier = mod)
            } else {
              NexSecondaryButton(cat.label, { selectedCategory = cat }, modifier = mod)
            }
          }
        }
        val exportAllowed =
          canRequestExport &&
            TenantCapability.DATA_EXPORT !in snapshot.restrictedCapabilities &&
            (selectedCategory != TenantExportCategory.PAYROLL || canExportPayroll)
        NexPrimaryButton(
          text =
            if (selectedCategory == TenantExportCategory.PAYROLL && !canExportPayroll) {
              "Ekspor Payroll (Khusus Owner)"
            } else {
              "Buat Job Ekspor: ${selectedCategory.label}"
            },
          onClick = { onCreateExportJob(selectedCategory) },
          enabled = exportAllowed,
          modifier = Modifier.fillMaxWidth(),
          testTag = "lifecycle_create_export_btn",
        )
        snapshot.exportJobs.forEach { job ->
          NexCard(
            backgroundColor = NexColors.Background,
            contentPadding = PaddingValues(10.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  job.category.label,
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.TextPrimary,
                )
                NexStatusBadge(job.status.label, NexBadgeStyle.Info)
              }
              Text(
                "Path: ${job.privateStoragePath ?: "-"} • ${job.rowCount} baris",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
              )
              Text(
                "SHA-256: ${job.sha256Checksum?.take(20) ?: "-"}… • Kadaluwarsa: ${job.expiresAtLabel ?: "-"}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
            }
          }
        }
      }
    }

    // 6. Safe Tenant Closure (Grace Period, No Hard Delete)
    NexSectionHeader(title = "Penutupan & Retensi Tenant")
    if (!canManageClosure) {
      NexCard(
        backgroundColor = NexColors.WarningContainer,
        borderColor = NexColors.WarningBorder,
        contentPadding = PaddingValues(12.dp),
        modifier = Modifier.fillMaxWidth().testTag("lifecycle_closure_blocked_card"),
      ) {
        Text(
          "Hanya Primary Tenant Owner (tenant.ownership.transfer) yang dapat mengajukan atau membatalkan penutupan tenant.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextPrimary,
        )
      }
    } else if (activeClosure != null) {
      NexCard(
        backgroundColor = NexColors.WarningContainer,
        borderColor = NexColors.WarningBorder,
        contentPadding = PaddingValues(14.dp),
        modifier = Modifier.fillMaxWidth().testTag("lifecycle_active_closure_card"),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text(
            "Penutupan Tertunda — ${activeClosure.status.label}",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          Text(
            "Alasan: ${activeClosure.reason} • Masa tenggang hingga ${activeClosure.graceEndsAtLabel ?: "-"}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          Text(
            activeClosure.retentionNote,
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
          NexPrimaryButton(
            text = "Batalkan Penutupan & Aktifkan Kembali",
            onClick = {
              onCancelClosure(activeClosure.id, "Pembatalan penutupan dalam masa tenggang oleh Owner")
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "lifecycle_cancel_closure_btn",
          )
        }
      }
    } else if (snapshot.currentState == TenantLifecycleState.ACTIVE ||
      snapshot.currentState == TenantLifecycleState.TRIAL ||
      snapshot.currentState == TenantLifecycleState.PAYMENT_RESTRICTED ||
      snapshot.currentState == TenantLifecycleState.SUSPENDED
    ) {
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("lifecycle_closure_card"),
        contentPadding = PaddingValues(14.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Penutupan bersifat aman (tanpa hard delete langsung) dengan masa tenggang 30 hari dan penegakan Legal Hold bila aktif.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          NexTextField(closureReason, { closureReason = it }, "Alasan Penutupan (min 8 karakter)")
          NexOutlinedButton(
            text = "Ajukan Penutupan Tenant",
            onClick = { showClosureDialog = true },
            modifier = Modifier.fillMaxWidth().testTag("lifecycle_closure_button"),
          )
        }
      }
    }

    // 7. Immutable Lifecycle Audit Trail
    NexSectionHeader(title = "Riwayat Transisi Siklus Hidup")
    Column(
      modifier = Modifier.fillMaxWidth().testTag("lifecycle_events_list"),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      snapshot.events.forEach { ev ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "${ev.fromState.label} → ${ev.toState.label}",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
                modifier = Modifier.weight(1f),
              )
              NexStatusBadge("v${ev.revisionNumber}", NexBadgeStyle.Neutral)
            }
            Text(ev.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Text(
              "${ev.actorClass.label} (${ev.actorUserId}) • ${ev.createdAtLabel}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
        }
      }
    }
  }

  if (showClosureDialog) {
    NexConfirmationDialog(
      title = "Konfirmasi Penutupan Tenant",
      message =
        "Tenant akan memasuki masa tenggang 30 hari sebelum penutupan/arsip final. Data tidak langsung dihapus permanen dan tetap dapat diekspor bila diizinkan.",
      confirmText = "Ajukan Penutupan",
      isDestructive = true,
      onConfirm = {
        onRequestTenantClosure(closureReason, true)
        closureReason = ""
        showClosureDialog = false
      },
      onDismiss = { showClosureDialog = false },
    )
  }
}
