package com.example.feature.tenant.subscription.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexConfirmationDialog
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.tenant.core.domain.InvoiceStatus
import com.example.feature.tenant.core.domain.PrivacyRequestType
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.billing.domain.PlanChangeMode
import com.example.feature.tenant.core.domain.TenantUserStatus
import com.example.feature.tenant.lifecycle.domain.OnboardingStepCode
import com.example.feature.tenant.lifecycle.domain.TenantExportCategory
import com.example.feature.tenant.presentation.TenantUiState

@Composable
fun TenantSubscriptionScreen(
  state: TenantUiState,
  initialSubTab: String,
  onToggleModule: (String, Boolean) -> Unit,
  onFilterAudit: (String) -> Unit,
  onSubmitPrivacyRequest: (String, PrivacyRequestType, String) -> Unit,
  onRequestOwnershipTransfer: (String, String, Boolean) -> Unit,
  onRefresh: () -> Unit,
  onToggleOnboardingStep: (OnboardingStepCode, Boolean) -> Unit = { _, _ -> },
  onApplyIndustryTemplate: (String) -> Unit = {},
  onRequestOwnerRecovery: (String, String, String?) -> Unit = { _, _, _ -> },
  onRequestTenantClosure: (String, Boolean) -> Unit = { _, _ -> },
  onCancelClosureRequest: (String, String) -> Unit = { _, _ -> },
  onCreateExportJob: (TenantExportCategory) -> Unit = {},
  onRequestPlanChange: (String, PlanChangeMode) -> Unit = { _, _ -> },
  onRequestCancelAtPeriodEnd: (String) -> Unit = {},
  onUpdateBillingProfile: (String, String, String, String?) -> Unit = { _, _, _, _ -> },
  modifier: Modifier = Modifier,
) {
  var selectedTab by remember { mutableStateOf(initialSubTab) }
  LaunchedEffect(initialSubTab) { selectedTab = initialSubTab }

  val canManageModules = state.context.hasPermission(TenantPermissions.MODULE_MANAGE)
  val canViewBilling = state.context.hasPermission(TenantPermissions.BILLING_VIEW)
  val canManageBilling = state.context.hasPermission(TenantPermissions.BILLING_MANAGE)
  val canManageSubscription = state.context.hasPermission(TenantPermissions.SUBSCRIPTION_MANAGE)
  val canManagePrivacy = state.context.hasPermission(TenantPermissions.PRIVACY_MANAGE)
  val canTransferOwner = state.context.hasPermission(TenantPermissions.OWNERSHIP_TRANSFER)
  val canManageCompany = state.context.hasPermission(TenantPermissions.COMPANY_MANAGE)
  val canViewPrivacy = state.context.hasPermission(TenantPermissions.PRIVACY_VIEW)

  var showTransferConfirm by remember { mutableStateOf(false) }
  var transferTargetId by remember { mutableStateOf("") }
  var transferReason by remember { mutableStateOf("") }

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Langganan, Audit & Privasi", onRefreshClick = onRefresh)
    NexTabRow(
      tabs =
        listOf(
          NexTabItem("paket", "Paket"),
          NexTabItem("billing", "Tagihan"),
          NexTabItem("modul", "Modul"),
          NexTabItem("siklus", "Siklus Hidup"),
          NexTabItem("audit", "Audit"),
          NexTabItem("privasi", "Privasi & Owner"),
        ),
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("tenant_subscription_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (selectedTab) {
        "paket" -> {
          val sub = state.subscription
          if (sub != null) {
            item {
              NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_sub_card"), contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(sub.planName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                    NexStatusBadge(sub.status.label, NexBadgeStyle.Success)
                  }
                  Text("Siklus: ${sub.billingCycleLabel} • Perpanjangan: ${sub.renewalDateLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text("Kursi aktif: ${sub.activeSeats} / ${sub.maxSeats} • Payment Gateway: ${sub.paymentGatewayStatus}", style = MaterialTheme.typography.labelSmall, color = NexColors.PrimaryDark)
                  Text("Tidak ada pemrosesan kartu kredit/pembayaran live di aplikasi Android ini.", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
          }
          item { NexSectionHeader(title = "Opsi Paket (Fondasi Komersial)") }
          items(state.plans, key = { it.code }) { plan ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${plan.name} (${plan.tierLabel})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text(plan.priceDisplayLabel, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.PrimaryDark)
                }
                Text("Maks ${plan.maxEmployees} karyawan • ${plan.maxBranches} cabang • ${plan.storageQuotaGb} GB • ${plan.includedModules.size} modul", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
          }
          item { NexSectionHeader(title = "Invoice & Riwayat Pembayaran") }
          if (!canViewBilling) {
            item {
              NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp)) {
                Text(state.billingAccessDeniedNote ?: "Akses tagihan dibatasi hanya untuk Tenant Owner (tenant.billing.view).", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
              }
            }
          } else {
            items(state.invoices, key = { it.id }) { inv ->
              val style = if (inv.status == InvoiceStatus.PAID) NexBadgeStyle.Success else NexBadgeStyle.Warning
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(inv.invoiceNumber, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                    NexStatusBadge(inv.status.label, style)
                  }
                  Text("${inv.periodLabel} • ${inv.amountDisplayLabel} • Jatuh tempo ${inv.dueDate}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  Text(inv.paymentNote, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
              }
            }
          }
        }

        "modul" -> {
          item {
            NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
              Text("Menonaktifkan modul tidak menghapus riwayat data. Modul tanpa entitlement paket tidak dapat diaktifkan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
            }
          }
          items(state.modules, key = { it.id }) { mod ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_mod_${mod.code}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(mod.name, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(if (mod.isEntitled) "Entitled" else "Terkunci Paket", if (mod.isEntitled) NexBadgeStyle.Success else NexBadgeStyle.Warning)
                }
                NexSwitch(
                  checked = mod.isEnabled,
                  onCheckedChange = { onToggleModule(mod.id, it) },
                  label = if (mod.isEnabled) "Aktif" else "Nonaktif",
                  subtitle = mod.description,
                  enabled = canManageModules && mod.isEntitled,
                )
              }
            }
          }
        }

        "billing" -> {
          item {
            TenantBillingPanel(
              snapshot = state.billingSnapshot,
              canViewBilling = canViewBilling,
              canManageBilling = canManageBilling,
              canManageSubscription = canManageSubscription,
              onRequestPlanChange = onRequestPlanChange,
              onRequestCancelAtPeriodEnd = onRequestCancelAtPeriodEnd,
              onUpdateBillingProfile = onUpdateBillingProfile,
            )
          }
        }

        "siklus" -> {
          item {
            TenantLifecyclePanel(
              snapshot = state.lifecycleSnapshot,
              canManageCompany = canManageCompany,
              canRequestExport = canViewPrivacy,
              canExportPayroll = canViewBilling,
              canManageClosure = canTransferOwner,
              onToggleOnboardingStep = onToggleOnboardingStep,
              onApplyTemplate = onApplyIndustryTemplate,
              onRequestOwnerRecovery = onRequestOwnerRecovery,
              onRequestTenantClosure = onRequestTenantClosure,
              onCancelClosure = onCancelClosureRequest,
              onCreateExportJob = onCreateExportJob,
            )
          }
        }

        "audit" -> {
          item {
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              listOf("Semua", "Kebijakan", "Cabang", "Pengguna", "Keamanan", "Modul", "Privasi", "Kepemilikan").forEach { cat ->
                val active = state.auditCategoryFilter == cat
                if (active) {
                  NexPrimaryButton(cat, { onFilterAudit(cat) })
                } else {
                  NexSecondaryButton(cat, { onFilterAudit(cat) })
                }
              }
            }
          }
          items(state.auditLogs, key = { it.id }) { log ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_aud_${log.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${log.category} • ${log.action}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge("Immutable", NexBadgeStyle.Neutral)
                }
                Text(log.targetSummary, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("Oleh ${log.actorName} (${log.actorRole}) • ${log.timestampLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }

        "privasi" -> {
          item { NexSectionHeader(title = "Retensi Data & Kepatuhan UU 27/2022 PDP") }
          items(state.retentionPolicies, key = { it.id }) { ret ->
            NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_ret_${ret.id}"), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                  Text(ret.dataCategory, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary, modifier = Modifier.weight(1f))
                  NexStatusBadge(if (ret.hasLegalHold) "Legal Hold" else "${ret.retentionMonths} bln", if (ret.hasLegalHold) NexBadgeStyle.Warning else NexBadgeStyle.Info)
                }
                Text("${ret.strategyLabel} • Dasar: ${ret.legalBasis}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                if (canManagePrivacy) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexOutlinedButton("Ajukan Arsip/Ekspor", { onSubmitPrivacyRequest(ret.id, PrivacyRequestType.EXPORT, "Ekspor berkala") })
                    if (!ret.hasLegalHold) {
                      NexSecondaryButton("Tinjau Anonimisasi", { onSubmitPrivacyRequest(ret.id, PrivacyRequestType.ANONYMIZATION, "Kebijakan retensi selesai") })
                    }
                  }
                }
              }
            }
          }

          item { NexSectionHeader(title = "Transfer Kepemilikan Tenant") }
          if (!canTransferOwner) {
            item {
              NexCard(backgroundColor = NexColors.WarningContainer, borderColor = NexColors.WarningBorder, contentPadding = PaddingValues(12.dp), modifier = Modifier.testTag("tenant_transfer_blocked_card")) {
                Text("Hanya Primary Tenant Owner (tenant.ownership.transfer) yang dapat mengajukan transfer kepemilikan.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
              }
            }
          } else {
            val candidates = state.users.filter { it.status == TenantUserStatus.ACTIVE && !it.isPrimaryOwner }
            item {
              NexCard(modifier = Modifier.fillMaxWidth().testTag("tenant_ownership_transfer_card"), contentPadding = PaddingValues(14.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  Text("Pemilik saat ini: ${state.context.actorName}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                  Text("Proses transfer bersifat atomik via RPC Supabase (`rpc_transfer_tenant_ownership`). Pemilik lama tetap aktif sampai transfer backend berhasil.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                  if (transferTargetId.isBlank() && candidates.isNotEmpty()) {
                    transferTargetId = candidates.first().id
                  }
                  Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    candidates.forEach { cand ->
                      if (transferTargetId == cand.id) {
                        NexPrimaryButton(cand.fullName, { transferTargetId = cand.id })
                      } else {
                        NexSecondaryButton(cand.fullName, { transferTargetId = cand.id })
                      }
                    }
                  }
                  NexTextField(transferReason, { transferReason = it }, "Alasan Transfer (min 8 karakter)")
                  NexPrimaryButton(
                    text = "Ajukan Transfer Kepemilikan",
                    onClick = { showTransferConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "tenant_initiate_transfer_btn",
                  )
                }
              }
            }
            items(state.ownershipTransfers, key = { it.id }) { tr ->
              NexCard(backgroundColor = NexColors.InfoContainer, borderColor = NexColors.InfoBorder, contentPadding = PaddingValues(12.dp)) {
                Text("${tr.currentOwnerName} -> ${tr.targetUserName} (${tr.status.label})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("${tr.reason} • ${tr.requestedAtLabel}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
              }
            }
          }
        }
      }
    }
  }

  if (showTransferConfirm) {
    val targetName = state.users.firstOrNull { it.id == transferTargetId }?.fullName ?: "Kandidat"
    NexConfirmationDialog(
      title = "Konfirmasi Transfer Kepemilikan",
      message = "Apakah Anda yakin mengajukan transfer Primary Tenant Owner ke $targetName? Eksekusi live tetap menunggu RPC atomik Supabase.",
      confirmText = "Konfirmasi",
      isDestructive = true,
      onConfirm = {
        onRequestOwnershipTransfer(transferTargetId, transferReason, true)
        showTransferConfirm = false
      },
      onDismiss = { showTransferConfirm = false },
    )
  }
}
