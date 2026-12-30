package com.example.feature.attendance.geofence

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.overlay.NexBottomSheet
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

/**
 * NEXHR ENTERPRISE SMART GEOFENCING — ADMIN / HR LOCATION MANAGEMENT DASHBOARD
 *
 * Upgraded in-place over Phase 02B with backward-compatible optional parameters:
 * - Tab 1 ("lokasi"): Overview, Multi-Location + Overlap Canvas Map, Circular/Polygon CRUD, Priority & Scope.
 * - Tab 2 ("risiko"): Risk & Fraud Monitoring queue + Validation Activity + HR Review actions.
 * - Tab 3 ("audit"): Geofence Version History & Immutable Audit Log Trail.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkLocationsManagementScreen(
  tenantId: String,
  companyName: String,
  locations: List<WorkLocation>,
  canManage: Boolean,
  privacyNotice: String,
  onSaveLocation: (WorkLocation) -> Result<Unit>,
  onToggleActive: (locationId: String, isActive: Boolean) -> Unit,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
  overlaps: List<GeofenceOverlapPair> = emptyList(),
  fraudEvents: List<GeofenceFraudEvent> = emptyList(),
  versions: List<GeofenceVersionRecord> = emptyList(),
  auditLogs: List<GeofenceAuditLog> = emptyList(),
  locationEvents: List<AttendanceLocationEvent> = emptyList(),
  onReviewFraudEvent: (fraudEventId: String, decision: LocationReviewStatus, note: String) -> Unit = { _, _, _ -> },
  onAssignEmployee: (employeeId: String, workLocationId: String, isPrimary: Boolean, departmentId: String?, shiftIds: Set<String>) -> Result<Unit> = { _, _, _, _, _ -> Result.success(Unit) },
) {
  BackHandler(onBack = onBack)

  var selectedTab by remember { mutableStateOf("lokasi") }
  var selectedLocationId by remember { mutableStateOf<String?>(locations.firstOrNull()?.id) }
  var assigningLocation by remember { mutableStateOf<WorkLocation?>(null) }
  var assignError by remember { mutableStateOf<String?>(null) }
  var showEditor by remember { mutableStateOf(false) }
  var editing by remember { mutableStateOf<WorkLocation?>(null) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val tabs =
    listOf(
      NexTabItem("lokasi", "Lokasi & Peta"),
      NexTabItem("risiko", "Risiko (${fraudEvents.count { it.reviewStatus == LocationReviewStatus.PENDING_REVIEW }})"),
      NexTabItem("audit", "Audit & Log"),
    )

  Scaffold(
    modifier = modifier.fillMaxSize().testTag("work_locations_screen"),
    containerColor = NexColors.Background,
    topBar = {
      Column(modifier = Modifier.background(NexColors.Surface)) {
        TopAppBar(
          title = {
            Column {
              Text(
                text = "Lokasi Kerja & Geofence",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
              )
              Text(
                text = companyName,
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          },
          navigationIcon = {
            IconButton(onClick = onBack, modifier = Modifier.testTag("work_locations_back_button")) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(containerColor = NexColors.Surface),
        )
        Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
          NexTabRow(
            tabs = tabs,
            selectedTabId = selectedTab,
            onSelectTab = { selectedTab = it },
          )
        }
      }
    },
    floatingActionButton = {
      if (canManage && selectedTab == "lokasi") {
        FloatingActionButton(
          onClick = {
            editing = null
            errorText = null
            showEditor = true
          },
          containerColor = NexColors.Primary,
          contentColor = Color.White,
          modifier = Modifier.testTag("add_work_location_fab"),
        ) {
          Icon(Icons.Rounded.Add, contentDescription = "Tambah lokasi kerja")
        }
      }
    },
  ) { innerPadding ->
    when (selectedTab) {
      "risiko" ->
        RiskMonitoringTab(
          fraudEvents = fraudEvents,
          canManage = canManage,
          onReview = onReviewFraudEvent,
          modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
      "audit" ->
        AuditVersionTab(
          versions = versions,
          auditLogs = auditLogs,
          locationEvents = locationEvents,
          modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
      else ->
        LocationsOverviewTab(
          locations = locations,
          overlaps = overlaps,
          selectedLocationId = selectedLocationId,
          canManage = canManage,
          privacyNotice = privacyNotice,
          onSelectLocation = { selectedLocationId = it },
          onAssign = { loc ->
            assigningLocation = loc
            assignError = null
          },
          onEdit = { loc ->
            editing = loc
            errorText = null
            showEditor = true
          },
          onToggleActive = onToggleActive,
          modifier = Modifier.fillMaxSize().padding(innerPadding),
        )
    }
  }

  if (showEditor && canManage) {
    WorkLocationEditorSheet(
      tenantId = tenantId,
      existing = editing,
      errorMessage = errorText,
      onDismiss = { showEditor = false },
      onSave = { candidate ->
        val res = onSaveLocation(candidate)
        if (res.isSuccess) {
          showEditor = false
          errorText = null
        } else {
          errorText = res.exceptionOrNull()?.message ?: "Gagal menyimpan lokasi kerja."
        }
      },
    )
  }

  assigningLocation?.takeIf { canManage }?.let { target ->
    AssignLocationSheet(
      location = target,
      errorMessage = assignError,
      onDismiss = { assigningLocation = null },
      onConfirm = { empId, isPrimary, deptId, shifts ->
        val res = onAssignEmployee(empId, target.id, isPrimary, deptId, shifts)
        if (res.isSuccess) {
          assigningLocation = null
          assignError = null
        } else {
          assignError = res.exceptionOrNull()?.message ?: "Gagal menetapkan karyawan ke lokasi."
        }
      },
    )
  }
}

@Composable
private fun LocationsOverviewTab(
  locations: List<WorkLocation>,
  overlaps: List<GeofenceOverlapPair>,
  selectedLocationId: String?,
  canManage: Boolean,
  privacyNotice: String,
  onSelectLocation: (String) -> Unit,
  onAssign: (WorkLocation) -> Unit,
  onEdit: (WorkLocation) -> Unit,
  onToggleActive: (String, Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  LazyColumn(
    modifier = modifier,
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    item {
      NexCard(
        modifier = Modifier.fillMaxWidth().testTag("location_privacy_notice_card"),
        backgroundColor = NexColors.InfoContainer,
        borderColor = NexColors.InfoBorder,
        contentPadding = PaddingValues(12.dp),
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
          Icon(Icons.Outlined.Shield, contentDescription = null, tint = NexColors.PrimaryDark, modifier = Modifier.size(18.dp))
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
              text = "Privasi & Pengumpulan Lokasi",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = NexColors.PrimaryDark,
            )
            Text(privacyNotice, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          }
        }
      }
    }

    if (!canManage) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("work_locations_readonly_banner"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Text(
            text = "Mode Hanya Lihat: hanya Tenant Owner, Tenant Admin, atau HR Admin yang dapat mengubah lokasi kerja dan radius geofence.",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextPrimary,
          )
        }
      }
    }

    if (locations.isNotEmpty()) {
      item { MultiLocationMapCanvas(locations = locations, overlaps = overlaps, selectedLocationId = selectedLocationId) }
    }

    if (overlaps.isNotEmpty()) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("work_locations_overlap_card"),
          backgroundColor = NexColors.WarningContainer,
          borderColor = NexColors.WarningBorder,
          contentPadding = PaddingValues(12.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "${overlaps.size} Area Geofence Bertumpuk / Nested",
              style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
              color = NexColors.Warning,
            )
            overlaps.take(3).forEach { pair ->
              Text(
                text = "${pair.firstLocationName} ↔ ${pair.secondLocationName} (${pair.centerDistanceMeters}m${if (pair.isNested) " • nested" else ""})",
                style = MaterialTheme.typography.bodySmall,
                color = NexColors.TextPrimary,
              )
            }
          }
        }
      }
    }

    if (locations.isEmpty()) {
      item {
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("work_locations_empty_card"),
          contentPadding = PaddingValues(16.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
              text = "Belum Ada Lokasi Kerja",
              style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
              color = NexColors.TextPrimary,
            )
            Text(
              text = "Tambahkan Kantor Pusat, Pabrik, Cabang, Lokasi Proyek, atau area Poligon untuk mengaktifkan validasi geofence.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
        }
      }
    } else {
      items(locations, key = { it.id }) { loc ->
        val isSelected = loc.id == selectedLocationId
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("work_location_item_${loc.id}"),
          borderColor = if (isSelected) NexColors.Primary else NexColors.Border,
          contentPadding = PaddingValues(14.dp),
          onClick = {
            onSelectLocation(loc.id)
            if (canManage) onEdit(loc)
          },
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Outlined.LocationOn,
                  contentDescription = null,
                  tint = if (loc.isActive) NexColors.Primary else NexColors.TextMuted,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = loc.name,
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = NexColors.TextPrimary,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
              NexStatusBadge(
                text = if (loc.isTemporary) "${loc.type.label} • Temp" else loc.type.label,
                style = if (loc.isActive) NexBadgeStyle.Info else NexBadgeStyle.Neutral,
              )
            }
            if (loc.address.isNotBlank()) {
              Text(loc.address, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            Text(
              text =
                "Radius ${loc.geofenceRadiusMeters}m • Maks akurasi ±${loc.maxAccuracyMeters}m • ${loc.geometryType.label}" +
                  (if (loc.polygonPoints.isNotEmpty()) " (${loc.polygonPoints.size} titik)" else "") +
                  " • v${loc.version} • P${loc.priority}" +
                  (loc.effectiveUntilIso?.let { " • s/d $it" } ?: ""),
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
              color = NexColors.PrimaryDark,
            )
            if (loc.allowedDepartments.isNotEmpty() || loc.allowedShiftIds.isNotEmpty()) {
              Text(
                text =
                  listOfNotNull(
                    loc.allowedDepartments.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "Dept: $it" },
                    loc.allowedShiftIds.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "Shift: $it" },
                  ).joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextSecondary,
              )
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "${"%.6f".format(loc.latitude)}, ${"%.6f".format(loc.longitude)}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
              if (canManage) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                  OutlinedButton(
                    onClick = { onAssign(loc) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("work_location_assign_${loc.id}"),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                  ) {
                    Text("Tetapkan", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold))
                  }
                  Switch(
                    checked = loc.isActive,
                    onCheckedChange = { active -> onToggleActive(loc.id, active) },
                    modifier = Modifier.testTag("work_location_toggle_${loc.id}"),
                  )
                }
              } else {
                NexStatusBadge(
                  text = if (loc.isActive) "Aktif" else "Nonaktif",
                  style = if (loc.isActive) NexBadgeStyle.Success else NexBadgeStyle.Neutral,
                )
              }
            }
          }
        }
      }
    }
    item { Spacer(modifier = Modifier.height(72.dp)) }
  }
}

@Composable
private fun MultiLocationMapCanvas(
  locations: List<WorkLocation>,
  overlaps: List<GeofenceOverlapPair>,
  selectedLocationId: String? = null,
) {
  val minLat = locations.minOf { it.latitude }
  val maxLat = locations.maxOf { it.latitude }
  val minLng = locations.minOf { it.longitude }
  val maxLng = locations.maxOf { it.longitude }
  val latSpan = max(maxLat - minLat, 0.004)
  val lngSpan = max(maxLng - minLng, 0.004)
  val selected = locations.firstOrNull { it.id == selectedLocationId }

  Box(
    modifier =
      Modifier.fillMaxWidth()
        .height(176.dp)
        .clip(RoundedCornerShape(NexRadius.Large))
        .background(NexColors.MapCanvasBg)
        .border(1.dp, NexColors.Border, RoundedCornerShape(NexRadius.Large))
        .testTag("admin_multi_location_map"),
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val pad = 34f
      val usableW = (size.width - pad * 2).coerceAtLeast(1f)
      val usableH = (size.height - pad * 2).coerceAtLeast(1f)

      fun toOffset(lat: Double, lng: Double): Offset {
        val x = pad + ((lng - minLng) / lngSpan * usableW).toFloat()
        val y = pad + ((maxLat - lat) / latSpan * usableH).toFloat()
        return Offset(x, y)
      }

      // Faint street lines
      drawLine(Color.White.copy(alpha = 0.8f), Offset(0f, size.height * 0.35f), Offset(size.width, size.height * 0.4f), 8f)
      drawLine(Color.White.copy(alpha = 0.8f), Offset(size.width * 0.3f, 0f), Offset(size.width * 0.25f, size.height), 8f)

      locations.forEach { loc ->
        val isSel = loc.id == selectedLocationId
        val color = if (!loc.isActive) NexColors.TextMuted else if (isSel) NexColors.PrimaryDark else NexColors.Primary
        val center = if (locations.size == 1) Offset(size.width / 2f, size.height / 2f) else toOffset(loc.latitude, loc.longitude)
        val rPx = (loc.geofenceRadiusMeters / 5f).coerceIn(18f, 44f)
        if ((loc.geometryType == GeofenceGeometryType.POLYGON || loc.geometryType == GeofenceGeometryType.HYBRID) && loc.polygonPoints.size >= 3) {
          val path = Path()
          loc.polygonPoints.forEachIndexed { idx, pt ->
            val p = toOffset(pt.latitude, pt.longitude)
            if (idx == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
          }
          path.close()
          drawPath(path, color = color.copy(alpha = if (isSel) 0.26f else 0.14f))
          drawPath(path, color = color, style = Stroke(width = if (isSel) 3.5f else 2.2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))))
        }
        drawCircle(color = color.copy(alpha = if (isSel) 0.24f else 0.14f), radius = rPx, center = center)
        drawCircle(color = color, radius = rPx, center = center, style = Stroke(width = if (isSel) 3f else 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))))
        drawCircle(color = Color.White, radius = if (isSel) 10f else 8f, center = center)
        drawCircle(color = color, radius = if (isSel) 6f else 5f, center = center)
      }
    }
    Surface(
      modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
      shape = RoundedCornerShape(NexRadius.Pill),
      color = NexColors.Surface.copy(alpha = 0.94f),
    ) {
      Text(
        text = "${locations.count { it.isActive }} Aktif • ${overlaps.size} Overlap",
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
      )
    }
    if (selected != null) {
      Surface(
        modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
        shape = RoundedCornerShape(NexRadius.Pill),
        color = NexColors.Surface.copy(alpha = 0.94f),
      ) {
        Text(
          text = "Terpilih: ${selected.name} (${selected.geofenceRadiusMeters}m)",
          style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
          color = NexColors.PrimaryDark,
          modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
      }
    }
  }
}

@Composable
private fun RiskMonitoringTab(
  fraudEvents: List<GeofenceFraudEvent>,
  canManage: Boolean,
  onReview: (String, LocationReviewStatus, String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val dateFmt = remember { SimpleDateFormat("dd MMM • HH:mm", Locale.forLanguageTag("id-ID")) }
  LazyColumn(
    modifier = modifier.testTag("geofence_risk_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (fraudEvents.isEmpty()) {
      item {
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.Shield, contentDescription = null, tint = NexColors.Success)
            Text(
              text = "Belum ada sinyal risiko lokasi yang memerlukan tinjauan HR.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
          }
        }
      }
    } else {
      items(fraudEvents, key = { it.id }) { fe ->
        val badgeStyle =
          when (fe.riskLevel) {
            RiskLevel.CRITICAL_RISK, RiskLevel.HIGH_RISK -> NexBadgeStyle.Error
            RiskLevel.MEDIUM_RISK -> NexBadgeStyle.Warning
            RiskLevel.LOW_RISK -> NexBadgeStyle.Neutral
          }
        NexCard(
          modifier = Modifier.fillMaxWidth().testTag("fraud_event_card_${fe.id}"),
          contentPadding = PaddingValues(14.dp),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.WarningAmber, contentDescription = null, tint = NexColors.Warning, modifier = Modifier.size(18.dp))
                Text("Skor ${fe.riskScore}/100", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
              }
              NexStatusBadge(text = fe.riskLevel.label, style = badgeStyle)
            }
            Text(
              text = "Karyawan: ${fe.employeeId} • ${dateFmt.format(Date(fe.serverRecordedAtEpochMs))}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
            fe.evidenceDetails.forEach { detail ->
              Text("• $detail", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            }
            if (canManage && fe.reviewStatus == LocationReviewStatus.PENDING_REVIEW) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                  onClick = { onReview(fe.id, LocationReviewStatus.REJECTED, "Ditolak setelah tinjauan HR.") },
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("fraud_reject_${fe.id}"),
                ) {
                  Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                  Text(" Tolak")
                }
                Button(
                  onClick = { onReview(fe.id, LocationReviewStatus.APPROVED, "Disetujui setelah tinjauan HR.") },
                  colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
                  modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("fraud_approve_${fe.id}"),
                ) {
                  Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                  Text(" Setujui")
                }
              }
            } else {
              NexStatusBadge(text = fe.reviewStatus.name, style = NexBadgeStyle.Neutral)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AuditVersionTab(
  versions: List<GeofenceVersionRecord>,
  auditLogs: List<GeofenceAuditLog>,
  locationEvents: List<AttendanceLocationEvent> = emptyList(),
  modifier: Modifier = Modifier,
) {
  val dateFmt = remember { SimpleDateFormat("dd MMM yyyy • HH:mm", Locale.forLanguageTag("id-ID")) }
  LazyColumn(
    modifier = modifier.testTag("geofence_audit_tab"),
    contentPadding = PaddingValues(horizontal = NexSpacing.ScreenPadding, vertical = 14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Text(
        text = "Log Validasi Lokasi (${locationEvents.size})",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
    }
    if (locationEvents.isEmpty()) {
      item {
        Text("Belum ada log validasi geofence.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      }
    } else {
      items(locationEvents.take(25), key = { it.id }) { ev ->
        NexCard(modifier = Modifier.fillMaxWidth().testTag("geofence_validation_log_${ev.id}"), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
              Text(
                text = "${ev.eventType.name} • ${ev.workLocationName ?: "Di Luar Lokasi"}",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = NexColors.TextPrimary,
              )
              NexStatusBadge(
                text = ev.confidenceLevel.label,
                style =
                  when (ev.confidenceLevel) {
                    GpsConfidenceLevel.HIGH_CONFIDENCE -> NexBadgeStyle.Success
                    GpsConfidenceLevel.ACCEPTABLE_CONFIDENCE -> NexBadgeStyle.Info
                    GpsConfidenceLevel.LOW_ACCURACY, GpsConfidenceLevel.LOCATION_UNCERTAIN -> NexBadgeStyle.Warning
                    GpsConfidenceLevel.LOCATION_UNAVAILABLE -> NexBadgeStyle.Error
                  },
              )
            }
            Text(
              text = "${ev.smartResult.label} • ${ev.riskLevel.label} • ${ev.distanceMeters?.toInt() ?: 0}m (±${ev.accuracyMeters?.toInt() ?: 0}m) • ${ev.sampleCount} sampel",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextSecondary,
            )
            Text(
              text = "${ev.employeeId} • ${dateFmt.format(Date(ev.serverRecordedAtEpochMs))}",
              style = MaterialTheme.typography.labelSmall,
              color = NexColors.TextMuted,
            )
          }
        }
      }
    }
    item {
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = "Audit Log Perubahan (${auditLogs.size})",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
    }
    if (auditLogs.isEmpty()) {
      item {
        Text("Belum ada histori perubahan konfigurasi geofence.", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
      }
    } else {
      items(auditLogs, key = { it.id }) { log ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Outlined.History, contentDescription = null, tint = NexColors.Primary, modifier = Modifier.size(18.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              Text(log.summary, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold), color = NexColors.TextPrimary)
              Text(
                text = "${log.action} • ${log.actorRole} • ${dateFmt.format(Date(log.createdAtEpochMs))}",
                style = MaterialTheme.typography.labelSmall,
                color = NexColors.TextMuted,
              )
            }
          }
        }
      }
    }
    item {
      Spacer(modifier = Modifier.height(8.dp))
      Text(
        text = "Versi Konfigurasi (${versions.size})",
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
    }
    items(versions, key = { it.id }) { ver ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${ver.snapshotName} (v${ver.version})", style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = NexColors.TextPrimary)
            NexStatusBadge(text = ver.geometryType.label, style = NexBadgeStyle.Info)
          }
          Text(
            text = "Radius ${ver.radiusMeters}m • Prioritas ${ver.priority} • ${ver.polygonPoints.size} titik poligon",
            style = MaterialTheme.typography.labelSmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WorkLocationEditorSheet(
  tenantId: String,
  existing: WorkLocation?,
  errorMessage: String?,
  onDismiss: () -> Unit,
  onSave: (WorkLocation) -> Unit,
) {
  var name by remember(existing) { mutableStateOf(existing?.name.orEmpty()) }
  var address by remember(existing) { mutableStateOf(existing?.address.orEmpty()) }
  var latText by remember(existing) { mutableStateOf(existing?.latitude?.toString().orEmpty()) }
  var lonText by remember(existing) { mutableStateOf(existing?.longitude?.toString().orEmpty()) }
  var radiusText by remember(existing) { mutableStateOf((existing?.geofenceRadiusMeters ?: 100).toString()) }
  var accuracyText by remember(existing) { mutableStateOf((existing?.maxAccuracyMeters ?: 50).toString()) }
  var priorityText by remember(existing) { mutableStateOf((existing?.priority ?: 0).toString()) }
  var departmentsText by remember(existing) { mutableStateOf(existing?.allowedDepartments?.joinToString(", ").orEmpty()) }
  var shiftsText by remember(existing) { mutableStateOf(existing?.allowedShiftIds?.joinToString(", ").orEmpty()) }
  var isTemporary by remember(existing) { mutableStateOf(existing?.isTemporary ?: false) }
  var effectiveUntilText by remember(existing) { mutableStateOf(existing?.effectiveUntilIso.orEmpty()) }
  var selectedType by remember(existing) { mutableStateOf(existing?.type ?: WorkLocationType.BRANCH) }
  var selectedGeom by remember(existing) { mutableStateOf(existing?.geometryType ?: GeofenceGeometryType.CIRCLE) }
  var polygonText by remember(existing) { mutableStateOf(existing?.polygonPoints?.let(GeofenceGeospatialEngine::formatPolygonText).orEmpty()) }
  var selectedTz by remember(existing) { mutableStateOf(existing?.timezoneId ?: "Asia/Jakarta") }
  var localError by remember(errorMessage) { mutableStateOf(errorMessage) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier =
        Modifier.fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = 20.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = if (existing == null) "Tambah Lokasi Kerja" else "Edit Lokasi Kerja (v${existing.version})",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      localError?.takeIf { it.isNotBlank() }?.let { errText ->
        Text(
          text = errText,
          style = MaterialTheme.typography.bodySmall,
          color = NexColors.Error,
          modifier = Modifier.testTag("work_location_error_text"),
        )
      }
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Nama Lokasi Kerja") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("work_location_name_input"),
      )
      OutlinedTextField(
        value = address,
        onValueChange = { address = it },
        label = { Text("Alamat") },
        modifier = Modifier.fillMaxWidth().testTag("work_location_address_input"),
      )
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        WorkLocationType.entries.forEach { t ->
          val selected = selectedType == t
          Surface(
            modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable { selectedType = t },
            shape = RoundedCornerShape(NexRadius.Pill),
            color = if (selected) NexColors.Primary else NexColors.SurfaceVariant,
            border = BorderStroke(1.dp, if (selected) NexColors.Primary else NexColors.Border),
          ) {
            Text(
              text = t.label,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = if (selected) Color.White else NexColors.TextPrimary,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
          }
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        GeofenceGeometryType.entries.forEach { g ->
          val selected = selectedGeom == g
          Surface(
            modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable { selectedGeom = g },
            shape = RoundedCornerShape(NexRadius.Pill),
            color = if (selected) NexColors.PrimaryDark else NexColors.SurfaceVariant,
          ) {
            Text(
              text = g.label,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = if (selected) Color.White else NexColors.TextPrimary,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
          }
        }
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = latText,
          onValueChange = { latText = it },
          label = { Text("Latitude") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("work_location_lat_input"),
        )
        OutlinedTextField(
          value = lonText,
          onValueChange = { lonText = it },
          label = { Text("Longitude") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("work_location_lon_input"),
        )
      }
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = radiusText,
          onValueChange = { radiusText = it },
          label = { Text("Radius (m)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("work_location_radius_input"),
        )
        OutlinedTextField(
          value = accuracyText,
          onValueChange = { accuracyText = it },
          label = { Text("Maks Akurasi (m)") },
          singleLine = true,
          modifier = Modifier.weight(1f).testTag("work_location_accuracy_input"),
        )
        OutlinedTextField(
          value = priorityText,
          onValueChange = { priorityText = it },
          label = { Text("Prioritas") },
          singleLine = true,
          modifier = Modifier.weight(0.75f).testTag("work_location_priority_input"),
        )
      }
      if (selectedGeom == GeofenceGeometryType.POLYGON || selectedGeom == GeofenceGeometryType.HYBRID) {
        OutlinedTextField(
          value = polygonText,
          onValueChange = { polygonText = it },
          label = { Text("Koordinat Poligon (lat, lng per baris)") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth().testTag("work_location_polygon_input"),
        )
      }
      OutlinedTextField(
        value = departmentsText,
        onValueChange = { departmentsText = it },
        label = { Text("Batasan Departemen (pisahkan koma, opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("work_location_departments_input"),
      )
      OutlinedTextField(
        value = shiftsText,
        onValueChange = { shiftsText = it },
        label = { Text("Batasan Shift ID (pisahkan koma, opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("work_location_shifts_input"),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Lokasi Sementara (Temporary)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Switch(checked = isTemporary, onCheckedChange = { isTemporary = it }, modifier = Modifier.testTag("work_location_temporary_switch"))
      }
      if (isTemporary) {
        OutlinedTextField(
          value = effectiveUntilText,
          onValueChange = { effectiveUntilText = it },
          label = { Text("Berlaku Sampai (YYYY-MM-DD)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("work_location_effective_until_input"),
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        listOf("Asia/Jakarta", "Asia/Makassar", "Asia/Jayapura").forEach { tz ->
          val selected = selectedTz == tz
          Surface(
            modifier = Modifier.minimumInteractiveComponentSize().clip(RoundedCornerShape(NexRadius.Pill)).clickable { selectedTz = tz },
            shape = RoundedCornerShape(NexRadius.Pill),
            color = if (selected) NexColors.PrimaryDark else NexColors.SurfaceVariant,
          ) {
            Text(
              text = tz,
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
              color = if (selected) Color.White else NexColors.TextPrimary,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            )
          }
        }
      }
      Button(
        onClick = {
          val lat = latText.trim().toDoubleOrNull()
          val lon = lonText.trim().toDoubleOrNull()
          val radius = radiusText.trim().toIntOrNull()
          val acc = accuracyText.trim().toIntOrNull()
          val priority = priorityText.trim().toIntOrNull() ?: 0
          if (lat == null || lon == null || radius == null || acc == null) {
            localError = "Latitude, longitude, radius, dan akurasi harus berupa angka yang valid."
            return@Button
          }
          val parsedPoly = GeofenceGeospatialEngine.parsePolygonText(polygonText).getOrElse { err ->
            localError = err.message
            return@Button
          }
          val depts = departmentsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
          val shifts = shiftsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
          onSave(
            WorkLocation(
              id = existing?.id.orEmpty(),
              tenantId = tenantId,
              branchId = existing?.branchId,
              code = existing?.code,
              name = name,
              type = selectedType,
              address = address,
              description = existing?.description,
              latitude = lat,
              longitude = lon,
              geofenceRadiusMeters = radius,
              maxAccuracyMeters = acc,
              timezoneId = selectedTz,
              isActive = existing?.isActive ?: true,
              geometryType = selectedGeom,
              polygonPoints = parsedPoly,
              nestedParentLocationId = existing?.nestedParentLocationId,
              priority = priority,
              allowedDepartments = depts,
              allowedEmployeeGroups = existing?.allowedEmployeeGroups ?: emptySet(),
              allowedShiftIds = shifts,
              attendancePolicyId = existing?.attendancePolicyId,
              effectiveDateIso = existing?.effectiveDateIso ?: "2026-01-01",
              effectiveUntilIso = effectiveUntilText.trim().takeIf { isTemporary && it.isNotEmpty() },
              isTemporary = isTemporary,
              version = existing?.version ?: 1,
            ),
          )
        },
        modifier = Modifier.fillMaxWidth().testTag("save_work_location_button"),
        colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
      ) {
        Text("Simpan Lokasi Kerja", fontWeight = FontWeight.Bold)
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AssignLocationSheet(
  location: WorkLocation,
  errorMessage: String?,
  onDismiss: () -> Unit,
  onConfirm: (employeeId: String, isPrimary: Boolean, departmentId: String?, shiftIds: Set<String>) -> Unit,
) {
  var employeeIdText by remember { mutableStateOf("") }
  var deptText by remember { mutableStateOf("") }
  var shiftsText by remember { mutableStateOf("") }
  var isPrimary by remember { mutableStateOf(true) }
  var localError by remember(errorMessage) { mutableStateOf(errorMessage) }

  NexBottomSheet(onDismissRequest = onDismiss) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text(
        text = "Tetapkan Karyawan ke ${location.name}",
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = NexColors.TextPrimary,
      )
      localError?.takeIf { it.isNotBlank() }?.let { errText ->
        Text(errText, style = MaterialTheme.typography.bodySmall, color = NexColors.Error)
      }
      OutlinedTextField(
        value = employeeIdText,
        onValueChange = { employeeIdText = it },
        label = { Text("ID Karyawan") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("assign_employee_id_input"),
      )
      OutlinedTextField(
        value = deptText,
        onValueChange = { deptText = it },
        label = { Text("Departemen (opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("assign_dept_input"),
      )
      OutlinedTextField(
        value = shiftsText,
        onValueChange = { shiftsText = it },
        label = { Text("Shift ID (pisahkan koma, opsional)") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth().testTag("assign_shifts_input"),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Jadikan Lokasi Utama", style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
        Switch(checked = isPrimary, onCheckedChange = { isPrimary = it })
      }
      Button(
        onClick = {
          val empId = employeeIdText.trim()
          if (empId.isEmpty()) {
            localError = "ID karyawan wajib diisi."
            return@Button
          }
          val shifts = shiftsText.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
          onConfirm(empId, isPrimary, deptText.trim().takeIf { it.isNotEmpty() }, shifts)
        },
        modifier = Modifier.fillMaxWidth().testTag("confirm_assign_location_button"),
        colors = ButtonDefaults.buttonColors(containerColor = NexColors.Primary),
      ) {
        Text("Simpan Penugasan", fontWeight = FontWeight.Bold)
      }
      Spacer(modifier = Modifier.height(14.dp))
    }
  }
}
