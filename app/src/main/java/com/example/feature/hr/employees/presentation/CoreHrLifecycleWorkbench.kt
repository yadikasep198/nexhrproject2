package com.example.feature.hr.employees.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexOutlinedButton
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.shape.NexRadius
import com.example.core.model.NexRole
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.corehr.domain.CoreHrLifecycleEngine
import com.example.feature.hr.corehr.domain.CoreHrLifecycleState
import com.example.feature.hr.corehr.domain.CoreHrStagedImportRow
import com.example.feature.hr.corehr.domain.OffboardingExitType
import com.example.feature.hr.corehr.domain.OrgAssignmentChangeType
import com.example.feature.hr.presentation.HrUiState

@Composable
fun CoreHrLifecycleWorkbench(
  state: HrUiState,
  onSelectEmployee: (String) -> Unit,
  onTransitionLifecycle: (String, CoreHrLifecycleState, String, String) -> Unit,
  onExecuteTransfer: (String, OrgAssignmentChangeType, String?, String?, String?, String?, String, String) -> Unit,
  onLinkAuthAccount: (String, String, NexRole) -> Unit,
  onRevokeAuthAccount: (String, Boolean, String) -> Unit,
  onUploadPrivateDoc: (String, String, HrDocumentCategory, String, String?) -> Unit,
  onVerifyDoc: (String, Boolean) -> Unit,
  onRunBulkImport: (String) -> Unit,
  onRetryFailedImport: (List<CoreHrStagedImportRow>) -> Unit,
  onInitiateOffboarding: (String, OffboardingExitType, String, String) -> Unit,
  onCompleteOffboarding: (String) -> Unit,
  onRefreshReminders: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val store = state.coreHrStore
  val org = state.coreHrOrg
  val selectedEmp = store.employees.firstOrNull { it.id == state.coreHrSelectedEmployeeId } ?: store.employees.firstOrNull()
  val checklist = state.coreHrSelectedChecklist

  var transferReason by remember(selectedEmp?.id) { mutableStateOf("Penyesuaian kebutuhan operasional cabang") }
  var transferDate by remember(selectedEmp?.id) { mutableStateOf("2026-12-28") }
  var selectedBranchId by remember(selectedEmp?.id) { mutableStateOf(selectedEmp?.branchId ?: org.branches.firstOrNull()?.id) }
  var selectedDeptId by remember(selectedEmp?.id) { mutableStateOf(selectedEmp?.departmentId ?: org.departments.firstOrNull()?.id) }
  var selectedPosId by remember(selectedEmp?.id) { mutableStateOf(selectedEmp?.positionId ?: org.positions.firstOrNull()?.id) }

  var csvInput by remember {
    mutableStateOf(
      "employee_code,full_name,email,department,branch,position,job_level,manager_code,join_date\n" +
        "NMI-091,Sari Melati,sari.melati@nusa-manufaktur-demo.local,PRD,NMI-FAC,PRD-OP,LVL-STAFF,NMI-001,2026-12-28\n" +
        "NMI-092,Rudi Hartono,email-tidak-valid,PRD,NMI-FAC,PRD-OP,LVL-STAFF,NMI-001,2026-12-28"
    )
  }

  Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    // Tenant & Employee Picker Card
    NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_tenant_banner")) {
      Text(
        text = "Core HR Engine • ${org.company.legalName}",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      Text(
        text = "${store.employees.size} karyawan terdaftar • ${store.assignmentHistory.size} riwayat penempatan • ${store.auditTrail.size} log audit",
        style = MaterialTheme.typography.labelSmall,
        color = NexColors.TextSecondary,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        store.employees.take(10).forEach { emp ->
          WorkbenchChip(
            label = "${emp.employeeCode} • ${emp.preferredName.ifBlank { emp.fullLegalName }}",
            selected = emp.id == selectedEmp?.id,
            testTag = "corehr_emp_chip_${emp.id}",
            onClick = { onSelectEmployee(emp.id) },
          )
        }
      }
    }

    if (selectedEmp != null) {
      val empAssignments = store.assignmentHistory.filter { it.employeeId == selectedEmp.id }
      val empDocs = store.documents.filter { it.ownerEmployeeId == selectedEmp.id }
      val empOffboardings = store.offboardingRecords.filter { it.employeeId == selectedEmp.id }
      val branchName = org.branches.firstOrNull { it.id == selectedEmp.branchId }?.name ?: selectedEmp.branchId
      val deptName = org.departments.firstOrNull { it.id == selectedEmp.departmentId }?.name ?: selectedEmp.departmentId
      val posTitle = org.positions.firstOrNull { it.id == selectedEmp.positionId }?.title ?: selectedEmp.positionId

      // 1. Master & Lifecycle Card
      NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_lifecycle_card")) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Column(modifier = Modifier.weight(1f)) {
            Text(selectedEmp.fullLegalName, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${selectedEmp.employeeCode} • $posTitle • $deptName ($branchName)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
          NexStatusBadge(
            text = selectedEmp.lifecycleState.label,
            style = if (selectedEmp.lifecycleState.countsAsActiveEmployment) NexBadgeStyle.Success else NexBadgeStyle.Warning,
          )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Kategori: ${selectedEmp.employmentCategory.label} • Masa Kerja: ${CoreHrLifecycleEngine.calculateSeniorityLabel(selectedEmp.hireDateIso)} • Akun: ${selectedEmp.authAccountStatus.label}",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.TextMuted,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text("Transisi Lifecycle (11-State):", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
        Spacer(modifier = Modifier.height(4.dp))
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(
            CoreHrLifecycleState.PENDING_REVIEW,
            CoreHrLifecycleState.APPROVED,
            CoreHrLifecycleState.ACTIVE,
            CoreHrLifecycleState.ON_LEAVE,
            CoreHrLifecycleState.SUSPENDED,
            CoreHrLifecycleState.RESIGNED,
            CoreHrLifecycleState.ARCHIVED,
          ).forEach { target ->
            WorkbenchChip(
              label = target.label,
              selected = selectedEmp.lifecycleState == target,
              testTag = "corehr_lc_${target.name}",
              onClick = { onTransitionLifecycle(selectedEmp.id, target, "2026-12-28", "Pembaruan lifecycle HR") },
            )
          }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSecondaryButton(
            text = "Tautkan Akun",
            onClick = { onLinkAuthAccount(selectedEmp.id, "auth-${selectedEmp.employeeCode.lowercase()}", NexRole.EMPLOYEE) },
            modifier = Modifier.weight(1f),
            testTag = "corehr_link_auth_btn",
          )
          NexOutlinedButton(
            text = "Cabut Akses",
            onClick = { onRevokeAuthAccount(selectedEmp.id, true, "Audit keamanan akses") },
            modifier = Modifier.weight(1f),
            testTag = "corehr_revoke_auth_btn",
          )
        }
      }

      // 2. 14-Stage Onboarding Readiness Card
      if (checklist != null) {
        NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_onboarding_card")) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Kesiapan Onboarding (14 Tahap)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge("${checklist.completedStagesCount}/14 (${checklist.completionPercent}%)", if (checklist.completedStagesCount >= 12) NexBadgeStyle.Success else NexBadgeStyle.Info)
          }
          if (checklist.missingFields.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text("Perlu dilengkapi: ${checklist.missingFields.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
          }
        }
      }

      // 3. Employee Transfer & Effective-Dated Assignment History Card
      NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_transfer_card")) {
        Text("Mutasi & Penempatan Efektif", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          org.branches.forEach { br ->
            WorkbenchChip(br.name, selectedBranchId == br.id, "corehr_tr_br_${br.id}") { selectedBranchId = br.id }
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          org.departments.take(5).forEach { dpItem ->
            WorkbenchChip(dpItem.code, selectedDeptId == dpItem.id, "corehr_tr_dept_${dpItem.id}") {
              selectedDeptId = dpItem.id
              selectedPosId = org.positions.firstOrNull { it.departmentId == dpItem.id }?.id ?: selectedPosId
            }
          }
        }
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
          value = transferDate,
          onValueChange = { transferDate = it },
          label = { Text("Tanggal Efektif (YYYY-MM-DD)") },
          modifier = Modifier.fillMaxWidth().testTag("corehr_transfer_date_input"),
          singleLine = true,
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
          value = transferReason,
          onValueChange = { transferReason = it },
          label = { Text("Alasan Mutasi / Promosi") },
          modifier = Modifier.fillMaxWidth(),
          singleLine = true,
        )
        Spacer(modifier = Modifier.height(8.dp))
        NexPrimaryButton(
          text = "Simpan Mutasi Efektif",
          onClick = {
            onExecuteTransfer(
              selectedEmp.id,
              OrgAssignmentChangeType.DEPARTMENT_TRANSFER,
              selectedBranchId,
              selectedDeptId,
              selectedPosId,
              selectedEmp.jobLevelId,
              transferDate,
              transferReason,
            )
          },
          modifier = Modifier.fillMaxWidth(),
          testTag = "corehr_execute_transfer_btn",
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text("Riwayat Penempatan (${empAssignments.size}):", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
        empAssignments.forEach { asg ->
          val statusTag = when {
            asg.isScheduledFuture -> "Terjadwal (${asg.effectiveFromIso})"
            asg.isCurrent -> "Aktif sejak ${asg.effectiveFromIso}"
            else -> "${asg.effectiveFromIso} s/d ${asg.effectiveToIso ?: "-"}"
          }
          Text("• ${asg.changeType.label}: ${asg.departmentId} [$statusTag]", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary)
        }
      }

      // 4. Private Document Vault & Offboarding
      NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_doc_offboarding_card")) {
        Text("Dokumen Privat & Offboarding", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
        Spacer(modifier = Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSecondaryButton(
            text = "Unggah Kontrak Privat",
            onClick = { onUploadPrivateDoc(selectedEmp.id, "Kontrak Kerja ${selectedEmp.employeeCode}", HrDocumentCategory.KONTRAK, "kontrak_${selectedEmp.employeeCode.lowercase()}.pdf", "2027-01-20") },
            modifier = Modifier.weight(1f),
            testTag = "corehr_upload_doc_btn",
          )
          NexOutlinedButton(
            text = "Ajukan Offboarding",
            onClick = { onInitiateOffboarding(selectedEmp.id, OffboardingExitType.VOLUNTARY_RESIGNATION, "Pengunduran diri terjadwal", "2027-01-31") },
            modifier = Modifier.weight(1f),
            testTag = "corehr_offboard_btn",
          )
        }
        empDocs.forEach { d ->
          Row(modifier = Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${d.title} (v${d.versions.size}) • ${d.verificationStatus.label}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextSecondary, modifier = Modifier.weight(1f))
            Text(
              "Verifikasi",
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.Primary,
              modifier = Modifier.minimumInteractiveComponentSize().clickable { onVerifyDoc(d.id, true) },
            )
          }
        }
        empOffboardings.forEach { off ->
          Spacer(modifier = Modifier.height(6.dp))
          NexPrimaryButton(
            text = if (off.accountRevoked) "Offboarding Selesai (Arsip Utuh)" else "Selesaikan Clearance & Cabut Akses",
            enabled = !off.accountRevoked,
            onClick = { onCompleteOffboarding(off.id) },
            modifier = Modifier.fillMaxWidth(),
            testTag = "corehr_complete_offboard_btn",
          )
        }
      }
    }

    // 5. Staged Bulk CSV Import & Safe Retry
    NexCard(contentPadding = PaddingValues(14.dp), modifier = Modifier.fillMaxWidth().testTag("corehr_bulk_import_card")) {
      Text("Impor Massal Karyawan (Staged CSV)", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
      Spacer(modifier = Modifier.height(6.dp))
      OutlinedTextField(
        value = csvInput,
        onValueChange = { csvInput = it },
        label = { Text("CSV Karyawan") },
        modifier = Modifier.fillMaxWidth().testTag("corehr_csv_input"),
        maxLines = 4,
      )
      Spacer(modifier = Modifier.height(8.dp))
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        NexPrimaryButton(
          text = "Jalankan Impor Staged",
          onClick = { onRunBulkImport(csvInput) },
          modifier = Modifier.weight(1f),
          testTag = "corehr_run_import_btn",
        )
        NexSecondaryButton(
          text = "Cek Pengingat",
          onClick = onRefreshReminders,
          modifier = Modifier.weight(1f),
          testTag = "corehr_reminders_btn",
        )
      }
      val imp = state.coreHrLastImportResult
      if (imp != null) {
        Spacer(modifier = Modifier.height(6.dp))
        Text(
          text = "Batch ${imp.batchId}: Berhasil ${imp.importedCount}/${imp.totalRows} • Gagal ${imp.failedCount}",
          style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
          color = if (imp.failedCount > 0) NexColors.Warning else NexColors.Success,
        )
        if (imp.failedRows.isNotEmpty()) {
          imp.failedRows.forEach { fr ->
            Text("Baris ${fr.rowNumber} (${fr.employeeCode}): ${fr.errors.joinToString("; ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.Error)
          }
          Spacer(modifier = Modifier.height(6.dp))
          NexOutlinedButton(
            text = "Perbaiki & Coba Ulang Baris Gagal",
            onClick = {
              val fixed = imp.failedRows.map { r -> r.copy(workEmail = "${r.employeeCode.lowercase()}@nusa-manufaktur-demo.local", errors = emptyList()) }
              onRetryFailedImport(fixed)
            },
            modifier = Modifier.fillMaxWidth(),
            testTag = "corehr_retry_import_btn",
          )
        }
      }
    }
  }
}

@Composable
private fun WorkbenchChip(label: String, selected: Boolean, testTag: String, onClick: () -> Unit) {
  Surface(
    modifier = Modifier.minimumInteractiveComponentSize().testTag(testTag).clip(RoundedCornerShape(NexRadius.Pill)).clickable(role = Role.Button, onClick = onClick),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium),
      color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary,
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
      maxLines = 1,
    )
  }
}
