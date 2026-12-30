package com.example.feature.tenant.support.domain

/**
 * Pure domain rules for Phase 10F Customer Onboarding & Support Ecosystem.
 * Zero Android/IO dependencies for deterministic JVM testing.
 */
object OnboardingSupportRules {
  private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
  private val ISO_DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

  val defaultSlaPolicies: List<SlaPolicyConfig> =
    listOf(
      SlaPolicyConfig(TicketPriority.URGENT, "Senin-Jumat 09:00-17:00 WIB", 60, 240, 45, false),
      SlaPolicyConfig(TicketPriority.HIGH, "Senin-Jumat 09:00-17:00 WIB", 240, 960, 180, false),
      SlaPolicyConfig(TicketPriority.MEDIUM, "Senin-Jumat 09:00-17:00 WIB", 480, 1920, 360, false),
      SlaPolicyConfig(TicketPriority.LOW, "Senin-Jumat 09:00-17:00 WIB", 1440, 4320, 1200, false),
    )

  /** Calculates completion percent using REQUIRED stages so optional configs never block go-live. */
  fun calculateOnboardingProgress(
    completedStages: Set<CustomerOnboardingStage>,
  ): Pair<Int, CustomerOnboardingStage?> {
    val required = CustomerOnboardingStage.entries.filterNot { it.isOptional }
    val doneRequired = required.count { it in completedStages }
    val pct = if (required.isEmpty()) 100 else (doneRequired * 100) / required.size
    val next = required.firstOrNull { it !in completedStages }
    return pct to next
  }

  /** Validates wizard draft before publishing; prevents empty or duplicate org structures. */
  fun validateWizardDraft(draft: SetupWizardDraft): List<String> {
    val errors = mutableListOf<String>()
    if (draft.companyLegalName.trim().length < 3) {
      errors += "Nama legal perusahaan minimal 3 karakter."
    }
    val normBranches = draft.branchCodes.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
    if (normBranches.isEmpty()) {
      errors += "Minimal satu kode cabang harus diisi."
    }
    if (normBranches.size != normBranches.toSet().size) {
      errors += "Terdapat duplikasi kode cabang."
    }
    val normDepts = draft.departmentNames.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    if (normDepts.isEmpty()) {
      errors += "Minimal satu departemen harus tersedia."
    }
    if (normDepts.size != normDepts.toSet().size) {
      errors += "Terdapat duplikasi nama departemen."
    }
    if (draft.workScheduleLabel.isBlank()) {
      errors += "Label jadwal kerja wajib ditentukan."
    }
    return errors
  }

  /** Non-destructive, duplicate-safe selective merge of industry template departments. */
  fun mergeTemplateDepartments(
    existingDepartments: List<String>,
    selectedTemplateDepartments: List<String>,
  ): Pair<List<String>, List<String>> {
    val existingNormalized = existingDepartments.map { it.trim().lowercase() }.toSet()
    val added = mutableListOf<String>()
    val result = existingDepartments.toMutableList()
    selectedTemplateDepartments.forEach { raw ->
      val clean = raw.trim()
      val key = clean.lowercase()
      if (clean.isNotEmpty() && key !in existingNormalized && added.none { it.equals(clean, ignoreCase = true) }) {
        result += clean
        added += clean
      }
    }
    return result to added
  }

  /**
   * RFC-4180 aware CSV line splitter supporting quoted fields with commas and escaped quotes ("").
   */
  fun parseCsvLine(line: String): List<String> {
    val cells = mutableListOf<String>()
    val current = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < line.length) {
      val ch = line[i]
      when {
        ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
          current.append('"')
          i++
        }
        ch == '"' -> inQuotes = !inQuotes
        ch == ',' && !inQuotes -> {
          cells += current.toString().trim()
          current.clear()
        }
        else -> current.append(ch)
      }
      i++
    }
    cells += current.toString().trim()
    return cells
  }

  /**
   * Parses, normalizes, validates, and deduplicates employee CSV content.
   * Never silently drops invalid or duplicate rows.
   */
  fun parseAndValidateEmployeeCsv(
    csvContent: String,
    mapping: ImportColumnMapping,
    existingDedupKeys: Set<String>,
  ): Result<List<ImportRowRecord>> {
    val rawLines =
      csvContent
        .replace("\r\n", "\n")
        .replace("\r", "\n")
        .split("\n")
        .filter { it.isNotBlank() }
    if (rawLines.size < 2) {
      return Result.failure(IllegalArgumentException("CSV minimal memiliki baris header dan satu baris data."))
    }

    val headers = parseCsvLine(rawLines.first()).map { it.trim().lowercase() }
    val codeIdx = headers.indexOf(mapping.employeeCodeColumn.trim().lowercase())
    val nameIdx = headers.indexOf(mapping.fullNameColumn.trim().lowercase())
    val emailIdx = headers.indexOf(mapping.emailColumn.trim().lowercase())
    val deptIdx = headers.indexOf(mapping.departmentColumn.trim().lowercase())
    val joinIdx = headers.indexOf(mapping.joinDateColumn.trim().lowercase())

    if (codeIdx < 0 || nameIdx < 0 || emailIdx < 0) {
      return Result.failure(
        IllegalArgumentException(
          "Header wajib tidak ditemukan (${mapping.employeeCodeColumn}, ${mapping.fullNameColumn}, ${mapping.emailColumn})."
        )
      )
    }

    val seenInBatch = mutableSetOf<String>()
    val existingNorm = existingDedupKeys.map { it.trim().lowercase() }.toSet()
    val results = mutableListOf<ImportRowRecord>()

    rawLines.drop(1).forEachIndexed { idx, line ->
      val cells = parseCsvLine(line)
      val code = cells.getOrNull(codeIdx).orEmpty().trim().uppercase()
      val fullName = cells.getOrNull(nameIdx).orEmpty().trim().replace(Regex("\\s+"), " ")
      val email = cells.getOrNull(emailIdx).orEmpty().trim().lowercase()
      val dept = if (deptIdx >= 0) cells.getOrNull(deptIdx).orEmpty().trim() else ""
      val joinDate = if (joinIdx >= 0) cells.getOrNull(joinIdx).orEmpty().trim() else ""

      val errors = mutableListOf<String>()
      if (code.length < 2) errors += "Kode karyawan wajib diisi."
      if (fullName.length < 2) errors += "Nama lengkap wajib diisi."
      if (!EMAIL_REGEX.matches(email)) errors += "Format email tidak valid."
      if (joinDate.isNotEmpty() && !ISO_DATE_REGEX.matches(joinDate)) {
        errors += "Format tanggal masuk harus YYYY-MM-DD."
      }

      val dedupKey = "${code.lowercase()}|$email"
      val status =
        when {
          errors.isNotEmpty() -> ImportRowStatus.INVALID
          dedupKey in existingNorm ||
            code.lowercase() in existingNorm ||
            email in existingNorm ||
            dedupKey in seenInBatch -> ImportRowStatus.DUPLICATE
          else -> ImportRowStatus.VALID
        }
      if (status == ImportRowStatus.VALID) {
        seenInBatch += dedupKey
      }

      results +=
        ImportRowRecord(
          rowNumber = idx + 1,
          employeeCode = code,
          fullName = fullName,
          email = email,
          department = dept,
          joinDate = joinDate,
          dedupKey = dedupKey,
          status = status,
          errors = if (status == ImportRowStatus.DUPLICATE) listOf("Data duplikat dengan karyawan aktif atau baris lain.") else errors,
        )
    }
    return Result.success(results)
  }

  /** Strict ticket state-machine rules separating Customer vs NexHR Support actions. */
  fun isTicketTransitionAllowed(
    from: SupportTicketStatus,
    to: SupportTicketStatus,
    isInternalSupportActor: Boolean,
  ): Boolean {
    if (from == to) return false
    return if (isInternalSupportActor) {
      when (from) {
        SupportTicketStatus.OPEN -> to in setOf(SupportTicketStatus.TRIAGED, SupportTicketStatus.IN_PROGRESS, SupportTicketStatus.WAITING_FOR_CUSTOMER, SupportTicketStatus.CLOSED)
        SupportTicketStatus.TRIAGED -> to in setOf(SupportTicketStatus.IN_PROGRESS, SupportTicketStatus.WAITING_FOR_CUSTOMER, SupportTicketStatus.RESOLVED, SupportTicketStatus.CLOSED)
        SupportTicketStatus.IN_PROGRESS -> to in setOf(SupportTicketStatus.WAITING_FOR_CUSTOMER, SupportTicketStatus.WAITING_FOR_NEXHR, SupportTicketStatus.RESOLVED, SupportTicketStatus.CLOSED)
        SupportTicketStatus.WAITING_FOR_CUSTOMER -> to in setOf(SupportTicketStatus.WAITING_FOR_NEXHR, SupportTicketStatus.IN_PROGRESS, SupportTicketStatus.RESOLVED, SupportTicketStatus.CLOSED)
        SupportTicketStatus.WAITING_FOR_NEXHR -> to in setOf(SupportTicketStatus.IN_PROGRESS, SupportTicketStatus.WAITING_FOR_CUSTOMER, SupportTicketStatus.RESOLVED, SupportTicketStatus.CLOSED)
        SupportTicketStatus.RESOLVED -> to in setOf(SupportTicketStatus.CLOSED, SupportTicketStatus.OPEN)
        SupportTicketStatus.CLOSED -> to == SupportTicketStatus.OPEN
      }
    } else {
      when (from) {
        SupportTicketStatus.WAITING_FOR_CUSTOMER -> to in setOf(SupportTicketStatus.WAITING_FOR_NEXHR, SupportTicketStatus.CLOSED)
        SupportTicketStatus.RESOLVED -> to in setOf(SupportTicketStatus.CLOSED, SupportTicketStatus.OPEN)
        SupportTicketStatus.OPEN,
        SupportTicketStatus.WAITING_FOR_NEXHR -> to == SupportTicketStatus.CLOSED
        else -> false
      }
    }
  }

  /** Strips INTERNAL_NOTE messages so tenant users NEVER see private support notes. */
  fun filterMessagesForCustomer(messages: List<SupportTicketMessage>): List<SupportTicketMessage> =
    messages.filter { it.visibility == MessageVisibility.CUSTOMER_VISIBLE }

  /** Evaluates configured SLA deadlines against timestamps (never fabricates live telemetry). */
  fun evaluateSla(
    ticket: SupportTicket,
    policy: SlaPolicyConfig,
    nowEpochSec: Long,
  ): SlaAssessment {
    val responseTarget = ticket.createdAtEpochSec + policy.firstResponseTargetMinutes * 60L
    val resolutionTarget = ticket.createdAtEpochSec + policy.resolutionTargetMinutes * 60L
    val escalationTarget = ticket.createdAtEpochSec + policy.escalationAfterMinutes * 60L
    val isClosedOrResolved = ticket.status in setOf(SupportTicketStatus.RESOLVED, SupportTicketStatus.CLOSED)
    val responseOverdue =
      if (ticket.firstRespondedEpochSec != null) ticket.firstRespondedEpochSec > responseTarget
      else !isClosedOrResolved && nowEpochSec > responseTarget
    val resolutionOverdue =
      if (ticket.resolvedEpochSec != null) ticket.resolvedEpochSec > resolutionTarget
      else !isClosedOrResolved && nowEpochSec > resolutionTarget
    val needsEscalation = !isClosedOrResolved && nowEpochSec > escalationTarget
    return SlaAssessment(
      responseTargetEpochSec = responseTarget,
      resolutionTargetEpochSec = resolutionTarget,
      isResponseOverdue = responseOverdue,
      isResolutionOverdue = resolutionOverdue,
      needsEscalation = needsEscalation,
    )
  }

  fun validateFeedback(rating: Int?, text: String): Result<Unit> {
    if (rating != null && rating !in 1..5) {
      return Result.failure(IllegalArgumentException("Rating harus di antara 1 sampai 5."))
    }
    if (rating == null && text.trim().length < 5) {
      return Result.failure(IllegalArgumentException("Isi rating atau tulis masukan minimal 5 karakter."))
    }
    return Result.success(Unit)
  }

  fun formatSlaTargetSummary(policy: SlaPolicyConfig): String =
    "Target konfigurasi: respon ${policy.firstResponseTargetMinutes / 60} jam, resolusi ${policy.resolutionTargetMinutes / 60} jam (${policy.businessHoursLabel})"
}
