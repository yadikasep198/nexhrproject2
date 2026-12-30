package com.example.feature.experience.core.data

import com.example.core.model.NexRole
import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.experience.core.domain.*

internal object ExperiencePreviewSeeds {
  const val TENANT_ID = AttendancePreviewSeed.TENANT_ID
  const val OTHER_TENANT_ID = "tenant-other-999"

  fun buildFormSchemas(): List<DynamicFormSchema> =
    listOf(
      DynamicFormSchema(
        category = SelfServiceCategory.LEAVE_REQUEST,
        title = "Pengajuan Cuti & Izin",
        subtitle = "Terhubung langsung ke Workflow Cuti (09D) & saldo cuti karyawan.",
        allowsOfflineQueue = false,
        fields = listOf(
          FormFieldDefinition("leave_type", "Jenis Cuti", FormFieldType.SELECT, true, listOf("Cuti Tahunan", "Cuti Sakit", "Izin Khusus"), prefillValue = "Cuti Tahunan"),
          FormFieldDefinition("start_date", "Tanggal Mulai (YYYY-MM-DD)", FormFieldType.DATE, true, prefillValue = "2026-12-30"),
          FormFieldDefinition("duration_days", "Durasi (Hari Kerja)", FormFieldType.NUMBER, true, prefillValue = "1"),
          FormFieldDefinition("reason", "Alasan / Catatan Serah Terima", FormFieldType.MULTILINE_TEXT, true),
          FormFieldDefinition(
            key = "medical_note_attachment",
            label = "Surat Keterangan Dokter",
            type = FormFieldType.ATTACHMENT,
            required = true,
            helperText = "Wajib hanya bila memilih Cuti Sakit.",
            conditionalOnKey = "leave_type",
            conditionalOnValue = "Cuti Sakit",
          ),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.ATTENDANCE_CORRECTION,
        title = "Koreksi Absensi",
        subtitle = "Ajukan penyesuaian jam hadir jika terjadi kendala GPS/sinkronisasi.",
        allowsOfflineQueue = true,
        fields = listOf(
          FormFieldDefinition("target_date", "Tanggal Absensi", FormFieldType.DATE, true, prefillValue = "2026-12-26"),
          FormFieldDefinition("correction_type", "Jenis Koreksi", FormFieldType.SELECT, true, listOf("Lupa Check-out", "Tugas Luar Kantor", "Kendala GPS"), prefillValue = "Tugas Luar Kantor"),
          FormFieldDefinition("reason", "Penjelasan Aktivitas", FormFieldType.MULTILINE_TEXT, true),
          FormFieldDefinition("proof_attachment", "Bukti Kehadiran / Tugas", FormFieldType.ATTACHMENT, false),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.PERSONAL_DATA_CHANGE,
        title = "Perubahan Data Pribadi",
        subtitle = "Diperiksa HR sebelum mengubah catatan kepegawaian resmi.",
        allowsOfflineQueue = false,
        fields = listOf(
          FormFieldDefinition("change_field", "Data yang Diubah", FormFieldType.SELECT, true, listOf("Kontak Darurat", "Alamat Domisili", "Nomor Telepon Kerja"), prefillValue = "Kontak Darurat"),
          FormFieldDefinition("new_value", "Nilai Baru", FormFieldType.TEXT, true, sensitivePrefillConsentRequired = true),
          FormFieldDefinition("reason", "Alasan Pembaruan", FormFieldType.MULTILINE_TEXT, true),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.OVERTIME_REQUEST,
        title = "Pengajuan Lembur",
        subtitle = "Menghitung tarif sesuai PP 35/2021 setelah disetujui atasan.",
        allowsOfflineQueue = false,
        fields = listOf(
          FormFieldDefinition("overtime_date", "Tanggal Lembur", FormFieldType.DATE, true, prefillValue = "2026-12-27"),
          FormFieldDefinition("hours", "Estimasi Jam Lembur", FormFieldType.NUMBER, true, prefillValue = "2"),
          FormFieldDefinition("reason", "Deliverable / Tugas Lembur", FormFieldType.MULTILINE_TEXT, true),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.REIMBURSEMENT,
        title = "Klaim & Reimbursement",
        subtitle = "Klaim operasional/kesehatan dengan validasi bukti transaksi.",
        allowsOfflineQueue = false,
        fields = listOf(
          FormFieldDefinition("claim_type", "Kategori Klaim", FormFieldType.SELECT, true, listOf("Transportasi Dinas", "Kacamata / Medis", "Operasional Klien"), prefillValue = "Transportasi Dinas"),
          FormFieldDefinition("amount_idr", "Nominal Klaim (Rp)", FormFieldType.NUMBER, true),
          FormFieldDefinition("receipt_attachment", "Foto Struk / Kuitansi", FormFieldType.ATTACHMENT, true),
          FormFieldDefinition("reason", "Keterangan Pengeluaran", FormFieldType.MULTILINE_TEXT, true),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.DOCUMENT_REQUEST,
        title = "Permintaan Dokumen HR",
        subtitle = "Surat keterangan kerja, referensi bank/visa, atau salinan kontrak.",
        allowsOfflineQueue = true,
        fields = listOf(
          FormFieldDefinition("doc_type", "Jenis Dokumen Diminta", FormFieldType.SELECT, true, listOf("Surat Keterangan Bekerja", "Referensi Pengajuan Visa", "Salinan PKWTT"), prefillValue = "Surat Keterangan Bekerja"),
          FormFieldDefinition("reason", "Tujuan Penggunaan", FormFieldType.MULTILINE_TEXT, true),
        ),
      ),
      DynamicFormSchema(
        category = SelfServiceCategory.HR_INQUIRY,
        title = "Pertanyaan & Koreksi HR / Slip Gaji",
        subtitle = "Hubungi tim HR/Payroll secara terstruktur dan terlacak.",
        allowsOfflineQueue = true,
        fields = listOf(
          FormFieldDefinition("topic", "Topik", FormFieldType.SELECT, true, listOf("Penjelasan Slip Gaji (09B)", "Saldo Cuti & Kebijakan", "Administrasi BPJS/NPWP"), prefillValue = "Penjelasan Slip Gaji (09B)"),
          FormFieldDefinition("department_label", "Departemen", FormFieldType.TEXT, false),
          FormFieldDefinition("reason", "Detail Pertanyaan", FormFieldType.MULTILINE_TEXT, true),
        ),
      ),
    )

  fun buildFaqs(tenantId: String = TENANT_ID): List<HrHelpFaqItem> =
    listOf(
      HrHelpFaqItem("faq-1", tenantId, "Cuti & Izin", "Bagaimana aturan pengajuan cuti tahunan dan pembatalan?", "Cuti tahunan minimal diajukan H-3 melalui formulir Pengajuan Cuti (Workflow 09D). Pembatalan mandiri dapat dilakukan selama status masih Menunggu Persetujuan.", "SOP-HR-02 • PP 35/2021", 42),
      HrHelpFaqItem("faq-2", tenantId, "Payroll & Pajak", "Mengapa nominal PPh 21 saya berbeda tiap bulan?", "Perhitungan PPh 21 memakai Tarif Efektif Rata-rata (TER) sesuai PP 58/2023 dan rekonsiliasi akhir tahun Pasal 17 PMK 168/2023. Detail dapat dilihat di Explainability Slip Gaji (09B).", "Kebijakan Payroll 09B", 38),
      HrHelpFaqItem("faq-3", tenantId, "Absensi & GPS", "Apa yang harus dilakukan bila lokasi GPS kantor terbaca meleset?", "Buka tab Koreksi Absensi atau Layanan Mandiri -> Koreksi Absensi, pilih 'Kendala GPS', dan lampirkan foto lokasi/bukti kerja.", "SOP-OPS-04 • Absensi", 27),
      HrHelpFaqItem("faq-4", tenantId, "Dokumen", "Apakah seluruh kategori dokumen wajib diunggah semua karyawan?", "Tidak. Checklist dokumen menyesuaikan status kerja (PKWTT/PKWT) dan peran Anda. Sertifikat profesi bersifat opsional kecuali dipersyaratkan jabatan.", "Kebijakan Kepatuhan Dokumen", 19),
    )

  fun buildInitialSearchCorpus(tenantId: String = TENANT_ID): List<SearchResultItem> =
    listOf(
      SearchResultItem("srch-feat-1", tenantId, SearchScopeCategory.APP_FEATURE, "Absensi & Koreksi Kehadiran", "Check-in geofence, shift hari ini, dan ajukan koreksi absensi.", "", 90, ExperienceRouteTarget.ATTENDANCE, ExperiencePermissions.DAILY_VIEW),
      SearchResultItem("srch-feat-2", tenantId, SearchScopeCategory.APP_FEATURE, "Pengajuan Cuti & Saldo", "Ajukan cuti tahunan/sakit dan pantau alur persetujuan Workflow 09D.", "", 88, ExperienceRouteTarget.LEAVE, ExperiencePermissions.SELF_SERVICE_USE),
      SearchResultItem("srch-feat-3", tenantId, SearchScopeCategory.APP_FEATURE, "Slip Gaji & Penjelasan 09B", "Lihat rincian take-home pay, BPJS, lembur, dan PPh 21 TER.", "", 85, ExperienceRouteTarget.PAYSLIP, ExperiencePermissions.DAILY_VIEW),
      SearchResultItem("srch-faq-1", tenantId, SearchScopeCategory.POLICY_FAQ, "SOP Koreksi Absensi & WFA", "Panduan resmi pengajuan koreksi jam hadir bila sinyal GPS lemah.", "", 82, ExperienceRouteTarget.HELP_CENTER, ExperiencePermissions.SEARCH_USE),
      SearchResultItem("srch-faq-2", tenantId, SearchScopeCategory.POLICY_FAQ, "Kebijakan Cuti Tahunan & Pembatalan", "Ketentuan cuti 12 hari/tahun sesuai PP 35/2021 dan batas pembatalan.", "", 80, ExperienceRouteTarget.HELP_CENTER, ExperiencePermissions.SEARCH_USE),
      SearchResultItem("srch-doc-1", tenantId, SearchScopeCategory.DOCUMENT, "Kontrak PKWTT - Budi Santoso", "Dokumen kontrak kerja permanen di private storage.", "", 75, ExperienceRouteTarget.DOCUMENTS, ExperiencePermissions.DOCUMENTS_OWN, ownerEmployeeId = "emp-preview-0142"),
      SearchResultItem("srch-doc-other", tenantId, SearchScopeCategory.DOCUMENT, "Kontrak Rahasia - Rina Kartika", "Dokumen pribadi milik karyawan lain — tidak boleh muncul ke karyawan biasa.", "", 75, ExperienceRouteTarget.DOCUMENTS, ExperiencePermissions.DOCUMENTS_HR_AUDIT, ownerEmployeeId = "emp-sup-1"),
      SearchResultItem("srch-team-1", tenantId, SearchScopeCategory.TEAM_INFO, "Ringkasan Shift Tim Product Design", "Daftar jadwal shift & kehadiran harian tim (khusus Supervisor/Manager/HR).", "", 78, ExperienceRouteTarget.TEAM_OVERTIME, ExperiencePermissions.SEARCH_TEAM),
      SearchResultItem("srch-other-tenant", OTHER_TENANT_ID, SearchScopeCategory.POLICY_FAQ, "Dokumen Rahasia Tenant Kompetitor", "Harus terisolasi ketat lintas tenant.", "", 99, ExperienceRouteTarget.HELP_CENTER, ExperiencePermissions.SEARCH_USE),
    )

  fun buildDocumentChecklist(tenantId: String = TENANT_ID, employeeId: String = "emp-preview-0142"): List<DocumentChecklistEntry> =
    listOf(
      DocumentChecklistEntry("doc-chk-1", tenantId, employeeId, "KTP / Identitas Resmi", "Identitas", true, "Wajib administrasi pajak & BPJS.", DocumentVerificationStatus.VERIFIED, null, null, "v1.0", "Retensi aktif + 5 tahun sesuai UU Ketenagakerjaan"),
      DocumentChecklistEntry("doc-chk-2", tenantId, employeeId, "Perjanjian Kerja PKWTT", "Kontrak Kerja", true, "Dokumen hubungan kerja aktif.", DocumentVerificationStatus.VERIFIED, null, null, "v2.0", "Retensi permanen terenkripsi (private bucket)"),
      DocumentChecklistEntry("doc-chk-3", tenantId, employeeId, "NPWP & Kartu BPJS Kesehatan", "Ketenagakerjaan", true, "Diperlukan untuk pemotongan PPh 21 & jaminan sosial.", DocumentVerificationStatus.EXPIRING_SOON, "2027-01-14", 18, "v1.1", "Privat — akses dibatasi pemilik & HR Payroll"),
      DocumentChecklistEntry("doc-chk-4", tenantId, employeeId, "Sertifikasi Desain UI/UX (Opsional)", "Sertifikasi", false, "Opsional — tidak wajib untuk semua karyawan.", DocumentVerificationStatus.MISSING, null, null, "v0", "Privat"),
    )

  fun buildJourneyMilestones(tenantId: String = TENANT_ID, employeeId: String = "emp-preview-0142"): List<JourneyMilestoneItem> =
    listOf(
      JourneyMilestoneItem("jrn-1", tenantId, employeeId, JourneyStage.ONBOARDING, "Lengkapi Dokumen Identitas & NPWP", "Unggah KTP, NPWP, dan data kontak darurat terverifikasi.", "Karyawan & HR", true, ExperienceRouteTarget.DOCUMENTS),
      JourneyMilestoneItem("jrn-2", tenantId, employeeId, JourneyStage.ONBOARDING, "Orientasi Absensi Geofence & SOP Cuti", "Pelajari cara check-in lokasi dan pengajuan cuti mandiri.", "Karyawan", false, ExperienceRouteTarget.HELP_CENTER),
      JourneyMilestoneItem("jrn-3", tenantId, employeeId, JourneyStage.DURING_EMPLOYMENT, "Pembaruan Dokumen Mendekati Kedaluwarsa", "Perbarui data BPJS/NPWP yang akan diperpanjang sebelum 14 Jan.", "Karyawan", false, ExperienceRouteTarget.DOCUMENTS),
      JourneyMilestoneItem("jrn-4", tenantId, employeeId, JourneyStage.INTERNAL_MOVEMENT, "Riwayat Promosi Senior Product Designer", "Mutasi & penyesuaian jabatan disetujui melalui Workflow 09D.", "Manager & HR", true, ExperienceRouteTarget.SELF_SERVICE_FORM),
      JourneyMilestoneItem("jrn-5", tenantId, employeeId, JourneyStage.OFFBOARDING, "Checklist Serah Terima & Pengembalian Aset", "Hanya aktif bila proses keluar resmi diajukan oleh HR & Karyawan (AI tidak menentukan status kerja).", "HR & IT", false, ExperienceRouteTarget.SELF_SERVICE_FORM),
    )

  fun buildSeedNotifications(tenantId: String = TENANT_ID, employeeId: String = "emp-preview-0142"): List<ProactiveReminderItem> =
    listOf(
      ProactiveReminderItem(
        id = "rem-1",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        targetRoles = setOf(NexRole.EMPLOYEE),
        dedupKey = "shift-checkin-2026-12-27",
        title = "Pengingat Shift Pagi (08:00 WIB)",
        message = "Jangan lupa lakukan check-in sesuai jadwal shift Jakarta HQ dan pastikan GPS aktif.",
        categoryLabel = "Absensi & Shift",
        priority = NotificationPriority.NORMAL,
        deliveryState = DeliveryState.DELIVERED,
        isRead = false,
        isMandatoryPolicy = false,
        expiresAtIso = "2026-12-28T00:00:00Z",
        createdAtIso = "2026-12-27T07:30:00+07:00",
        deepLinkRoute = ExperienceRouteTarget.ATTENDANCE,
      ),
      ProactiveReminderItem(
        id = "rem-2",
        tenantId = tenantId,
        recipientEmployeeId = employeeId,
        targetRoles = setOf(NexRole.EMPLOYEE, NexRole.HR_ADMIN, NexRole.HR_MANAGER),
        dedupKey = "doc-expiry-bpjs-18d",
        title = "Dokumen BPJS / NPWP Segera Diperbarui (18 hari)",
        message = "Wajib kebijakan administrasi: harap verifikasi pembaruan dokumen sebelum 14 Jan 2027.",
        categoryLabel = "Dokumen",
        priority = NotificationPriority.MANDATORY,
        deliveryState = DeliveryState.DELIVERED,
        isRead = false,
        isMandatoryPolicy = true,
        expiresAtIso = "2027-01-15T00:00:00Z",
        createdAtIso = "2026-12-27T08:00:00+07:00",
        deepLinkRoute = ExperienceRouteTarget.DOCUMENTS,
      ),
      ProactiveReminderItem(
        id = "rem-sup-1",
        tenantId = tenantId,
        recipientEmployeeId = "emp-sup-1",
        targetRoles = setOf(NexRole.SUPERVISOR, NexRole.DEPARTMENT_MANAGER),
        dedupKey = "sup-pending-approvals-2026-12-27",
        title = "2 Pengajuan Tim Mendekati SLA",
        message = "Terdapat pengajuan cuti dan lembur tim yang menunggu peninjauan pada Workflow 09D.",
        categoryLabel = "Cuti & Workflow",
        priority = NotificationPriority.HIGH,
        deliveryState = DeliveryState.DELIVERED,
        isRead = false,
        isMandatoryPolicy = false,
        expiresAtIso = "2026-12-28T17:00:00Z",
        createdAtIso = "2026-12-27T08:15:00+07:00",
        deepLinkRoute = ExperienceRouteTarget.WORKFLOW_APPROVALS,
      ),
      ProactiveReminderItem(
        id = "rem-pay-1",
        tenantId = tenantId,
        recipientEmployeeId = "emp-pay-1",
        targetRoles = setOf(NexRole.PAYROLL_ADMIN, NexRole.FINANCE),
        dedupKey = "pay-cutoff-2026-12",
        title = "Cut-off Payroll Periode Desember",
        message = "1 item penyesuaian lembur menunggu verifikasi sebelum penguncian payroll.",
        categoryLabel = "Payroll",
        priority = NotificationPriority.MANDATORY,
        deliveryState = DeliveryState.DELIVERED,
        isRead = false,
        isMandatoryPolicy = true,
        expiresAtIso = "2026-12-30T17:00:00Z",
        createdAtIso = "2026-12-27T08:20:00+07:00",
        deepLinkRoute = ExperienceRouteTarget.PAYROLL_RUN,
      ),
    )
}
