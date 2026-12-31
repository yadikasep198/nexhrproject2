package com.example.feature.lnd.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.components.badge.NexBadgeStyle
import com.example.core.designsystem.components.badge.NexStatusBadge
import com.example.core.designsystem.components.card.NexCard
import com.example.core.designsystem.components.state.NexEmptyState
import com.example.core.designsystem.spacing.NexSpacing
import com.example.feature.lnd.LndHubSnapshot
import java.util.Locale

@Composable
internal fun LndOverviewTab(snapshot: LndHubSnapshot) {
  val a = snapshot.analytics
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Text("Ringkasan Pembelajaran & Pengembangan", style = MaterialTheme.typography.titleMedium)
          Text(
            "Kursus aktif: ${a.totalCourses} | Program terpublikasi: ${a.publishedPrograms} | Pendaftaran: ${a.totalEnrollments}",
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(
            "Sertifikat terverifikasi: ${a.verifiedCerts} | Kedaluwarsa <=30 hari: ${a.expiringCerts30d}",
            style = MaterialTheme.typography.bodySmall,
            color = if (a.expiringCerts30d > 0) NexColors.Warning else NexColors.TextSecondary,
          )
          Text(
            String.format(
              Locale("id", "ID"),
              "Penyelesaian: %.1f%% | Kehadiran Sesi: %.1f%% | Kelulusan Asesmen: %.1f%%",
              a.completionRatePct,
              a.attendanceRatePct,
              a.passRatePct,
            ),
            style = MaterialTheme.typography.labelMedium,
            color = NexColors.PrimaryDark,
          )
        }
      }
    }
    item {
      Surface(color = NexColors.WarningContainer, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text("Batasan Analitik & Integrasi Kinerja (Phase 03G)", style = MaterialTheme.typography.labelLarge, color = NexColors.Warning)
          Text(a.nonCausalNotice, style = MaterialTheme.typography.bodySmall, color = NexColors.TextPrimary)
          Text(
            "Rekomendasi pelatihan dari gap kompetensi atau review kinerja tetap menunggu keputusan manajer/HR (tidak memicu pelatihan wajib otomatis).",
            style = MaterialTheme.typography.bodySmall,
            color = NexColors.TextSecondary,
          )
        }
      }
    }
    if (snapshot.auditLogs.isNotEmpty()) {
      item {
        Text("Jejak Audit L&D Terbaru", style = MaterialTheme.typography.titleSmall)
      }
      items(snapshot.auditLogs.take(8), key = { it.id }) { log ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("${log.entityType} • ${log.actionType}", style = MaterialTheme.typography.labelLarge)
            if (log.reason.isNotBlank()) Text(log.reason, style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          }
        }
      }
    }
  }
}

@Composable
internal fun LndCatalogAndNeedsTab(
  snapshot: LndHubSnapshot,
  canManageCatalog: Boolean,
  canApproveNeeds: Boolean,
  onOpenCreateNeed: () -> Unit,
  onApproveNeed: (needId: String, approve: Boolean) -> Unit,
  onOpenCreateCourse: () -> Unit,
  onArchiveCourse: (courseCode: String, title: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    item {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
          onClick = onOpenCreateNeed,
          modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_new_need_btn"),
        ) { Text("Ajukan TNA") }
        if (canManageCatalog) {
          OutlinedButton(
            onClick = onOpenCreateCourse,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("lnd_new_course_btn"),
          ) { Text("+ Katalog Kursus") }
        }
      }
    }

    item { Text("Training Needs Analysis (${snapshot.needs.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.needs.isEmpty()) {
      item {
        NexEmptyState(title = "Belum Ada Kebutuhan Pelatihan", message = "Ajukan kebutuhan kompetensi atau pelatihan wajib K3 melalui tombol Ajukan TNA.")
      }
    } else {
      items(snapshot.needs, key = { it.id }) { need ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${need.needCode} • ${need.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = need.status,
                style = when (need.status) {
                  "APPROVED", "FULFILLED" -> NexBadgeStyle.Success
                  "REJECTED" -> NexBadgeStyle.Error
                  else -> NexBadgeStyle.Warning
                },
              )
            }
            Text("${need.employeeName} | Sumber: ${need.sourceScope} | Prioritas: ${need.priority}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            if (need.isMandatoryRegulation) {
              NexStatusBadge(text = "Mandatori Regulasi / K3", style = NexBadgeStyle.Error)
            }
            if (need.gapDescription.isNotBlank()) Text(need.gapDescription, style = MaterialTheme.typography.bodySmall)
            if (canApproveNeeds && need.status == "SUBMITTED") {
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = { onApproveNeed(need.id, true) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_need_approve_${need.id}"),
                ) { Text("Setujui") }
                OutlinedButton(
                  onClick = { onApproveNeed(need.id, false) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_need_reject_${need.id}"),
                ) { Text("Tolak") }
              }
            }
          }
        }
      }
    }

    item { Text("Katalog Pelatihan (${snapshot.catalog.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.catalog.isEmpty()) {
      item {
        NexEmptyState(title = "Katalog Pelatihan Kosong", message = "Belum ada kursus yang tercatat di Supabase untuk tenant ini.")
      }
    } else {
      items(snapshot.catalog, key = { it.id }) { course ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${course.courseCode} • ${course.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(text = "v${course.currentVersion} ${course.status}", style = if (course.status == "ACTIVE") NexBadgeStyle.Success else NexBadgeStyle.Neutral)
            }
            Text("${course.categoryName} | ${course.deliveryType} | ${course.trainingLevel} (${course.durationHours} jam)", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              if (course.isK3Safety) NexStatusBadge(text = "K3 / Safety", style = NexBadgeStyle.Warning)
              if (course.isMandatoryCompliance) NexStatusBadge(text = "Wajib Regulasi", style = NexBadgeStyle.Error)
            }
            if (canManageCatalog && course.status == "ACTIVE") {
              OutlinedButton(
                onClick = { onArchiveCourse(course.courseCode, course.title) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_course_archive_${course.courseCode}"),
              ) { Text("Arsipkan Kursus") }
            }
          }
        }
      }
    }
  }
}

@Composable
internal fun LndProgramsAndEnrollmentsTab(
  snapshot: LndHubSnapshot,
  canManageProgram: Boolean,
  canApproveEnrollment: Boolean,
  onOpenCreateProgram: () -> Unit,
  onProgramAction: (operation: String, programId: String, reason: String) -> Unit,
  onSelfEnroll: (programId: String) -> Unit,
  onEnrollmentAction: (operation: String, enrollmentId: String) -> Unit,
) {
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(NexSpacing.ScreenPadding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    if (canManageProgram) {
      item {
        Button(
          onClick = onOpenCreateProgram,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("lnd_new_program_btn"),
        ) { Text("+ Buat Program & Jadwal Sesi") }
      }
    }

    item { Text("Program Pelatihan (${snapshot.programs.size})", style = MaterialTheme.typography.titleSmall) }
    if (snapshot.programs.isEmpty()) {
      item { NexEmptyState(title = "Belum Ada Program", message = "Belum ada program pelatihan aktif atau terjadwal.") }
    } else {
      items(snapshot.programs, key = { it.id }) { prog ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text("${prog.programCode} • ${prog.title}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
              NexStatusBadge(
                text = prog.status,
                style = when (prog.status) {
                  "PUBLISHED", "COMPLETED" -> NexBadgeStyle.Success
                  "CANCELLED" -> NexBadgeStyle.Error
                  else -> NexBadgeStyle.Warning
                },
              )
            }
            Text(
              "Instruktur: ${prog.instructorName} | Lokasi: ${prog.locationName} | Kapasitas: ${prog.enrolledCount}/${prog.maxCapacity} (Waitlist: ${prog.waitlistCount})",
              style = MaterialTheme.typography.bodySmall,
              color = NexColors.TextSecondary,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              if (prog.status == "PUBLISHED" && snapshot.settings.allowEmployeeSelfEnrollment) {
                Button(
                  onClick = { onSelfEnroll(prog.id) },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_enroll_btn_${prog.id}"),
                ) { Text("Daftar") }
              }
              if (canManageProgram && prog.status == "DRAFT") {
                Button(
                  onClick = { onProgramAction("PUBLISH", prog.id, "Publikasi program") },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_publish_btn_${prog.id}"),
                ) { Text("Publikasikan") }
              }
              if (canManageProgram && prog.status != "CANCELLED") {
                OutlinedButton(
                  onClick = { onProgramAction("CANCEL", prog.id, "Dibatalkan oleh admin L&D") },
                  modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_cancel_prog_btn_${prog.id}"),
                ) { Text("Batalkan") }
              }
            }
          }
        }
      }
    }

    if (snapshot.schedules.isNotEmpty()) {
      item { Text("Jadwal Sesi & Deteksi Bentrok", style = MaterialTheme.typography.titleSmall) }
      items(snapshot.schedules, key = { it.id }) { sch ->
        NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${sch.programTitle} • ${sch.sessionDate} (${sch.startTime}-${sch.endTime} ${sch.timezoneId})", style = MaterialTheme.typography.labelLarge)
            Text("Lokasi: ${sch.locationName} | Status: ${sch.status}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
            sch.conflictMessages.forEach { warn ->
              Text("Peringatan Jadwal: $warn", style = MaterialTheme.typography.labelSmall, color = NexColors.Warning)
            }
          }
        }
      }
    }

    item { Text("Daftar Pendaftaran & Waitlist (${snapshot.enrollments.size})", style = MaterialTheme.typography.titleSmall) }
    items(snapshot.enrollments, key = { it.id }) { en ->
      NexCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("${en.employeeName} — ${en.programTitle}", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            NexStatusBadge(
              text = en.status,
              style = when (en.status) {
                "APPROVED", "COMPLETED" -> NexBadgeStyle.Success
                "REJECTED", "CANCELLED" -> NexBadgeStyle.Error
                else -> NexBadgeStyle.Warning
              },
            )
          }
          Text("Sumber: ${en.enrollmentSource} ${if (en.decisionNote.isNotBlank()) "| ${en.decisionNote}" else ""}", style = MaterialTheme.typography.bodySmall, color = NexColors.TextSecondary)
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canApproveEnrollment && en.status == "PENDING_APPROVAL") {
              Button(
                onClick = { onEnrollmentAction("APPROVE", en.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_enr_approve_${en.id}"),
              ) { Text("Setujui") }
              OutlinedButton(
                onClick = { onEnrollmentAction("REJECT", en.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_enr_reject_${en.id}"),
              ) { Text("Tolak") }
            }
            if (en.status in setOf("PENDING_APPROVAL", "APPROVED", "WAITLISTED")) {
              OutlinedButton(
                onClick = { onEnrollmentAction("CANCEL", en.id) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("lnd_enr_cancel_${en.id}"),
              ) { Text("Batalkan") }
            }
          }
        }
      }
    }
  }
}
