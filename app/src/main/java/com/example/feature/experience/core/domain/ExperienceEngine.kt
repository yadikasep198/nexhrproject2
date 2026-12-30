package com.example.feature.experience.core.domain

import com.example.core.model.NexRole
import kotlin.math.min

/**
 * Pure, deterministic domain engines for Phase 09G — Employee Experience & Smart Self-Service.
 */
object ExperienceEngine {

  fun buildPersonalizedDailyFocus(
    context: ExperienceContext,
    openSubmissionsCount: Int,
    expiringDocsCount: Int,
    pendingWorkflowApprovals: Int,
    unreadAlertsCount: Int,
  ): List<DailyFocusCard> {
    if (!context.canAccessExperience) return emptyList()
    val cards = mutableListOf<DailyFocusCard>()

    when (context.role) {
      NexRole.EMPLOYEE -> {
        cards +=
          DailyFocusCard(
            id = "focus-emp-schedule",
            tenantId = context.tenantId,
            title = "Jadwal Kerja Hari Ini (${context.workScheduleLabel})",
            subtitle = "${context.branchName} • ${context.departmentName}",
            detail = "Pastikan check-in & check-out tercatat sesuai lokasi kantor dan jadwal shift aktif.",
            badgeLabel = "Shift Hari Ini",
            priority = TaskPriority.IMPORTANT,
            actionLabel = "Cek Absensi",
            routeTarget = ExperienceRouteTarget.ATTENDANCE,
          )
        if (openSubmissionsCount > 0) {
          cards +=
            DailyFocusCard(
              id = "focus-emp-sub",
              tenantId = context.tenantId,
              title = "$openSubmissionsCount Pengajuan Sedang Diproses",
              subtitle = "Terhubung ke Universal Workflow Engine (09D)",
              detail = "Pantau tahapan persetujuan atau tambahkan informasi jika diminta peninjau.",
              badgeLabel = "Workflow Aktif",
              priority = TaskPriority.IMPORTANT,
              actionLabel = "Pantau Status",
              routeTarget = ExperienceRouteTarget.SELF_SERVICE_FORM,
            )
        }
        if (expiringDocsCount > 0) {
          cards +=
            DailyFocusCard(
              id = "focus-emp-doc",
              tenantId = context.tenantId,
              title = "$expiringDocsCount Dokumen Mendekati Masa Berlaku",
              subtitle = "Pusat Dokumen Pribadi (Private Storage)",
              detail = "Perbarui dokumen sebelum masa berlaku habis agar administrasi tetap lancar.",
              badgeLabel = "Pengingat Dokumen",
              priority = TaskPriority.URGENT,
              actionLabel = "Perbarui Dokumen",
              routeTarget = ExperienceRouteTarget.DOCUMENTS,
            )
        }
      }

      NexRole.SUPERVISOR -> {
        cards +=
          DailyFocusCard(
            id = "focus-sup-approvals",
            tenantId = context.tenantId,
            title = "$pendingWorkflowApprovals Pengajuan Tim Menunggu Persetujuan",
            subtitle = "Tim ${context.departmentName} • SLA Peninjauan",
            detail = "Periksa kehadiran tim, jadwal shift, lembur, dan permohonan cuti tim Anda.",
            badgeLabel = "Prioritas Tim",
            priority = TaskPriority.URGENT,
            actionLabel = "Tinjau Workflow",
            routeTarget = ExperienceRouteTarget.WORKFLOW_APPROVALS,
          )
        cards +=
          DailyFocusCard(
            id = "focus-sup-overtime",
            tenantId = context.tenantId,
            title = "Kesiapan Kehadiran & Lembur Tim",
            subtitle = "Cabang ${context.branchName}",
            detail = "Pantau keseimbangan personel shift dan klaim lembur yang memerlukan verifikasi.",
            badgeLabel = "Operasional",
            priority = TaskPriority.IMPORTANT,
            actionLabel = "Cek Overtime",
            routeTarget = ExperienceRouteTarget.TEAM_OVERTIME,
          )
      }

      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER -> {
        cards +=
          DailyFocusCard(
            id = "focus-mgr-dept",
            tenantId = context.tenantId,
            title = "Kondisi & Kapasitas ${context.departmentName}",
            subtitle = "Kapasitas Tim, KPI/OKR & Persetujuan Lintas Unit",
            detail = "Terdapat $pendingWorkflowApprovals persetujuan tingkat manajer dan ringkasan kapasitas unit (09C).",
            badgeLabel = "Ringkasan Unit",
            priority = TaskPriority.URGENT,
            actionLabel = "Buka Persetujuan",
            routeTarget = ExperienceRouteTarget.WORKFLOW_APPROVALS,
          )
      }

      NexRole.HR_ADMIN, NexRole.HR_MANAGER -> {
        cards +=
          DailyFocusCard(
            id = "focus-hr-ops",
            tenantId = context.tenantId,
            title = "Tugas Onboarding, Kontrak & Dokumen HR",
            subtitle = "Kepatuhan Administrasi Tenant ${context.companyName}",
            detail = "Tinjau kontrak mendekati jatuh tempo, checklist onboarding tertunda, dan $openSubmissionsCount permintaan layanan karyawan.",
            badgeLabel = "Operasional HR",
            priority = TaskPriority.URGENT,
            actionLabel = "Cek Kontrak & HR",
            routeTarget = ExperienceRouteTarget.HR_CONTRACTS,
          )
      }

      NexRole.PAYROLL_ADMIN, NexRole.FINANCE -> {
        cards +=
          DailyFocusCard(
            id = "focus-pay-run",
            tenantId = context.tenantId,
            title = "Jadwal Payroll & Verifikasi Komponen",
            subtitle = "Cut-off Periode Berjalan • Rekonsiliasi & Koreksi",
            detail = "Periksa kelengkapan input payroll, persetujuan lembur tertunda, dan tindak lanjut pertanyaan slip gaji 09B.",
            badgeLabel = "Payroll Cycle",
            priority = TaskPriority.URGENT,
            actionLabel = "Buka Jadwal Payroll",
            routeTarget = ExperienceRouteTarget.PAYROLL_RUN,
          )
      }

      NexRole.TENANT_OWNER, NexRole.TENANT_ADMIN -> {
        cards +=
          DailyFocusCard(
            id = "focus-tnt-gov",
            tenantId = context.tenantId,
            title = "Status Operasional & Kebijakan ${context.companyName}",
            subtitle = "Konfigurasi Tenant, Langganan & Peringatan Keamanan",
            detail = "Pantau ringkasan akses pengguna, status langganan aktual, dan $unreadAlertsCount pengingat tata kelola.",
            badgeLabel = "Tata Kelola",
            priority = TaskPriority.IMPORTANT,
            actionLabel = "Buka Administrasi",
            routeTarget = ExperienceRouteTarget.TENANT_SECURITY,
          )
      }

      NexRole.PLATFORM_SUPER_ADMIN -> Unit
    }

    return cards.sortedByDescending { it.priority.weight }
  }

  fun visibleFieldsForSchema(
    schema: DynamicFormSchema,
    values: Map<String, String>,
  ): List<FormFieldDefinition> =
    schema.fields.filter { field ->
      val condKey = field.conditionalOnKey
      val condVal = field.conditionalOnValue
      if (condKey == null || condVal == null) true
      else values[condKey]?.equals(condVal, ignoreCase = true) == true
    }

  fun validateFormValues(
    schema: DynamicFormSchema,
    values: Map<String, String>,
    attachmentName: String?,
  ): Map<String, String> {
    val errors = mutableMapOf<String, String>()
    val visible = visibleFieldsForSchema(schema, values)
    visible.forEach { field ->
      if (!field.required) return@forEach
      if (field.type == FormFieldType.ATTACHMENT) {
        if (attachmentName.isNullOrBlank()) {
          errors[field.key] = "${field.label} wajib dilampirkan."
        }
        return@forEach
      }
      val v = values[field.key]?.trim().orEmpty()
      if (v.isEmpty()) {
        errors[field.key] = "${field.label} wajib diisi."
      } else if (field.type == FormFieldType.NUMBER) {
        val parsed = v.toDoubleOrNull()
        if (parsed == null || parsed <= 0.0) {
          errors[field.key] = "${field.label} harus berupa angka lebih dari 0."
        }
      } else if (field.type == FormFieldType.MULTILINE_TEXT && v.length < 5) {
        errors[field.key] = "${field.label} minimal 5 karakter agar jelas."
      }
    }
    return errors
  }

  fun resolveSafePrefill(
    schema: DynamicFormSchema,
    context: ExperienceContext,
    consentForSensitivePrefill: Boolean,
  ): Map<String, String> {
    val map = mutableMapOf<String, String>()
    schema.fields.forEach { field ->
      if (field.sensitivePrefillConsentRequired && !consentForSensitivePrefill) return@forEach
      when (field.key) {
        "department_label" -> map[field.key] = context.departmentName
        "branch_label" -> map[field.key] = context.branchName
        else -> field.prefillValue?.let { map[field.key] = it }
      }
    }
    return map
  }

  fun isInsideQuietHours(
    pref: SmartNotificationPreference,
    localHour24: Int,
  ): Boolean {
    if (!pref.quietHoursEnabled) return false
    val h = ((localHour24 % 24) + 24) % 24
    val start = pref.quietHoursStartHour
    val end = pref.quietHoursEndHour
    return if (start <= end) {
      h in start until end
    } else {
      // Crosses midnight e.g. 21..07
      h >= start || h < end
    }
  }

  fun processReminder(
    candidate: ProactiveReminderItem,
    existingDedupKeys: Set<String>,
    pref: SmartNotificationPreference,
    localHour24: Int,
  ): ProactiveReminderItem? {
    // Prevent excessive duplicate reminders
    if (candidate.dedupKey in existingDedupKeys) return null

    // Mandatory policy notices CANNOT be silently suppressed by user preference
    if (!candidate.isMandatoryPolicy) {
      val categoryAllowed =
        when (candidate.categoryLabel) {
          "Absensi & Shift" -> pref.attendanceReminders
          "Cuti & Workflow" -> pref.leaveAndWorkflowAlerts
          "Payroll" -> pref.payrollAlerts
          "Dokumen" -> pref.documentExpiryAlerts
          else -> true
        }
      if (!categoryAllowed) return null
    }

    val deliveryState =
      if (!candidate.isMandatoryPolicy && isInsideQuietHours(pref, localHour24)) {
        DeliveryState.DEFERRED_QUIET_HOURS
      } else {
        DeliveryState.DELIVERED
      }

    return candidate.copy(deliveryState = deliveryState)
  }

  fun searchAuthorized(
    query: String,
    categoryFilter: SearchScopeCategory,
    context: ExperienceContext,
    corpus: List<SearchResultItem>,
    page: Int = 0,
    pageSize: Int = 10,
  ): List<SearchResultItem> {
    if (!context.hasPermission(ExperiencePermissions.SEARCH_USE)) return emptyList()
    val cleanQuery = query.trim().lowercase()

    val authorizedCorpus =
      corpus.filter { item ->
        if (item.tenantId != context.tenantId) return@filter false
        if (!context.hasPermission(item.requiredPermission)) return@filter false
        if (item.ownerEmployeeId != null &&
          item.ownerEmployeeId != context.actorEmployeeId &&
          !context.canSearchOrgWide &&
          !(context.canSearchTeam && item.category == SearchScopeCategory.TEAM_INFO)
        ) {
          return@filter false
        }
        categoryFilter == SearchScopeCategory.ALL || item.category == categoryFilter
      }

    if (cleanQuery.isEmpty()) {
      return authorizedCorpus.sortedByDescending { it.relevanceScore }.drop(page * pageSize).take(pageSize)
    }

    val tokens = cleanQuery.split(" ").filter { it.isNotBlank() }
    val scored =
      authorizedCorpus.mapNotNull { item ->
        val haystack = "${item.title} ${item.snippet}".lowercase()
        var score = 0
        var matchedWord = ""
        tokens.forEach { token ->
          when {
            item.title.lowercase().contains(token) -> {
              score += 50
              matchedWord = token
            }
            haystack.contains(token) -> {
              score += 25
              matchedWord = token
            }
            token.length >= 4 && hasTypoMatch(token, haystack) -> {
              score += 15
              matchedWord = token
            }
          }
        }
        if (score == 0) null
        else item.copy(
          relevanceScore = score + item.relevanceScore / 10,
          highlightedMatch = matchedWord.ifBlank { cleanQuery },
        )
      }

    return scored.sortedByDescending { it.relevanceScore }.drop(page * pageSize).take(pageSize)
  }

  private fun hasTypoMatch(token: String, haystack: String): Boolean {
    val words = haystack.split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }
    return words.any { w -> levenshteinDistance(token, w) <= if (token.length >= 6) 2 else 1 }
  }

  fun levenshteinDistance(a: String, b: String): Int {
    if (a == b) return 0
    if (a.isEmpty()) return b.length
    if (b.isEmpty()) return a.length
    val dp = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
      var prev = i - 1
      dp[0] = i
      for (j in 1..b.length) {
        val temp = dp[j]
        dp[j] =
          if (a[i - 1] == b[j - 1]) prev
          else 1 + min(prev, min(dp[j], dp[j - 1]))
        prev = temp
      }
    }
    return dp[b.length]
  }
}
