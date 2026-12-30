package com.example.feature.tenant.orgbuilder.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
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
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.input.NexTextField
import com.example.core.designsystem.components.navigation.NexSectionHeader
import com.example.feature.tenant.orgbuilder.domain.OrgBranchType
import com.example.feature.tenant.orgbuilder.domain.OrgBuilderEngine
import com.example.feature.tenant.orgbuilder.domain.OrgTemplateIndustry
import com.example.feature.tenant.orgbuilder.domain.TenantOrganizationState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TenantOrgBuilderPanel(
  org: TenantOrganizationState,
  canManageOrg: Boolean,
  onSwitchToDemoSeed: () -> Unit,
  onCreateBlankCustomOrg: (String, String, String) -> Unit,
  onApplyOptionalTemplate: (OrgTemplateIndustry) -> Unit,
  onAddDepartment: (String, String) -> Unit,
  onAddDivision: (String, String) -> Unit,
  onAddJobLevel: (String, String, Int) -> Unit,
  onAddPosition: (String, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  var branchFilterId by remember(org.tenantId) { mutableStateOf<String?>(null) }
  var deptFilterId by remember(org.tenantId) { mutableStateOf<String?>(null) }
  var searchQuery by remember(org.tenantId) { mutableStateOf("") }
  var collapsedIds by remember(org.tenantId) { mutableStateOf<Set<String>>(emptySet()) }

  val chartNodes =
    remember(org, branchFilterId, deptFilterId, searchQuery, collapsedIds) {
      OrgBuilderEngine.buildOrgChart(
        org = org,
        branchFilterId = branchFilterId,
        departmentFilterId = deptFilterId,
        searchQuery = searchQuery,
        collapsedNodeIds = collapsedIds,
      )
    }

  Column(
    modifier = modifier.fillMaxWidth().testTag("tenant_org_builder_panel"),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    // 1. Multi-Tenant & Demo Disclaimer Card
    NexCard(
      backgroundColor = if (org.company.isDemoTenant) NexColors.InfoContainer else NexColors.Surface,
      borderColor = if (org.company.isDemoTenant) NexColors.InfoBorder else NexColors.Border,
      contentPadding = PaddingValues(14.dp),
    ) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = org.company.legalName,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = NexColors.TextPrimary,
            modifier = Modifier.weight(1f),
          )
          NexStatusBadge(
            text = if (org.company.isDemoTenant) "DEMO SINTETIS" else "CUSTOM TENANT",
            style = if (org.company.isDemoTenant) NexBadgeStyle.Info else NexBadgeStyle.Success,
          )
        }
        Text(
          text = "Cabang: ${org.branches.count { !it.isArchived }} • Divisi: ${org.divisions.count { !it.isArchived }} • Dept: ${org.departments.count { !it.isArchived }} • Jabatan: ${org.positions.size} • Level: ${org.jobLevels.size} • Karyawan: ${org.employees.size}",
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.TextSecondary,
        )
        Text(
          text = "Struktur organisasi milik masing-masing tenant. Role aplikasi terpisah dari jabatan struktural.",
          style = MaterialTheme.typography.labelSmall,
          color = NexColors.PrimaryDark,
        )
        if (canManageOrg) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexOutlinedButton(
              text = "Muat Demo PT Nusa Manufaktur",
              onClick = onSwitchToDemoSeed,
              modifier = Modifier.weight(1f).testTag("btn_load_nmi_demo"),
            )
            NexPrimaryButton(
              text = "Tenant Baru Kosong",
              onClick = { onCreateBlankCustomOrg("PT Pelanggan Baru", "CUST-NEW", "Services") },
              modifier = Modifier.weight(1f).testTag("btn_create_blank_tenant"),
            )
          }
        }
      }
    }

    // 2. Dynamic Builder Forms (Authorized Tenant Admin / Owner only)
    if (canManageOrg) {
      var deptCode by remember { mutableStateOf("") }
      var deptName by remember { mutableStateOf("") }
      var divCode by remember { mutableStateOf("") }
      var divName by remember { mutableStateOf("") }
      var lvlCode by remember { mutableStateOf("") }
      var lvlName by remember { mutableStateOf("") }
      var posCode by remember { mutableStateOf("") }
      var posTitle by remember { mutableStateOf("") }

      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSectionHeader(title = "Dynamic Organization Builder")
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextField(deptCode, { deptCode = it }, "Kode Dept", placeholder = "RND", modifier = Modifier.weight(1f))
            NexTextField(deptName, { deptName = it }, "Nama Departemen", placeholder = "R&D Inovasi", modifier = Modifier.weight(2f))
          }
          NexPrimaryButton(
            text = "Tambah Departemen Kustom",
            onClick = {
              onAddDepartment(deptCode, deptName)
              deptCode = ""
              deptName = ""
            },
            modifier = Modifier.fillMaxWidth().testTag("btn_org_add_dept"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextField(divCode, { divCode = it }, "Kode Divisi", placeholder = "DIV-TEK", modifier = Modifier.weight(1f))
            NexTextField(divName, { divName = it }, "Nama Divisi/Subdept", placeholder = "Divisi Teknik", modifier = Modifier.weight(2f))
          }
          NexOutlinedButton(
            text = "Tambah Divisi / Unit",
            onClick = {
              onAddDivision(divCode, divName)
              divCode = ""
              divName = ""
            },
            modifier = Modifier.fillMaxWidth().testTag("btn_org_add_division"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextField(lvlCode, { lvlCode = it }, "Kode Level", placeholder = "SR-STF", modifier = Modifier.weight(1f))
            NexTextField(lvlName, { lvlName = it }, "Nama Level Jabatan", placeholder = "Senior Staff", modifier = Modifier.weight(2f))
          }
          NexOutlinedButton(
            text = "Tambah Level Jabatan",
            onClick = {
              onAddJobLevel(lvlCode, lvlName, org.jobLevels.size + 1)
              lvlCode = ""
              lvlName = ""
            },
            modifier = Modifier.fillMaxWidth().testTag("btn_org_add_level"),
          )

          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NexTextField(posCode, { posCode = it }, "Kode Posisi", placeholder = "QA-ENG", modifier = Modifier.weight(1f))
            NexTextField(posTitle, { posTitle = it }, "Judul Jabatan", placeholder = "QA Engineer", modifier = Modifier.weight(2f))
          }
          NexOutlinedButton(
            text = "Tambah Jabatan (Terpisah dari Role)",
            onClick = {
              onAddPosition(posCode, posTitle)
              posCode = ""
              posTitle = ""
            },
            modifier = Modifier.fillMaxWidth().testTag("btn_org_add_position"),
          )
        }
      }

      // 3. Optional Editable Industry Templates
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          NexSectionHeader(title = "Template Industri Opsional")
          Text(
            text = "Hanya menambahkan saran yang belum ada. Tidak pernah menimpa struktur organisasi yang sudah dikonfigurasi.",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextMuted,
          )
          FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OrgTemplateIndustry.entries.forEach { ind ->
              FilterChip(
                selected = false,
                onClick = { onApplyOptionalTemplate(ind) },
                label = { Text(ind.label) },
                modifier = Modifier.testTag("tpl_chip_${ind.name}"),
              )
            }
          }
        }
      }
    }

    // 4. Interactive Org Chart (Actual Tenant Data)
    NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NexSectionHeader(title = "Bagan Organisasi (Data Tenant Aktif)")
        NexTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          label = "Cari nama / kode / jabatan",
          placeholder = "Contoh: Production, Bambang...",
          modifier = Modifier.fillMaxWidth().testTag("org_chart_search_input"),
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          FilterChip(
            selected = branchFilterId == null,
            onClick = { branchFilterId = null },
            label = { Text("Semua Cabang (${OrgBranchType.entries.size} tipe)") },
          )
          org.branches.forEach { br ->
            FilterChip(
              selected = branchFilterId == br.id,
              onClick = { branchFilterId = if (branchFilterId == br.id) null else br.id },
              label = { Text(br.name) },
            )
          }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          FilterChip(
            selected = deptFilterId == null,
            onClick = { deptFilterId = null },
            label = { Text("Semua Dept (${org.departments.size})") },
          )
          org.departments.take(6).forEach { dept ->
            FilterChip(
              selected = deptFilterId == dept.id,
              onClick = { deptFilterId = if (deptFilterId == dept.id) null else dept.id },
              label = { Text(dept.code) },
            )
          }
        }

        if (chartNodes.isEmpty()) {
          Text(
            text = "Belum ada karyawan atau node organisasi yang cocok dengan filter saat ini.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextMuted,
          )
        } else {
          chartNodes.forEach { node ->
            NexCard(
              modifier = Modifier.fillMaxWidth().padding(start = (node.depth.coerceAtMost(5) * 12).dp).testTag("org_chart_node_${node.employeeId}"),
              contentPadding = PaddingValues(10.dp),
              onClick = {
                if (node.hasChildren) {
                  collapsedIds =
                    if (node.employeeId in collapsedIds) collapsedIds - node.employeeId
                    else collapsedIds + node.employeeId
                }
              },
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "${node.fullName} (${node.employeeCode})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = NexColors.TextPrimary,
                  )
                  Text(
                    text = "${node.positionTitle} • ${node.jobLevelName} • ${node.departmentName} • ${node.branchName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NexColors.TextSecondary,
                  )
                }
                if (node.hasChildren) {
                  NexStatusBadge(if (node.isExpanded) "Tutup" else "Buka", NexBadgeStyle.Info)
                }
              }
            }
          }
        }
      }
    }

    // 5. Role vs Job Title Separation Summary
    NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NexSectionHeader(title = "Pemisahan Role Aplikasi & Jabatan")
        org.roleAssignments.forEach { r ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(r.displayName, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
              Text(
                text = if (r.employeeId == null) "Akun Perusahaan Non-Karyawan • ${r.accountEmail}" else "Karyawan ${r.employeeId} • ${r.scopeSummary}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
            }
            NexStatusBadge(r.applicationRole.displayName, NexBadgeStyle.Neutral)
          }
        }
      }
    }
  }
}
