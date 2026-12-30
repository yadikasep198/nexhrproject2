package com.example.feature.profile.data

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.attendance.domain.SyncStatus
import com.example.feature.profile.domain.ActiveDeviceSession
import com.example.feature.profile.domain.BenefitCategory
import com.example.feature.profile.domain.BenefitRepository
import com.example.feature.profile.domain.ChangeRequestStatus
import com.example.feature.profile.domain.DirectoryPageResult
import com.example.feature.profile.domain.DirectoryRepository
import com.example.feature.profile.domain.DocumentCategory
import com.example.feature.profile.domain.DocumentRepository
import com.example.feature.profile.domain.DocumentStatus
import com.example.feature.profile.domain.EmergencyContactChangeRequest
import com.example.feature.profile.domain.EmployeeActivity
import com.example.feature.profile.domain.EmployeeBenefit
import com.example.feature.profile.domain.EmployeeDirectoryItem
import com.example.feature.profile.domain.EmployeeDocument
import com.example.feature.profile.domain.EmployeeEmergencyContact
import com.example.feature.profile.domain.EmployeeEmployment
import com.example.feature.profile.domain.EmployeeProfileData
import com.example.feature.profile.domain.EmployeeSettings
import com.example.feature.profile.domain.EmploymentHistoryItem
import com.example.feature.profile.domain.OrgRelation
import com.example.feature.profile.domain.OrganizationNode
import com.example.feature.profile.domain.ProfileRepository
import com.example.feature.profile.domain.ProfileSecurityRules
import com.example.feature.profile.domain.SettingsRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Honest local Preview repositories for PHASE UI-01F Profile modules.
 * Clearly flagged as local preview — NOT live Supabase or BPJS API data.
 */
class PreviewProfileRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
) : ProfileRepository {
  private val mutex = Mutex()
  private val changeRequests = mutableListOf<EmergencyContactChangeRequest>()

  private val profile =
    EmployeeProfileData(
      id = employeeId,
      tenantId = tenantId,
      nip = "NXR-2023-0142",
      fullName = "Budi Santoso",
      initials = "BS",
      position = "Senior Product Designer",
      employmentStatus = "PKWTT",
      departmentId = "dept-product-design",
      departmentName = "Produk & Desain",
      branchId = "wp-jakarta-hq",
      branchName = "Jakarta HQ",
      workEmail = "budi.santoso@nusantaradigital.id",
      workPhone = "+62 812-••••-9810",
      directManagerName = "Siti Rahmawati",
      joinDateLabel = "14 Agu 2023",
      tenureLabel = "3 tahun 4 bulan",
      isPreviewData = true,
    )

  private val employment =
    EmployeeEmployment(
      companyName = "PT Nusantara Digital Grup",
      employeeCode = "NXR-2023-0142",
      employmentType = "PKWTT (Karyawan Tetap)",
      contractPeriodLabel = "Permanen (aktif sejak 14 Agu 2023)",
      departmentName = "Produk & Desain",
      divisionName = "Digital Experience",
      positionName = "Senior Product Designer",
      gradeLevel = "Level 4 • IC Senior",
      branchName = "Jakarta HQ — Menara Sudirman",
      workScheduleLabel = "Shift Reguler • 09:00–17:30 WIB",
      directManagerName = "Siti Rahmawati (Head of Product Design)",
      joinDateLabel = "14 Agustus 2023",
      probationEndLabel = "Selesai (14 Nov 2023)",
      maskedTaxId = ProfileSecurityRules.maskSensitiveIdentifier("84.219.332.1-012.000"),
      maskedBankAccount = "BCA • " + ProfileSecurityRules.maskSensitiveIdentifier("5270841129"),
    )

  private val history =
    listOf(
      EmploymentHistoryItem(
        id = "eh-1",
        effectiveDateLabel = "01 Jan 2025",
        title = "Promosi Jabatan",
        description = "Product Designer → Senior Product Designer (Produk & Desain)",
        statusLabel = "Aktif",
      ),
      EmploymentHistoryItem(
        id = "eh-2",
        effectiveDateLabel = "14 Nov 2023",
        title = "Pengangkatan Karyawan Tetap (PKWTT)",
        description = "Lulus masa percobaan 3 bulan dengan penilaian Memuaskan.",
        statusLabel = "Selesai",
      ),
      EmploymentHistoryItem(
        id = "eh-3",
        effectiveDateLabel = "14 Agu 2023",
        title = "Bergabung dengan PT Nusantara Digital Grup",
        description = "Penempatan awal: Jakarta HQ • Departemen Produk & Desain.",
        statusLabel = "Tercatat",
      ),
    )

  private val emergencyContacts =
    listOf(
      EmployeeEmergencyContact(
        id = "ec-1",
        tenantId = tenantId,
        employeeId = employeeId,
        fullName = "Rina Wijaya",
        relationship = "Istri",
        phoneNumber = "+62 813-••••-4421",
        alternatePhone = "+62 21-••••-0922",
        city = "Jakarta Selatan",
        isPrimary = true,
        verificationStatus = "Terverifikasi HR",
      )
    )

  private val activityLogs =
    listOf(
      EmployeeActivity(
        id = "act-1",
        tenantId = tenantId,
        employeeId = employeeId,
        actionTitle = "Sesi Pratinjau Aktif",
        description = "Aplikasi dijalankan dalam mode pratinjau lokal tanpa token Supabase.",
        categoryLabel = "Keamanan",
        timestampLabel = "Hari ini • 09:00 WIB",
        deviceInfoLabel = "Android • Sesi Saat Ini",
      ),
      EmployeeActivity(
        id = "act-2",
        tenantId = tenantId,
        employeeId = employeeId,
        actionTitle = "Pengajuan Cuti Tahunan",
        description = "Mengajukan cuti 29–31 Des 2026 (3 hari kerja) ke Siti Rahmawati.",
        categoryLabel = "Cuti",
        timestampLabel = "26 Des 2026 • 14:22 WIB",
        deviceInfoLabel = "Android Mobile",
      ),
      EmployeeActivity(
        id = "act-3",
        tenantId = tenantId,
        employeeId = employeeId,
        actionTitle = "Pengajuan Lembur Disetujui",
        description = "Lembur 22 Des 2026 (2j 30m) disetujui atasan langsung.",
        categoryLabel = "Lembur",
        timestampLabel = "23 Des 2026 • 09:18 WIB",
        deviceInfoLabel = "Sistem Workflow",
      ),
      EmployeeActivity(
        id = "act-4",
        tenantId = tenantId,
        employeeId = employeeId,
        actionTitle = "Unduhan Dokumen Slip Gaji",
        description = "Akses Slip Gaji November 2026 (audit tercatat).",
        categoryLabel = "Dokumen",
        timestampLabel = "28 Nov 2026 • 10:04 WIB",
        deviceInfoLabel = "Android Mobile",
      ),
    )

  override suspend fun getProfile(): Result<EmployeeProfileData> = Result.success(profile)
  override suspend fun getEmploymentDetails(): Result<EmployeeEmployment> = Result.success(employment)
  override suspend fun getEmploymentHistory(): Result<List<EmploymentHistoryItem>> = Result.success(history)
  override suspend fun getEmergencyContacts(): Result<List<EmployeeEmergencyContact>> = Result.success(emergencyContacts)
  override suspend fun getPendingEmergencyChangeRequests(): Result<List<EmergencyContactChangeRequest>> =
    mutex.withLock { Result.success(changeRequests.toList()) }

  override suspend fun submitEmergencyContactChange(
    fullName: String,
    relationship: String,
    phoneNumber: String,
    city: String,
    reason: String,
  ): Result<EmergencyContactChangeRequest> {
    val err = ProfileSecurityRules.validateEmergencyContactChange(fullName, relationship, phoneNumber, city, reason)
    if (err != null) return Result.failure(IllegalArgumentException(err))
    return mutex.withLock {
      val req =
        EmergencyContactChangeRequest(
          id = "ecr-${System.currentTimeMillis()}",
          tenantId = tenantId,
          employeeId = employeeId,
          fullName = fullName.trim(),
          relationship = relationship.trim(),
          phoneNumber = ProfileSecurityRules.maskSensitiveIdentifier(phoneNumber),
          city = city.trim(),
          reason = reason.trim(),
          status = ChangeRequestStatus.PENDING_HR,
          submittedAtLabel = "Baru saja • Pratinjau",
          syncStatus = SyncStatus.PENDING,
        )
      changeRequests.add(0, req)
      Result.success(req)
    }
  }

  override suspend fun getActivityLogs(): Result<List<EmployeeActivity>> = Result.success(activityLogs)
}

class PreviewDirectoryRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
) : DirectoryRepository {
  private val allDirectoryItems =
    listOf(
      EmployeeDirectoryItem("d-1", tenantId, "Siti Rahmawati", "SR", "Head of Product Design", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "siti.rahmawati@nusantaradigital.id", "Ext. 201"),
      EmployeeDirectoryItem("d-2", tenantId, "Budi Santoso", "BS", "Senior Product Designer", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "budi.santoso@nusantaradigital.id", "Ext. 204"),
      EmployeeDirectoryItem("d-3", tenantId, "Nadya Putri", "NP", "Product Designer", "dept-product-design", "Produk & Desain", "wp-jakarta-hq", "Jakarta HQ", "nadya.putri@nusantaradigital.id", "Ext. 208"),
      EmployeeDirectoryItem("d-4", tenantId, "Fajar Nugroho", "FN", "UX Researcher", "dept-product-design", "Produk & Desain", "wp-bandung-hub", "Bandung Hub", "fajar.nugroho@nusantaradigital.id", "Ext. 302"),
      EmployeeDirectoryItem("d-5", tenantId, "Dina Aulia", "DA", "HR Manager", "dept-hr", "People & Culture", "wp-jakarta-hq", "Jakarta HQ", "dina.aulia@nusantaradigital.id", "Ext. 101"),
      EmployeeDirectoryItem("d-6", tenantId, "Reza Pratama", "RP", "Payroll Specialist", "dept-finance", "Finance & Payroll", "wp-jakarta-hq", "Jakarta HQ", "reza.pratama@nusantaradigital.id", "Ext. 115"),
      EmployeeDirectoryItem("d-7", tenantId, "Raka Wijaya", "RW", "Android Engineer", "dept-engineering", "Engineering", "wp-bandung-hub", "Bandung Hub", "raka.wijaya@nusantaradigital.id", "Ext. 318"),
      EmployeeDirectoryItem("d-8", tenantId, "Tania Kusuma", "TK", "QA Automation Engineer", "dept-engineering", "Engineering", "wp-surabaya", "Surabaya Office", "tania.kusuma@nusantaradigital.id", "Ext. 405"),
      // Cross-tenant record intentionally included to verify strict tenant isolation filter!
      EmployeeDirectoryItem("d-foreign", "tenant-other-999", "Akun Tenant Lain", "AT", "Confidential", "dept-other", "Other", "wp-other", "Other", "foreign@other.id", "Ext. 999"),
    )

  private val orgNodes =
    listOf(
      OrganizationNode("o-1", tenantId, "Siti Rahmawati", "SR", "Head of Product Design", "Produk & Desain", "Jakarta HQ", OrgRelation.MANAGER),
      OrganizationNode("o-2", tenantId, "Budi Santoso", "BS", "Senior Product Designer", "Produk & Desain", "Jakarta HQ", OrgRelation.SELF),
      OrganizationNode("o-3", tenantId, "Fajar Nugroho", "FN", "UX Researcher", "Produk & Desain", "Bandung Hub", OrgRelation.PEER),
      OrganizationNode("o-4", tenantId, "Nadya Putri", "NP", "Product Designer", "Produk & Desain", "Jakarta HQ", OrgRelation.DIRECT_REPORT),
      OrganizationNode("o-foreign", "tenant-other-999", "Tenant Lain", "TL", "External", "Other", "Other", OrgRelation.PEER),
    )

  override suspend fun searchDirectory(
    tenantId: String,
    query: String,
    departmentId: String?,
    branchId: String?,
    page: Int,
    pageSize: Int,
  ): Result<DirectoryPageResult> {
    val tenantScoped = ProfileSecurityRules.filterDirectoryForTenant(allDirectoryItems, tenantId)
    val depts = tenantScoped.map { it.departmentId to it.departmentName }.distinct().sortedBy { it.second }
    val branches = tenantScoped.map { it.branchId to it.branchName }.distinct().sortedBy { it.second }
    val q = query.trim().lowercase()
    val filtered =
      tenantScoped.filter { item ->
        (departmentId == null || item.departmentId == departmentId) &&
          (branchId == null || item.branchId == branchId) &&
          (q.isEmpty() ||
            item.fullName.lowercase().contains(q) ||
            item.position.lowercase().contains(q) ||
            item.departmentName.lowercase().contains(q) ||
            item.branchName.lowercase().contains(q))
      }
    val to = ((page + 1) * pageSize).coerceAtMost(filtered.size)
    return Result.success(
      DirectoryPageResult(
        items = filtered.subList(0, to),
        totalCount = filtered.size,
        hasMore = to < filtered.size,
        availableDepartments = depts,
        availableBranches = branches,
      )
    )
  }

  override suspend fun getOrganizationStructure(tenantId: String): Result<List<OrganizationNode>> =
    Result.success(ProfileSecurityRules.filterOrgNodesForTenant(orgNodes, tenantId))
}

class PreviewDocumentRepository(
  private val tenantId: String = AttendancePreviewSeed.TENANT_ID,
  private val employeeId: String = AttendancePreviewSeed.EMPLOYEE_ID,
) : DocumentRepository {
  private val documents =
    listOf(
      EmployeeDocument("doc-1", tenantId, employeeId, "Perjanjian Kerja PKWTT", DocumentCategory.EMPLOYMENT_CONTRACT, "14 Agu 2023", null, DocumentStatus.ACTIVE, "1.2 MB", "employee-docs-private", "$tenantId/$employeeId/pkwtt_2023.pdf", true),
      EmployeeDocument("doc-2", tenantId, employeeId, "Kartu NPWP Digital", DocumentCategory.TAX_NPWP, "05 Jan 2023", null, DocumentStatus.ACTIVE, "320 KB", "employee-docs-private", "$tenantId/$employeeId/npwp.pdf", true),
      EmployeeDocument("doc-3", tenantId, employeeId, "Kartu Kepesertaan BPJS Kesehatan", DocumentCategory.BPJS, "01 Sep 2023", null, DocumentStatus.ACTIVE, "280 KB", "employee-docs-private", "$tenantId/$employeeId/bpjs_kes.pdf", true),
      EmployeeDocument("doc-4", tenantId, employeeId, "Sertifikat Google UX Design", DocumentCategory.CERTIFICATE, "10 Mei 2024", "10 Mei 2027", DocumentStatus.EXPIRING_SOON, "950 KB", "employee-docs-private", "$tenantId/$employeeId/cert_ux.pdf", true, "Perpanjang sebelum Mei 2027"),
      EmployeeDocument("doc-5", tenantId, employeeId, "Referensi Slip Gaji Des 2026", DocumentCategory.PAYSLIP_REFERENCE, "25 Des 2026", null, DocumentStatus.ACTIVE, "180 KB", "payroll-private", "$tenantId/$employeeId/payslip_2026_12.pdf", true),
      EmployeeDocument("doc-6", tenantId, employeeId, "KTP Elektronik (Terbatas)", DocumentCategory.IDENTITY_RESTRICTED, "12 Mar 2022", null, DocumentStatus.ACTIVE, "540 KB", "identity-private", "$tenantId/$employeeId/ktp_masked.pdf", true),
      EmployeeDocument("doc-7", tenantId, employeeId, "Surat Keterangan Kerja", DocumentCategory.HR_LETTER, "02 Nov 2025", "02 Nov 2026", DocumentStatus.EXPIRED, "210 KB", "employee-docs-private", "$tenantId/$employeeId/skk_2025.pdf", true, "Masa berlaku berakhir, ajukan surat baru bila perlu"),
      EmployeeDocument("doc-8", tenantId, null, "Peraturan Perusahaan 2026", DocumentCategory.COMPANY_POLICY, "01 Jan 2026", "31 Des 2026", DocumentStatus.ACTIVE, "2.4 MB", "company-policies", "$tenantId/policies/pp_2026.pdf", false),
      // Unauthorized foreign document to verify access guard!
      EmployeeDocument("doc-foreign", "tenant-other-999", "emp-other", "Dokumen Tenant Lain", DocumentCategory.HR_LETTER, "01 Jan 2026", null, DocumentStatus.ACTIVE, "100 KB", "employee-docs-private", "foreign/doc.pdf", true),
    )

  override suspend fun getDocumentsForEmployee(
    tenantId: String,
    employeeId: String,
    category: DocumentCategory?,
    query: String,
    onlyExpiring: Boolean,
  ): Result<List<EmployeeDocument>> {
    val q = query.trim().lowercase()
    val allowed =
      documents.filter { doc ->
        ProfileSecurityRules.canAccessDocument(doc, tenantId, employeeId) &&
          (category == null || doc.category == category) &&
          (!onlyExpiring || doc.status == DocumentStatus.EXPIRING_SOON || doc.status == DocumentStatus.EXPIRED) &&
          (q.isEmpty() || doc.title.lowercase().contains(q) || doc.category.label.lowercase().contains(q))
      }
    return Result.success(allowed)
  }

  override suspend fun requestSignedDownloadUrl(document: EmployeeDocument): Result<String> =
    Result.failure(
      IllegalStateException("Pratinjau lokal: Signed URL Supabase Storage belum aktif. Dokumen '${document.title}' terlindungi bucket privat '${document.storageBucket}'.")
    )
}

class PreviewBenefitRepository : BenefitRepository {
  override suspend fun getBenefits(tenantId: String, employeeId: String): Result<List<EmployeeBenefit>> =
    Result.success(
      listOf(
        EmployeeBenefit(
          id = "ben-1",
          tenantId = tenantId,
          employeeId = employeeId,
          title = "BPJS Kesehatan",
          category = BenefitCategory.BPJS_KESEHATAN,
          providerName = "BPJS Kesehatan RI",
          statusLabel = "Aktif • Kelas 1",
          coverageLabel = "Peserta + 1 Tanggungan",
          maskedMembershipNumber = ProfileSecurityRules.maskSensitiveIdentifier("0001849203841"),
          remainingBalanceLabel = null,
          notes = "Data pratinjau lokal. Integrasi API BPJS Kesehatan live belum aktif.",
        ),
        EmployeeBenefit(
          id = "ben-2",
          tenantId = tenantId,
          employeeId = employeeId,
          title = "BPJS Ketenagakerjaan",
          category = BenefitCategory.BPJS_KETENAGAKERJAAN,
          providerName = "BPJS Ketenagakerjaan",
          statusLabel = "Aktif • 4 Program",
          coverageLabel = "JHT, JP, JKK, JKM",
          maskedMembershipNumber = ProfileSecurityRules.maskSensitiveIdentifier("23041982014"),
          remainingBalanceLabel = "Saldo JHT disembunyikan hingga verifikasi server",
          notes = "Nomor kepesertaan disamarkan sesuai prinsip perlindungan data UU PDP.",
        ),
        EmployeeBenefit(
          id = "ben-3",
          tenantId = tenantId,
          employeeId = employeeId,
          title = "Asuransi Rawat Jalan",
          category = BenefitCategory.HEALTH_INSURANCE,
          providerName = "Asuransi Rekanan Perusahaan",
          statusLabel = "Aktif",
          coverageLabel = "Plafon Rp 8.000.000 / tahun",
          maskedMembershipNumber = ProfileSecurityRules.maskSensitiveIdentifier("POL-9928172"),
          remainingBalanceLabel = "Sisa pratinjau: Rp 6.250.000",
          notes = "Klaim dilakukan maksimal 14 hari kalender sejak tanggal kuitansi.",
        ),
        EmployeeBenefit(
          id = "ben-4",
          tenantId = tenantId,
          employeeId = employeeId,
          title = "Tunjangan Kacamata",
          category = BenefitCategory.ALLOWANCE,
          providerName = "Program Internal Perusahaan",
          statusLabel = "Tersedia",
          coverageLabel = "Plafon Rp 1.500.000 / 2 tahun",
          maskedMembershipNumber = null,
          remainingBalanceLabel = "Dapat diajukan melalui modul Klaim",
          notes = "Berlaku untuk karyawan tetap (PKWTT) dengan masa kerja minimal 1 tahun.",
        ),
        EmployeeBenefit(
          id = "ben-5",
          tenantId = tenantId,
          employeeId = employeeId,
          title = "Fasilitas Perangkat Kerja",
          category = BenefitCategory.FACILITY,
          providerName = "IT Asset Management",
          statusLabel = "Dipinjamkan",
          coverageLabel = "Laptop Kerja & Monitor Eksternal",
          maskedMembershipNumber = ProfileSecurityRules.maskSensitiveIdentifier("AST-NXR-0419"),
          remainingBalanceLabel = "Wajib dikembalikan saat offboarding",
          notes = "Dilaporkan melalui tim IT Support jika terdapat kerusakan perangkat.",
        ),
      )
    )
}

class PreviewSettingsRepository : SettingsRepository {
  private var settings = EmployeeSettings()
  private val sessions =
    listOf(
      ActiveDeviceSession("ses-1", "Perangkat Ini (Android)", "Android • NexHR Mobile", "Aktif sekarang", "Jakarta, Indonesia", true),
      ActiveDeviceSession("ses-2", "Chrome Web Browser", "Web Desktop • Portal Karyawan", "26 Des 2026 • 16:40", "Jakarta, Indonesia", false),
    )

  override suspend fun getSettings(): Result<EmployeeSettings> = Result.success(settings)
  override suspend fun updateSettings(settings: EmployeeSettings): Result<EmployeeSettings> {
    this.settings = settings
    return Result.success(settings)
  }
  override suspend fun getActiveSessions(): Result<List<ActiveDeviceSession>> = Result.success(sessions)
}
