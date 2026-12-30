package com.example.feature.leave.data.repository

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.AttendanceTimeCalculator
import com.example.feature.attendance.domain.SyncStatus
import com.example.feature.leave.data.local.LeaveLocalCache
import com.example.feature.leave.domain.model.EmployeeLeaveProfileContext
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeaveAccrualRule
import com.example.feature.leave.domain.model.LeaveApproval
import com.example.feature.leave.domain.model.LeaveApprovalStep
import com.example.feature.leave.domain.model.LeaveAuditEntry
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveCalendarEntryKind
import com.example.feature.leave.domain.model.LeaveCarryOverRule
import com.example.feature.leave.domain.model.LeavePolicy
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionSource
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.LeaveUnit
import com.example.feature.leave.domain.model.TeamAbsenceSummary
import com.example.feature.leave.domain.repository.LeaveRepository
import com.example.feature.leave.domain.validation.LeaveDomainEngine
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thread-safe development repository for PHASE UI-01E Preview & testing.
 * Uses a real immutable [LeaveTransaction] ledger guarded by a [Mutex] to model concurrent
 * reservation / release safety cleanly.
 *
 * IMPORTANT: All records are clearly marked `isPreviewData = true` and are NOT production Supabase data.
 */
class PreviewLeaveRepository(
  private val localCache: LeaveLocalCache = LeaveLocalCache(),
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
) : LeaveRepository {

  private val mutex = Mutex()

  private val leaveTypes: List<LeaveType> = buildSeedLeaveTypes()

  private val transactions: MutableList<LeaveTransaction> = buildSeedTransactions().toMutableList()

  private val requests: MutableList<LeaveRequest> = buildSeedRequests().toMutableList()

  private val nationalHolidays: Map<AttendanceDate, String> =
    mapOf(
      AttendanceDate(2026, 12, 25) to "Hari Natal",
      AttendanceDate(2027, 1, 1) to "Tahun Baru 2027",
      AttendanceDate(2026, 11, 10) to "Hari Pahlawan",
      AttendanceDate(2027, 1, 16) to "Isra Mi'raj (Ilustrasi)",
    )

  private val companyHolidays: Map<AttendanceDate, String> =
    mapOf(
      AttendanceDate(2026, 12, 28) to "Cuti Bersama Internal (Ilustrasi)",
    )

  override suspend fun getEmployeeContext(): Result<EmployeeLeaveProfileContext> =
    Result.success(
      EmployeeLeaveProfileContext(
        tenantId = tenantId,
        employeeId = employeeId,
        isEmployeeActive = true,
        tenureMonths = 45,
        canSubmitLeave = true,
        defaultApproverName = "Siti Rahmawati",
        defaultApproverRole = "Head of Product Design",
        defaultDelegateName = "Nadya Putri",
      )
    )

  override suspend fun getLeaveTypes(): Result<List<LeaveType>> =
    Result.success(leaveTypes.filter { it.isActive }.sortedBy { it.sortOrder })

  override suspend fun getTransactions(): Result<List<LeaveTransaction>> =
    mutex.withLock {
      Result.success(transactions.sortedByDescending { it.effectiveDate })
    }

  override suspend fun getBalances(asOfDate: AttendanceDate): Result<List<LeaveBalance>> =
    mutex.withLock {
      val computed =
        leaveTypes.map { type ->
          LeaveDomainEngine.calculateBalanceFromLedger(
            leaveType = type,
            tenantId = tenantId,
            employeeId = employeeId,
            transactions = transactions,
          )
        }
      localCache.saveBalances("${tenantId}_$employeeId", computed)
      Result.success(computed)
    }

  override suspend fun getAllRequests(): Result<List<LeaveRequest>> =
    mutex.withLock {
      val sorted = requests.sortedByDescending { it.startDate }
      localCache.saveRequests("${tenantId}_$employeeId", sorted)
      Result.success(sorted)
    }

  override suspend fun getRequests(
    leaveTypeId: String?,
    status: LeaveStatus?,
    startFrom: AttendanceDate?,
    endTo: AttendanceDate?,
    query: String,
    page: Int,
    pageSize: Int,
  ): Result<List<LeaveRequest>> =
    mutex.withLock {
      val trimmed = query.trim().lowercase()
      val filtered =
        requests
          .filter { req ->
            (leaveTypeId == null || req.leaveTypeId == leaveTypeId) &&
              (status == null || req.status == status) &&
              (startFrom == null || req.endDate >= startFrom) &&
              (endTo == null || req.startDate <= endTo) &&
              (trimmed.isBlank() ||
                req.leaveTypeName.lowercase().contains(trimmed) ||
                req.requestNumber.lowercase().contains(trimmed) ||
                req.reason.lowercase().contains(trimmed))
          }
          .sortedByDescending { it.startDate }
      val fromIdx = (page * pageSize).coerceAtMost(filtered.size)
      val toIdx = (fromIdx + pageSize).coerceAtMost(filtered.size)
      Result.success(filtered.subList(fromIdx, toIdx))
    }

  override suspend fun getHolidayDates(year: Int, month: Int): Result<Map<AttendanceDate, String>> {
    val combined = buildMap {
      nationalHolidays.filterKeys { it.year == year && it.month == month }.forEach { put(it.key, it.value) }
      companyHolidays.filterKeys { it.year == year && it.month == month }.forEach { put(it.key, it.value) }
    }
    return Result.success(combined)
  }

  override suspend fun getCalendarEntries(year: Int, month: Int): Result<List<LeaveCalendarEntry>> =
    mutex.withLock {
      val entries = mutableListOf<LeaveCalendarEntry>()
      val maxDay = AttendanceTimeCalculator.daysInMonth(year, month)
      for (day in 1..maxDay) {
        val date = AttendanceDate(year, month, day)
        nationalHolidays[date]?.let { name ->
          entries.add(LeaveCalendarEntry("hol-nat-${date.toIsoString()}", date, LeaveCalendarEntryKind.NATIONAL_HOLIDAY, name))
        }
        companyHolidays[date]?.let { name ->
          entries.add(LeaveCalendarEntry("hol-co-${date.toIsoString()}", date, LeaveCalendarEntryKind.COMPANY_HOLIDAY, name))
        }
        val dow = AttendanceTimeCalculator.dayOfWeekIso(date)
        if (dow == 6 || dow == 7) {
          entries.add(LeaveCalendarEntry("wknd-${date.toIsoString()}", date, LeaveCalendarEntryKind.WEEKEND, "Libur Akhir Pekan"))
        } else if (!nationalHolidays.containsKey(date) && !companyHolidays.containsKey(date)) {
          entries.add(LeaveCalendarEntry("shift-${date.toIsoString()}", date, LeaveCalendarEntryKind.WORK_SHIFT, "Shift Reguler 09:00–17:30 WIB"))
        }
      }

      requests.filter { it.status == LeaveStatus.APPROVED || it.status == LeaveStatus.PENDING || it.status == LeaveStatus.AWAITING_DOCUMENT }.forEach { req ->
        var cursor = req.startDate
        var guard = 0
        while (cursor <= req.endDate && guard < 90) {
          if (cursor.year == year && cursor.month == month) {
            val kind =
              if (req.status == LeaveStatus.APPROVED) LeaveCalendarEntryKind.APPROVED_LEAVE
              else LeaveCalendarEntryKind.PENDING_LEAVE
            entries.add(
              LeaveCalendarEntry(
                id = "cal-${req.id}-${cursor.toIsoString()}",
                date = cursor,
                kind = kind,
                title = req.leaveTypeName,
                subtitle = "${req.status.label} • ${req.durationLabel}",
                referenceRequestId = req.id,
                isPersonalOnly = true,
              )
            )
          }
          cursor = AttendanceTimeCalculator.addDays(cursor, 1)
          guard++
        }
      }

      localCache.saveCalendarEntries("${year}_$month", entries)
      Result.success(entries)
    }

  override suspend fun getTeamAbsenceSummary(year: Int, month: Int): Result<List<TeamAbsenceSummary>> {
    // Only anonymous summary count — NEVER exposes other employees' names or leave reasons.
    return if (year == 2026 && month == 12) {
      Result.success(
        listOf(
          TeamAbsenceSummary(AttendanceDate(2026, 12, 29), 2, "2 anggota tim tidak hadir (ringkasan anonim)")
        )
      )
    } else Result.success(emptyList())
  }

  override suspend fun submitRequest(
    request: LeaveRequest,
    saveAsDraft: Boolean,
  ): Result<LeaveRequest> =
    mutex.withLock {
      // Idempotency guard against duplicate taps / concurrent retries.
      val existing = requests.firstOrNull { it.idempotencyKey == request.idempotencyKey }
      if (existing != null) {
        return Result.success(existing)
      }

      val leaveType = leaveTypes.firstOrNull { it.id == request.leaveTypeId }
        ?: return Result.failure(IllegalArgumentException("Jenis cuti tidak ditemukan."))

      val nextStatus =
        when {
          saveAsDraft -> LeaveStatus.DRAFT
          leaveType.requiresAttachment && request.attachments.isEmpty() -> LeaveStatus.AWAITING_DOCUMENT
          else -> LeaveStatus.PENDING
        }

      val requestId = request.id.ifBlank { "lr-preview-${UUID.randomUUID().toString().take(8)}" }
      val requestNumber =
        request.requestNumber.ifBlank { "LV-2026-${(100 + requests.size + 1)}" }

      // Re-validate balance atomically inside mutex before creating reservation.
      if (!saveAsDraft && leaveType.usesBalance && leaveType.policy?.reserveOnSubmit == true &&
        leaveType.policy.allowNegativeBalance.not()
      ) {
        val currentBalance =
          LeaveDomainEngine.calculateBalanceFromLedger(leaveType, tenantId, employeeId, transactions)
        if (request.durationUnits > currentBalance.availableBalance + 0.001) {
          return Result.failure(
            IllegalStateException(
              "Saldo ${leaveType.name} tidak mencukupi (tersedia ${currentBalance.displayAvailable} ${leaveType.unit.shortLabel})."
            )
          )
        }
      }

      val saved =
        request.copy(
          id = requestId,
          requestNumber = requestNumber,
          status = nextStatus,
          syncStatus = if (saveAsDraft) SyncStatus.SYNCED else SyncStatus.PENDING,
          isPreviewData = true,
          approval =
            LeaveApproval(
              instanceId = "apv-$requestId",
              workflowName = "Alur Persetujuan Cuti Karyawan",
              currentStepOrder = 1,
              overallStatus = nextStatus,
              steps =
                listOf(
                  LeaveApprovalStep(
                    stepOrder = 1,
                    approverName = request.approverName,
                    approverRole = "Head of Product Design",
                    departmentScope = "Produk & Desain",
                    status = nextStatus,
                    deadlineLabel = "Maks. 2 hari kerja",
                  )
                ),
            ),
          auditTrail =
            listOf(
              LeaveAuditEntry(
                fieldName = "status",
                oldValue = "-",
                newValue = "${nextStatus.label} (${if (saveAsDraft) "draft lokal" else "pratinjau • menunggu server"})",
                changedBy = "Budi Santoso",
                changedAtLabel = request.submittedAtLabel,
              )
            ),
        )

      requests.add(0, saved)

      // Reserve balance via immutable ledger transaction instead of mutating permanent balance.
      if (!saveAsDraft && leaveType.usesBalance && leaveType.policy?.reserveOnSubmit == true) {
        transactions.add(
          LeaveTransaction(
            id = "tx-res-${UUID.randomUUID().toString().take(8)}",
            tenantId = tenantId,
            employeeId = employeeId,
            leaveTypeId = leaveType.id,
            transactionType = LeaveTransactionType.RESERVATION,
            quantity = request.durationUnits,
            effectiveDate = request.startDate,
            referenceId = saved.id,
            createdBy = employeeId,
            createdAtLabel = "Baru saja",
            reason = "Reservasi pengajuan ${saved.requestNumber}",
            source = LeaveTransactionSource.EMPLOYEE_REQUEST,
          )
        )
      }

      Result.success(saved)
    }

  override suspend fun cancelRequest(requestId: String, reason: String): Result<LeaveRequest> =
    mutex.withLock {
      val idx = requests.indexOfFirst { it.id == requestId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Pengajuan tidak ditemukan."))
      val existing = requests[idx]
      if (!LeaveDomainEngine.canTransitionStatus(existing.status, LeaveStatus.CANCELLED, isSelfApprover = false)) {
        return Result.failure(
          IllegalStateException(
            "Pengajuan dengan status ${existing.status.label} tidak dapat dibatalkan langsung."
          )
        )
      }

      val cancelled =
        existing.copy(
          status = LeaveStatus.CANCELLED,
          decisionNote = reason.ifBlank { "Dibatalkan oleh karyawan." },
          syncStatus = SyncStatus.PENDING,
          auditTrail =
            existing.auditTrail +
              LeaveAuditEntry(
                fieldName = "status",
                oldValue = existing.status.label,
                newValue = LeaveStatus.CANCELLED.label,
                changedBy = "Budi Santoso",
                changedAtLabel = "Baru saja",
              ),
        )
      requests[idx] = cancelled

      // Release matching pending reservation if one exists.
      val hadReservation =
        transactions.any {
          it.referenceId == existing.id && it.transactionType == LeaveTransactionType.RESERVATION
        }
      val alreadyReleased =
        transactions.any {
          it.referenceId == existing.id && it.transactionType == LeaveTransactionType.RESERVATION_RELEASE
        }
      if (hadReservation && !alreadyReleased) {
        transactions.add(
          LeaveTransaction(
            id = "tx-rel-${UUID.randomUUID().toString().take(8)}",
            tenantId = tenantId,
            employeeId = employeeId,
            leaveTypeId = existing.leaveTypeId,
            transactionType = LeaveTransactionType.RESERVATION_RELEASE,
            quantity = existing.durationUnits,
            effectiveDate = existing.startDate,
            referenceId = existing.id,
            createdBy = employeeId,
            createdAtLabel = "Baru saja",
            reason = "Pelepasan reservasi pembatalan ${existing.requestNumber}",
            source = LeaveTransactionSource.EMPLOYEE_REQUEST,
          )
        )
      }

      Result.success(cancelled)
    }

  private fun buildSeedLeaveTypes(): List<LeaveType> {
    val annualPolicy =
      LeavePolicy(
        id = "pol-annual-v1",
        tenantId = tenantId,
        leaveTypeId = "lt-annual",
        version = 1,
        sourceTier = LeavePolicySourceTier.STATUTORY_MINIMUM,
        sourceReference = "Baseline UU 13/2003 jo. UU 6/2023 (verifikasi hukum & PP wajib)",
        effectiveFrom = AttendanceDate(2026, 1, 1),
        minTenureMonths = 12,
        maxConsecutiveDays = 10,
        minNoticeDays = 3,
        reserveOnSubmit = true,
        allowTeamAbsenceSummary = true,
        accrualRule = LeaveAccrualRule("acc-annual", "Tahunan", 12.0, 18.0, prorateOnJoin = true),
        carryOverRule = LeaveCarryOverRule("co-annual", true, 5.0, expiryMonthsAfterPeriod = 3),
      )
    val sickPolicy =
      LeavePolicy(
        id = "pol-sick-v1",
        tenantId = tenantId,
        leaveTypeId = "lt-sick",
        version = 1,
        sourceTier = LeavePolicySourceTier.COMPANY_POLICY,
        sourceReference = "Buku Pedoman Karyawan 2026 (surat dokter > 1 hari kerja)",
        effectiveFrom = AttendanceDate(2026, 1, 1),
        reserveOnSubmit = true,
      )
    val specialPolicy =
      LeavePolicy(
        id = "pol-special-v1",
        tenantId = tenantId,
        leaveTypeId = "lt-special",
        version = 1,
        sourceTier = LeavePolicySourceTier.STATUTORY_MINIMUM,
        sourceReference = "Baseline izin alasan penting (verifikasi kebijakan perusahaan)",
        effectiveFrom = AttendanceDate(2026, 1, 1),
        reserveOnSubmit = true,
      )
    val personalPolicy =
      LeavePolicy(
        id = "pol-personal-v1",
        tenantId = tenantId,
        leaveTypeId = "lt-personal",
        version = 1,
        sourceTier = LeavePolicySourceTier.COMPANY_POLICY,
        sourceReference = "Kebijakan Internal Tenant — Izin Pribadi",
        effectiveFrom = AttendanceDate(2026, 1, 1),
        reserveOnSubmit = true,
      )
    val unpaidPolicy =
      LeavePolicy(
        id = "pol-unpaid-v1",
        tenantId = tenantId,
        leaveTypeId = "lt-unpaid",
        version = 1,
        sourceTier = LeavePolicySourceTier.TENANT_OVERRIDE,
        sourceReference = "Kebijakan Cuti di Luar Tanggungan (Unpaid Leave)",
        effectiveFrom = AttendanceDate(2026, 1, 1),
        reserveOnSubmit = false,
      )

    return listOf(
      LeaveType("lt-annual", tenantId, "ANNUAL", "Cuti Tahunan", "Kuota tahunan reguler", LeaveUnit.DAY, "emerald", allowHalfDay = true, showInSummaryGrid = true, sortOrder = 1, policy = annualPolicy),
      LeaveType("lt-sick", tenantId, "SICK", "Cuti Sakit", "Surat dokter wajib jika > 1 hari", LeaveUnit.DAY, "blue", attachmentRequiredAfterDays = 1, showInSummaryGrid = true, sortOrder = 2, policy = sickPolicy),
      LeaveType("lt-special", tenantId, "SPECIAL", "Cuti Khusus", "Menikah, melahirkan, kedukaan, dll.", LeaveUnit.DAY, "purple", requiresAttachment = true, showInSummaryGrid = true, sortOrder = 3, policy = specialPolicy),
      LeaveType("lt-personal", tenantId, "PERSONAL", "Izin Pribadi", "Keperluan pribadi mendesak", LeaveUnit.DAY, "amber", allowHalfDay = true, showInSummaryGrid = true, sortOrder = 4, policy = personalPolicy),
      LeaveType("lt-unpaid", tenantId, "UNPAID", "Cuti Tidak Dibayar", "Unpaid leave sesuai persetujuan HR", LeaveUnit.DAY, "neutral", usesBalance = false, showInSummaryGrid = false, sortOrder = 5, policy = unpaidPolicy),
      LeaveType("lt-hourly", tenantId, "HOURLY_PERMIT", "Izin Berbasis Jam", "Izin keluar kantor sementara (maks 4 jam)", LeaveUnit.HOUR, "blue", usesBalance = false, allowHourly = true, showInSummaryGrid = false, sortOrder = 6, policy = personalPolicy),
    )
  }

  /**
   * Ledger seed producing the exact illustrative balances from Screenshot 4:
   * - Cuti Tahunan: 7 / 12 hr (12 opening - 2 approved used - 3 pending reserved = 7 available)
   * - Cuti Sakit: 11 / 12 hr (12 opening - 1 approved used = 11 available)
   * - Cuti Khusus: 3 / 3 hr
   * - Izin Pribadi: 2 / 3 hr (3 opening - 1 approved used = 2 available)
   */
  private fun buildSeedTransactions(): List<LeaveTransaction> =
    listOf(
      LeaveTransaction("tx-1", tenantId, employeeId, "lt-annual", LeaveTransactionType.OPENING_BALANCE, 12.0, AttendanceDate(2026, 1, 1), null, "system", "01 Jan 2026", "Saldo awal periode 2026", LeaveTransactionSource.SYSTEM_POLICY),
      LeaveTransaction("tx-2", tenantId, employeeId, "lt-annual", LeaveTransactionType.USAGE, 2.0, AttendanceDate(2026, 8, 18), "lr-0", "system", "18 Agu 2026", "Pemakaian cuti tahunan disetujui", LeaveTransactionSource.APPROVAL_ENGINE),
      LeaveTransaction("tx-3", tenantId, employeeId, "lt-annual", LeaveTransactionType.RESERVATION, 3.0, AttendanceDate(2026, 12, 29), "lr-1", employeeId, "26 Des 2026", "Reservasi pengajuan LV-2026-014", LeaveTransactionSource.EMPLOYEE_REQUEST),
      LeaveTransaction("tx-4", tenantId, employeeId, "lt-sick", LeaveTransactionType.OPENING_BALANCE, 12.0, AttendanceDate(2026, 1, 1), null, "system", "01 Jan 2026", "Kuota cuti sakit 2026", LeaveTransactionSource.SYSTEM_POLICY),
      LeaveTransaction("tx-5", tenantId, employeeId, "lt-sick", LeaveTransactionType.USAGE, 1.0, AttendanceDate(2026, 11, 10), "lr-2", "system", "10 Nov 2026", "Cuti sakit disetujui", LeaveTransactionSource.APPROVAL_ENGINE),
      LeaveTransaction("tx-6", tenantId, employeeId, "lt-special", LeaveTransactionType.OPENING_BALANCE, 3.0, AttendanceDate(2026, 1, 1), null, "system", "01 Jan 2026", "Kuota cuti khusus 2026", LeaveTransactionSource.SYSTEM_POLICY),
      LeaveTransaction("tx-7", tenantId, employeeId, "lt-personal", LeaveTransactionType.OPENING_BALANCE, 3.0, AttendanceDate(2026, 1, 1), null, "system", "01 Jan 2026", "Kuota izin pribadi 2026", LeaveTransactionSource.SYSTEM_POLICY),
      LeaveTransaction("tx-8", tenantId, employeeId, "lt-personal", LeaveTransactionType.USAGE, 1.0, AttendanceDate(2026, 10, 4), "lr-3", "system", "04 Okt 2026", "Izin pribadi disetujui", LeaveTransactionSource.APPROVAL_ENGINE),
    )

  private fun buildSeedRequests(): List<LeaveRequest> =
    listOf(
      LeaveRequest(
        id = "lr-1",
        requestNumber = "LV-2026-014",
        tenantId = tenantId,
        employeeId = employeeId,
        leaveTypeId = "lt-annual",
        leaveTypeName = "Cuti Tahunan",
        unit = LeaveUnit.DAY,
        startDate = AttendanceDate(2026, 12, 29),
        endDate = AttendanceDate(2026, 12, 31),
        halfDayPeriod = HalfDayPeriod.FULL_DAY,
        durationUnits = 3.0,
        workingDaysCount = 3,
        reason = "Liburan akhir tahun bersama keluarga.",
        delegateName = "Nadya Putri",
        status = LeaveStatus.PENDING,
        submittedAtLabel = "26 Des 2026 • 14:20",
        approverName = "Siti Rahmawati",
        approval =
          LeaveApproval(
            instanceId = "apv-lr-1",
            workflowName = "Cuti Tahunan Standard",
            currentStepOrder = 1,
            overallStatus = LeaveStatus.PENDING,
            steps =
              listOf(
                LeaveApprovalStep(
                  stepOrder = 1,
                  approverName = "Siti Rahmawati",
                  approverRole = "Head of Product Design",
                  departmentScope = "Produk & Desain",
                  status = LeaveStatus.PENDING,
                  deadlineLabel = "28 Des 2026",
                ),
                LeaveApprovalStep(
                  stepOrder = 2,
                  approverName = "Dina Aulia",
                  approverRole = "HR Manager",
                  departmentScope = "People & Culture",
                  status = LeaveStatus.PENDING,
                ),
              ),
          ),
        auditTrail =
          listOf(
            LeaveAuditEntry("status", "Draft", "Menunggu", "Budi Santoso", "26 Des 2026 • 14:20"),
            LeaveAuditEntry("ledger_reservation", "0", "3 hr", "Sistem", "26 Des 2026 • 14:20"),
          ),
        idempotencyKey = "idem-lr-1",
        syncStatus = SyncStatus.PENDING,
        isPreviewData = true,
      ),
      LeaveRequest(
        id = "lr-2",
        requestNumber = "LV-2026-011",
        tenantId = tenantId,
        employeeId = employeeId,
        leaveTypeId = "lt-sick",
        leaveTypeName = "Cuti Sakit",
        unit = LeaveUnit.DAY,
        startDate = AttendanceDate(2026, 11, 10),
        endDate = AttendanceDate(2026, 11, 10),
        durationUnits = 1.0,
        workingDaysCount = 1,
        reason = "Istirahat demam dan pemeriksaan klinik.",
        delegateName = "Fajar Nugroho",
        status = LeaveStatus.APPROVED,
        submittedAtLabel = "10 Nov 2026 • 07:45",
        approverName = "Siti Rahmawati",
        decisionNote = "Semoga lekas sembuh.",
        approval =
          LeaveApproval(
            instanceId = "apv-lr-2",
            workflowName = "Cuti Sakit",
            currentStepOrder = 1,
            overallStatus = LeaveStatus.APPROVED,
            steps =
              listOf(
                LeaveApprovalStep(
                  stepOrder = 1,
                  approverName = "Siti Rahmawati",
                  approverRole = "Head of Product Design",
                  departmentScope = "Produk & Desain",
                  status = LeaveStatus.APPROVED,
                  decidedAtLabel = "10 Nov 2026 • 08:30",
                  note = "Disetujui.",
                )
              ),
          ),
        idempotencyKey = "idem-lr-2",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      LeaveRequest(
        id = "lr-3",
        requestNumber = "LV-2026-009",
        tenantId = tenantId,
        employeeId = employeeId,
        leaveTypeId = "lt-personal",
        leaveTypeName = "Izin Pribadi",
        unit = LeaveUnit.DAY,
        startDate = AttendanceDate(2026, 10, 4),
        endDate = AttendanceDate(2026, 10, 4),
        durationUnits = 1.0,
        workingDaysCount = 1,
        reason = "Pengurusan administrasi kependudukan.",
        delegateName = "Nadya Putri",
        status = LeaveStatus.APPROVED,
        submittedAtLabel = "02 Okt 2026 • 09:10",
        approverName = "Siti Rahmawati",
        idempotencyKey = "idem-lr-3",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
      LeaveRequest(
        id = "lr-4",
        requestNumber = "LV-2026-006",
        tenantId = tenantId,
        employeeId = employeeId,
        leaveTypeId = "lt-special",
        leaveTypeName = "Cuti Khusus",
        unit = LeaveUnit.DAY,
        startDate = AttendanceDate(2026, 9, 14),
        endDate = AttendanceDate(2026, 9, 15),
        durationUnits = 2.0,
        workingDaysCount = 2,
        reason = "Acara keluarga inti.",
        delegateName = "Fajar Nugroho",
        status = LeaveStatus.REJECTED,
        submittedAtLabel = "10 Sep 2026 • 11:05",
        approverName = "Siti Rahmawati",
        decisionNote = "Mohon unggah dokumen pendukung sesuai kebijakan cuti khusus.",
        idempotencyKey = "idem-lr-4",
        syncStatus = SyncStatus.SYNCED,
        isPreviewData = true,
      ),
    )
}
