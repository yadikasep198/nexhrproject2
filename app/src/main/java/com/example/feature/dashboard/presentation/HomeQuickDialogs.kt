package com.example.feature.dashboard.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.model.DataViewState
import com.example.core.model.LeaveApprovalStatus
import com.example.core.model.WorkStatus
import com.example.feature.employee.presentation.HomeModalDestination
import com.example.feature.employee.presentation.NexUiState
import com.example.feature.employee.presentation.ProfileSubDestination
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.copilot.core.domain.CopilotContext
import com.example.feature.copilot.core.domain.CopilotPageContext
import com.example.feature.copilot.presentation.CopilotHubScreen
import com.example.feature.experience.core.domain.ExperienceContext
import com.example.feature.experience.presentation.ExperienceHubScreen
import com.example.feature.payroll.explainability.presentation.EmployeePayslipIntelligenceSection
import com.example.feature.workflow.core.domain.WorkflowContext
import com.example.feature.workflow.presentation.WorkflowHubScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeModalHost(
  uiState: NexUiState,
  onDismiss: () -> Unit,
  onSetDataState: (DataViewState) -> Unit,
  onSetWorkStatus: (WorkStatus) -> Unit,
  onNavigateTab: (NexBottomNavTab) -> Unit,
  onOpenProfileSub: (ProfileSubDestination) -> Unit,
  onOpenExceptionHub: (() -> Unit)? = null,
) {
  if (uiState.homeModalDestination == HomeModalDestination.NONE) return
  var showWorkflowHub by remember { mutableStateOf(false) }
  var showCopilotHub by remember { mutableStateOf(false) }
  var showExperienceHub by remember { mutableStateOf(false) }
  var copilotPageContext by remember { mutableStateOf(CopilotPageContext.HOME) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      when (uiState.homeModalDestination) {
        HomeModalDestination.PAYSLIP -> {
          Text("Slip Gaji Terakhir", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
          Text(
            "Pratinjau UI • Data payroll resmi akan dimuat dari Supabase RLS setelah Phase UI-02.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
          NexCard(backgroundColor = NexColors.PrimaryContainer, borderColor = NexColors.PrimaryBorder) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(uiState.payslip.periodLabel, style = MaterialTheme.typography.titleSmall, color = NexColors.PrimaryDark)
              NexStatusBadge(uiState.payslip.statusLabel, NexBadgeStyle.Success)
            }
            Spacer(Modifier.height(6.dp))
            Text(
              uiState.payslip.netAmountFormatted,
              style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text("Gaji Bersih (Take Home Pay)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          DetailRow("Penghasilan Bruto", uiState.payslip.grossAmountFormatted)
          DetailRow("Potongan Pajak & BPJS", "- ${uiState.payslip.deductionsFormatted}")
          DetailRow("Tanggal Pembayaran", uiState.payslip.paymentDate)
          NexCard(backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border) {
            Text("Payroll Explainability (Phase 09B)", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("Mencakup Gaji Pokok + Tunjangan Tetap/Variabel, Lembur disetujui (PP 35/2021), potongan BPJS (1% Kes, 2% JHT, 1% JP plafon), dan PPh 21 (PP 58/2023 & PMK 168/2023). File PDF dilindungi private bucket (payslips-private) — hanya dapat diakses pemiliknya.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          EmployeePayslipIntelligenceSection()
          com.example.core.designsystem.components.button.NexOutlinedButton(
            text = "Tanya AI Copilot tentang Slip Gaji",
            onClick = {
              copilotPageContext = CopilotPageContext.PAYSLIP
              showCopilotHub = true
            },
            modifier = Modifier.fillMaxWidth().testTag("emp_payslip_copilot_btn"),
          )
        }

        HomeModalDestination.CLAIMS -> {
          ModulePlaceholderBody(
            icon = Icons.Outlined.ReceiptLong,
            tint = NexColors.Purple,
            bg = NexColors.PurpleContainer,
            title = "Klaim & Reimbursement",
            subtitle = "Modul pengajuan kuitansi dan persetujuan keuangan dijadwalkan setelah fondasi Supabase (Phase UI-02/03).",
          )
        }

        HomeModalDestination.OKR -> {
          ModulePlaceholderBody(
            icon = Icons.Outlined.TrackChanges,
            tint = NexColors.TealAccent,
            bg = NexColors.PrimaryContainer,
            title = "OKR & Performa",
            subtitle = "Modul pencapaian Key Results dan evaluasi kuartal belum terhubung ke backend.",
          )
        }

        HomeModalDestination.LEARNING -> {
          ModulePlaceholderBody(
            icon = Icons.Outlined.School,
            tint = NexColors.Rose,
            bg = NexColors.RoseContainer,
            title = "Belajar & LMS",
            subtitle = "Katalog pelatihan karyawan dan sertifikasi internal belum terimplementasi di backend.",
          )
        }

        HomeModalDestination.ALL_SERVICES -> {
          Text("Semua Layanan NexHR", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
          Text("Layanan aktif untuk pratinjau Employee UI:", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
          ServiceRow("Absensi & Waktu", "Check-in GPS, riwayat 7 hari", Icons.Outlined.Schedule, NexColors.Primary) {
            onDismiss(); onNavigateTab(NexBottomNavTab.ABSENSI)
          }
          if (onOpenExceptionHub != null) {
            ServiceRow("Keterlambatan, Pulang Awal & Absen", "Klarifikasi, izin pulang awal & status absen", Icons.Outlined.Schedule, NexColors.Warning) {
              onDismiss(); onOpenExceptionHub()
            }
          }
          ServiceRow("Cuti & Izin", "Saldo cuti dan pengajuan baru", Icons.Outlined.CalendarMonth, NexColors.Secondary) {
            onDismiss(); onNavigateTab(NexBottomNavTab.CUTI)
          }
          ServiceRow("Direktori Karyawan", "Cari kontak & departemen", Icons.Outlined.Group, NexColors.TextSecondary) {
            onDismiss(); onNavigateTab(NexBottomNavTab.PROFIL); onOpenProfileSub(ProfileSubDestination.DIRECTORY)
          }
          ServiceRow("Pusat Dokumen", "PKWTT, NPWP, BPJS (terbatas)", Icons.Outlined.FolderOpen, NexColors.Warning) {
            onDismiss(); onNavigateTab(NexBottomNavTab.PROFIL); onOpenProfileSub(ProfileSubDestination.DOCUMENTS)
          }
          ServiceRow("Fondasi Multi-Role", "Lihat cakupan peran SaaS", Icons.Outlined.AdminPanelSettings, NexColors.Purple) {
            onDismiss(); onNavigateTab(NexBottomNavTab.PROFIL); onOpenProfileSub(ProfileSubDestination.ROLE_FOUNDATION)
          }
          ServiceRow("AI Copilot NexHR", "Tanya absensi, cuti, slip gaji & kebijakan", Icons.Outlined.AutoAwesome, NexColors.Primary) {
            copilotPageContext = CopilotPageContext.HOME
            showCopilotHub = true
          }
          ServiceRow("Pengalaman & Self-Service", "Tugas hari ini, cari SOP, formulir pintar & dokumen", Icons.Outlined.AutoAwesome, NexColors.Secondary) {
            showExperienceHub = true
          }
        }

        HomeModalDestination.UI_STATE_PICKER -> {
          Text("Uji State Antarmuka", style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
          Text("Pilih kondisi layar untuk menguji konsistensi desain Beranda:", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
          Text("Status Kehadiran", style = MaterialTheme.typography.labelLarge, color = NexColors.TextPrimary)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            WorkStatus.entries.forEach { ws ->
              val selected = uiState.workStatus == ws
              Surface(
                modifier =
                  Modifier.weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSetWorkStatus(ws) },
                shape = RoundedCornerShape(12.dp),
                color = if (selected) NexColors.PrimaryContainer else NexColors.SurfaceVariant,
                border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
              ) {
                Text(
                  text = ws.label,
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                )
              }
            }
          }
          HorizontalDivider(color = NexColors.Border)
          Text("State Data", style = MaterialTheme.typography.labelLarge, color = NexColors.TextPrimary)
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DataViewState.entries.forEach { ds ->
              val selected = uiState.dataViewState == ds
              Surface(
                modifier =
                  Modifier.weight(1f)
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSetDataState(ds) },
                shape = RoundedCornerShape(12.dp),
                color = if (selected) NexColors.PrimaryContainer else NexColors.SurfaceVariant,
                border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
              ) {
                Text(
                  text = ds.label,
                  style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                  color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                )
              }
            }
          }
        }

        HomeModalDestination.LEAVE_DETAIL -> {
          val req = uiState.selectedLeaveDetail
          if (req != null) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(req.typeName, style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
              val badgeStyle =
                when (req.status) {
                  LeaveApprovalStatus.APPROVED -> NexBadgeStyle.Success
                  LeaveApprovalStatus.PENDING -> NexBadgeStyle.Warning
                  LeaveApprovalStatus.REJECTED -> NexBadgeStyle.Error
                }
              NexStatusBadge(req.status.label, badgeStyle)
            }
            DetailRow("Rentang Tanggal", req.dateRange)
            DetailRow("Durasi", "${req.durationDays} hari kerja")
            DetailRow("Penyetuju", req.approverName)
            DetailRow("Pengganti", req.delegateName)
            DetailRow("Waktu Pengajuan", req.submittedAt)
            DetailRow("Alasan", req.reason)
            Spacer(modifier = Modifier.height(6.dp))
            com.example.core.designsystem.components.button.NexOutlinedButton(
              text = "Lacak Alur Persetujuan (Workflow)",
              onClick = { showWorkflowHub = true },
              modifier = Modifier.fillMaxWidth(),
            )
            com.example.core.designsystem.components.button.NexOutlinedButton(
              text = "Tanya AI Copilot tentang Cuti",
              onClick = {
                copilotPageContext = CopilotPageContext.LEAVE
                showCopilotHub = true
              },
              modifier = Modifier.fillMaxWidth().testTag("emp_leave_copilot_btn"),
            )
          }
        }

        HomeModalDestination.NONE -> Unit
      }

      Spacer(modifier = Modifier.height(4.dp))
      NexPrimaryButton(
        text = "Tutup",
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth(),
        testTag = "home_modal_close_button",
      )
      Spacer(modifier = Modifier.height(10.dp))
    }
  }
  if (showWorkflowHub) {
    WorkflowHubScreen(
      context =
        WorkflowContext(
          tenantId = AttendancePreviewSeed.TENANT_ID,
          companyName = "PT Nusantara Teknologi",
          actorEmployeeId = "emp-preview-0142",
          actorName = uiState.employee.fullName,
          role = NexRole.EMPLOYEE,
        ),
      onBack = { showWorkflowHub = false },
    )
  }
  if (showCopilotHub) {
    CopilotHubScreen(
      context =
        CopilotContext(
          tenantId = AttendancePreviewSeed.TENANT_ID,
          companyName = "PT Nusantara Teknologi",
          actorEmployeeId = "emp-preview-0142",
          actorName = uiState.employee.fullName,
          role = NexRole.EMPLOYEE,
          pageContext = copilotPageContext,
        ),
      onBack = { showCopilotHub = false },
    )
  }
  if (showExperienceHub) {
    ExperienceHubScreen(
      context =
        ExperienceContext(
          tenantId = AttendancePreviewSeed.TENANT_ID,
          companyName = "PT Nusantara Teknologi",
          actorEmployeeId = uiState.employee.id,
          actorName = uiState.employee.fullName,
          role = NexRole.EMPLOYEE,
          branchName = uiState.tenant.branchName,
          departmentName = uiState.employee.department,
          position = uiState.employee.position,
          employmentStatus = uiState.employee.employmentStatus,
          workScheduleLabel = uiState.shift.displayLabel,
        ),
      onBack = { showExperienceHub = false },
    )
  }
}

@Composable
private fun ModulePlaceholderBody(
  icon: ImageVector,
  tint: Color,
  bg: Color,
  title: String,
  subtitle: String,
) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Box(
      modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(bg),
      contentAlignment = Alignment.Center,
    ) {
      Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
    }
    Column(modifier = Modifier.weight(1f)) {
      Text(title, style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
      NexStatusBadge("Belum Terimplementasi di Backend", NexBadgeStyle.Warning)
    }
  }
  Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = NexColors.TextSecondary)
}

@Composable
private fun DetailRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(
      value,
      style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
      color = NexColors.TextPrimary,
    )
  }
}

@Composable
private fun ServiceRow(
  title: String,
  subtitle: String,
  icon: ImageVector,
  tint: Color,
  onClick: () -> Unit,
) {
  NexCard(
    modifier = Modifier.fillMaxWidth(),
    contentPadding = PaddingValues(12.dp),
    onClick = onClick,
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Box(
        modifier = Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center,
      ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = NexColors.TextPrimary)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      }
    }
  }
}
