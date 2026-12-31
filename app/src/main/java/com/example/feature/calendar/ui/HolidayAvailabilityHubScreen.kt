package com.example.feature.calendar.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.navigation.NexTabItem
import com.example.core.designsystem.components.navigation.NexTabRow
import com.example.core.designsystem.components.navigation.NexTopBar
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.realtime.RealtimeConnectionState
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.calendar.AvailabilityStatus
import com.example.feature.calendar.CalendarBootstrapSnapshot
import com.example.feature.calendar.CalendarRoleGuard
import com.example.feature.calendar.CalendarSyncState
import com.example.feature.calendar.EmployeeAvailabilityDay
import com.example.feature.calendar.HolidayBatchImportInput
import com.example.feature.calendar.HolidayCategory
import com.example.feature.calendar.HolidayScopeType
import com.example.feature.calendar.HolidayValidationStatus
import com.example.feature.calendar.NexCalendarRepository
import com.example.feature.calendar.NexSharedCalendarRepositoryRegistry
import com.example.feature.calendar.WorkweekType
import com.example.feature.calendar.formatIsoDayOfWeekLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
fun HolidayAvailabilityHubHost(
  actor: AttendanceActorContext,
  today: AttendanceDate = AttendanceDate(2026, 12, 31),
  accessTokenProvider: (suspend () -> String?)? = null,
  repository: NexCalendarRepository = remember(actor.tenantId, accessTokenProvider != null) {
    NexSharedCalendarRepositoryRegistry.forTenant(
      tenantId = actor.tenantId,
      suspendAccessTokenProvider = accessTokenProvider,
    )
  },
  onBack: () -> Unit,
) {
  val snapshot by repository.snapshot.collectAsStateWithLifecycle()
  val availability by repository.employeeAvailability.collectAsStateWithLifecycle()
  val syncState by repository.syncState.collectAsStateWithLifecycle()
  val realtimeState by repository.realtimeState.collectAsStateWithLifecycle()
  val lastSyncedAt by repository.lastSyncedAtEpochMs.collectAsStateWithLifecycle()
  val isStale by repository.isStale.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()

  val year = today.year
  val startIso = remember(today) { today.toIsoString() }
  val endIso = remember(today) { AttendanceTimeCalculator.addDays(today, 30).toIsoString() }

  LaunchedEffect(actor.tenantId, accessTokenProvider, year, startIso, endIso) {
    repository.attachSuspendTokenProvider(accessTokenProvider)
    repository.loadBootstrap(actor, year, startIso, endIso)
  }

  HolidayAvailabilityHubScreen(
    actor = actor,
    year = year,
    todayIso = startIso,
    snapshot = snapshot,
    availabilityDays = availability,
    syncState = syncState,
    realtimeState = realtimeState,
    lastSyncedAtEpochMs = lastSyncedAt,
    isStale = isStale,
    onRefresh = { scope.launch { repository.loadBootstrap(actor, year, startIso, endIso) } },
    onBack = onBack,
    onUpsertHoliday = { date, name, desc, cat, scopeType, src, status, pStart, pEnd ->
      scope.launch {
        repository.upsertHoliday(
          actor = actor,
          holidayDate = date,
          name = name,
          description = desc,
          category = cat,
          scopeType = scopeType,
          sourceReference = src,
          validationStatus = status,
          partialStartTime = pStart,
          partialEndTime = pEnd,
        ).onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onArchiveHoliday = { holidayId ->
      scope.launch {
        repository.upsertHoliday(actor = actor, holidayId = holidayId, archive = true)
          .onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onVerifyHoliday = { entry ->
      scope.launch {
        repository.upsertHoliday(
          actor = actor,
          holidayId = entry.id,
          holidayDate = entry.holidayDate,
          name = entry.name,
          description = entry.description,
          category = entry.holidayCategory,
          scopeType = entry.scopeType,
          sourceReference = entry.sourceReference,
          validationStatus = HolidayValidationStatus.VERIFIED,
        ).onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onImportHolidays = { items, sourceRef ->
      scope.launch {
        repository.importHolidaysBatch(actor, items, sourceRef)
          .onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onUpsertWorkingDayPolicy = { code, name, wt, workDays, restDays, effFrom, legal ->
      scope.launch {
        repository.upsertWorkingDayPolicy(
          actor = actor,
          code = code,
          name = name,
          workweekType = wt,
          workingDays = workDays,
          weeklyRestDays = restDays,
          effectiveFrom = effFrom,
          legalBasis = legal,
        ).onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onUpsertOverride = { empId, sDate, eDate, status, label, reason, sensitive ->
      scope.launch {
        repository.upsertAvailabilityOverride(
          actor = actor,
          employeeId = empId,
          startDate = sDate,
          endDate = eDate,
          status = status,
          publicLabel = label,
          internalReason = reason,
          isSensitive = sensitive,
        ).onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
    onPublishCalendar = {
      scope.launch {
        repository.publishCalendar(actor, year, note = "Publikasi tahun kalender $year")
          .onSuccess { repository.loadBootstrap(actor, year, startIso, endIso) }
      }
    },
  )
}

@Composable
fun HolidayAvailabilityHubScreen(
  actor: AttendanceActorContext,
  year: Int,
  todayIso: String,
  snapshot: CalendarBootstrapSnapshot,
  availabilityDays: List<EmployeeAvailabilityDay>,
  syncState: CalendarSyncState,
  realtimeState: RealtimeConnectionState,
  lastSyncedAtEpochMs: Long?,
  isStale: Boolean,
  onRefresh: () -> Unit,
  onBack: () -> Unit,
  onUpsertHoliday: (String, String, String, HolidayCategory, HolidayScopeType, String, HolidayValidationStatus, String?, String?) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
  onArchiveHoliday: (String) -> Unit = {},
  onVerifyHoliday: (com.example.feature.calendar.HolidayCalendarEntry) -> Unit = {},
  onImportHolidays: (List<HolidayBatchImportInput>, String) -> Unit = { _, _ -> },
  onUpsertWorkingDayPolicy: (String, String, WorkweekType, List<Int>, List<Int>, String, String) -> Unit = { _, _, _, _, _, _, _ -> },
  onUpsertOverride: (String, String, String, AvailabilityStatus, String, String, Boolean) -> Unit = { _, _, _, _, _, _, _ -> },
  onPublishCalendar: () -> Unit = {},
) {
  BackHandler(onBack = onBack)

  val canManage = snapshot.canManage || CalendarRoleGuard.canManageCalendar(actor)
  val canOverride = canManage || CalendarRoleGuard.canOverrideAvailability(actor)

  val tabs = remember {
    listOf(
      NexTabItem("availability", "Ketersediaan"),
      NexTabItem("holidays", "Hari Libur"),
      NexTabItem("workdays", "Hari Kerja"),
      NexTabItem("publications", "Publikasi & Log"),
    )
  }
  var selectedTab by remember { mutableStateOf("availability") }
  var showHolidayDialog by remember { mutableStateOf(false) }
  var showImportDialog by remember { mutableStateOf(false) }
  var showWorkdayDialog by remember { mutableStateOf(false) }
  var showOverrideDialog by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize().background(NexColors.Background)) {
    Row(
      modifier = Modifier.fillMaxWidth().background(NexColors.Surface),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_back_btn")) {
        Text("Kembali")
      }
      NexTopBar(title = "Kalender & Libur", onRefreshClick = onRefresh, modifier = Modifier.weight(1f))
    }

    NexCard(
      modifier = Modifier.fillMaxWidth().padding(horizontal = NexSpacing.ScreenPadding, vertical = 6.dp),
      contentPadding = PaddingValues(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
          NexStatusBadge(
            text = "Realtime: ${realtimeState.label}",
            style = when (realtimeState) {
              RealtimeConnectionState.CONNECTED -> NexBadgeStyle.Success
              RealtimeConnectionState.CONNECTING,
              RealtimeConnectionState.RECONNECTING -> NexBadgeStyle.Warning
              RealtimeConnectionState.ERROR -> NexBadgeStyle.Error
              RealtimeConnectionState.DISCONNECTED -> NexBadgeStyle.Neutral
            },
            modifier = Modifier.testTag("calendar_realtime_badge"),
          )
          lastSyncedAtEpochMs?.let { ts ->
            val fmt = remember(ts) { SimpleDateFormat("HH:mm:ss", Locale("id", "ID")).format(Date(ts)) }
            Text("Sinkron: $fmt", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
          }
        }
        TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_refresh_btn")) {
          Text("Segarkan")
        }
      }
      if (isStale) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.WarningContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("calendar_stale_banner"),
        ) {
          Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              "Data mungkin usang (offline/reconnect). Tekan Coba Lagi.",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.Warning,
              modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp).testTag("calendar_retry_btn")) {
              Text("Coba Lagi")
            }
          }
        }
      }
      if (syncState is CalendarSyncState.Loading) {
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().testTag("calendar_loading"))
      }
      if (syncState is CalendarSyncState.Error) {
        Spacer(Modifier.height(6.dp))
        Surface(
          color = NexColors.ErrorContainer,
          shape = RoundedCornerShape(8.dp),
          modifier = Modifier.fillMaxWidth().testTag("calendar_error_banner"),
        ) {
          Row(
            modifier = Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.Error, modifier = Modifier.weight(1f))
            TextButton(onClick = onRefresh, modifier = Modifier.heightIn(min = 48.dp)) { Text("Ulangi") }
          }
        }
      }
      if (syncState is CalendarSyncState.Success && !syncState.message.isNullOrBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(syncState.message, style = MaterialTheme.typography.bodySmall, color = NexColors.PrimaryDark)
      }
    }

    NexTabRow(
      tabs = tabs,
      selectedTabId = selectedTab,
      onSelectTab = { selectedTab = it },
      modifier = Modifier.padding(horizontal = NexSpacing.ScreenPadding).testTag("calendar_tabs"),
    )

    when (selectedTab) {
      "availability" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canOverride) {
          item {
            OutlinedButton(
              onClick = { showOverrideDialog = true },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cal_add_override_btn"),
            ) { Text("Catat Override Ketersediaan") }
          }
        }
        if (availabilityDays.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Data Ketersediaan",
              message = "Ketersediaan karyawan dihitung langsung dari Supabase berdasarkan cuti, hari libur, shift, dan kebijakan hari kerja.",
            )
          }
        } else {
          items(availabilityDays, key = { it.date }) { day ->
            val badgeStyle = when (day.status) {
              AvailabilityStatus.AVAILABLE, AvailabilityStatus.SCHEDULED -> NexBadgeStyle.Success
              AvailabilityStatus.PUBLIC_HOLIDAY, AvailabilityStatus.COMPANY_HOLIDAY -> NexBadgeStyle.Info
              AvailabilityStatus.ON_LEAVE, AvailabilityStatus.SICK_LEAVE -> NexBadgeStyle.Warning
              AvailabilityStatus.UNAVAILABLE, AvailabilityStatus.TEMPORARY_UNAVAILABILITY -> NexBadgeStyle.Error
              AvailabilityStatus.WEEKLY_REST -> NexBadgeStyle.Neutral
            }
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(day.date, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                  Text(day.label, style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                }
                NexStatusBadge(text = day.status.label, style = badgeStyle)
              }
            }
          }
        }
      }

      "holidays" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canManage) {
          item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { showHolidayDialog = true },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cal_add_holiday_btn"),
              ) { Text("Tambah Libur") }
              OutlinedButton(
                onClick = { showImportDialog = true },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cal_import_holiday_btn"),
              ) { Text("Impor Batch") }
            }
          }
        }
        if (snapshot.holidays.isEmpty()) {
          item {
            NexEmptyState(
              title = "Kalender $year Kosong",
              message = "Tidak ada hari libur hardcoded. HR perlu menambahkan atau mengimpor daftar hari libur resmi beserta sumber referensi ke Supabase.",
            )
          }
        } else {
          items(snapshot.holidays, key = { it.id }) { h ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(h.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text("${h.holidayDate} • ${h.holidayCategory.label} • ${h.scopeType.label}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                  }
                  NexStatusBadge(
                    text = h.validationStatus.label,
                    style = when (h.validationStatus) {
                      HolidayValidationStatus.PUBLISHED -> NexBadgeStyle.Success
                      HolidayValidationStatus.VERIFIED -> NexBadgeStyle.Info
                      HolidayValidationStatus.NEEDS_VERIFICATION, HolidayValidationStatus.DRAFT -> NexBadgeStyle.Warning
                      HolidayValidationStatus.ARCHIVED -> NexBadgeStyle.Neutral
                    },
                  )
                }
                if (h.isPartialClosure && !h.partialStartTime.isNullOrBlank()) {
                  Text("Tutup parsial: ${h.partialStartTime.take(5)}–${h.partialEndTime.orEmpty().take(5)}", style = MaterialTheme.typography.labelSmall)
                }
                if (h.sourceReference.isNotBlank()) {
                  Text("Sumber: ${h.sourceReference}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
                }
                if (canManage && !h.isGlobalNational) {
                  Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (h.validationStatus == HolidayValidationStatus.DRAFT || h.validationStatus == HolidayValidationStatus.NEEDS_VERIFICATION) {
                      TextButton(onClick = { onVerifyHoliday(h) }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Verifikasi")
                      }
                    }
                    TextButton(onClick = { onArchiveHoliday(h.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                      Text("Arsipkan", color = NexColors.Error)
                    }
                  }
                }
              }
            }
          }
        }
      }

      "workdays" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canManage) {
          item {
            Button(
              onClick = { showWorkdayDialog = true },
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cal_add_workday_btn"),
            ) { Text("Tambah Kebijakan Hari Kerja") }
          }
        }
        if (snapshot.workingDayPolicies.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Kebijakan Hari Kerja",
              message = "Konfigurasikan pola 5 hari kerja, 6 hari kerja, kustom, atau fleksibel sesuai kebijakan perusahaan Anda.",
            )
          }
        } else {
          items(snapshot.workingDayPolicies, key = { it.id }) { p ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                  Text("${p.code} — ${p.name}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                  NexStatusBadge(text = "v${p.version} • ${p.workweekType.label}", style = NexBadgeStyle.Info)
                }
                Text("Hari kerja: ${p.workingDays.joinToString(", ") { formatIsoDayOfWeekLabel(it) }}", style = MaterialTheme.typography.bodySmall)
                Text("Istirahat mingguan: ${p.weeklyRestDays.joinToString(", ") { formatIsoDayOfWeekLabel(it) }}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                Text("Efektif: ${p.effectiveFrom}${p.effectiveTo?.let { " s/d $it" }.orEmpty()} • ${p.timezoneId}", style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }
      }

      "publications" -> LazyColumn(
        contentPadding = PaddingValues(NexSpacing.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
      ) {
        if (canManage) {
          item {
            Button(
              onClick = onPublishCalendar,
              modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cal_publish_btn"),
            ) { Text("Publikasikan Kalender $year") }
          }
        }
        if (snapshot.publications.isEmpty() && snapshot.events.isEmpty()) {
          item {
            NexEmptyState(
              title = "Belum Ada Publikasi & Log",
              message = "Publikasi tahunan yang sudah diverifikasi dan jejak audit kalender akan tampil secara realtime di sini.",
            )
          }
        } else {
          items(snapshot.publications, key = { it.id }) { pub ->
            NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Kalender ${pub.calendarYear} v${pub.version} (${pub.scopeType})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                  Text("${pub.holidayCount} hari libur • ${pub.note.ifBlank { "Tanpa catatan" }}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextMuted)
                }
                NexStatusBadge(text = pub.status, style = if (pub.status == "PUBLISHED") NexBadgeStyle.Success else NexBadgeStyle.Warning)
              }
            }
          }
          if (snapshot.events.isNotEmpty()) {
            item {
              Text("Jejak Audit Terbaru", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
            }
            items(snapshot.events, key = { it.id }) { ev ->
              NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(10.dp)) {
                Text("${ev.eventType} (${ev.entityType})", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                Text(ev.recordedAt, style = MaterialTheme.typography.labelSmall, color = NexColors.TextMuted)
              }
            }
          }
        }
      }
    }
  }

  if (showHolidayDialog) {
    HolidayFormDialog(
      defaultDate = todayIso,
      onDismiss = { showHolidayDialog = false },
      onSubmit = { date, name, desc, cat, scopeType, src, status, pStart, pEnd ->
        showHolidayDialog = false
        onUpsertHoliday(date, name, desc, cat, scopeType, src, status, pStart, pEnd)
      },
    )
  }
  if (showImportDialog) {
    HolidayImportDialog(
      onDismiss = { showImportDialog = false },
      onImport = { items, src ->
        showImportDialog = false
        onImportHolidays(items, src)
      },
    )
  }
  if (showWorkdayDialog) {
    WorkingDayPolicyDialog(
      defaultEffectiveFrom = todayIso,
      onDismiss = { showWorkdayDialog = false },
      onSubmit = { code, name, wt, wd, rd, eff, legal ->
        showWorkdayDialog = false
        onUpsertWorkingDayPolicy(code, name, wt, wd, rd, eff, legal)
      },
    )
  }
  if (showOverrideDialog) {
    AvailabilityOverrideDialog(
      defaultDate = todayIso,
      onDismiss = { showOverrideDialog = false },
      onSubmit = { empId, s, e, st, pub, reason, sens ->
        showOverrideDialog = false
        onUpsertOverride(empId, s, e, st, pub, reason, sens)
      },
    )
  }
}
