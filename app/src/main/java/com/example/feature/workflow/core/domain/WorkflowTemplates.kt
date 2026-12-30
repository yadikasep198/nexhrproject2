package com.example.feature.workflow.core.domain

/**
 * Reusable starter workflow template library for NexHR Indonesia-first tenants.
 * Templates are starting configurations only and never mandatory universal policies.
 */
object WorkflowTemplates {

  val catalog: List<WorkflowTemplate> =
    listOf(
      WorkflowTemplate("tpl-leave-annual", "TPL_LEAVE_ANNUAL", "Cuti Tahunan", WorkflowModule.LEAVE, "ANNUAL_LEAVE", "Persetujuan berjenjang atasan langsung; opsional ke HR untuk durasi panjang.", ApprovalMode.SEQUENTIAL, "Atasan → HR (>3 hari)", 24),
      WorkflowTemplate("tpl-leave-special", "TPL_LEAVE_SPECIAL", "Cuti Khusus", WorkflowModule.LEAVE, "SPECIAL_LEAVE", "Verifikasi alasan & dokumen pendukung oleh atasan dan HR.", ApprovalMode.SEQUENTIAL, "Atasan → HR Manager", 24),
      WorkflowTemplate("tpl-overtime", "TPL_OVERTIME", "Pengajuan Lembur", WorkflowModule.OVERTIME, "OVERTIME", "Persetujuan supervisor; eskalasi ke manager jika > 6 jam.", ApprovalMode.SEQUENTIAL, "Supervisor → Manager (>6 jam)", 12),
      WorkflowTemplate("tpl-att-corr", "TPL_ATT_CORR", "Koreksi Absensi", WorkflowModule.ATTENDANCE, "ATTENDANCE_CORRECTION", "Validasi bukti kehadiran oleh atasan langsung.", ApprovalMode.SEQUENTIAL, "Supervisor", 16),
      WorkflowTemplate("tpl-shift-swap", "TPL_SHIFT_SWAP", "Tukar Shift", WorkflowModule.SHIFT, "SHIFT_EXCHANGE", "Konfirmasi rekan kerja/supervisor untuk cakupan shift.", ApprovalMode.SEQUENTIAL, "Supervisor", 12),
      WorkflowTemplate("tpl-reimb", "TPL_REIMB", "Reimbursement", WorkflowModule.REIMBURSEMENT, "REIMBURSEMENT", "Pemeriksaan atasan lalu Finance untuk nominal di atas ambang.", ApprovalMode.SEQUENTIAL, "Atasan → Finance (>Rp500rb)", 48),
      WorkflowTemplate("tpl-emp-data", "TPL_EMP_DATA", "Perubahan Data Karyawan", WorkflowModule.EMPLOYEE_DATA, "DATA_CHANGE", "Verifikasi perubahan dokumen/rekening oleh HR.", ApprovalMode.SEQUENTIAL, "HR Admin → HR Manager", 24),
      WorkflowTemplate("tpl-contract", "TPL_CONTRACT", "Perpanjangan Kontrak", WorkflowModule.CONTRACT, "CONTRACT_RENEWAL", "Peninjauan paralel Manager & HR Manager sebelum terbit.", ApprovalMode.PARALLEL, "Manager + HR Manager (Semua Setuju)", 72),
      WorkflowTemplate("tpl-rec-req", "TPL_REC_REQ", "Permintaan Rekrutmen", WorkflowModule.RECRUITMENT, "RECRUITMENT_REQ", "Persetujuan kebutuhan posisi oleh HR & Finance.", ApprovalMode.SEQUENTIAL, "Dept Manager → HR → Finance", 72),
      WorkflowTemplate("tpl-hc-req", "TPL_HC_REQ", "Permintaan Headcount", WorkflowModule.WORKFORCE, "HEADCOUNT_REQ", "Persetujuan penambahan formasi kerja departemen.", ApprovalMode.SEQUENTIAL, "Dept Manager → Tenant Owner", 72),
      WorkflowTemplate("tpl-pay-appr", "TPL_PAY_APPR", "Persetujuan Payroll", WorkflowModule.PAYROLL, "PAYROLL_APPROVAL", "Pemisahan tugas maker-checker antara Payroll Admin, Finance, dan Owner.", ApprovalMode.SEQUENTIAL, "Finance Checker → Owner", 24),
      WorkflowTemplate("tpl-pay-corr", "TPL_PAY_CORR", "Koreksi Payroll", WorkflowModule.PAYROLL, "PAYROLL_CORRECTION", "Audit wajib sebelum penyesuaian slip gaji final.", ApprovalMode.PARALLEL, "HR Manager + Finance (Semua Setuju)", 24),
      WorkflowTemplate("tpl-policy", "TPL_POLICY", "Perubahan Kebijakan Perusahaan", WorkflowModule.POLICY, "POLICY_CHANGE", "Persetujuan kebijakan berdampak tinggi oleh HR & Owner.", ApprovalMode.SEQUENTIAL, "HR Manager → Tenant Owner", 72),
    )
}
