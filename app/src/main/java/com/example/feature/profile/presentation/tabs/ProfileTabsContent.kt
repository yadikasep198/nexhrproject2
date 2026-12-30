package com.example.feature.profile.presentation.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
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
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.hr.corehr.domain.CoreHrProfileCorrectionRequest
import com.example.feature.profile.domain.EmergencyContactChangeRequest
import com.example.feature.profile.domain.EmployeeActivity
import com.example.feature.profile.domain.EmployeeEmergencyContact
import com.example.feature.profile.domain.EmployeeEmployment
import com.example.feature.profile.domain.EmploymentHistoryItem
import com.example.feature.profile.domain.ProfileSecurityRules

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmploymentTabContent(
  employment: EmployeeEmployment?,
  history: List<EmploymentHistoryItem>,
  correctionRequests: List<CoreHrProfileCorrectionRequest> = emptyList(),
  onSubmitCorrection: (String, String, String, () -> Unit) -> Unit = { _, _, _, onDone -> onDone() },
) {
  var showSelfServiceSheet by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier.fillMaxWidth().testTag("profile_tab_employment"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (employment != null) {
      InfoKeyValueCard(
        title = "Data Kepegawaian",
        rows =
          listOf(
            "Perusahaan" to employment.companyName,
            "NIP / Kode" to employment.employeeCode,
            "Status Kerja" to employment.employmentType,
            "Masa Kontrak" to employment.contractPeriodLabel,
            "Departemen" to employment.departmentName,
            "Divisi" to employment.divisionName,
            "Jabatan" to employment.positionName,
            "Grade / Level" to employment.gradeLevel,
            "Lokasi Kerja" to employment.branchName,
            "Jadwal Kerja" to employment.workScheduleLabel,
            "Atasan Langsung" to employment.directManagerName,
            "Tanggal Bergabung" to employment.joinDateLabel,
            "NPWP (Disamarkan)" to employment.maskedTaxId,
            "Rekening (Disamarkan)" to employment.maskedBankAccount,
          ),
      )
    }

    if (history.isNotEmpty()) {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Text(
          text = "Riwayat Kepegawaian",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        history.forEachIndexed { idx, item ->
          Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = item.title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
                modifier = Modifier.weight(1f),
              )
              NexStatusBadge(
                text = item.statusLabel,
                style = if (item.statusLabel == "Aktif") NexBadgeStyle.Success else NexBadgeStyle.Neutral,
              )
            }
            Text(
              text = item.description,
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
            Text(
              text = "Berlaku: ${item.effectiveDateLabel}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
          if (idx < history.lastIndex) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexColors.Border.copy(alpha = 0.6f)))
          }
        }
      }
    }

    NexCard(modifier = Modifier.fillMaxWidth(), backgroundColor = NexColors.SurfaceVariant, borderColor = NexColors.Border) {
      Text(
        text = "Self-Service Data Karyawan (Terkontrol)",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      Spacer(modifier = Modifier.height(4.dp))
      Text(
        text = "Field terkontrol (NIP, status kerja, gaji/payroll, role, kontrak, histori) hanya dapat diubah oleh HR berizin. Anda dapat mengajukan koreksi data kontak/pribadi atau koreksi profil untuk direview HR.",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
      Spacer(modifier = Modifier.height(8.dp))
      NexOutlinedButton(
        text = "Ajukan Koreksi Data Profil",
        leadingIcon = Icons.Outlined.Edit,
        onClick = { showSelfServiceSheet = true },
        modifier = Modifier.fillMaxWidth(),
        testTag = "profile_self_service_correction_btn",
      )
      if (correctionRequests.isNotEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        correctionRequests.forEach { r ->
          Text("• ${r.fieldName}: ${r.requestedValue} (${r.status.label})", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }
    }
  }

  if (showSelfServiceSheet) {
    var fieldName by remember { mutableStateOf("phone_number") }
    var requestedValue by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    NexBottomSheet(onDismissRequest = { showSelfServiceSheet = false }) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text("Ajukan Koreksi Profil (Review HR)", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        NexTextField(value = fieldName, onValueChange = { fieldName = it }, label = "Field Profil (misal: phone_number / preferred_name)", placeholder = "phone_number")
        NexTextField(value = requestedValue, onValueChange = { requestedValue = it }, label = "Nilai Baru", placeholder = "0812xxxxxxxx")
        NexTextField(value = reason, onValueChange = { reason = it }, label = "Alasan Koreksi", placeholder = "Pergantian nomor aktif pribadi")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          NexSecondaryButton(text = "Batal", onClick = { showSelfServiceSheet = false }, modifier = Modifier.weight(1f))
          NexPrimaryButton(
            text = "Kirim Pengajuan",
            onClick = { onSubmitCorrection(fieldName, requestedValue, reason) { showSelfServiceSheet = false } },
            modifier = Modifier.weight(1.3f),
            testTag = "profile_submit_correction_btn",
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmergencyTabContent(
  contacts: List<EmployeeEmergencyContact>,
  pendingRequests: List<EmergencyContactChangeRequest>,
  onSubmitChangeRequest: (String, String, String, String, String, () -> Unit) -> Unit,
) {
  var showChangeSheet by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier.fillMaxWidth().testTag("profile_tab_emergency"),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    contacts.forEach { contact ->
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = if (contact.isPrimary) "Kontak Darurat Utama" else "Kontak Darurat Tambahan",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
          )
          NexStatusBadge(text = contact.verificationStatus, style = NexBadgeStyle.Success)
        }
        Spacer(modifier = Modifier.height(8.dp))
        KeyValueRow("Nama Lengkap", contact.fullName)
        KeyValueRow("Hubungan", contact.relationship)
        KeyValueRow("Telepon Utama", contact.phoneNumber)
        if (!contact.alternatePhone.isNullOrBlank()) {
          KeyValueRow("Telepon Alternatif", contact.alternatePhone)
        }
        KeyValueRow("Kota Domisili", contact.city, showDivider = false)
      }
    }

    NexOutlinedButton(
      text = "Ajukan Perubahan Kontak Darurat",
      leadingIcon = Icons.Outlined.Edit,
      onClick = { showChangeSheet = true },
      modifier = Modifier.fillMaxWidth(),
      testTag = "emergency_request_change_button",
    )

    NexCard(
      backgroundColor = NexColors.SurfaceVariant,
      borderColor = NexColors.Border,
      contentPadding = PaddingValues(12.dp),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text(
        text = "Perubahan data kontak darurat tidak menimpa catatan resmi secara langsung dan wajib menunggu verifikasi tim HR.",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextMuted,
      )
    }

    if (pendingRequests.isNotEmpty()) {
      NexCard(modifier = Modifier.fillMaxWidth()) {
        Text(
          text = "Riwayat Permintaan Perubahan",
          style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Spacer(modifier = Modifier.height(8.dp))
        pendingRequests.forEachIndexed { idx, req ->
          Column(verticalArrangement = Arrangement.spacedBy(3.dp), modifier = Modifier.padding(vertical = 4.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${req.fullName} (${req.relationship})",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = NexColors.TextPrimary,
              )
              NexStatusBadge(text = req.status.label, style = NexBadgeStyle.Warning)
            }
            Text(
              text = "Telp: ${req.phoneNumber} • ${req.city}",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
            Text(
              text = "Alasan: ${req.reason} • ${req.submittedAtLabel}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
          if (idx < pendingRequests.lastIndex) {
            Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexColors.Border.copy(alpha = 0.6f)))
          }
        }
      }
    }
  }

  if (showChangeSheet) {
    var fullName by remember { mutableStateOf("") }
    var relationship by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    var formError by remember { mutableStateOf<String?>(null) }

    NexBottomSheet(onDismissRequest = { showChangeSheet = false }) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = NexSpacing.ScreenPadding)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Text(
          text = "Ajukan Perubahan Kontak Darurat",
          style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
          color = NexColors.TextPrimary,
        )
        Text(
          text = "Pengajuan akan dikirim ke antrean persetujuan HR.",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextMuted,
        )
        NexTextField(value = fullName, onValueChange = { fullName = it; formError = null }, label = "Nama Lengkap", placeholder = "Contoh: Rina Wijaya")
        NexTextField(value = relationship, onValueChange = { relationship = it; formError = null }, label = "Hubungan", placeholder = "Contoh: Istri / Orang Tua")
        NexTextField(value = phone, onValueChange = { phone = it; formError = null }, label = "Nomor Telepon", placeholder = "0812xxxxxxxx")
        NexTextField(value = city, onValueChange = { city = it; formError = null }, label = "Kota Domisili", placeholder = "Jakarta Selatan")
        NexTextField(value = reason, onValueChange = { reason = it; formError = null }, label = "Alasan Pembaruan", placeholder = "Pergantian nomor aktif", singleLine = false, maxLines = 3)
        if (formError != null) {
          Text(formError.orEmpty(), style = MaterialTheme.typography.labelMedium, color = NexColors.Error)
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
          NexSecondaryButton(text = "Batal", onClick = { showChangeSheet = false }, modifier = Modifier.weight(1f))
          NexPrimaryButton(
            text = "Kirim ke HR",
            onClick = {
              val err = ProfileSecurityRules.validateEmergencyContactChange(fullName, relationship, phone, city, reason)
              if (err != null) {
                formError = err
              } else {
                onSubmitChangeRequest(fullName, relationship, phone, city, reason) { showChangeSheet = false }
              }
            },
            modifier = Modifier.weight(1.3f),
          )
        }
      }
    }
  }
}

@Composable
fun ActivityTabContent(logs: List<EmployeeActivity>) {
  Column(
    modifier = Modifier.fillMaxWidth().testTag("profile_tab_activity"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    Text(
      text = "Jejak aktivitas akun bersifat hanya-baca (audit trail).",
      style = MaterialTheme.typography.labelSmall,
      color = NexColors.TextMuted,
    )
    logs.forEach { log ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = log.actionTitle,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            modifier = Modifier.weight(1f),
          )
          NexStatusBadge(text = log.categoryLabel, style = NexBadgeStyle.Info)
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = log.description,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(log.timestampLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          Text(log.deviceInfoLabel, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
        }
      }
    }
  }
}

@Composable
private fun InfoKeyValueCard(title: String, rows: List<Pair<String, String>>) {
  NexCard(modifier = Modifier.fillMaxWidth()) {
    Text(
      text = title,
      style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
      color = NexColors.TextPrimary,
    )
    Spacer(modifier = Modifier.height(8.dp))
    rows.forEachIndexed { idx, (label, value) ->
      KeyValueRow(label, value, showDivider = idx < rows.lastIndex)
    }
  }
}

@Composable
private fun KeyValueRow(label: String, value: String, showDivider: Boolean = true) {
  Row(
    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted, modifier = Modifier.weight(0.9f))
    Text(
      value,
      style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
      color = NexColors.TextPrimary,
      modifier = Modifier.weight(1.1f),
    )
  }
  if (showDivider) {
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(NexColors.Border.copy(alpha = 0.6f)))
  }
}
