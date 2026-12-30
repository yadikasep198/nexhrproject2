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
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.feature.tenant.billing.domain.BillingCalculator
import com.example.feature.tenant.billing.domain.InvoiceLifecycleStatus
import com.example.feature.tenant.billing.domain.PlanChangeMode
import com.example.feature.tenant.billing.domain.SubscriptionLifecycleState
import com.example.feature.tenant.billing.domain.TenantBillingSnapshot
import java.math.BigDecimal

/**
 * Tenant Owner Billing & Subscription Panel (Phase 10D).
 * Strictly scoped to Tenant Owner capabilities. Never stores raw card credentials,
 * never fakes live payment success, and excludes Platform Super Admin controls.
 */
@Composable
fun TenantBillingPanel(
  snapshot: TenantBillingSnapshot?,
  canViewBilling: Boolean,
  canManageBilling: Boolean,
  canManageSubscription: Boolean,
  onRequestPlanChange: (String, PlanChangeMode) -> Unit,
  onRequestCancelAtPeriodEnd: (String) -> Unit,
  onUpdateBillingProfile: (String, String, String, String?) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (!canViewBilling) {
    NexCard(
      backgroundColor = NexColors.WarningContainer,
      borderColor = NexColors.WarningBorder,
      contentPadding = PaddingValues(14.dp),
      modifier = modifier.fillMaxWidth().testTag("billing_access_denied_card"),
    ) {
      Text(
        "Akses billing dan invoice dibatasi khusus Tenant Owner (tenant.billing.view).",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
    return
  }

  if (snapshot == null) {
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      contentPadding = PaddingValues(14.dp),
      modifier = modifier.fillMaxWidth().testTag("billing_loading_card"),
    ) {
      Text(
        "Data billing belum dimuat. Ketuk segarkan untuk mengambil ringkasan langganan.",
        style = MaterialTheme.typography.bodySmall,
        color = NexColors.TextPrimary,
      )
    }
    return
  }

  var pendingPlanCode by remember { mutableStateOf<String?>(null) }
  var pendingPlanMode by remember { mutableStateOf(PlanChangeMode.SCHEDULED_UPGRADE) }
  var showCancelDialog by remember { mutableStateOf(false) }
  var cancelReason by remember { mutableStateOf("") }

  var entityName by remember(snapshot.billingAccount.legalEntityName) { mutableStateOf(snapshot.billingAccount.legalEntityName) }
  var billingEmail by remember(snapshot.billingAccount.billingEmail) { mutableStateOf(snapshot.billingAccount.billingEmail) }
  var billingAddress by remember(snapshot.billingAccount.billingAddress) { mutableStateOf(snapshot.billingAccount.billingAddress) }
  var npwpRef by remember(snapshot.billingAccount.npwpReference) { mutableStateOf(snapshot.billingAccount.npwpReference.orEmpty()) }

  val sub = snapshot.subscription
  val subBadgeStyle =
    when (sub.state) {
      SubscriptionLifecycleState.ACTIVE,
      SubscriptionLifecycleState.TRIALING -> NexBadgeStyle.Success
      SubscriptionLifecycleState.PAST_DUE,
      SubscriptionLifecycleState.PAYMENT_RETRY,
      SubscriptionLifecycleState.GRACE_PERIOD,
      SubscriptionLifecycleState.CANCEL_AT_PERIOD_END,
      SubscriptionLifecycleState.SUSPENDED -> NexBadgeStyle.Warning
      else -> NexBadgeStyle.Neutral
    }

  val totalOutstanding =
    snapshot.invoices.fold(BigDecimal.ZERO) { acc, inv -> acc.add(inv.calculation.outstandingBalance) }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. Active Subscription & Gateway Transparency
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("billing_subscription_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "${sub.snapshotPlanName} v${sub.snapshotPlanVersion}",
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            modifier = Modifier.weight(1f),
          )
          NexStatusBadge(sub.state.label, subBadgeStyle)
        }
        Text(
          "Periode: ${sub.periodStartLabel} s/d ${sub.periodEndLabel} • Renewal: ${sub.nextRenewalLabel} (${sub.interval.label})",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Text(
          "Revisi v${sub.revisionNumber} • Saldo tertagih: ${BillingCalculator.formatIdr(totalOutstanding)}",
          style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.PrimaryDark,
        )
        if (sub.pendingPlanCode != null) {
          Text(
            "Perubahan terjadwal ke paket '${sub.pendingPlanCode}' efektif ${sub.pendingChangeEffectiveLabel ?: "-"}.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.PrimaryDark,
          )
        }
        Text(
          "Payment Gateway: ${snapshot.paymentGatewayStatus}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }

    // 2. Usage vs Plan Limits
    NexSectionHeader(title = "Penggunaan & Kuota Paket")
    NexCard(
      modifier = Modifier.fillMaxWidth().testTag("billing_usage_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val empRatio = (snapshot.activeEmployees.toFloat() / sub.snapshotEmployeeLimit.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        Text(
          "Karyawan aktif: ${snapshot.activeEmployees} / ${sub.snapshotEmployeeLimit}",
          style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.TextPrimary,
        )
        LinearProgressIndicator(progress = { empRatio }, modifier = Modifier.fillMaxWidth(), color = NexColors.PrimaryDark)

        val brRatio = (snapshot.activeBranches.toFloat() / sub.snapshotBranchLimit.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        Text(
          "Cabang aktif: ${snapshot.activeBranches} / ${sub.snapshotBranchLimit} • Storage: ${snapshot.usedStorageGb} / ${sub.snapshotStorageQuotaGb} GB",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        LinearProgressIndicator(progress = { brRatio }, modifier = Modifier.fillMaxWidth(), color = NexColors.PrimaryDark)
        Text(
          "Modul entitled: ${sub.snapshotModules.joinToString(", ")}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
      }
    }

    // 3. Deterministic Decimal Breakdown & Indonesian Tax Notice
    val calc = snapshot.latestCalculation
    NexSectionHeader(title = "Rincian Kalkulasi Tagihan (${calc.roundingRule})")
    NexCard(
      backgroundColor = NexColors.InfoContainer,
      borderColor = NexColors.InfoBorder,
      modifier = Modifier.fillMaxWidth().testTag("billing_calculation_card"),
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Subtotal Kotor (Gross): ${BillingCalculator.formatIdr(calc.grossAmount)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Diskon: -${BillingCalculator.formatIdr(calc.discountAmount)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Dasar Pengenaan Pajak (DPP): ${BillingCalculator.formatIdr(calc.taxableBase)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Pajak (${snapshot.activeTaxConfig.label}): ${BillingCalculator.formatIdr(calc.taxAmount)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text("Kredit Diterapkan: -${BillingCalculator.formatIdr(calc.creditsApplied)}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Text(
          "Total Tagihan Periode: ${BillingCalculator.formatIdr(calc.amountDue)}",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.PrimaryDark,
        )
        Text(snapshot.taxComplianceNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
      }
    }

    // 4. Configurable Plan Comparison (Upgrade / Downgrade)
    NexSectionHeader(title = "Perbandingan & Perubahan Paket")
    snapshot.availablePlans.forEach { plan ->
      val isCurrent = plan.planCode == sub.planCode
      val isUpgrade = plan.employeeLimit > sub.snapshotEmployeeLimit
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("billing_plan_${plan.planCode}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(
              "${plan.planName} v${plan.versionNumber}",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            NexStatusBadge(
              if (isCurrent) "Paket Aktif" else BillingCalculator.formatIdr(plan.annualBasePrice) + "/thn",
              if (isCurrent) NexBadgeStyle.Success else NexBadgeStyle.Info,
            )
          }
          Text(
            "Maks ${plan.employeeLimit} karyawan • ${plan.branchLimit} cabang • ${plan.storageQuotaGb} GB • ${plan.includedModules.size} modul",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          if (!isCurrent && canManageSubscription) {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              if (isUpgrade) {
                NexPrimaryButton(
                  text = "Jadwalkan Upgrade",
                  onClick = {
                    pendingPlanCode = plan.planCode
                    pendingPlanMode = PlanChangeMode.SCHEDULED_UPGRADE
                  },
                  testTag = "billing_upgrade_${plan.planCode}",
                )
              } else {
                NexSecondaryButton(
                  text = "Downgrade Akhir Periode",
                  onClick = {
                    pendingPlanCode = plan.planCode
                    pendingPlanMode = PlanChangeMode.END_OF_PERIOD_DOWNGRADE
                  },
                  testTag = "billing_downgrade_${plan.planCode}",
                )
              }
            }
          }
        }
      }
    }

    // 5. Immutable Invoice History & Credit Notes
    NexSectionHeader(title = "Riwayat Invoice (Immutable)")
    snapshot.invoices.forEach { inv ->
      val style =
        when (inv.status) {
          InvoiceLifecycleStatus.PAID -> NexBadgeStyle.Success
          InvoiceLifecycleStatus.ISSUED,
          InvoiceLifecycleStatus.OVERDUE -> NexBadgeStyle.Warning
          else -> NexBadgeStyle.Neutral
        }
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("billing_invoice_${inv.id}"),
        contentPadding = PaddingValues(12.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(inv.invoiceNumber, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(inv.status.label, style)
          }
          Text(
            "${inv.periodLabel} • Total ${BillingCalculator.formatIdr(inv.calculation.amountDue)} • Sisa ${BillingCalculator.formatIdr(inv.calculation.outstandingBalance)}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
          Text(
            "Jatuh tempo ${inv.dueDate} • ${inv.pdfStatusNote}",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
        }
      }
    }

    if (snapshot.creditNotes.isNotEmpty()) {
      NexSectionHeader(title = "Credit Notes")
      snapshot.creditNotes.forEach { cn ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Text("${cn.creditNoteNumber} • -${BillingCalculator.formatIdr(cn.amount)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(cn.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
        }
      }
    }

    // 6. Payment History
    NexSectionHeader(title = "Riwayat Pembayaran")
    if (snapshot.payments.isEmpty()) {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Text("Belum ada transaksi pembayaran tercatat.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
      }
    } else {
      snapshot.payments.forEach { pay ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(pay.externalReference, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(pay.reconciliationStatus.label, NexBadgeStyle.Info)
          }
          Text(
            "${BillingCalculator.formatIdr(pay.amountPaid)} • ${pay.providerName} • ${pay.paidAtLabel}",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }

    // 7. Billing Profile & Safe Cancellation
    NexSectionHeader(title = "Profil Penagihan")
    NexCard(modifier = Modifier.fillMaxWidth().testTag("billing_profile_card"), contentPadding = PaddingValues(14.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NexTextField(entityName, { entityName = it }, "Nama Badan Hukum")
        NexTextField(billingEmail, { billingEmail = it }, "Email Penagihan")
        NexTextField(billingAddress, { billingAddress = it }, "Alamat Penagihan")
        NexTextField(npwpRef, { npwpRef = it }, "Referensi NPWP (Opsional)")
        if (canManageBilling) {
          NexOutlinedButton(
            text = "Simpan Profil Penagihan",
            onClick = { onUpdateBillingProfile(entityName, billingEmail, billingAddress, npwpRef.ifBlank { null }) },
            modifier = Modifier.fillMaxWidth().testTag("billing_save_profile_btn"),
          )
        }
      }
    }

    if (canManageSubscription && !sub.cancelAtPeriodEnd && sub.state == SubscriptionLifecycleState.ACTIVE) {
      NexCard(
        backgroundColor = NexColors.WarningContainer,
        borderColor = NexColors.WarningBorder,
        modifier = Modifier.fillMaxWidth().testTag("billing_cancel_card"),
        contentPadding = PaddingValues(14.dp),
      ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(
            "Pembatalan di akhir periode menjaga akses tetap aktif hingga ${sub.periodEndLabel} dan tidak menghapus data karyawan.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
          NexTextField(cancelReason, { cancelReason = it }, "Alasan Pembatalan (min 8 karakter)")
          NexOutlinedButton(
            text = "Ajukan Pembatalan Akhir Periode",
            onClick = { showCancelDialog = true },
            modifier = Modifier.fillMaxWidth().testTag("billing_cancel_btn"),
          )
        }
      }
    }

    if (snapshot.notifications.isNotEmpty()) {
      NexSectionHeader(title = "Notifikasi Billing")
      snapshot.notifications.forEach { ntf ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
          Text("${ntf.title} (${ntf.deliveryStatus})", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
          Text(ntf.body, style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }
  }

  val targetPlan = pendingPlanCode
  if (targetPlan != null) {
    NexConfirmationDialog(
      title = "Konfirmasi Perubahan Paket",
      message = "Ajukan ${pendingPlanMode.label} ke paket '$targetPlan'? Data karyawan dan riwayat historis tidak akan dihapus. Aktivasi berbayar tetap menunggu konfirmasi backend.",
      confirmText = "Konfirmasi",
      isDestructive = false,
      onConfirm = {
        onRequestPlanChange(targetPlan, pendingPlanMode)
        pendingPlanCode = null
      },
      onDismiss = { pendingPlanCode = null },
    )
  }

  if (showCancelDialog) {
    NexConfirmationDialog(
      title = "Konfirmasi Pembatalan Akhir Periode",
      message = "Langganan tetap berjalan sampai akhir periode (${sub.periodEndLabel}) dan tidak memperpanjang otomatis.",
      confirmText = "Batalkan Perpanjangan",
      isDestructive = true,
      onConfirm = {
        onRequestCancelAtPeriodEnd(cancelReason)
        cancelReason = ""
        showCancelDialog = false
      },
      onDismiss = { showCancelDialog = false },
    )
  }
}
