package com.example.feature.hr.employees.presentation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.GroupOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.button.NexPrimaryButton
import com.example.core.designsystem.components.button.NexSecondaryButton
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexSearchField
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.model.NexRole
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.core.domain.HrEmployeeDetail
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.corehr.domain.CoreHrLifecycleState
import com.example.feature.hr.corehr.domain.CoreHrStagedImportRow
import com.example.feature.hr.corehr.domain.OffboardingExitType
import com.example.feature.hr.corehr.domain.OrgAssignmentChangeType
import com.example.feature.hr.presentation.HrUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HrEmployeesScreen(
  state: HrUiState,
  onQueryChange: (String) -> Unit,
  onFilterDept: (String?) -> Unit,
  onFilterBranch: (String?) -> Unit,
  onFilterStatus: (String?) -> Unit,
  onToggleSort: () -> Unit,
  onOpenEmployee: (String) -> Unit,
  onCreateEmployee: (String, String, String, String, String, String, String, () -> Unit) -> Unit,
  onRefresh: () -> Unit,
  onSelectCoreHrEmployee: (String) -> Unit = {},
  onTransitionCoreHrLifecycle: (String, CoreHrLifecycleState, String, String) -> Unit = { _, _, _, _ -> },
  onExecuteCoreHrTransfer: (String, OrgAssignmentChangeType, String?, String?, String?, String?, String, String) -> Unit = { _, _, _, _, _, _, _, _ -> },
  onLinkCoreHrAuthAccount: (String, String, NexRole) -> Unit = { _, _, _ -> },
  onRevokeCoreHrAccount: (String, Boolean, String) -> Unit = { _, _, _ -> },
  onUploadCoreHrPrivateDoc: (String, String, HrDocumentCategory, String, String?) -> Unit = { _, _, _, _, _ -> },
  onVerifyCoreHrDoc: (String, Boolean) -> Unit = { _, _ -> },
  onRunCoreHrBulkImport: (String) -> Unit = {},
  onRetryCoreHrFailedImport: (List<CoreHrStagedImportRow>) -> Unit = {},
  onInitiateCoreHrOffboarding: (String, OffboardingExitType, String, String) -> Unit = { _, _, _, _ -> },
  onCompleteCoreHrOffboarding: (String) -> Unit = {},
  onRefreshCoreHrReminders: () -> Unit = {},
  modifier: Modifier = Modifier,
) {
  var showAddSheet by remember { mutableStateOf(false) }
  var empSectionTab by remember { mutableStateOf("direktori_pratinjau") }
  val canCreate = state.context.hasPermission(HrPermissions.EMPLOYEE_CREATE)

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    NexTopBar(title = "Data Karyawan", onRefreshClick = onRefresh)

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(
        tabs =
          listOf(
            NexTabItem("direktori_pratinjau", "Direktori Pratinjau"),
            NexTabItem("corehr_workbench", "Lifecycle & Mutasi"),
          ),
        selectedTabId = empSectionTab,
        onSelectTab = { empSectionTab = it },
        modifier = Modifier.testTag("hr_emp_mode_tabs"),
      )
    }

    if (empSectionTab == "corehr_workbench") {
      LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("hr_corehr_workbench_list"),
        contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        item {
          CoreHrLifecycleWorkbench(
            state = state,
            onSelectEmployee = onSelectCoreHrEmployee,
            onTransitionLifecycle = onTransitionCoreHrLifecycle,
            onExecuteTransfer = onExecuteCoreHrTransfer,
            onLinkAuthAccount = onLinkCoreHrAuthAccount,
            onRevokeAuthAccount = onRevokeCoreHrAccount,
            onUploadPrivateDoc = onUploadCoreHrPrivateDoc,
            onVerifyDoc = onVerifyCoreHrDoc,
            onRunBulkImport = onRunCoreHrBulkImport,
            onRetryFailedImport = onRetryCoreHrFailedImport,
            onInitiateOffboarding = onInitiateCoreHrOffboarding,
            onCompleteOffboarding = onCompleteCoreHrOffboarding,
            onRefreshReminders = onRefreshCoreHrReminders,
          )
        }
        item {
          Spacer(modifier = Modifier.height(80.dp).testTag("corehr_workbench_bottom_spacer"))
        }
      }
      return
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize().testTag("hr_employee_list"),
      contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      item {
        NexSearchField(
          query = state.employeeQuery,
          onQueryChange = onQueryChange,
          placeholder = "Cari nama, employee ID, jabatan...",
          modifier = Modifier.testTag("hr_employee_search"),
        )
      }
      item {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip("Semua Dept", state.empDeptFilter == null) { onFilterDept(null) }
          state.availableDepartments.forEach { d -> FilterChip(d, state.empDeptFilter == d) { onFilterDept(d) } }
          FilterChip(if (state.sortByNameAsc) "Urut: A–Z" else "Urut: Terbaru", true, onToggleSort)
        }
      }
      item {
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          FilterChip("Semua Status", state.empStatusFilter == null) { onFilterStatus(null) }
          listOf("Aktif", "Probation", "Nonaktif").forEach { st -> FilterChip(st, state.empStatusFilter == st) { onFilterStatus(st) } }
          state.availableBranches.forEach { b -> FilterChip(b, state.empBranchFilter == b) { onFilterBranch(b) } }
        }
      }
      if (canCreate) {
        item {
          NexPrimaryButton(
            text = "Tambah Karyawan Baru",
            leadingIcon = Icons.Outlined.Add,
            onClick = { showAddSheet = true },
            modifier = Modifier.fillMaxWidth(),
            testTag = "hr_add_employee_button",
          )
        }
      }
      if (state.employees.isEmpty()) {
        item { NexEmptyState(title = "Karyawan Tidak Ditemukan", message = "Sesuaikan pencarian atau filter cakupan Anda.", icon = Icons.Outlined.GroupOff) }
      } else {
        items(state.employees, key = { it.id }) { emp ->
          NexCard(
            modifier = Modifier.fillMaxWidth().testTag("hr_emp_${emp.id}"),
            contentPadding = PaddingValues(14.dp),
            onClick = { onOpenEmployee(emp.id) },
          ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
              Box(modifier = Modifier.size(42.dp).clip(CircleShape).background(NexColors.PrimaryContainer), contentAlignment = Alignment.Center) {
                Text(emp.initials, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.PrimaryDark)
              }
              Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(emp.fullName, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
                Text("${emp.jobTitle} • ${emp.employeeCode}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
                Text("${emp.departmentName} • ${emp.branchName} • ${emp.employmentType}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
              NexStatusBadge(emp.employmentStatus, if (emp.employmentStatus == "Aktif") NexBadgeStyle.Success else NexBadgeStyle.Warning)
            }
            if (emp.dataQualityIssues.isNotEmpty()) {
              Spacer(modifier = Modifier.height(6.dp))
              Text("Data belum lengkap: ${emp.dataQualityIssues.joinToString(", ")}", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
          }
        }
      }
    }
  }

  if (showAddSheet && canCreate) {
    NexBottomSheet(onDismissRequest = { showAddSheet = false }) {
      AddEmployeeSheet(
        departments = state.availableDepartments.ifEmpty { listOf("Produk & Desain") },
        branches = state.availableBranches.ifEmpty { listOf("Jakarta HQ") },
        onCancel = { showAddSheet = false },
        onConfirm = { name, code, title, email, dept, branch ->
          onCreateEmployee(name, code, title, dept, branch, "PKWT", email) {
            showAddSheet = false
          }
        },
      )
    }
  }
}

private val empDetailTabs =
  listOf(
    NexTabItem("ringkasan", "Ringkasan"),
    NexTabItem("kepegawaian", "Kepegawaian"),
    NexTabItem("kontrak", "Kontrak"),
    NexTabItem("dokumen", "Dokumen"),
    NexTabItem("riwayat", "Riwayat"),
    NexTabItem("aktivitas", "Aktivitas"),
  )

@Composable
fun HrEmployeeDetailScreen(
  detail: HrEmployeeDetail,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
) {
  BackHandler(onBack = onBack)
  var selectedTab by remember { mutableStateOf("ringkasan") }
  val emp = detail.summary

  Column(modifier = modifier.fillMaxSize().background(NexColors.Background)) {
    Row(modifier = Modifier.fillMaxWidth().background(NexColors.Surface).padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onBack, modifier = Modifier.testTag("hr_emp_detail_back")) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali", tint = NexColors.TextPrimary)
      }
      Text(emp.fullName, style = MaterialTheme.typography.titleLarge, color = NexColors.TextPrimary)
    }

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding)) {
      NexTabRow(tabs = empDetailTabs, selectedTabId = selectedTab, onSelectTab = { selectedTab = it }, modifier = Modifier.testTag("hr_emp_detail_tabs"))
    }

    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
      when (selectedTab) {
        "ringkasan" -> item {
          NexCard(contentPadding = PaddingValues(14.dp)) {
            InfoRow("Employee ID", emp.employeeCode)
            InfoRow("Jabatan", emp.jobTitle)
            InfoRow("Departemen", emp.departmentName)
            InfoRow("Cabang", emp.branchName)
            InfoRow("Atasan", emp.managerName)
            InfoRow("Status", emp.employmentStatus)
            InfoRow("Email Kerja", emp.workEmail)
            if (emp.maskedNik != null) InfoRow("NIK (Masked PDP)", emp.maskedNik)
            if (emp.maskedNpwp != null) InfoRow("NPWP (Masked PDP)", emp.maskedNpwp)
          }
        }
        "kepegawaian" -> item {
          NexCard(contentPadding = PaddingValues(14.dp)) {
            InfoRow("Tipe Kerja", emp.employmentType)
            InfoRow("Status Kontrak", emp.contractStatus.label)
            InfoRow("Tanggal Bergabung", emp.joinDateIso)
            InfoRow("Akhir Probation", emp.probationEndIso ?: "-")
          }
          Spacer(modifier = Modifier.height(8.dp))
          NexCard(backgroundColor = NexColors.SurfaceVariant, contentPadding = PaddingValues(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Icon(Icons.Outlined.Lock, contentDescription = null, tint = NexColors.TextSecondary)
              Text("Data gaji, nomor rekening bank, dan dokumen unmasked dilindungi permission terpisah sesuai UU PDP.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
          }
        }
        "kontrak" -> items(detail.contracts, key = { it.id }) { ctr ->
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(ctr.contractNumber, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              NexStatusBadge(ctr.status.label, NexBadgeStyle.Info)
            }
            Text("${ctr.category.label} • Mulai ${ctr.startDateIso}${ctr.endDateIso?.let { " s/d $it" } ?: " (Tetap)"}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
        "dokumen" -> items(detail.documents, key = { it.id }) { doc ->
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(doc.category.label, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              NexStatusBadge(doc.verificationStatus.label, NexBadgeStyle.Info)
            }
            Text("${doc.fileName} • Private bucket • Rev ${doc.revisionNumber}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        "riwayat" -> items(detail.history, key = { it.id }) { h ->
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Text("${h.changeType} (${h.effectiveDateIso})", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            Text("${h.previousValue} → ${h.newValue}", style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
            Text("Oleh: ${h.actorName} • ${h.auditNote}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        else -> items(detail.activities, key = { it.id }) { a ->
          NexCard(contentPadding = PaddingValues(14.dp)) {
            Text("${a.actorName} • ${a.actionLabel}", style = MaterialTheme.typography.titleSmall, color = NexColors.TextPrimary)
            Text("${a.objectLabel} • ${a.timestampLabel}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
      }
    }
  }
}

@Composable
private fun AddEmployeeSheet(
  departments: List<String>,
  branches: List<String>,
  onCancel: () -> Unit,
  onConfirm: (String, String, String, String, String, String) -> Unit,
) {
  var name by remember { mutableStateOf("") }
  var code by remember { mutableStateOf("NXR-2026-") }
  var title by remember { mutableStateOf("") }
  var email by remember { mutableStateOf("") }
  var selectedDept by remember { mutableStateOf(departments.first()) }
  var selectedBranch by remember { mutableStateOf(branches.first()) }
  Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Text("Tambah Karyawan ($selectedDept • $selectedBranch)", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Nama Lengkap") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Employee ID") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Jabatan") }, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email Kerja") }, modifier = Modifier.fillMaxWidth())
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      departments.forEach { d -> FilterChip(d, selectedDept == d) { selectedDept = d } }
    }
    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      branches.forEach { b -> FilterChip(b, selectedBranch == b) { selectedBranch = b } }
    }
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      NexSecondaryButton(text = "Batal", onClick = onCancel, modifier = Modifier.weight(1f))
      NexPrimaryButton(
        text = "Simpan",
        enabled = name.trim().length >= 3 && title.trim().length >= 2 && email.contains("@"),
        onClick = { onConfirm(name, code, title, email, selectedDept, selectedBranch) },
        modifier = Modifier.weight(1f),
        testTag = "hr_confirm_add_emp",
      )
    }
  }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
  Surface(
    modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable(role = Role.Button, onClick = onClick),
    shape = RoundedCornerShape(NexRadius.Pill),
    color = if (selected) NexColors.PrimaryContainer else NexColors.Surface,
    border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
  ) {
    Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium), color = if (selected) NexColors.PrimaryDark else NexColors.TextSecondary, modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp), maxLines = 1)
  }
}

@Composable
private fun InfoRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
    Text(value, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
  }
}
