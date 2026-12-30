package com.example.core.model

import androidx.compose.runtime.Immutable

enum class NexRole(val displayName: String, val scopeLabel: String) {
  EMPLOYEE("Employee", "Akses Pribadi"),
  SUPERVISOR("Supervisor", "Tim Langsung"),
  DEPARTMENT_MANAGER("Department Manager", "Departemen"),
  BRANCH_MANAGER("Branch Manager", "Cabang"),
  HR_ADMIN("HR Admin", "Operasional HR"),
  HR_MANAGER("HR Manager", "Kebijakan HR"),
  PAYROLL_ADMIN("Payroll Admin", "Payroll Terbatas"),
  FINANCE("Finance", "Biaya SDM & Klaim"),
  TENANT_OWNER("Tenant Owner", "Perusahaan"),
  TENANT_ADMIN("Tenant Admin", "Administrasi Tenant"),
  PLATFORM_SUPER_ADMIN("Platform Super Admin", "Operasional Platform"),
}

enum class DataViewState(val label: String) {
  SUCCESS("Normal"),
  LOADING("Loading"),
  EMPTY("Kosong"),
  ERROR("Error"),
}

enum class WorkStatus(val label: String) {
  NOT_CHECKED_IN("Belum Absen"),
  WORKING("Sedang Bekerja"),
  COMPLETED("Selesai Kerja"),
}

enum class AttendanceDayStatus(val label: String) {
  TODAY("Hari Ini"),
  PRESENT("Hadir"),
  LATE("Terlambat"),
  OFF("Libur"),
  NATIONAL_HOLIDAY("Libur Nasional"),
  LEAVE("Cuti"),
}

enum class LeaveApprovalStatus(val label: String) {
  PENDING("Menunggu"),
  APPROVED("Disetujui"),
  REJECTED("Ditolak"),
}

@Immutable
data class TenantInfo(
  val id: String,
  val companyName: String,
  val timezoneLabel: String,
  val branchName: String,
  val officeAddress: String,
  val officeLat: Double,
  val officeLng: Double,
  val geofenceRadiusMeters: Int,
)

@Immutable
data class EmployeeProfile(
  val id: String,
  val fullName: String,
  val firstName: String,
  val initials: String,
  val nip: String,
  val department: String,
  val position: String,
  val employmentStatus: String,
  val locationName: String,
  val shiftLabel: String,
  val email: String,
  val phone: String,
  val joinDate: String,
  val contractEnd: String,
  val emergencyContactName: String,
  val emergencyContactRelation: String,
  val emergencyContactPhone: String,
  val activeRole: NexRole,
)

@Immutable
data class AttendanceRecord(
  val id: String,
  val dayShort: String,
  val dateNumber: String,
  val timeRange: String,
  val subtitle: String,
  val status: AttendanceDayStatus,
  val isVerified: Boolean = true,
)

@Immutable
data class LeaveBalance(
  val id: String,
  val name: String,
  val available: Int,
  val total: Int,
  val used: Int,
  val colorKey: String,
)

@Immutable
data class LeaveRequest(
  val id: String,
  val typeName: String,
  val dateRange: String,
  val durationDays: Int,
  val reason: String,
  val approverName: String,
  val delegateName: String,
  val status: LeaveApprovalStatus,
  val submittedAt: String,
)

@Immutable
data class InboxMessage(
  val id: String,
  val title: String,
  val body: String,
  val timestamp: String,
  val isUnread: Boolean,
  val isAnnouncement: Boolean = false,
  val category: String = "HR",
)

@Immutable
data class PayslipSummary(
  val periodLabel: String,
  val netAmountFormatted: String,
  val statusLabel: String,
  val grossAmountFormatted: String,
  val deductionsFormatted: String,
  val paymentDate: String,
)

@Immutable
data class DirectoryMember(
  val id: String,
  val initials: String,
  val name: String,
  val position: String,
  val department: String,
  val location: String,
  val email: String,
)

@Immutable
data class DocumentItem(
  val id: String,
  val title: String,
  val category: String,
  val updatedAt: String,
  val isRestricted: Boolean,
)
