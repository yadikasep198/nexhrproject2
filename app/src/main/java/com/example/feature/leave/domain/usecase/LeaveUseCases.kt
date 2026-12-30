package com.example.feature.leave.domain.usecase

import com.example.feature.attendance.domain.AttendanceDate
import com.example.feature.leave.domain.model.LeaveBalance
import com.example.feature.leave.domain.model.LeaveRequest
import com.example.feature.leave.domain.model.LeaveStatus
import com.example.feature.leave.domain.repository.LeaveRepository

/** Clean use cases keeping orchestration out of Compose UI and ViewModels. */
class GetLeaveSummaryUseCase(private val repository: LeaveRepository) {
  suspend operator fun invoke(asOfDate: AttendanceDate): Result<LeaveSummarySnapshot> {
    val types = repository.getLeaveTypes().getOrElse { return Result.failure(it) }
    val balances = repository.getBalances(asOfDate).getOrElse { return Result.failure(it) }
    val requests = repository.getAllRequests().getOrElse { return Result.failure(it) }
    val transactions = repository.getTransactions().getOrElse { return Result.failure(it) }
    return Result.success(
      LeaveSummarySnapshot(
        balances = balances.filter { b -> types.firstOrNull { it.id == b.leaveTypeId }?.showInSummaryGrid == true },
        recentRequests = requests.take(3),
        allRequestsCount = requests.size,
        pendingCount = requests.count { it.status == LeaveStatus.PENDING || it.status == LeaveStatus.AWAITING_DOCUMENT },
        ledgerCount = transactions.size,
      )
    )
  }
}

data class LeaveSummarySnapshot(
  val balances: List<LeaveBalance>,
  val recentRequests: List<LeaveRequest>,
  val allRequestsCount: Int,
  val pendingCount: Int,
  val ledgerCount: Int,
)

class SubmitLeaveRequestUseCase(private val repository: LeaveRepository) {
  suspend operator fun invoke(request: LeaveRequest, saveAsDraft: Boolean): Result<LeaveRequest> =
    repository.submitRequest(request, saveAsDraft)
}

class CancelLeaveRequestUseCase(private val repository: LeaveRepository) {
  suspend operator fun invoke(requestId: String, reason: String): Result<LeaveRequest> =
    repository.cancelRequest(requestId, reason)
}
