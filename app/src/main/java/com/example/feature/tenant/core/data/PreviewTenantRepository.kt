package com.example.feature.tenant.core.data

import com.example.feature.tenant.core.domain.ActiveSessionItem
import com.example.feature.tenant.core.domain.AlertSeverity
import com.example.feature.tenant.core.domain.BillingInvoice
import com.example.feature.tenant.core.domain.BranchConfig
import com.example.feature.tenant.core.domain.CompanyPolicyItem
import com.example.feature.tenant.core.domain.CompanyProfile
import com.example.feature.tenant.core.domain.IntegrationItem
import com.example.feature.tenant.core.domain.IntegrationStatus
import com.example.feature.tenant.core.domain.InvitationStatus
import com.example.feature.tenant.core.domain.InvoiceStatus
import com.example.feature.tenant.core.domain.OwnershipTransferRequest
import com.example.feature.tenant.core.domain.PrivacyRequestItem
import com.example.feature.tenant.core.domain.PrivacyRequestStatus
import com.example.feature.tenant.core.domain.PrivacyRequestType
import com.example.feature.tenant.core.domain.RetentionPolicyItem
import com.example.feature.tenant.core.domain.SecurityEventItem
import com.example.feature.tenant.core.domain.SecuritySettings
import com.example.feature.tenant.core.domain.SubscriptionPlan
import com.example.feature.tenant.core.domain.SubscriptionStatus
import com.example.feature.tenant.core.domain.SubscriptionSummary
import com.example.feature.tenant.core.domain.TenantAlertItem
import com.example.feature.tenant.core.domain.TenantAuditLogEntry
import com.example.feature.tenant.core.domain.TenantContext
import com.example.feature.tenant.core.domain.TenantDashboardData
import com.example.feature.tenant.core.domain.TenantDomainRules
import com.example.feature.tenant.core.domain.TenantModuleItem
import com.example.feature.tenant.core.domain.TenantPermissions
import com.example.feature.tenant.core.domain.TenantRepository
import com.example.feature.tenant.core.domain.TenantRoleDefinition
import com.example.feature.tenant.core.domain.TenantUserRecord
import com.example.feature.tenant.core.domain.TenantUserStatus
import com.example.feature.tenant.core.domain.TransferStatus
import com.example.feature.tenant.core.domain.UsageMetric
import com.example.feature.tenant.core.domain.UserInvitation

/**
 * In-memory synthetic preview repository for UI-06 Tenant Owner / Admin.
 * Contains explicit cross-tenant records (`tenant-other-999`) to verify isolation guards.
 * Commercial pricing, payment gateways, external integrations, and live RPC execution are
 * transparently marked as synthetic / Not Configured / BLOCKED until Supabase live is connected.
 */
class PreviewTenantRepository(
  private val primaryTenantId: String = "tenant-nex-demo",
) : TenantRepository {

  private var company =
    CompanyProfile(
      id = "comp-nex-001",
      tenantId = primaryTenantId,
      legalName = "PT NexHR Nusantara Teknologi",
      displayName = "PT NexHR Nusantara",
      npwpMasked = "01.234.•••.•-012.000",
      industry = "Teknologi & Layanan Digital",
      headquartersAddress = "Jl. Jend. Sudirman Kav. 52-53, Jakarta Selatan",
      phone = "+62 21 5000 0142",
      contactEmail = "admin@nexhr-demo.local",
      timezone = "Asia/Jakarta (WIB)",
      currency = "IDR",
      locale = "id-ID",
      effectiveDate = "2026-01-01",
      version = 3,
      isPrimaryEntity = true,
    )

  private val branches =
    mutableListOf(
      BranchConfig(
        id = "wp-jakarta-hq",
        tenantId = primaryTenantId,
        companyId = "comp-nex-001",
        code = "JKT-HQ",
        name = "Jakarta HQ (SCBD)",
        address = "Jl. Jend. Sudirman Kav. 52-53, Senayan",
        city = "Jakarta Selatan",
        timezone = "WIB",
        latitude = -6.2250,
        longitude = 106.8095,
        geofenceRadiusMeters = 150,
        employeeCount = 112,
        isHeadquarters = true,
        isActive = true,
        effectiveDate = "2026-01-01",
      ),
      BranchConfig(
        id = "wp-bandung-hub",
        tenantId = primaryTenantId,
        companyId = "comp-nex-001",
        code = "BDG-HUB",
        name = "Bandung Tech Hub",
        address = "Jl. Ir. H. Juanda No. 108, Dago",
        city = "Bandung",
        timezone = "WIB",
        latitude = -6.8915,
        longitude = 107.6107,
        geofenceRadiusMeters = 120,
        employeeCount = 46,
        isHeadquarters = false,
        isActive = true,
        effectiveDate = "2026-03-01",
      ),
      BranchConfig(
        id = "wp-other-tenant",
        tenantId = "tenant-other-999",
        companyId = "comp-other-999",
        code = "EXT-999",
        name = "Cabang Tenant Lain (Isolated)",
        address = "Terisolasi",
        city = "Surabaya",
        timezone = "WIB",
        latitude = -7.2575,
        longitude = 112.7521,
        geofenceRadiusMeters = 100,
        employeeCount = 99,
        isHeadquarters = true,
        isActive = true,
        effectiveDate = "2026-01-01",
      ),
    )

  private val users =
    mutableListOf(
      TenantUserRecord(
        id = "usr-owner-01",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0001",
        fullName = "Rendra Kusuma",
        email = "rendra.owner@nexhr-demo.local",
        departmentName = "Direksi",
        branchId = "wp-jakarta-hq",
        branchName = "Jakarta HQ (SCBD)",
        roleCode = "TENANT_OWNER",
        roleLabel = "Tenant Owner",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = true,
        isPrimaryOwner = true,
        lastActiveLabel = "Aktif sekarang",
      ),
      TenantUserRecord(
        id = "usr-admin-01",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0005",
        fullName = "Nadia Larasati",
        email = "nadia.admin@nexhr-demo.local",
        departmentName = "Operasional & IT",
        branchId = "wp-jakarta-hq",
        branchName = "Jakarta HQ (SCBD)",
        roleCode = "TENANT_ADMIN",
        roleLabel = "Tenant Admin",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = true,
        lastActiveLabel = "12 menit lalu",
      ),
      TenantUserRecord(
        id = "usr-hr-01",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0018",
        fullName = "Ratna Dewi",
        email = "ratna.hr@nexhr-demo.local",
        departmentName = "People & Culture",
        branchId = "wp-jakarta-hq",
        branchName = "Jakarta HQ (SCBD)",
        roleCode = "HR_MANAGER",
        roleLabel = "HR Manager",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = true,
        lastActiveLabel = "25 menit lalu",
      ),
      TenantUserRecord(
        id = "usr-pay-01",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0022",
        fullName = "Maya Wijaya",
        email = "maya.payroll@nexhr-demo.local",
        departmentName = "Finance & Payroll",
        branchId = "wp-jakarta-hq",
        branchName = "Jakarta HQ (SCBD)",
        roleCode = "PAYROLL_ADMIN",
        roleLabel = "Payroll Admin",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = false,
        lastActiveLabel = "1 jam lalu",
      ),
      TenantUserRecord(
        id = "usr-emp-0142",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0142",
        fullName = "Budi Santoso",
        email = "budi.santoso@nexhr-demo.local",
        departmentName = "Engineering",
        branchId = "wp-bandung-hub",
        branchName = "Bandung Tech Hub",
        roleCode = "EMPLOYEE",
        roleLabel = "Employee",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = false,
        lastActiveLabel = "2 jam lalu",
      ),
      TenantUserRecord(
        id = "usr-susp-01",
        tenantId = primaryTenantId,
        employeeCode = "NEX-0199",
        fullName = "Bagas Mahendra",
        email = "bagas.m@nexhr-demo.local",
        departmentName = "Sales",
        branchId = "wp-bandung-hub",
        branchName = "Bandung Tech Hub",
        roleCode = "EMPLOYEE",
        roleLabel = "Employee",
        status = TenantUserStatus.SUSPENDED,
        mfaEnabled = false,
        lastActiveLabel = "14 hari lalu",
      ),
      TenantUserRecord(
        id = "usr-other-tenant",
        tenantId = "tenant-other-999",
        employeeCode = "EXT-001",
        fullName = "Pengguna Tenant Lain",
        email = "secret@other-tenant.local",
        departmentName = "External",
        branchId = "wp-other-tenant",
        branchName = "Cabang Tenant Lain",
        roleCode = "TENANT_OWNER",
        roleLabel = "Tenant Owner",
        status = TenantUserStatus.ACTIVE,
        mfaEnabled = true,
        isPrimaryOwner = true,
        lastActiveLabel = "Terisolasi",
      ),
    )

  private val invitations =
    mutableListOf(
      UserInvitation(
        id = "inv-pending-01",
        tenantId = primaryTenantId,
        email = "dimas.finance@nexhr-demo.local",
        fullName = "Dimas Saputra",
        roleCode = "FINANCE",
        roleLabel = "Finance",
        branchId = "wp-jakarta-hq",
        branchName = "Jakarta HQ (SCBD)",
        status = InvitationStatus.PENDING,
        expiresAtLabel = "2026-12-30 23:59 WIB",
        invitedByName = "Rendra Kusuma",
        resendCount = 0,
      ),
      UserInvitation(
        id = "inv-expired",
        tenantId = primaryTenantId,
        email = "farah.ops@nexhr-demo.local",
        fullName = "Farah Amalia",
        roleCode = "SUPERVISOR",
        roleLabel = "Supervisor",
        branchId = "wp-bandung-hub",
        branchName = "Bandung Tech Hub",
        status = InvitationStatus.EXPIRED,
        expiresAtLabel = "2026-12-10 23:59 WIB",
        invitedByName = "Nadia Larasati",
        resendCount = 1,
        isExpiredByClock = true,
      ),
    )

  private val roles =
    mutableListOf(
      TenantRoleDefinition("role-emp", primaryTenantId, "EMPLOYEE", "Employee", "Layanan mandiri absensi, cuti, slip gaji pribadi, dan profil.", true, 128, setOf("employee.self_service"), "Diri sendiri"),
      TenantRoleDefinition("role-sup", primaryTenantId, "SUPERVISOR", "Supervisor", "Operasional tim, jadwal shift, lembur, dan persetujuan lini 1.", true, 14, setOf("supervisor.team.view", "supervisor.approval.act"), "Tim langsung"),
      TenantRoleDefinition("role-mgr", primaryTenantId, "DEPARTMENT_MANAGER", "Department Manager", "Kinerja departemen, OKR, perencanaan tenaga kerja, dan izin lintas tim.", true, 6, setOf("manager.dept.view", "manager.okr.manage"), "Departemen"),
      TenantRoleDefinition("role-hr-adm", primaryTenantId, "HR_ADMIN", "HR Admin", "Administrasi data karyawan, kontrak, dokumen, onboarding/offboarding.", true, 3, setOf("hr.employee.manage", "hr.contract.manage"), "Cabang / Perusahaan"),
      TenantRoleDefinition("role-hr-mgr", primaryTenantId, "HR_MANAGER", "HR Manager", "Kebijakan SDM, kasus hubungan industrial, dan approval HR strategis.", true, 2, setOf("hr.policy.manage", "hr.case.manage"), "Perusahaan"),
      TenantRoleDefinition("role-pay", primaryTenantId, "PAYROLL_ADMIN", "Payroll Admin", "Pembuat kalkulasi gaji, komponen, dan profil pajak/BPJS (tanpa approve akhir).", true, 2, setOf("payroll.calculate", "payroll.component.manage"), "Perusahaan"),
      TenantRoleDefinition("role-fin", primaryTenantId, "FINANCE", "Finance", "Checker/approver penggajian, konfirmasi transfer manual, dan laporan jurnal.", true, 2, setOf("payroll.approve", "payroll.report.export"), "Perusahaan"),
      TenantRoleDefinition("role-t-adm", primaryTenantId, "TENANT_ADMIN", "Tenant Admin", "Pengaturan operasional cabang, pengguna, kebijakan, dan pemantauan audit.", true, 1, TenantPermissions.defaultTenantAdminPermissions, "Tenant"),
      TenantRoleDefinition("role-t-own", primaryTenantId, "TENANT_OWNER", "Tenant Owner", "Otoritas tertinggi pelanggan: langganan, billing, keamanan, entitlement, & transfer owner.", true, 1, TenantPermissions.defaultTenantOwnerPermissions, "Tenant penuh"),
    )

  private val plans =
    listOf(
      SubscriptionPlan("starter", "Starter Foundation", "Usaha Berkembang", 50, 2, 10, "Hubungi Sales / Backend", setOf("core_hr", "attendance", "leave")),
      SubscriptionPlan("business", "Business Suite", "Menengah", 250, 10, 100, "Hubungi Sales / Backend", setOf("core_hr", "attendance", "leave", "performance", "payroll")),
      SubscriptionPlan("enterprise", "Enterprise Custom", "Skala Besar", 2000, 50, 1000, "Hubungi Sales / Backend", setOf("core_hr", "attendance", "leave", "performance", "payroll", "analytics")),
    )

  private val subscription =
    SubscriptionSummary(
      id = "sub-nex-001",
      tenantId = primaryTenantId,
      planCode = "business",
      planName = "Business Suite (Fondasi Preview)",
      status = SubscriptionStatus.ACTIVE,
      billingCycleLabel = "Tahunan (Placeholder)",
      renewalDateLabel = "2027-01-01",
      trialEndsLabel = null,
      entitledModules = setOf("core_hr", "attendance", "leave", "performance", "payroll"),
      activeSeats = 158,
      maxSeats = 250,
      paymentGatewayStatus = "Not Configured (Backend / Web Billing)",
    )

  private val invoices =
    listOf(
      BillingInvoice("inv-bill-2026-12", primaryTenantId, "INV/NEX/2026/12/001", "Desember 2026", "2026-12-01", "2026-12-15", "Sesuai Kontrak (Backend)", InvoiceStatus.PAID, "Contoh riwayat sintetis • Tidak terhubung payment gateway"),
      BillingInvoice("inv-bill-2027-01", primaryTenantId, "INV/NEX/2027/01/001", "Januari 2027", "2026-12-20", "2027-01-05", "Sesuai Kontrak (Backend)", InvoiceStatus.ISSUED, "Menunggu integrasi invoice backend & payment provider"),
    )

  private val modules =
    mutableListOf(
      TenantModuleItem("mod-core-hr", primaryTenantId, "core_hr", "Core HR & Karyawan", "Data induk karyawan, kontrak, organisasi, dokumen.", true, true, true, "2026-12-01"),
      TenantModuleItem("mod-attendance", primaryTenantId, "attendance", "Absensi & Waktu", "Clock-in/out, shift, lembur, koreksi, geofence.", true, true, true, "2026-12-01"),
      TenantModuleItem("mod-leave", primaryTenantId, "leave", "Cuti & Izin", "Saldo cuti, pengajuan, kalender libur, accrual.", true, true, true, "2026-12-01"),
      TenantModuleItem("mod-performance", primaryTenantId, "performance", "OKR & Kinerja", "KPI departemen, goal, dan siklus review.", true, true, true, "2026-12-05"),
      TenantModuleItem("mod-payroll", primaryTenantId, "payroll", "Payroll & Finance", "Kalkulasi PPh 21/BPJS, approval, slip gaji privat.", true, true, true, "2026-12-10"),
      TenantModuleItem("mod-advanced-analytics", primaryTenantId, "analytics", "Analitik Lanjutan (AI/BI)", "Dashboard prediktif turnover & workforce BI.", false, false, true, "Belum entitled"),
    )

  private val policies =
    mutableListOf(
      CompanyPolicyItem("pol-att-01", primaryTenantId, "Absensi", "Toleransi Keterlambatan", "Batas waktu keterlambatan sebelum ditandai Telat.", "15 menit", 2, "2026-01-01", true),
      CompanyPolicyItem("pol-att-02", primaryTenantId, "Absensi", "Verifikasi Selfie & GPS", "Wajib bukti lokasi dan selfie saat Check-in WFO.", "Wajib (Live GPS)", 1, "2026-01-01", true),
      CompanyPolicyItem("pol-lv-01", primaryTenantId, "Cuti", "Batas Carry-Over Tahunan", "Maksimal saldo cuti tahunan yang dibawa ke tahun berikut.", "5 hari (hangus 31 Mar)", 3, "2026-01-01", true),
      CompanyPolicyItem("pol-sch-01", primaryTenantId, "Jadwal", "Default Jam Kerja Kantor", "Jam operasional standar Senin–Jumat.", "08:30 – 17:30 WIB", 1, "2026-01-01", true),
      CompanyPolicyItem("pol-hr-01", primaryTenantId, "HR", "Pengingat Akhir Kontrak", "Notifikasi otomatis ke HR sebelum PKWT berakhir.", "H-30 hari", 1, "2026-02-01", true),
      CompanyPolicyItem("pol-pay-01", primaryTenantId, "Payroll", "Tanggal Cut-off & Pembayaran", "Penutupan absensi/lembur dan jadwal bayar bulanan.", "Cut-off tgl 25 • Bayar tgl 28", 2, "2026-06-01", true),
      CompanyPolicyItem("pol-ntf-01", primaryTenantId, "Notifikasi", "Saluran Pengingat Persetujuan", "Push & inbox in-app untuk approval tertunda.", "In-App aktif (Email: Not Configured)", 1, "2026-01-01", true),
    )

  private val integrations =
    listOf(
      IntegrationItem("int-sso", primaryTenantId, "sso_oidc", "SSO / OIDC Perusahaan", "Identitas", IntegrationStatus.NOT_CONFIGURED, "Memerlukan konfigurasi IdP server-side. Tidak ada secret disimpan di Android.", "Belum pernah"),
      IntegrationItem("int-email", primaryTenantId, "email_smtp", "Email Transaksional (SMTP/API)", "Komunikasi", IntegrationStatus.NOT_CONFIGURED, "Undangan email & notifikasi dikirim lewat Edge Function Supabase setelah dikonfigurasi.", "Belum pernah"),
      IntegrationItem("int-wa", primaryTenantId, "whatsapp_gw", "WhatsApp Business Gateway", "Komunikasi", IntegrationStatus.NOT_CONFIGURED, "Integrasi gateway pihak ketiga belum diaktifkan.", "Belum pernah"),
      IntegrationItem("int-acct", primaryTenantId, "accounting_erp", "Ekspor Akuntansi / ERP", "Keuangan", IntegrationStatus.NOT_CONFIGURED, "Saat ini hanya export file jurnal manual dari modul Payroll.", "Belum pernah"),
      IntegrationItem("int-bank", primaryTenantId, "bank_disbursement", "Disbursement Bank Otomatis", "Keuangan", IntegrationStatus.NOT_CONFIGURED, "Pembayaran payroll tetap konfirmasi manual dengan nomor referensi.", "Belum pernah"),
      IntegrationItem("int-bio", primaryTenantId, "biometric_device", "Mesin Biometrik / Fingerprint", "Absensi", IntegrationStatus.NOT_CONFIGURED, "Menunggu connector webhook backend & validasi tenant signature.", "Belum pernah"),
    )

  private var securitySettings =
    SecuritySettings(
      tenantId = primaryTenantId,
      mfaRequiredForAdmins = true,
      mfaRequiredForAllUsers = false,
      sessionTimeoutMinutes = 30,
      maxConcurrentSessions = 3,
      suspiciousLoginAlerts = true,
      passwordMinLength = 10,
      updatedAtLabel = "2026-12-20 14:10 WIB",
    )

  private val sessions =
    mutableListOf(
      ActiveSessionItem("sess-01", primaryTenantId, "Rendra Kusuma", "Android • Pixel 8 Pro", "Jakarta, ID", "Sekarang", isCurrentSession = true),
      ActiveSessionItem("sess-02", primaryTenantId, "Nadia Larasati", "Web Chrome • macOS", "Jakarta, ID", "12 menit lalu", isCurrentSession = false),
      ActiveSessionItem("sess-03", primaryTenantId, "Maya Wijaya", "Android • Samsung S24", "Bandung, ID", "1 jam lalu", isCurrentSession = false),
    )

  private val securityEvents =
    listOf(
      SecurityEventItem("sec-01", primaryTenantId, "MFA Belum Aktif pada Admin Payroll", "1 akun berizin tinggi (Maya Wijaya) belum mengaktifkan MFA.", AlertSeverity.WARNING, "2026-12-26 09:00 WIB"),
      SecurityEventItem("sec-02", primaryTenantId, "Undangan Kedaluwarsa Terdeteksi", "Token undangan farah.ops@nexhr-demo.local telah kedaluwarsa otomatis.", AlertSeverity.INFO, "2026-12-11 00:01 WIB"),
    )

  private val auditLogs =
    mutableListOf(
      TenantAuditLogEntry(
        id = "aud-ui06-01",
        tenantId = primaryTenantId,
        category = "Kebijakan",
        action = "POLICY_UPDATED",
        actorName = "Rendra Kusuma",
        actorRole = "TENANT_OWNER",
        targetSummary = "Batas Carry-Over Tahunan -> 5 hari",
        sanitizedMetadata = TenantDomainRules.scrubAuditMetadata(mapOf("version" to "3", "effective_date" to "2026-01-01", "api_secret" to "should-never-leak")),
        timestampLabel = "2026-12-20 10:15 WIB",
      ),
      TenantAuditLogEntry(
        id = "aud-ui06-02",
        tenantId = primaryTenantId,
        category = "Cabang",
        action = "BRANCH_GEOFENCE_VERIFIED",
        actorName = "Nadia Larasati",
        actorRole = "TENANT_ADMIN",
        targetSummary = "Bandung Tech Hub • Radius 120m",
        sanitizedMetadata = mapOf("branch_code" to "BDG-HUB", "radius_m" to "120"),
        timestampLabel = "2026-12-18 16:40 WIB",
      ),
      TenantAuditLogEntry(
        id = "aud-ui06-03",
        tenantId = primaryTenantId,
        category = "Pengguna",
        action = "USER_SUSPENDED",
        actorName = "Nadia Larasati",
        actorRole = "TENANT_ADMIN",
        targetSummary = "Bagas Mahendra (NEX-0199)",
        sanitizedMetadata = mapOf("reason" to "Investigasi akses internal", "history_preserved" to "true"),
        timestampLabel = "2026-12-13 09:20 WIB",
      ),
      TenantAuditLogEntry(
        id = "aud-other-999",
        tenantId = "tenant-other-999",
        category = "Keamanan",
        action = "CROSS_TENANT_SECRET",
        actorName = "Unknown",
        actorRole = "TENANT_OWNER",
        targetSummary = "Tidak boleh terlihat oleh tenant-nex-demo",
        sanitizedMetadata = mapOf("note" to "isolated"),
        timestampLabel = "2026-12-26 00:00 WIB",
      ),
    )

  private val retentionPolicies =
    listOf(
      RetentionPolicyItem("ret-01", primaryTenantId, "Data Penggajian & Pajak (PPh 21)", 120, "Arsip terenkripsi (Wajib Pajak 10 thn)", "UU KUP / UU 27/2022 PDP", hasLegalHold = true, "2026-12-01"),
      RetentionPolicyItem("ret-02", primaryTenantId, "Riwayat Absensi & Geofence", 60, "Arsip baca-saja setelah 24 bln", "Kepatuhan Ketenagakerjaan", hasLegalHold = false, "2026-12-01"),
      RetentionPolicyItem("ret-03", primaryTenantId, "Audit Log & Jejak Keamanan", 84, "Immutable append-only", "UU 27/2022 PDP & Keamanan", hasLegalHold = true, "2026-12-01"),
      RetentionPolicyItem("ret-04", primaryTenantId, "Data Kandidat / Undangan Ditolak", 12, "Anonimisasi otomatis setelah 12 bln", "Prinsip Minimisasi UU PDP", hasLegalHold = false, "2026-12-01"),
    )

  private val privacyRequests =
    mutableListOf(
      PrivacyRequestItem("prv-01", primaryTenantId, PrivacyRequestType.EXPORT, "Ekspor Arsip Karyawan Resign 2025", "Permintaan audit tahunan internal", PrivacyRequestStatus.IN_REVIEW, "2026-12-19 11:00 WIB"),
    )

  private val ownershipTransfers = mutableListOf<OwnershipTransferRequest>()

  private fun appendAudit(context: TenantContext, category: String, action: String, target: String, meta: Map<String, String>) {
    auditLogs.add(
      0,
      TenantAuditLogEntry(
        id = "aud-ui06-${auditLogs.size + 10}",
        tenantId = context.tenantId,
        category = category,
        action = action,
        actorName = context.actorName,
        actorRole = context.activeRole.name,
        targetSummary = target,
        sanitizedMetadata = TenantDomainRules.scrubAuditMetadata(meta),
        timestampLabel = "Baru saja (Preview)",
      ),
    )
  }

  override suspend fun loadDashboard(context: TenantContext): Result<TenantDashboardData> {
    if (!context.hasPermission(TenantPermissions.DASHBOARD_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin membuka dashboard tenant."))
    }
    TenantDomainRules.validateTenantAccess(context, company.tenantId).getOrElse { return Result.failure(it) }
    val tenantUsers = users.filter { it.tenantId == context.tenantId }
    val tenantInvites = invitations.filter { it.tenantId == context.tenantId }
    val tenantBranches = branches.filter { it.tenantId == context.tenantId && it.isActive }
    val tenantModules = modules.filter { it.tenantId == context.tenantId }
    val expiredCount = tenantInvites.count { it.status == InvitationStatus.EXPIRED || it.isExpiredByClock }
    val pendingCount = tenantInvites.count { it.status == InvitationStatus.PENDING && !it.isExpiredByClock }
    val suspendedCount = tenantUsers.count { it.status == TenantUserStatus.SUSPENDED }
    val activeMfaNeeded = tenantUsers.count { it.status == TenantUserStatus.ACTIVE && it.roleCode in setOf("PAYROLL_ADMIN", "FINANCE", "TENANT_ADMIN", "TENANT_OWNER") && !it.mfaEnabled }

    val alerts = buildList {
      if (activeMfaNeeded > 0) {
        add(TenantAlertItem("alt-mfa", "MFA Akun Berizin Tinggi", "$activeMfaNeeded akun admin/payroll belum mengaktifkan MFA.", AlertSeverity.WARNING, "pengguna", "keamanan"))
      }
      if (expiredCount > 0) {
        add(TenantAlertItem("alt-inv", "Undangan Kedaluwarsa", "$expiredCount undangan perlu dikirim ulang atau dicabut.", AlertSeverity.INFO, "pengguna", "undangan"))
      }
      add(TenantAlertItem("alt-int", "Integrasi Eksternal Belum Aktif", "${integrations.size} layanan berstatus Not Configured (SSO, Email, Bank, dll).", AlertSeverity.INFO, "perusahaan", "integrasi"))
      add(TenantAlertItem("alt-bill", "Tagihan Periode Berikutnya", "1 invoice berstatus Terbit (simulasi preview • gateway belum aktif).", AlertSeverity.WARNING, "langganan", "paket"))
    }

    val activePlan = plans.firstOrNull { it.code == subscription.planCode }
    val usageMetrics =
      listOf(
        UsageMetric("u-emp", "Kuota Karyawan Aktif", subscription.activeSeats, subscription.maxSeats, "kursi", "pengguna"),
        UsageMetric("u-branch", "Cabang & Lokasi", tenantBranches.size, activePlan?.maxBranches ?: 10, "cabang", "perusahaan"),
        UsageMetric("u-storage", "Penyimpanan Dokumen", 24, activePlan?.storageQuotaGb ?: 100, "GB", "langganan"),
        UsageMetric("u-mod", "Modul Aktif", tenantModules.count { it.isEnabled }, tenantModules.size, "modul", "langganan"),
      )

    return Result.success(
      TenantDashboardData(
        isPreviewData = true,
        company = company,
        activeUsersCount = tenantUsers.count { it.status == TenantUserStatus.ACTIVE },
        invitedUsersCount = pendingCount,
        expiredInvitesCount = expiredCount,
        suspendedUsersCount = suspendedCount,
        activeBranchesCount = tenantBranches.size,
        enabledModulesCount = tenantModules.count { it.isEnabled },
        entitledModulesCount = tenantModules.count { it.isEntitled },
        securityScoreLabel = if (activeMfaNeeded == 0) "Baik (MFA Lengkap)" else "Perlu Perhatian",
        subscription = subscription,
        usageMetrics = usageMetrics,
        alerts = alerts,
      )
    )
  }

  override suspend fun loadCompanyProfile(context: TenantContext): Result<CompanyProfile> {
    if (!context.hasPermission(TenantPermissions.COMPANY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat profil perusahaan."))
    }
    return TenantDomainRules.validateTenantAccess(context, company.tenantId).map { company }
  }

  override suspend fun updateCompanyProfile(context: TenantContext, updated: CompanyProfile): Result<CompanyProfile> {
    if (!context.hasPermission(TenantPermissions.COMPANY_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengubah profil perusahaan."))
    }
    TenantDomainRules.validateTenantAccess(context, updated.tenantId).getOrElse { return Result.failure(it) }
    if (updated.legalName.trim().length < 3) {
      return Result.failure(IllegalArgumentException("Nama legal perusahaan minimal 3 karakter."))
    }
    company = updated.copy(version = company.version + 1)
    appendAudit(context, "Perusahaan", "COMPANY_PROFILE_UPDATED", company.legalName, mapOf("version" to company.version.toString(), "effective_date" to company.effectiveDate))
    return Result.success(company)
  }

  override suspend fun loadBranches(context: TenantContext): Result<List<BranchConfig>> {
    if (!context.hasPermission(TenantPermissions.BRANCH_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat cabang."))
    }
    return Result.success(branches.filter { it.tenantId == context.tenantId })
  }

  override suspend fun saveBranch(context: TenantContext, branch: BranchConfig): Result<BranchConfig> {
    if (!context.hasPermission(TenantPermissions.BRANCH_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengelola cabang."))
    }
    TenantDomainRules.validateTenantAccess(context, branch.tenantId).getOrElse { return Result.failure(it) }
    TenantDomainRules.validateBranchGeofence(branch.latitude, branch.longitude, branch.geofenceRadiusMeters)
      .getOrElse { return Result.failure(it) }
    val idx = branches.indexOfFirst { it.id == branch.id && it.tenantId == context.tenantId }
    if (idx >= 0) {
      branches[idx] = branch
    } else {
      branches.add(branch)
    }
    appendAudit(context, "Cabang", "BRANCH_SAVED", "${branch.code} • ${branch.name}", mapOf("radius_m" to branch.geofenceRadiusMeters.toString(), "effective_date" to branch.effectiveDate))
    return Result.success(branch)
  }

  override suspend fun loadUsers(context: TenantContext): Result<List<TenantUserRecord>> {
    if (!context.hasPermission(TenantPermissions.USER_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat daftar pengguna."))
    }
    return Result.success(users.filter { it.tenantId == context.tenantId })
  }

  override suspend fun updateUserStatus(context: TenantContext, userId: String, status: TenantUserStatus): Result<TenantUserRecord> {
    if (!context.hasPermission(TenantPermissions.USER_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengubah status pengguna."))
    }
    val idx = users.indexOfFirst { it.id == userId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Pengguna tidak ditemukan pada tenant ini."))
    val existing = users[idx]
    if (existing.isPrimaryOwner && status != TenantUserStatus.ACTIVE) {
      return Result.failure(IllegalStateException("Primary Tenant Owner tidak dapat dinonaktifkan sebelum transfer kepemilikan."))
    }
    val updated = existing.copy(status = status)
    users[idx] = updated
    appendAudit(context, "Pengguna", "USER_STATUS_${status.name}", "${updated.fullName} (${updated.employeeCode})", mapOf("previous" to existing.status.name))
    return Result.success(updated)
  }

  override suspend fun loadInvitations(context: TenantContext): Result<List<UserInvitation>> {
    if (!context.hasPermission(TenantPermissions.USER_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat undangan."))
    }
    return Result.success(invitations.filter { it.tenantId == context.tenantId })
  }

  override suspend fun createInvitation(
    context: TenantContext,
    fullName: String,
    email: String,
    roleCode: String,
    branchId: String,
  ): Result<UserInvitation> {
    TenantDomainRules.validateInvitation(context, email, fullName, roleCode, invitations, users)
      .getOrElse { return Result.failure(it) }
    TenantDomainRules.validateSubscriptionOperational(subscription.status)
      .getOrElse { return Result.failure(it) }
    val pendingCount =
      invitations.count {
        it.tenantId == context.tenantId && it.status == InvitationStatus.PENDING && !it.isExpiredByClock
      }
    TenantDomainRules.validateSeatLimit(subscription.activeSeats, pendingCount, subscription.maxSeats)
      .getOrElse { return Result.failure(it) }
    val branch = branches.firstOrNull { it.id == branchId && it.tenantId == context.tenantId }
      ?: return Result.failure(IllegalArgumentException("Cabang tidak ditemukan pada tenant aktif."))
    val roleLabel = roles.firstOrNull { it.code == roleCode }?.name ?: roleCode
    val item =
      UserInvitation(
        id = "inv-${invitations.size + 101}",
        tenantId = context.tenantId,
        email = email.trim().lowercase(),
        fullName = fullName.trim(),
        roleCode = roleCode,
        roleLabel = roleLabel,
        branchId = branch.id,
        branchName = branch.name,
        status = InvitationStatus.PENDING,
        expiresAtLabel = "7 hari dari sekarang (Preview)",
        invitedByName = context.actorName,
      )
    invitations.add(0, item)
    appendAudit(context, "Pengguna", "INVITATION_CREATED", "${item.email} (${item.roleCode})", mapOf("branch" to branch.code))
    return Result.success(item)
  }

  override suspend fun resendInvitation(context: TenantContext, invitationId: String): Result<UserInvitation> {
    if (!context.hasPermission(TenantPermissions.USER_INVITE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengirim ulang undangan."))
    }
    val idx = invitations.indexOfFirst { it.id == invitationId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Undangan tidak ditemukan."))
    val existing = invitations[idx]
    TenantDomainRules.canAcceptOrResendInvitation(existing, forAccept = false).getOrElse { return Result.failure(it) }
    val updated = existing.copy(status = InvitationStatus.PENDING, isExpiredByClock = false, expiresAtLabel = "Diperpanjang 7 hari (Preview)", resendCount = existing.resendCount + 1)
    invitations[idx] = updated
    appendAudit(context, "Pengguna", "INVITATION_RESENT", updated.email, mapOf("resend_count" to updated.resendCount.toString()))
    return Result.success(updated)
  }

  override suspend fun revokeInvitation(context: TenantContext, invitationId: String): Result<UserInvitation> {
    if (!context.hasPermission(TenantPermissions.USER_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mencabut undangan."))
    }
    val idx = invitations.indexOfFirst { it.id == invitationId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Undangan tidak ditemukan."))
    val updated = invitations[idx].copy(status = InvitationStatus.REVOKED)
    invitations[idx] = updated
    appendAudit(context, "Pengguna", "INVITATION_REVOKED", updated.email, mapOf("status" to "REVOKED"))
    return Result.success(updated)
  }

  override suspend fun loadRoles(context: TenantContext): Result<List<TenantRoleDefinition>> {
    if (!context.hasPermission(TenantPermissions.ROLE_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat role."))
    }
    return Result.success(roles.filter { it.tenantId == context.tenantId })
  }

  override suspend fun updateRolePermissions(context: TenantContext, roleId: String, permissions: Set<String>): Result<TenantRoleDefinition> {
    TenantDomainRules.validateRolePermissionAssignment(context, permissions).getOrElse { return Result.failure(it) }
    val idx = roles.indexOfFirst { it.id == roleId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Role tidak ditemukan."))
    val updated = roles[idx].copy(permissions = permissions)
    roles[idx] = updated
    appendAudit(context, "Akses", "ROLE_PERMISSIONS_UPDATED", updated.name, mapOf("count" to permissions.size.toString()))
    return Result.success(updated)
  }

  override suspend fun loadSubscription(context: TenantContext): Result<SubscriptionSummary> {
    if (!context.hasPermission(TenantPermissions.SUBSCRIPTION_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat langganan."))
    }
    return TenantDomainRules.validateTenantAccess(context, subscription.tenantId).map { subscription }
  }

  override suspend fun loadPlans(context: TenantContext): Result<List<SubscriptionPlan>> = Result.success(plans)

  override suspend fun loadInvoices(context: TenantContext): Result<List<BillingInvoice>> {
    if (!context.hasPermission(TenantPermissions.BILLING_VIEW)) {
      return Result.failure(SecurityException("Hanya Tenant Owner (tenant.billing.view) yang dapat melihat tagihan."))
    }
    return Result.success(invoices.filter { it.tenantId == context.tenantId })
  }

  override suspend fun loadModules(context: TenantContext): Result<List<TenantModuleItem>> {
    if (!context.hasPermission(TenantPermissions.MODULE_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat modul tenant."))
    }
    return Result.success(modules.filter { it.tenantId == context.tenantId })
  }

  override suspend fun toggleModule(context: TenantContext, moduleId: String, enable: Boolean): Result<TenantModuleItem> {
    val idx = modules.indexOfFirst { it.id == moduleId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Modul tidak ditemukan."))
    val existing = modules[idx]
    if (enable) {
      TenantDomainRules.validateSubscriptionOperational(subscription.status)
        .getOrElse { return Result.failure(it) }
    }
    TenantDomainRules.validateModuleToggle(context, existing, enable).getOrElse { return Result.failure(it) }
    val updated = existing.copy(isEnabled = enable, updatedAtLabel = "Baru saja (Preview)")
    modules[idx] = updated
    appendAudit(context, "Modul", if (enable) "MODULE_ENABLED" else "MODULE_DISABLED_DATA_KEPT", updated.name, mapOf("history_preserved" to "true"))
    return Result.success(updated)
  }

  override suspend fun loadPolicies(context: TenantContext): Result<List<CompanyPolicyItem>> {
    if (!context.hasPermission(TenantPermissions.POLICY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat kebijakan."))
    }
    return Result.success(policies.filter { it.tenantId == context.tenantId })
  }

  override suspend fun updatePolicyValue(context: TenantContext, policyId: String, newValue: String, effectiveDate: String): Result<CompanyPolicyItem> {
    if (!context.hasPermission(TenantPermissions.POLICY_MANAGE)) {
      return Result.failure(SecurityException("Tidak memiliki izin mengubah kebijakan."))
    }
    val idx = policies.indexOfFirst { it.id == policyId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Kebijakan tidak ditemukan."))
    val updated = policies[idx].copy(valueLabel = newValue.trim(), effectiveDate = effectiveDate, version = policies[idx].version + 1)
    policies[idx] = updated
    appendAudit(context, "Kebijakan", "POLICY_VERSION_UPDATED", "${updated.title} v${updated.version}", mapOf("effective_date" to effectiveDate))
    return Result.success(updated)
  }

  override suspend fun loadIntegrations(context: TenantContext): Result<List<IntegrationItem>> {
    if (!context.hasPermission(TenantPermissions.INTEGRATION_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat integrasi."))
    }
    return Result.success(integrations.filter { it.tenantId == context.tenantId })
  }

  override suspend fun loadSecuritySettings(context: TenantContext): Result<SecuritySettings> {
    if (!context.hasPermission(TenantPermissions.SECURITY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat pengaturan keamanan."))
    }
    return TenantDomainRules.validateTenantAccess(context, securitySettings.tenantId).map { securitySettings }
  }

  override suspend fun updateSecuritySettings(context: TenantContext, updated: SecuritySettings): Result<SecuritySettings> {
    if (!context.hasPermission(TenantPermissions.SECURITY_MANAGE)) {
      return Result.failure(SecurityException("Hanya Tenant Owner yang berwenang mengubah kebijakan keamanan global."))
    }
    TenantDomainRules.validateTenantAccess(context, updated.tenantId).getOrElse { return Result.failure(it) }
    securitySettings = updated.copy(updatedAtLabel = "Baru saja (Preview)")
    appendAudit(context, "Keamanan", "SECURITY_POLICY_UPDATED", "MFA Admin: ${updated.mfaRequiredForAdmins}, MFA Semua: ${updated.mfaRequiredForAllUsers}", mapOf("timeout_min" to updated.sessionTimeoutMinutes.toString()))
    return Result.success(securitySettings)
  }

  override suspend fun loadActiveSessions(context: TenantContext): Result<List<ActiveSessionItem>> {
    if (!context.hasPermission(TenantPermissions.SECURITY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat sesi aktif."))
    }
    return Result.success(sessions.filter { it.tenantId == context.tenantId })
  }

  override suspend fun revokeSession(context: TenantContext, sessionId: String): Result<ActiveSessionItem> {
    if (!context.hasPermission(TenantPermissions.SECURITY_MANAGE)) {
      return Result.failure(SecurityException("Hanya Tenant Owner yang berwenang mencabut sesi aktif perangkat lain."))
    }
    val idx = sessions.indexOfFirst { it.id == sessionId && it.tenantId == context.tenantId }
    if (idx < 0) return Result.failure(NoSuchElementException("Sesi tidak ditemukan."))
    if (sessions[idx].isCurrentSession) return Result.failure(IllegalStateException("Gunakan Logout untuk mengakhiri sesi perangkat saat ini."))
    val updated = sessions[idx].copy(isRevoked = true)
    sessions[idx] = updated
    appendAudit(context, "Keamanan", "SESSION_REVOKED", "${updated.userName} • ${updated.deviceLabel}", mapOf("location" to updated.locationLabel))
    return Result.success(updated)
  }

  override suspend fun loadSecurityEvents(context: TenantContext): Result<List<SecurityEventItem>> {
    if (!context.hasPermission(TenantPermissions.SECURITY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat kejadian keamanan."))
    }
    return Result.success(securityEvents.filter { it.tenantId == context.tenantId })
  }

  override suspend fun loadAuditLogs(context: TenantContext, categoryFilter: String?): Result<List<TenantAuditLogEntry>> {
    if (!context.hasPermission(TenantPermissions.AUDIT_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat audit log."))
    }
    val filtered =
      auditLogs.filter {
        it.tenantId == context.tenantId &&
          (categoryFilter.isNullOrBlank() || categoryFilter == "Semua" || it.category == categoryFilter)
      }
    return Result.success(filtered)
  }

  override suspend fun loadRetentionPolicies(context: TenantContext): Result<List<RetentionPolicyItem>> {
    if (!context.hasPermission(TenantPermissions.PRIVACY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat retensi data."))
    }
    return Result.success(retentionPolicies.filter { it.tenantId == context.tenantId })
  }

  override suspend fun loadPrivacyRequests(context: TenantContext): Result<List<PrivacyRequestItem>> {
    if (!context.hasPermission(TenantPermissions.PRIVACY_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat permintaan privasi data."))
    }
    return Result.success(privacyRequests.filter { it.tenantId == context.tenantId })
  }

  override suspend fun submitPrivacyRequest(
    context: TenantContext,
    policyId: String,
    type: PrivacyRequestType,
    reason: String,
  ): Result<PrivacyRequestItem> {
    if (!context.hasPermission(TenantPermissions.PRIVACY_MANAGE)) {
      return Result.failure(SecurityException("Hanya Tenant Owner yang berwenang mengajukan eksekusi privasi/retensi data."))
    }
    val policy = retentionPolicies.firstOrNull { it.id == policyId && it.tenantId == context.tenantId }
      ?: return Result.failure(NoSuchElementException("Kebijakan retensi tidak ditemukan."))
    TenantDomainRules.validatePrivacyAction(policy, type).getOrElse { return Result.failure(it) }
    val req =
      PrivacyRequestItem(
        id = "prv-${privacyRequests.size + 10}",
        tenantId = context.tenantId,
        requestType = type,
        subjectLabel = policy.dataCategory,
        reason = reason.trim().ifBlank { "Permintaan tata kelola UU PDP" },
        status = PrivacyRequestStatus.SUBMITTED,
        requestedAtLabel = "Baru saja (Preview)",
      )
    privacyRequests.add(0, req)
    appendAudit(context, "Privasi", "PRIVACY_REQUEST_SUBMITTED", "${type.label} • ${policy.dataCategory}", mapOf("legal_hold" to policy.hasLegalHold.toString()))
    return Result.success(req)
  }

  override suspend fun loadOwnershipTransfers(context: TenantContext): Result<List<OwnershipTransferRequest>> {
    if (!context.hasPermission(TenantPermissions.DASHBOARD_VIEW)) {
      return Result.failure(SecurityException("Tidak memiliki izin melihat status transfer kepemilikan."))
    }
    return Result.success(ownershipTransfers.filter { it.tenantId == context.tenantId })
  }

  override suspend fun requestOwnershipTransfer(
    context: TenantContext,
    targetUserId: String,
    reason: String,
    reAuthenticated: Boolean,
  ): Result<OwnershipTransferRequest> {
    val target = users.firstOrNull { it.id == targetUserId }
    TenantDomainRules.validateOwnershipTransfer(context, context.actorUserId, target, reAuthenticated, reason)
      .getOrElse { return Result.failure(it) }
    val safeTarget = target!!
    val req =
      OwnershipTransferRequest(
        id = "own-tr-${ownershipTransfers.size + 1}",
        tenantId = context.tenantId,
        currentOwnerUserId = context.actorUserId,
        currentOwnerName = context.actorName,
        targetUserId = safeTarget.id,
        targetUserName = safeTarget.fullName,
        status = TransferStatus.PENDING_BACKEND_RPC,
        reason = reason.trim(),
        requestedAtLabel = "Baru saja • Menunggu RPC atomik Supabase",
      )
    ownershipTransfers.add(0, req)
    appendAudit(context, "Kepemilikan", "OWNERSHIP_TRANSFER_REQUESTED", "${context.actorName} -> ${safeTarget.fullName}", mapOf("status" to req.status.name))
    return Result.success(req)
  }
}
