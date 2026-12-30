package com.example.feature.employee.presentation

import androidx.compose.runtime.Immutable
import com.example.core.designsystem.components.navigation.NexBottomNavTab
import com.example.core.model.AttendanceRecord
import com.example.core.model.DataViewState
import com.example.core.model.DirectoryMember
import com.example.core.model.DocumentItem
import com.example.core.model.EmployeeProfile
import com.example.core.model.InboxMessage
import com.example.core.model.LeaveBalance
import com.example.core.model.LeaveRequest
import com.example.core.model.NexRole
import com.example.core.model.PayslipSummary
import com.example.core.model.TenantInfo
import com.example.core.model.WorkStatus
import com.example.feature.attendance.domain.AttendanceFlowState
import com.example.feature.attendance.selfie.SelfieUploadStatus
import com.example.feature.dashboard.domain.AttendanceStatus
import com.example.feature.dashboard.domain.GpsValidationStatus
import com.example.feature.dashboard.domain.LocationEvidence
import com.example.feature.dashboard.domain.SelfieEvidence
import com.example.feature.dashboard.domain.WorkShift
import com.example.feature.dashboard.domain.Workplace

enum class ProfileSubDestination {
  NONE,
  DIRECTORY,
  ORG_STRUCTURE,
  DOCUMENTS,
  BENEFITS,
  APP_SETTINGS,
  ROLE_FOUNDATION,
  UNIFIED_AUTH_IAM,
}

enum class HomeModalDestination {
  NONE,
  PAYSLIP,
  CLAIMS,
  OKR,
  LEARNING,
  ALL_SERVICES,
  UI_STATE_PICKER,
  LEAVE_DETAIL,
}

@Immutable
data class NexUiState(
  val currentTab: NexBottomNavTab = NexBottomNavTab.BERANDA,
  val dataViewState: DataViewState = DataViewState.SUCCESS,
  val isSupabaseConnected: Boolean = false,
  val tenant: TenantInfo = PreviewSeedData.tenant,
  val employee: EmployeeProfile = PreviewSeedData.employee,
  val workplace: Workplace = PreviewSeedData.workplace,
  val shift: WorkShift = PreviewSeedData.shift,
  val attendanceStatus: AttendanceStatus = AttendanceStatus.CHECKED_IN,
  val attendanceFlowState: AttendanceFlowState = AttendanceFlowState.CheckedIn("07:32"),
  val workStatus: WorkStatus = WorkStatus.WORKING,
  val checkInTimeLabel: String = "07:32",
  val checkOutTimeLabel: String = "--:--",
  val totalWorkDurationLabel: String = "0j 1m",
  val currentDateHeader: String = "Minggu, 27 Des 2026",
  val liveClockText: String = "07:26:14",
  val gpsValidationStatus: GpsValidationStatus = GpsValidationStatus.CHECKING,
  val gpsDistanceMeters: Int? = null,
  val gpsAccuracyMeters: Float? = null,
  val isGpsValid: Boolean = false,
  val isUsingRealGps: Boolean = false,
  val gpsStatusNote: String = "Menunggu izin / pembacaan GPS",
  val latestLocationEvidence: LocationEvidence? = null,
  val latestSelfieEvidence: SelfieEvidence? = null,
  val selfieUploadStatus: SelfieUploadStatus = SelfieUploadStatus.NOT_CAPTURED,
  val selfieUploadError: String? = null,
  val selfieConsentAccepted: Boolean = true,
  val isSubmittingAttendance: Boolean = false,
  val showVerificationSheet: Boolean = false,
  val verificationIsCheckOut: Boolean = true,
  val attendanceHistory: List<AttendanceRecord> = PreviewSeedData.attendanceHistory,
  val attendanceTabId: String = "ringkasan",
  val leaveBalances: List<LeaveBalance> = PreviewSeedData.leaveBalances,
  val leaveRequests: List<LeaveRequest> = PreviewSeedData.leaveRequests,
  val leaveTabId: String = "ringkasan",
  val selectedLeaveDetail: LeaveRequest? = null,
  val inboxMessages: List<InboxMessage> = PreviewSeedData.inboxMessages,
  val inboxTabId: String = "notifikasi",
  val profileTabId: String = "ringkasan",
  val profileSubDestination: ProfileSubDestination = ProfileSubDestination.NONE,
  val homeModalDestination: HomeModalDestination = HomeModalDestination.NONE,
  val payslip: PayslipSummary = PreviewSeedData.payslip,
  val directoryMembers: List<DirectoryMember> = PreviewSeedData.directoryMembers,
  val documents: List<DocumentItem> = PreviewSeedData.documents,
  val snackbarMessage: String? = null,
  val selectedPreviewRole: NexRole = NexRole.EMPLOYEE,
) {
  val unreadInboxCount: Int
    get() = inboxMessages.count { it.isUnread && !it.isAnnouncement }
}

object PreviewSeedData {
  val tenant =
    TenantInfo(
      id = "tenant-preview-001",
      companyName = "PT Nusantara Digital Grup",
      timezoneLabel = "WIB",
      branchName = "Jakarta HQ",
      officeAddress = "Menara Sudirman, Jakarta",
      officeLat = -6.2246,
      officeLng = 106.8098,
      geofenceRadiusMeters = 100,
    )

  val workplace =
    Workplace(
      id = "wp-jakarta-hq",
      name = "Jakarta HQ",
      address = "Menara Sudirman, Jakarta",
      latitude = -6.2246,
      longitude = 106.8098,
      geofenceRadiusMeters = 100,
      maxAccuracyMeters = 50,
      timezoneId = "Asia/Jakarta",
      timezoneLabel = "WIB",
      requireSelfie = true,
    )

  val shift =
    WorkShift(
      id = "shift-regular",
      name = "Shift Reguler",
      startTimeLabel = "09:00",
      endTimeLabel = "17:30",
      timezoneLabel = "WIB",
    )

  val employee =
    EmployeeProfile(
      id = "emp-preview-0142",
      fullName = "Budi Santoso",
      firstName = "Budi",
      initials = "BS",
      nip = "NXR-2023-0142",
      department = "Produk & Desain",
      position = "Senior Product Designer",
      employmentStatus = "PKWTT",
      locationName = "Jakarta HQ",
      shiftLabel = "Shift 09:00–17:30 WIB",
      email = "budi.santoso@nusantaradigital.example",
      phone = "+62 812-3456-7890",
      joinDate = "15 Maret 2023",
      contractEnd = "Karyawan Tetap (PKWTT)",
      emergencyContactName = "Rina Santoso",
      emergencyContactRelation = "Pasangan",
      emergencyContactPhone = "+62 812-9876-5432",
      activeRole = NexRole.EMPLOYEE,
    )

  val attendanceHistory =
    listOf(
      AttendanceRecord("att-1", "Min", "27", "--:-- – --:--", "Jakarta HQ • 0j 0m", com.example.core.model.AttendanceDayStatus.TODAY),
      AttendanceRecord("att-2", "Sab", "26", "--:-- – --:--", "Akhir pekan • -", com.example.core.model.AttendanceDayStatus.OFF),
      AttendanceRecord("att-3", "Jum", "25", "--:-- – --:--", "Hari Natal • -", com.example.core.model.AttendanceDayStatus.NATIONAL_HOLIDAY),
      AttendanceRecord("att-4", "Kam", "24", "08:52 – 17:34", "Jakarta HQ • 8j 42m", com.example.core.model.AttendanceDayStatus.PRESENT),
      AttendanceRecord("att-5", "Rab", "23", "09:14 – 17:45", "Jakarta HQ • 8j 31m", com.example.core.model.AttendanceDayStatus.LATE),
      AttendanceRecord("att-6", "Sel", "22", "08:48 – 17:32", "Jakarta HQ • 8j 44m", com.example.core.model.AttendanceDayStatus.PRESENT),
      AttendanceRecord("att-7", "Sen", "21", "08:55 – 17:36", "Jakarta HQ • 8j 41m", com.example.core.model.AttendanceDayStatus.PRESENT),
    )

  val leaveBalances =
    listOf(
      LeaveBalance("lb-annual", "Cuti Tahunan", available = 7, total = 12, used = 5, colorKey = "emerald"),
      LeaveBalance("lb-sick", "Cuti Sakit", available = 11, total = 12, used = 1, colorKey = "blue"),
      LeaveBalance("lb-special", "Cuti Khusus", available = 3, total = 3, used = 0, colorKey = "purple"),
      LeaveBalance("lb-personal", "Izin Pribadi", available = 2, total = 3, used = 1, colorKey = "amber"),
    )

  val leaveRequests =
    listOf(
      LeaveRequest("lr-1", "Cuti Tahunan", "29–31 Des 2026", 3, "Liburan akhir tahun bersama keluarga.", "Siti Rahmawati", "Nadya Putri", com.example.core.model.LeaveApprovalStatus.PENDING, "26 Des 2026 • 14:20"),
      LeaveRequest("lr-2", "Cuti Sakit", "10 Nov 2026", 1, "Istirahat demam dan pemeriksaan klinik.", "Siti Rahmawati", "Fajar Nugroho", com.example.core.model.LeaveApprovalStatus.APPROVED, "10 Nov 2026 • 07:45"),
      LeaveRequest("lr-3", "Izin Pribadi", "04 Okt 2026", 1, "Pengurusan administrasi kependudukan.", "Siti Rahmawati", "Nadya Putri", com.example.core.model.LeaveApprovalStatus.APPROVED, "02 Okt 2026 • 09:10"),
    )

  val inboxMessages =
    listOf(
      InboxMessage("msg-1", "Slip Gaji Desember 2026 Terbit", "Rincian gaji dan potongan simulasi bulan Desember siap dilihat.", "25 Des • 09:00", isUnread = true, category = "Payroll"),
      InboxMessage("msg-2", "Pengajuan Cuti Tahunan Menunggu", "Pengajuan cuti 29–31 Des 2026 menunggu tinjauan Siti Rahmawati.", "26 Des • 14:22", isUnread = true, category = "Cuti"),
      InboxMessage("msg-3", "Pengingat Kontrak PKWT", "2 karyawan memiliki kontrak berakhir dalam 30 hari ke depan.", "26 Des • 08:15", isUnread = true, category = "Kontrak"),
      InboxMessage("msg-4", "Evaluasi OKR Q4 Dibuka", "Segera lengkapi capaian Key Results sebelum akhir Desember.", "20 Des • 10:00", isUnread = false, category = "Performa"),
      InboxMessage("ann-1", "Pengumuman Libur Akhir Tahun 2026", "Operasional kantor libur pada 25 Des 2026 dan 1 Jan 2027. Tim piket mengikuti jadwal shift yang tercantum.", "18 Des • 11:00", isUnread = false, isAnnouncement = true, category = "Pengumuman"),
      InboxMessage("ann-2", "Pembaruan Kebijakan Klaim Kesehatan", "Mulai Januari 2027, unggahan kuitansi rawat jalan dilakukan maksimal 14 hari kalender sejak tanggal layanan.", "12 Des • 15:30", isUnread = false, isAnnouncement = true, category = "Kebijakan"),
    )

  val payslip =
    PayslipSummary("Des 2026", "Rp 15.227.500", "Terbit", "Rp 18.000.000", "Rp 2.772.500", "25 Des 2026")

  val directoryMembers =
    listOf(
      DirectoryMember("d1", "SR", "Siti Rahmawati", "Head of Product Design", "Produk & Desain", "Jakarta HQ", "siti.r@nusantaradigital.example"),
      DirectoryMember("d2", "NP", "Nadya Putri", "Product Designer", "Produk & Desain", "Jakarta HQ", "nadya.p@nusantaradigital.example"),
      DirectoryMember("d3", "FN", "Fajar Nugroho", "UX Researcher", "Produk & Desain", "Bandung Hub", "fajar.n@nusantaradigital.example"),
      DirectoryMember("d4", "DA", "Dina Aulia", "HR Manager", "People & Culture", "Jakarta HQ", "dina.a@nusantaradigital.example"),
      DirectoryMember("d5", "RP", "Reza Pratama", "Payroll Specialist", "Finance & Payroll", "Jakarta HQ", "reza.p@nusantaradigital.example"),
    )

  val documents =
    listOf(
      DocumentItem("doc1", "Perjanjian Kerja PKWTT", "Kontrak", "15 Mar 2023", isRestricted = true),
      DocumentItem("doc2", "Kartu NPWP Digital", "Pajak", "10 Jan 2025", isRestricted = true),
      DocumentItem("doc3", "Kepesertaan BPJS Kesehatan", "Benefit", "01 Feb 2024", isRestricted = true),
      DocumentItem("doc4", "BPJS Ketenagakerjaan (KPJ)", "Benefit", "01 Feb 2024", isRestricted = true),
      DocumentItem("doc5", "Buku Pedoman Karyawan 2026", "Kebijakan", "04 Jan 2026", isRestricted = false),
    )
}
