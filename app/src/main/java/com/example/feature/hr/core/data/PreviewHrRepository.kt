package com.example.feature.hr.core.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.hr.core.domain.ContractCategory
import com.example.feature.hr.core.domain.ContractStatus
import com.example.feature.hr.core.domain.DocumentVerificationStatus
import com.example.feature.hr.core.domain.EmploymentContract
import com.example.feature.hr.core.domain.EmploymentHistoryEntry
import com.example.feature.hr.core.domain.HrActivityItem
import com.example.feature.hr.core.domain.HrAlert
import com.example.feature.hr.core.domain.HrAlertSeverity
import com.example.feature.hr.core.domain.HrAlertTarget
import com.example.feature.hr.core.domain.HrAnalyticsReportItem
import com.example.feature.hr.core.domain.HrCase
import com.example.feature.hr.core.domain.HrCaseCategory
import com.example.feature.hr.core.domain.HrCaseStatus
import com.example.feature.hr.core.domain.HrContext
import com.example.feature.hr.core.domain.HrDashboard
import com.example.feature.hr.core.domain.HrDashboardSummary
import com.example.feature.hr.core.domain.HrDocumentCategory
import com.example.feature.hr.core.domain.HrDocumentRecord
import com.example.feature.hr.core.domain.HrDomainRules
import com.example.feature.hr.core.domain.HrEmployeeDetail
import com.example.feature.hr.core.domain.HrEmployeePageResult
import com.example.feature.hr.core.domain.HrEmployeeSummary
import com.example.feature.hr.core.domain.HrOrgNode
import com.example.feature.hr.core.domain.HrPermissions
import com.example.feature.hr.core.domain.HrProcessCategory
import com.example.feature.hr.core.domain.HrProcessRequest
import com.example.feature.hr.core.domain.HrRepository
import com.example.feature.hr.core.domain.HrRequisitionItem
import com.example.feature.hr.core.domain.OffboardingProcess
import com.example.feature.hr.core.domain.OffboardingStatus
import com.example.feature.hr.core.domain.OffboardingTask
import com.example.feature.hr.core.domain.OnboardingProcess
import com.example.feature.hr.core.domain.OnboardingStatus
import com.example.feature.hr.core.domain.OnboardingTask
import com.example.feature.hr.core.domain.RegulatoryReference
import com.example.feature.manager.core.domain.RequisitionPriority
import com.example.feature.manager.core.domain.RequisitionStatus
import com.example.feature.supervisor.core.domain.ApprovalActionType
import com.example.feature.supervisor.core.domain.ApprovalDecisionStatus
import com.example.feature.supervisor.core.domain.ApprovalStepRecord
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Honest local Preview repository for UI-04 HR Admin / HR Manager.
 * Contains cross-tenant, out-of-scope branch, and unassigned HR case seeds specifically to test security guards.
 */
class PreviewHrRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : HrRepository {

  private val mutex = Mutex()
  private val processedRequestIds = mutableSetOf<String>()

  private val employees =
    mutableListOf(
      HrEmployeeSummary("emp-preview-0142", tenantId, "wp-jakarta-hq", "dept-product-design", "Budi Santoso", "BS", "NXR-2023-0142", "Senior Product Designer", "Produk & Desain", "Jakarta HQ", "Siti Rahmawati", "Aktif", "PKWTT", ContractStatus.ACTIVE, "2023-03-01", "budi.santoso@nusantaradigital.id", "+62812-****-0142", maskedNik = HrDomainRules.maskNik("3174012345670142"), maskedNpwp = HrDomainRules.maskNpwp("091234567891000")),
      HrEmployeeSummary("emp-sup-siti", tenantId, "wp-jakarta-hq", "dept-product-design", "Siti Rahmawati", "SR", "NXR-2021-0041", "Design Supervisor", "Produk & Desain", "Jakarta HQ", "Rendra Wijaya", "Aktif", "PKWTT", ContractStatus.ACTIVE, "2021-06-14", "siti.r@nusantaradigital.id", "+62812-****-0041", maskedNik = HrDomainRules.maskNik("3174098765430041"), maskedNpwp = HrDomainRules.maskNpwp("081234567891000")),
      HrEmployeeSummary("emp-0204", tenantId, "wp-bandung-hub", "dept-product-design", "Fajar Nugroho", "FN", "NXR-2024-0204", "UX Researcher Lead", "Produk & Desain", "Bandung Hub", "Rendra Wijaya", "Aktif", "PKWT", ContractStatus.EXPIRING_SOON, "2024-01-15", "fajar.nugroho@nusantaradigital.id", "+62813-****-0204", maskedNik = HrDomainRules.maskNik("3273012345670204"), maskedNpwp = HrDomainRules.maskNpwp("071234567891000"), dataQualityIssues = listOf("Ijazah belum terverifikasi")),
      HrEmployeeSummary("emp-0209", tenantId, "wp-jakarta-hq", "dept-engineering", "Rama Putra", "RP", "NXR-2025-0209", "UI Engineer", "Engineering", "Jakarta HQ", "Rendra Wijaya", "Probation", "Probation", ContractStatus.ACTIVE, "2026-10-15", "rama.putra@nusantaradigital.id", "+62811-****-0209", probationEndIso = "2027-01-15", maskedNik = HrDomainRules.maskNik("3175012345670209"), dataQualityIssues = listOf("NPWP belum dilengkapi")),
      HrEmployeeSummary("emp-0220", tenantId, "wp-bandung-hub", "dept-product-design", "Tari Kusuma", "TK", "NXR-2025-0220", "Research Analyst", "Produk & Desain", "Bandung Hub", "Fajar Nugroho", "Nonaktif", "PKWT", ContractStatus.EXPIRED, "2025-01-01", "tari.kusuma@nusantaradigital.id", "+62815-****-0220"),
      // Cross-tenant record (MUST be excluded!)
      HrEmployeeSummary("emp-foreign-tenant", "tenant-other-999", "wp-ext", "dept-ext", "Akun Tenant Lain", "AT", "EXT-999", "Confidential", "Other", "Other", "Other", "Aktif", "PKWTT", ContractStatus.ACTIVE, "2024-01-01", "other@other.id", "-"),
    )

  private val histories =
    listOf(
      EmploymentHistoryEntry("h-1", "emp-preview-0142", "Promosi", "Product Designer", "Senior Product Designer", "2025-04-01", "Dina Aulia", "Hasil evaluasi tahunan 2024"),
      EmploymentHistoryEntry("h-2", "emp-preview-0142", "Perubahan Status", "PKWT", "PKWTT", "2024-03-01", "Dina Aulia", "Pengangkatan karyawan tetap"),
    )

  private val contracts =
    mutableListOf(
      EmploymentContract("ctr-1", tenantId, "wp-jakarta-hq", "dept-product-design", "emp-preview-0142", "Budi Santoso", "KTR/2024/0142", ContractCategory.PKWTT, "2024-03-01", null, ContractStatus.ACTIVE, 30, "hr-private/$tenantId/contracts/ctr-1.pdf", "2024-03-01"),
      EmploymentContract("ctr-2", tenantId, "wp-bandung-hub", "dept-product-design", "emp-0204", "Fajar Nugroho", "PKWT/2025/0204", ContractCategory.PKWT, "2025-01-15", "2027-01-14", ContractStatus.EXPIRING_SOON, 30, "hr-private/$tenantId/contracts/ctr-2.pdf", "2026-12-15"),
      EmploymentContract("ctr-3", tenantId, "wp-jakarta-hq", "dept-engineering", "emp-0209", "Rama Putra", "PRB/2026/0209", ContractCategory.PROBATION, "2026-10-15", "2027-01-15", ContractStatus.PENDING_APPROVAL, 14, "hr-private/$tenantId/contracts/ctr-3.pdf", "2026-12-20"),
      EmploymentContract("ctr-4", tenantId, "wp-bandung-hub", "dept-product-design", "emp-0204", "Fajar Nugroho", "PKWT/2027/0204-R1", ContractCategory.PKWT, "2027-01-15", "2028-01-14", ContractStatus.DRAFT, 30, null, "2026-12-26"),
    )

  private val documents =
    mutableListOf(
      HrDocumentRecord("doc-1", tenantId, "wp-jakarta-hq", "dept-product-design", "emp-preview-0142", "Budi Santoso", HrDocumentCategory.KTP, "ktp_budi_masked.pdf", "application/pdf", 320_000L, "2023-03-01", null, DocumentVerificationStatus.VERIFIED, revisionNumber = 1, privateBucketPath = "hr-private/$tenantId/emp-0142/ktp_v1.pdf"),
      HrDocumentRecord("doc-2", tenantId, "wp-bandung-hub", "dept-product-design", "emp-0204", "Fajar Nugroho", HrDocumentCategory.IJAZAH, "ijazah_fajar.pdf", "application/pdf", 1_450_000L, "2019-08-20", null, DocumentVerificationStatus.PENDING, revisionNumber = 1, privateBucketPath = "hr-private/$tenantId/emp-0204/ijazah_v1.pdf"),
      HrDocumentRecord("doc-3", tenantId, "wp-jakarta-hq", "dept-engineering", "emp-0209", "Rama Putra", HrDocumentCategory.SERTIFIKAT, "sertifikat_k3_rama.pdf", "application/pdf", 640_000L, "2024-12-01", "2026-12-31", DocumentVerificationStatus.PENDING, revisionNumber = 2, privateBucketPath = "hr-private/$tenantId/emp-0209/cert_v2.pdf"),
    )

  private val onboardings =
    mutableListOf(
      OnboardingProcess(
        id = "onb-1",
        tenantId = tenantId,
        branchId = "wp-jakarta-hq",
        departmentId = "dept-engineering",
        employeeId = "emp-0209",
        employeeName = "Rama Putra",
        positionTitle = "UI Engineer",
        joinDateIso = "2026-10-15",
        status = OnboardingStatus.IN_PROGRESS,
        tasks =
          listOf(
            OnboardingTask("ot-1", 1, "Employee data & kontak darurat", "HR Admin", "2026-10-15", true, true),
            OnboardingTask("ot-2", 2, "Employment document (KTP, KK, Ijazah)", "HR Admin", "2026-10-18", true, true),
            OnboardingTask("ot-3", 3, "Contract preparation & tanda tangan", "HR Manager", "2026-10-18", true, true),
            OnboardingTask("ot-4", 4, "Document verification (NPWP)", "HR Admin", "2026-12-30", true, false, "Menunggu upload NPWP"),
            OnboardingTask("ot-5", 5, "Department & Manager assignment", "HR Manager", "2026-10-15", true, true),
            OnboardingTask("ot-6", 6, "Work schedule & Attendance setup", "Supervisor", "2026-10-16", true, true),
            OnboardingTask("ot-7", 7, "Equipment & access checklist", "IT Ops", "2026-10-16", true, true),
            OnboardingTask("ot-8", 8, "Employee orientation", "HR Admin", "2027-01-05", false, false),
          ),
      )
    )

  private val offboardings =
    mutableListOf(
      OffboardingProcess(
        id = "off-1",
        tenantId = tenantId,
        branchId = "wp-bandung-hub",
        departmentId = "dept-product-design",
        employeeId = "emp-0220",
        employeeName = "Tari Kusuma",
        lastWorkingDayIso = "2026-12-31",
        exitReason = "Akhir masa PKWT",
        status = OffboardingStatus.WAITING_FOR_CLEARANCE,
        exitInterviewSummaryRestricted = "Terbatas — hanya HR Manager/Officer berwenang",
        tasks =
          listOf(
            OffboardingTask("ft-1", "Asset", "Pengembalian laptop & kartu akses", "IT Ops", true),
            OffboardingTask("ft-2", "Handover", "Serah terima dokumen riset Q4", "Fajar Nugroho", true),
            OffboardingTask("ft-3", "Access", "Pencabutan akses email & Git", "IT Security", false),
            OffboardingTask("ft-4", "Final Admin", "Surat pengalaman kerja (paklaring)", "HR Admin", false),
          ),
      )
    )

  private val processRequests =
    mutableListOf(
      HrProcessRequest("hrp-1", tenantId, "wp-bandung-hub", "dept-product-design", "emp-hr-admin-rina", "Rina Kusuma", "Fajar Nugroho", HrProcessCategory.CONTRACT_RENEWAL, "Usulan perpanjangan PKWT 12 bulan untuk UX Researcher Lead.", "2027-01-05", ApprovalDecisionStatus.PENDING, "Menunggu Persetujuan HR Manager", steps = listOf(ApprovalStepRecord(1, "Rina Kusuma", "HR Admin", "Diajukan"), ApprovalStepRecord(2, "Dina Aulia", "HR Manager", "Menunggu"))),
      HrProcessRequest("hrp-2", tenantId, "wp-jakarta-hq", "dept-product-design", "emp-mgr-rendra", "Rendra Wijaya", "Budi Santoso", HrProcessCategory.PROMOTION, "Promosi ke Principal Product Designer efektif Q1 2027.", "2027-01-10", ApprovalDecisionStatus.ACTION_REQUIRED, "Menunggu Tinjauan HR Manager", steps = listOf(ApprovalStepRecord(1, "Rendra Wijaya", "Dept Manager", "Diajukan"), ApprovalStepRecord(2, "Dina Aulia", "HR Manager", "Memerlukan Tindakan"))),
      HrProcessRequest("hrp-3", tenantId, "wp-jakarta-hq", "dept-engineering", "emp-0209", "Rama Putra", "Rama Putra", HrProcessCategory.EMPLOYMENT_LETTER, "Permintaan surat keterangan aktif bekerja untuk administrasi bank.", "2026-12-30", ApprovalDecisionStatus.PENDING, "Tinjauan HR", steps = listOf(ApprovalStepRecord(1, "Dina Aulia", "HR Manager", "Menunggu"))),
    )

  private val requisitions =
    mutableListOf(
      HrRequisitionItem("req-1", tenantId, "dept-product-design", "Produk & Desain", "Senior UX Researcher", 1, RequisitionPriority.HIGH, "2027-02-15", RequisitionStatus.PENDING_APPROVAL, "Menunggu persetujuan HR Manager (terhubung UI-03)", "Diajukan oleh Rendra Wijaya • 22 Des 2026"),
      HrRequisitionItem("req-2", tenantId, "dept-product-design", "Produk & Desain", "Product Designer (Design System)", 1, RequisitionPriority.MEDIUM, "2027-03-01", RequisitionStatus.IN_RECRUITMENT, "4 kandidat tahap screening", "Disetujui HR Manager • 12 Des 2026"),
    )

  private val hrCases =
    listOf(
      HrCase("case-assigned-1", tenantId, "wp-jakarta-hq", "dept-product-design", HrCaseCategory.GRIEVANCE, "2026-12-18", "Budi Santoso (terbatas)", "emp-hr-admin-rina", "Rina Kusuma", HrCaseStatus.UNDER_REVIEW, "Ringkasan dibatasi — bukan bukti pelanggaran, dalam tahap klarifikasi awal.", "2027-01-03"),
      // Unassigned restricted HR Case — HR Admin must NOT see this!
      HrCase("case-unassigned-secret", tenantId, "wp-jakarta-hq", "dept-engineering", HrCaseCategory.POLICY_VIOLATION, "2026-12-21", "Karyawan Rahasia", "emp-hr-mgr-dina", "Dina Aulia", HrCaseStatus.OPEN, "Hanya dapat diakses oleh Dina Aulia atau pemegang hr.case.view_all.", "2027-01-02"),
      // Cross-tenant case (MUST be excluded for ALL roles!)
      HrCase("case-foreign", "tenant-other-999", "wp-ext", "dept-ext", HrCaseCategory.OTHER, "2026-12-20", "External", "emp-hr-mgr-dina", "Dina Aulia", HrCaseStatus.OPEN, "Foreign tenant", null),
    )

  private val orgNodes =
    listOf(
      HrOrgNode("org-root", null, "Perusahaan", "PT Nusantara Digital Grup", "Dewan Direksi", 5, "2020-01-01"),
      HrOrgNode("org-jkt", "org-root", "Cabang", "Jakarta HQ", "Rendra Wijaya", 3, "2021-01-01"),
      HrOrgNode("org-bdg", "org-root", "Cabang", "Bandung Hub", "Fajar Nugroho", 2, "2024-01-01"),
      HrOrgNode("org-pd", "org-jkt", "Departemen", "Produk & Desain", "Rendra Wijaya", 4, "2022-01-01"),
      HrOrgNode("org-eng", "org-jkt", "Departemen", "Engineering", "Rendra Wijaya", 1, "2023-01-01"),
    )

  private val regulatoryRefs =
    listOf(
      RegulatoryReference("reg-1", "UU 13/2003 jo. UU 6/2023", "Ketenagakerjaan & Cipta Kerja", "Hubungan Kerja", "Peraturan Perundang-undangan", "2023-03-31", "2023.1", "2026-11-01", false, "Verifikasi konsultan hukum diperlukan sebelum go-live production."),
      RegulatoryReference("reg-2", "PP 35 Tahun 2021", "PKWT, Alih Daya, Waktu Kerja & PHK", "Kontrak Kerja", "Peraturan Perundang-undangan", "2021-02-02", "2021.1", "2026-11-01", false, "Pengingat masa berakhir PKWT bersifat administratif, bukan perpanjangan otomatis."),
      RegulatoryReference("reg-3", "PP 36 Tahun 2021 (+ perubahan)", "Pengupahan", "Kompensasi", "Peraturan Perundang-undangan", "2021-02-02", "2023.2", null, false, "Perhitungan gaji tetap berada di modul Payroll Engine."),
      RegulatoryReference("reg-4", "UU 27 Tahun 2022", "Pelindungan Data Pribadi (PDP)", "Privasi Data", "Peraturan Perundang-undangan", "2024-10-17", "2024.1", "2026-12-01", true, "Terapkan masking NIK/NPWP, minimisasi data, private storage & audit akses."),
      RegulatoryReference("reg-5", "UU 24 Tahun 2011", "Badan Penyelenggara Jaminan Sosial", "Jaminan Sosial", "Peraturan Perundang-undangan", "2011-11-25", "2011.1", null, false, "Verifikasi kepesertaan BPJS Kesehatan & Ketenagakerjaan pada onboarding."),
      RegulatoryReference("reg-6", "Permenaker 6 Tahun 2016", "Tunjangan Hari Raya Keagamaan", "Administrasi THR", "Peraturan Perundang-undangan", "2016-03-08", "2016.1", null, false, "Checklist kalender keagamaan terkonfigurasi per tenant."),
      RegulatoryReference("reg-7", "UU 2 Tahun 2004", "Penyelesaian Perselisihan Hubungan Industrial", "Employee Relations", "Peraturan Perundang-undangan", "2004-01-14", "2004.1", null, false, "HR Case bukan keputusan hukum otomatis; simpan audit trail lengkap."),
    )

  override suspend fun getDashboard(context: HrContext): Result<HrDashboard> =
    mutex.withLock {
      val scopedEmp = employees.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      val expiringCtr = contracts.count { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) && it.status == ContractStatus.EXPIRING_SOON }
      val expiringDoc = documents.count { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) && (it.verificationStatus == DocumentVerificationStatus.PENDING || it.expiryDateIso != null) }
      val pendingProc = processRequests.count { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) && it.isActionable }
      val incomplete = scopedEmp.count { it.dataQualityIssues.isNotEmpty() }

      val alerts = buildList {
        if (expiringCtr > 0) add(HrAlert("ha-1", "$expiringCtr kontrak akan berakhir", "PKWT Fajar Nugroho berakhir 14 Jan 2027 (tidak diperpanjang otomatis).", HrAlertSeverity.CRITICAL, HrAlertTarget.CONTRACTS))
        if (expiringDoc > 0) add(HrAlert("ha-2", "$expiringDoc dokumen menunggu verifikasi/kedaluwarsa", "Ijazah Fajar & Sertifikat K3 Rama.", HrAlertSeverity.WARNING, HrAlertTarget.DOCUMENTS))
        if (incomplete > 0) add(HrAlert("ha-3", "$incomplete data karyawan belum lengkap", "Periksa kelengkapan NPWP & Ijazah.", HrAlertSeverity.WARNING, HrAlertTarget.EMPLOYEES))
        if (pendingProc > 0) add(HrAlert("ha-4", "$pendingProc permintaan HR menunggu tinjauan", "Perpanjangan kontrak, promosi & surat kerja.", HrAlertSeverity.INFO, HrAlertTarget.PROCESSES))
      }

      Result.success(
        HrDashboard(
          summary =
            HrDashboardSummary(
              totalEmployees = scopedEmp.size,
              activeEmployees = scopedEmp.count { it.employmentStatus == "Aktif" || it.employmentStatus == "Probation" },
              newHiresCount = scopedEmp.count { it.joinDateIso.startsWith("2026-") },
              inactiveEmployees = scopedEmp.count { it.employmentStatus == "Nonaktif" },
              expiringContractsCount = expiringCtr,
              expiringDocumentsCount = expiringDoc,
              activeOnboardingCount = onboardings.count { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) && it.status != OnboardingStatus.COMPLETED },
              activeOffboardingCount = offboardings.count { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) && it.status != OffboardingStatus.COMPLETED },
              pendingHrRequestsCount = pendingProc,
              incompleteDataCount = incomplete,
              periodLabel = "Desember 2026",
              sourceLabel = "Pratinjau Lokal (menunggu Supabase live)",
              isPreviewData = true,
            ),
          alerts = alerts,
          activities =
            listOf(
              HrActivityItem("act-1", "Rina Kusuma", "Membuat draft kontrak", "PKWT/2027/0204-R1 • Fajar Nugroho", "26 Des 2026 • 16:40"),
              HrActivityItem("act-2", "Dina Aulia", "Menyetujui requisition", "Product Designer (Design System)", "12 Des 2026 • 10:15"),
              HrActivityItem("act-3", "Rina Kusuma", "Memperbarui onboarding", "Rama Putra • 6/8 tahap selesai", "20 Des 2026 • 14:22"),
            ),
          lastUpdatedLabel = "Baru saja • Data Pratinjau",
        )
      )
    }

  override suspend fun searchEmployees(
    context: HrContext,
    query: String,
    departmentFilter: String?,
    branchFilter: String?,
    statusFilter: String?,
    typeFilter: String?,
    contractStatusFilter: ContractStatus?,
    sortByNameAsc: Boolean,
    page: Int,
    pageSize: Int,
  ): Result<HrEmployeePageResult> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.EMPLOYEE_VIEW)) {
        return Result.failure(SecurityException("Izin hr.employee.view diperlukan."))
      }
      val showMasked = context.hasPermission(HrPermissions.EMPLOYEE_SENSITIVE_VIEW_MASKED)
      val scoped =
        employees
          .filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
          .map { if (showMasked) it else it.copy(maskedNik = null, maskedNpwp = null) }
      val depts = scoped.map { it.departmentName }.distinct().sorted()
      val branches = scoped.map { it.branchName }.distinct().sorted()
      val q = query.trim().lowercase()
      val filtered =
        scoped
          .filter { e ->
            (departmentFilter == null || e.departmentName == departmentFilter) &&
              (branchFilter == null || e.branchName == branchFilter) &&
              (statusFilter == null || e.employmentStatus == statusFilter) &&
              (typeFilter == null || e.employmentType == typeFilter) &&
              (contractStatusFilter == null || e.contractStatus == contractStatusFilter) &&
              (q.isEmpty() || e.fullName.lowercase().contains(q) || e.employeeCode.lowercase().contains(q) || e.jobTitle.lowercase().contains(q))
          }
          .let { list -> if (sortByNameAsc) list.sortedBy { it.fullName } else list.sortedByDescending { it.joinDateIso } }
      val to = ((page + 1) * pageSize).coerceAtMost(filtered.size)
      Result.success(HrEmployeePageResult(filtered.subList(0, to), filtered.size, to < filtered.size, depts, branches))
    }

  override suspend fun getEmployeeDetail(context: HrContext, employeeId: String): Result<HrEmployeeDetail> =
    mutex.withLock {
      val emp = employees.firstOrNull { it.id == employeeId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
        ?: return Result.failure(SecurityException("Data karyawan tidak ditemukan dalam scope Anda."))
      val showMasked = context.hasPermission(HrPermissions.EMPLOYEE_SENSITIVE_VIEW_MASKED)
      val safeEmp = if (showMasked) emp else emp.copy(maskedNik = null, maskedNpwp = null)
      Result.success(
        HrEmployeeDetail(
          summary = safeEmp,
          history = if (emp.tenantId == context.tenantId) histories.filter { it.employeeId == employeeId } else emptyList(),
          contracts = contracts.filter { it.employeeId == employeeId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) },
          documents = documents.filter { it.employeeId == employeeId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) },
          activities = listOf(HrActivityItem("a-det-1", "Sistem Pratinjau", "Membuka profil terkelola", emp.fullName, "Baru saja")),
        )
      )
    }

  override suspend fun createEmployee(
    context: HrContext,
    fullName: String,
    employeeCode: String,
    jobTitle: String,
    departmentName: String,
    branchName: String,
    employmentType: String,
    workEmail: String,
  ): Result<HrEmployeeSummary> =
    mutex.withLock {
      val err = HrDomainRules.validateNewEmployee(fullName, employeeCode, jobTitle, workEmail, context)
      if (err != null) return Result.failure(IllegalArgumentException(err))
      val initials = fullName.trim().split(" ").take(2).mapNotNull { it.firstOrNull()?.uppercase() }.joinToString("")
      val created =
        HrEmployeeSummary(
          id = "emp-${System.currentTimeMillis()}",
          tenantId = context.tenantId,
          branchId = context.scopedBranchIds.firstOrNull() ?: "wp-jakarta-hq",
          departmentId = context.scopedDepartmentIds.firstOrNull() ?: "dept-product-design",
          fullName = fullName.trim(),
          initials = initials.ifEmpty { "KR" },
          employeeCode = employeeCode.trim(),
          jobTitle = jobTitle.trim(),
          departmentName = departmentName,
          branchName = branchName,
          managerName = context.actorName,
          employmentStatus = if (employmentType == "Probation") "Probation" else "Aktif",
          employmentType = employmentType,
          contractStatus = ContractStatus.DRAFT,
          joinDateIso = "2026-12-27",
          workEmail = workEmail.trim(),
          workPhone = "-",
          dataQualityIssues = listOf("Dokumen KTP/NPWP belum diunggah"),
        )
      employees.add(0, created)
      Result.success(created)
    }

  override suspend fun getContracts(context: HrContext): Result<List<EmploymentContract>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.CONTRACT_VIEW)) return Result.failure(SecurityException("Izin hr.contract.view diperlukan."))
      Result.success(contracts.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) })
    }

  override suspend fun transitionContractStatus(context: HrContext, contractId: String, nextStatus: ContractStatus): Result<EmploymentContract> =
    mutex.withLock {
      val idx = contracts.indexOfFirst { it.id == contractId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Kontrak tidak ditemukan dalam scope Anda."))
      val err = HrDomainRules.validateContractTransition(contracts[idx].status, nextStatus, context)
      if (err != null) return Result.failure(SecurityException(err))
      val updated = contracts[idx].copy(status = nextStatus, updatedAtLabel = "Baru saja (Pratinjau)")
      contracts[idx] = updated
      Result.success(updated)
    }

  override suspend fun getDocuments(context: HrContext): Result<List<HrDocumentRecord>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.DOCUMENT_VIEW)) return Result.failure(SecurityException("Izin hr.document.view diperlukan."))
      Result.success(documents.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) })
    }

  override suspend fun verifyDocument(context: HrContext, documentId: String, approve: Boolean, rejectionReason: String?): Result<HrDocumentRecord> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.DOCUMENT_VERIFY)) return Result.failure(SecurityException("Izin hr.document.verify diperlukan."))
      val idx = documents.indexOfFirst { it.id == documentId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Dokumen di luar cakupan Anda."))
      val updated =
        documents[idx].copy(
          verificationStatus = if (approve) DocumentVerificationStatus.VERIFIED else DocumentVerificationStatus.REJECTED,
          rejectionReason = if (approve) null else rejectionReason?.ifBlank { "Perlu unggah ulang dokumen yang jelas." },
        )
      documents[idx] = updated
      Result.success(updated)
    }

  override suspend fun getOnboardings(context: HrContext): Result<List<OnboardingProcess>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.ONBOARDING_VIEW)) return Result.failure(SecurityException("Izin hr.onboarding.view diperlukan."))
      Result.success(onboardings.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) })
    }

  override suspend fun toggleOnboardingTask(context: HrContext, processId: String, taskId: String): Result<OnboardingProcess> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.ONBOARDING_MANAGE)) return Result.failure(SecurityException("Izin hr.onboarding.manage diperlukan."))
      val idx = onboardings.indexOfFirst { it.id == processId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Onboarding tidak ditemukan dalam scope Anda."))
      val updatedTasks = onboardings[idx].tasks.map { if (it.id == taskId) it.copy(isCompleted = !it.isCompleted) else it }
      val updated = onboardings[idx].copy(tasks = updatedTasks)
      onboardings[idx] = updated
      Result.success(updated)
    }

  override suspend fun completeOnboarding(context: HrContext, processId: String): Result<OnboardingProcess> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.ONBOARDING_MANAGE)) return Result.failure(SecurityException("Izin hr.onboarding.manage diperlukan."))
      val idx = onboardings.indexOfFirst { it.id == processId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Onboarding tidak ditemukan dalam scope Anda."))
      if (!HrDomainRules.canCompleteOnboarding(onboardings[idx])) {
        return Result.failure(IllegalStateException("Onboarding belum dapat diselesaikan: masih ada task wajib yang belum terpenuhi."))
      }
      val updated = onboardings[idx].copy(status = OnboardingStatus.COMPLETED)
      onboardings[idx] = updated
      Result.success(updated)
    }

  override suspend fun getOffboardings(context: HrContext): Result<List<OffboardingProcess>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.OFFBOARDING_VIEW)) return Result.failure(SecurityException("Izin hr.offboarding.view diperlukan."))
      val canSeeExitNotes = context.hasPermission(HrPermissions.CASE_VIEW_ALL)
      Result.success(
        offboardings
          .filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
          .map { if (canSeeExitNotes) it else it.copy(exitInterviewSummaryRestricted = null) }
      )
    }

  override suspend fun toggleOffboardingTask(context: HrContext, processId: String, taskId: String): Result<OffboardingProcess> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.OFFBOARDING_MANAGE)) return Result.failure(SecurityException("Izin hr.offboarding.manage diperlukan."))
      val idx = offboardings.indexOfFirst { it.id == processId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Offboarding tidak ditemukan dalam scope Anda."))
      val updatedTasks = offboardings[idx].tasks.map { if (it.id == taskId) it.copy(isCompleted = !it.isCompleted) else it }
      val updated = offboardings[idx].copy(tasks = updatedTasks)
      offboardings[idx] = updated
      Result.success(updated)
    }

  override suspend fun getProcessRequests(context: HrContext): Result<List<HrProcessRequest>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.PROCESS_VIEW)) return Result.failure(SecurityException("Izin hr.process.view diperlukan."))
      Result.success(processRequests.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) })
    }

  override suspend fun decideProcessRequest(context: HrContext, requestId: String, action: ApprovalActionType, note: String): Result<HrProcessRequest> =
    mutex.withLock {
      val idx = processRequests.indexOfFirst { it.id == requestId && HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      if (idx < 0) return Result.failure(SecurityException("Permintaan HR tidak ditemukan dalam scope Anda."))
      val err = HrDomainRules.validateHrProcessAction(processRequests[idx], action, context, processedRequestIds)
      if (err != null) return Result.failure(SecurityException(err))
      val nextStatus =
        when (action) {
          ApprovalActionType.APPROVE -> ApprovalDecisionStatus.APPROVED
          ApprovalActionType.REJECT -> ApprovalDecisionStatus.REJECTED
          ApprovalActionType.REQUEST_INFO -> ApprovalDecisionStatus.ACTION_REQUIRED
        }
      val updated = processRequests[idx].copy(status = nextStatus, rejectionReason = if (action == ApprovalActionType.REJECT) note else null, currentStepLabel = "Selesai • ${nextStatus.label} (Pratinjau)")
      processRequests[idx] = updated
      if (action != ApprovalActionType.REQUEST_INFO) processedRequestIds.add(requestId)
      Result.success(updated)
    }

  override suspend fun getRequisitions(context: HrContext): Result<List<HrRequisitionItem>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.RECRUITMENT_VIEW)) return Result.failure(SecurityException("Izin hr.recruitment.view diperlukan."))
      Result.success(requisitions.filter { it.tenantId == context.tenantId })
    }

  override suspend fun decideRequisition(context: HrContext, requisitionId: String, approve: Boolean): Result<HrRequisitionItem> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.RECRUITMENT_APPROVE)) return Result.failure(SecurityException("Izin hr.recruitment.approve diperlukan."))
      val idx = requisitions.indexOfFirst { it.id == requisitionId && it.tenantId == context.tenantId }
      if (idx < 0) return Result.failure(IllegalArgumentException("Requisition tidak ditemukan."))
      val updated =
        requisitions[idx].copy(
          status = if (approve) RequisitionStatus.IN_RECRUITMENT else RequisitionStatus.REJECTED,
          approvalHistoryLabel = "${if (approve) "Disetujui" else "Ditolak"} oleh ${context.actorName} (Pratinjau)",
        )
      requisitions[idx] = updated
      Result.success(updated)
    }

  override suspend fun getHrCases(context: HrContext): Result<List<HrCase>> =
    mutex.withLock {
      Result.success(hrCases.filter { HrDomainRules.canAccessHrCase(it, context) })
    }

  override suspend fun getOrgNodes(context: HrContext): Result<List<HrOrgNode>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.ORG_VIEW)) return Result.failure(SecurityException("Izin hr.org.view diperlukan."))
      if (context.tenantId != tenantId) return Result.success(emptyList())
      Result.success(orgNodes)
    }

  override suspend fun getAnalyticsReports(context: HrContext): Result<List<HrAnalyticsReportItem>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.ANALYTICS_VIEW)) return Result.failure(SecurityException("Izin hr.analytics.view diperlukan."))
      val scoped = employees.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      val scopedDocs = documents.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      val scopedContracts = contracts.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      val scopedOnboardings = onboardings.filter { HrDomainRules.isWithinHrScope(it.tenantId, it.branchId, it.departmentId, context) }
      val docComplete = HrDomainRules.calculateDocumentCompletenessPercent(scopedDocs.count { it.verificationStatus == DocumentVerificationStatus.VERIFIED }, scopedDocs.size)
      Result.success(
        listOf(
          HrAnalyticsReportItem("an-hc", "Employee Headcount", "${scoped.size}", "Des 2026", "Jumlah seluruh karyawan dalam cakupan perusahaan/cabang.", "Pratinjau Lokal"),
          HrAnalyticsReportItem("an-type", "Distribusi PKWTT vs PKWT", "${scoped.count { it.employmentType == "PKWTT" }} : ${scoped.count { it.employmentType == "PKWT" }}", "Des 2026", "Perbandingan status perjanjian kerja aktif.", "Pratinjau Lokal"),
          HrAnalyticsReportItem("an-doc", "Document Completeness", docComplete?.let { "$it%" } ?: "Not Available", "Des 2026", "Persentase dokumen terverifikasi terhadap total dokumen wajib.", "Pratinjau Lokal", docComplete != null),
          HrAnalyticsReportItem("an-ctr", "Contract Expiration", "${scopedContracts.count { it.status == ContractStatus.EXPIRING_SOON }} kontrak", "30 hari ke depan", "Kontrak aktif yang mendekati tanggal berakhir.", "Pratinjau Lokal"),
          HrAnalyticsReportItem("an-onb", "Onboarding Completion", "${scopedOnboardings.firstOrNull()?.progressPercent ?: 0}%", "Des 2026", "Rata-rata penyelesaian task onboarding aktif.", "Pratinjau Lokal"),
          HrAnalyticsReportItem("an-sla", "HR Process Turnaround", "Not Available", "Des 2026", "Memerlukan timestamp persetujuan server Supabase live.", "Menunggu backend live", false),
        )
      )
    }

  override suspend fun getRegulatoryReferences(context: HrContext): Result<List<RegulatoryReference>> =
    mutex.withLock {
      if (!context.hasPermission(HrPermissions.REGULATORY_VIEW)) return Result.failure(SecurityException("Izin hr.regulatory.view diperlukan."))
      Result.success(regulatoryRefs)
    }
}
