package com.example.feature.leave.domain.repository

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.EmployeeLeaveProfileContext
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveCalendarEntry
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.model.LeaveTransaction
import com.example.feature.leave.domain.model.LeaveType
import com.example.feature.leave.domain.model.TeamAbsenceSummary

/**
 * Clean repository boundaries for PHASE UI-01E.
 * UI & ViewModels never talk to Supabase SDK, Storage, or Room directly.
 */
interface LeaveRepository {
  suspend fun getEmployeeContext(): Result<EmployeeLeaveProfileContext>
  suspend fun getLeaveTypes(): Result<List<LeaveType>>
  suspend fun getTransactions(): Result<List<LeaveTransaction>>
  suspend fun getBalances(asOfDate: AttendanceDate): Result<List<LeaveBalance>>
  suspend fun getRequests(
    leaveTypeId: String? = null,
    status: LeaveStatus? = null,
    startFrom: AttendanceDate? = null,
    endTo: AttendanceDate? = null,
    query: String = "",
    page: Int = 0,
    pageSize: Int = 20,
  ): Result<List<LeaveRequest>>
  suspend fun getAllRequests(): Result<List<LeaveRequest>>
  suspend fun getCalendarEntries(year: Int, month: Int): Result<List<LeaveCalendarEntry>>
  suspend fun getHolidayDates(year: Int, month: Int): Result<Map<AttendanceDate, String>>
  suspend fun getTeamAbsenceSummary(year: Int, month: Int): Result<List<TeamAbsenceSummary>>

  /**
   * Submits or drafts a leave request.
   * When [saveAsDraft] is false and policy requires reservation, atomically creates a RESERVATION
   * ledger entry (with idempotency protection). Never consumes permanent balance until approved.
   */
  suspend fun submitRequest(
    request: LeaveRequest,
    saveAsDraft: Boolean,
  ): Result<LeaveRequest>

  /** Requests cancellation according to policy (releases pending reservation if not yet approved). */
  suspend fun cancelRequest(
    requestId: String,
    reason: String,
  ): Result<LeaveRequest>
}
