package com.example.feature.leave.data.mapper

import com.example.feature.attendance.domain.AttendanceClockTime
import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.attendance.domain.SyncStatus
import com.example.feature.leave.data.dto.LeaveCalendarEntryDto
import com.example.feature.leave.data.dto.LeavePolicyDto
import com.example.feature.leave.data.dto.LeaveRequestAttachmentDto
import com.example.feature.leave.data.dto.LeaveRequestDto
import com.example.feature.leave.data.dto.LeaveTransactionDto
import com.example.feature.leave.data.dto.LeaveTypeDto
import com.example.feature.leave.domain.model.HalfDayPeriod
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveCalendarEntryKind
import com.example.feature.leave.domain.model.LeavePolicy
import com.example.feature.leave.domain.model.LeavePolicySourceTier
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveRequestAttachment
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveTransactionSource
import com.example.feature.leave.domain.model.LeaveTransactionType
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.LeaveUnit

fun LeavePolicyDto.toDomain(): LeavePolicy? {
  val from = AttendanceDate.parseIso(effective_from) ?: return null
  val to = effective_to?.let { AttendanceDate.parseIso(it) }
  val tier =
    when (source_tier.uppercase()) {
      "STATUTORY_MINIMUM" -> LeavePolicySourceTier.STATUTORY_MINIMUM
      "EMPLOYMENT_CONTRACT" -> LeavePolicySourceTier.EMPLOYMENT_CONTRACT
      "TENANT_OVERRIDE" -> LeavePolicySourceTier.TENANT_OVERRIDE
      else -> LeavePolicySourceTier.COMPANY_POLICY
    }
  return LeavePolicy(
    id = id,
    tenantId = tenant_id,
    leaveTypeId = leave_type_id,
    version = version,
    sourceTier = tier,
    sourceReference = source_reference,
    effectiveFrom = from,
    effectiveTo = to,
    minTenureMonths = min_tenure_months,
    maxConsecutiveDays = max_consecutive_days,
    minNoticeDays = min_notice_days,
    allowNegativeBalance = allow_negative_balance,
    reserveOnSubmit = reserve_on_submit,
    allowTeamAbsenceSummary = allow_team_absence_summary,
    maxAttachmentBytes = max_attachment_bytes,
    allowedAttachmentExtensions = allowed_attachment_extensions,
  )
}

fun LeaveTypeDto.toDomain(policy: LeavePolicy? = null): LeaveType =
  LeaveType(
    id = id,
    tenantId = tenant_id,
    code = code,
    name = name,
    description = description,
    unit = if (unit.equals("HOUR", ignoreCase = true)) LeaveUnit.HOUR else LeaveUnit.DAY,
    accentColorKey = accent_color_key,
    isActive = is_active,
    usesBalance = uses_balance,
    allowHalfDay = allow_half_day,
    allowHourly = allow_hourly,
    requiresAttachment = requires_attachment,
    attachmentRequiredAfterDays = attachment_required_after_days,
    showInSummaryGrid = show_in_summary_grid,
    sortOrder = sort_order,
    policy = policy,
  )

fun LeaveTransactionDto.toDomain(): LeaveTransaction? {
  val date = AttendanceDate.parseIso(effective_date) ?: return null
  val type =
    runCatching { LeaveTransactionType.valueOf(transaction_type.uppercase()) }
      .getOrDefault(LeaveTransactionType.ADJUSTMENT)
  val src =
    runCatching { LeaveTransactionSource.valueOf(source.uppercase()) }
      .getOrDefault(LeaveTransactionSource.SYSTEM_POLICY)
  return LeaveTransaction(
    id = id,
    tenantId = tenant_id,
    employeeId = employee_id,
    leaveTypeId = leave_type_id,
    transactionType = type,
    quantity = quantity,
    effectiveDate = date,
    referenceId = reference_id,
    createdBy = created_by,
    createdAtLabel = created_at,
    reason = reason,
    source = src,
    isExpired = is_expired,
  )
}

fun LeaveRequestAttachmentDto.toDomain(): LeaveRequestAttachment =
  LeaveRequestAttachment(
    id = id,
    fileName = file_name,
    extension = extension,
    sizeBytes = size_bytes,
    remoteStoragePath = storage_path,
    isUploaded = true,
  )

fun LeaveRequestDto.toDomain(attachments: List<LeaveRequestAttachmentDto> = emptyList()): LeaveRequest? {
  val start = AttendanceDate.parseIso(start_date) ?: return null
  val end = AttendanceDate.parseIso(end_date) ?: return null
  val statusEnum =
    when (status.uppercase()) {
      "DRAFT" -> LeaveStatus.DRAFT
      "APPROVED" -> LeaveStatus.APPROVED
      "REJECTED" -> LeaveStatus.REJECTED
      "CANCELLED" -> LeaveStatus.CANCELLED
      "NEEDS_REVISION" -> LeaveStatus.NEEDS_REVISION
      "AWAITING_DOCUMENT" -> LeaveStatus.AWAITING_DOCUMENT
      else -> LeaveStatus.PENDING
    }
  val halfDay =
    runCatching { HalfDayPeriod.valueOf(half_day_period.uppercase()) }
      .getOrDefault(HalfDayPeriod.FULL_DAY)
  return LeaveRequest(
    id = id,
    requestNumber = request_number,
    tenantId = tenant_id,
    employeeId = employee_id,
    leaveTypeId = leave_type_id,
    leaveTypeName = leave_type_name,
    unit = if (unit.equals("HOUR", ignoreCase = true)) LeaveUnit.HOUR else LeaveUnit.DAY,
    startDate = start,
    endDate = end,
    halfDayPeriod = halfDay,
    startTime = start_time?.let { AttendanceClockTime.parse(it) },
    endTime = end_time?.let { AttendanceClockTime.parse(it) },
    durationUnits = duration_units,
    workingDaysCount = working_days_count,
    reason = reason,
    additionalNote = additional_note,
    delegateName = delegate_name,
    attachments = attachments.map { it.toDomain() },
    status = statusEnum,
    submittedAtLabel = submitted_at,
    approverName = approver_name,
    decisionNote = decision_note,
    idempotencyKey = idempotency_key,
    syncStatus = SyncStatus.SYNCED,
    isPreviewData = false,
  )
}

fun LeaveCalendarEntryDto.toDomain(): LeaveCalendarEntry? {
  val date = AttendanceDate.parseIso(entry_date) ?: return null
  val entryKind =
    runCatching { LeaveCalendarEntryKind.valueOf(kind.uppercase()) }
      .getOrDefault(LeaveCalendarEntryKind.WORK_SHIFT)
  return LeaveCalendarEntry(
    id = id,
    date = date,
    kind = entryKind,
    title = title,
    subtitle = subtitle,
    referenceRequestId = reference_request_id,
    isPersonalOnly = true,
  )
}
