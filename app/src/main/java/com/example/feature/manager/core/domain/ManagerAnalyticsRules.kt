package com.example.feature.manager.core.domain

import com.example.feature.supervisor.core.domain.ApprovalActionType

/**
 * Documented pure Kotlin analytics, scope, validation, and security rules for Manager (UI-03).
 * Never fabricate missing metrics — return null ("Not Available") when source data is insufficient.
 */
object ManagerAnalyticsRules {

  const val ATTENDANCE_RATE_DEFINITION =
    "Pembilang: hari kerja hadir + terlambat dalam cakupan. Penyebut: total hari kerja terjadwal (tidak termasuk libur & cuti disetujui). Periode: bulan berjalan."
  const val TURNOVER_RATE_DEFINITION =
    "Pembilang: pemisahan sukarela + non-sukarela dalam periode. Penyebut: rata-rata headcount aktif periode tersebut × 100%."
  const val HEADCOUNT_DEFINITION =
    "Membedakan Total Headcount (aktif + cuti panjang/non-aktif sementara), Active Headcount (aktif bekerja), dan FTE (Full-Time Equivalent)."
  const val GOAL_ACHIEVEMENT_DEFINITION =
    "Rata-rata berbobot setara dari progres seluruh Key Results / KPI terintegrasi pada departemen selama periode aktif."

  fun filterMembersInScope(
    members: List<DepartmentMember>,
    context: ManagerContext,
  ): List<DepartmentMember> {
    if (!context.hasPermission(ManagerPermissions.DEPARTMENT_MEMBERS_VIEW)) return emptyList()
    return members.filter { member ->
      member.tenantId == context.tenantId &&
        member.departmentId in context.scopedDepartmentIds &&
        (context.scopeLevel != ManagerScopeLevel.REPORTING_TREE || member.isDirectReport)
    }
  }

  /** Returns null ("Not Available") if scheduledWorkDays <= 0. */
  fun calculateAttendanceRatePercent(
    presentDays: Int,
    lateDays: Int,
    scheduledWorkDays: Int,
  ): Double? {
    if (scheduledWorkDays <= 0 || presentDays < 0 || lateDays < 0) return null
    val attended = (presentDays + lateDays).coerceAtMost(scheduledWorkDays)
    return ((attended.toDouble() / scheduledWorkDays.toDouble()) * 1000.0).toInt() / 10.0
  }

  /** Returns null ("Not Available") if opening/closing headcount average is 0. */
  fun calculateTurnoverRatePercent(
    separations: Int,
    openingActiveHeadcount: Int,
    closingActiveHeadcount: Int,
  ): Double? {
    val avgHeadcount = (openingActiveHeadcount + closingActiveHeadcount) / 2.0
    if (avgHeadcount <= 0.0 || separations < 0) return null
    return ((separations.toDouble() / avgHeadcount) * 1000.0).toInt() / 10.0
  }

  /** Distinguishes active vs total headcount and FTE safely. */
  fun computeHeadcountBreakdown(members: List<DepartmentMember>): Triple<Int, Int, Double> {
    val total = members.size
    val active = members.count { it.isActive }
    val fte = active.toDouble() // 1.0 FTE per active full-time record in preview
    return Triple(total, active, fte)
  }

  fun calculateGoalAchievementPercent(objectives: List<DepartmentObjective>): Int? {
    val valid = objectives.mapNotNull { it.progressPercent }
    return if (valid.isEmpty()) null else valid.average().toInt().coerceIn(0, 100)
  }

  fun calculateWorkforceCapacityPercent(activeHeadcount: Int, plannedHeadcount: Int): Int? {
    if (plannedHeadcount <= 0 || activeHeadcount < 0) return null
    return ((activeHeadcount.toDouble() / plannedHeadcount.toDouble()) * 100.0).toInt().coerceAtLeast(0)
  }

  fun calculateStaffingGap(
    plannedHeadcount: Int,
    activeHeadcount: Int,
    approvedPipeline: Int,
    projectedAttrition: Int,
  ): Int = (plannedHeadcount - activeHeadcount - approvedPipeline + projectedAttrition).coerceAtLeast(0)

  fun validateRequisition(
    positionTitle: String,
    requestedCount: Int,
    justification: String,
    targetDate: String,
    context: ManagerContext,
  ): String? {
    if (!context.hasPermission(ManagerPermissions.RECRUITMENT_REQUISITION_CREATE)) {
      return "Akses ditolak: izin recruitment.requisition.create diperlukan."
    }
    if (positionTitle.trim().length < 3) return "Judul posisi minimal 3 karakter."
    if (requestedCount !in 1..50) return "Jumlah kebutuhan harus antara 1 hingga 50 posisi."
    if (justification.trim().length < 10) return "Alasan kebutuhan tenaga kerja minimal 10 karakter."
    if (targetDate.trim().isEmpty()) return "Target pemenuhan wajib diisi."
    return null
  }

  fun validateManagerApprovalAction(
    approval: ManagerApproval,
    action: ApprovalActionType,
    context: ManagerContext,
    alreadyProcessedIds: Set<String> = emptySet(),
  ): String? {
    if (approval.tenantId != context.tenantId) return "Akses ditolak: approval berasal dari tenant berbeda."
    if (approval.departmentId !in context.scopedDepartmentIds) return "Akses ditolak: approval berada di luar departemen Anda."
    if (!context.hasPermission(ManagerPermissions.APPROVAL_ACTION)) {
      return "Anda tidak memiliki izin approval.action."
    }
    if (!context.hasPermission(approval.requiredPermission)) {
      return "Anda tidak memiliki izin ${approval.requiredPermission}."
    }
    if (approval.requesterEmployeeId == context.managerEmployeeId) {
      return "Self-approval dilarang: Manager tidak dapat memproses pengajuan sendiri."
    }
    if (!approval.isActionable || approval.id in alreadyProcessedIds) {
      return "Pengajuan ini sudah diproses sebelumnya (tindakan duplikat dicegah)."
    }
    return null
  }

  fun canViewDepartmentBudget(context: ManagerContext): Boolean =
    context.hasPermission(ManagerPermissions.BUDGET_DEPARTMENT_VIEW)

  fun canViewPayrollData(context: ManagerContext): Boolean =
    context.hasPermission("payroll.view_salary") || context.hasPermission("payroll.view_payslip")

  fun canExportAnalytics(context: ManagerContext): Boolean =
    context.hasPermission(ManagerPermissions.ANALYTICS_EXPORT)

  fun canManageStructure(context: ManagerContext): Boolean =
    context.hasPermission(ManagerPermissions.DEPARTMENT_MANAGE)

  fun canAccessConfidentialReview(review: PerformanceReview, context: ManagerContext): Boolean =
    review.tenantId == context.tenantId &&
      review.departmentId in context.scopedDepartmentIds &&
      review.isInManagerScope &&
      context.hasPermission(ManagerPermissions.PERFORMANCE_REVIEW_VIEW)

  val forbiddenManagerFieldKeys: Set<String> =
    setOf(
      "salary",
      "base_salary",
      "payslip",
      "nik_ktp",
      "ktp_number",
      "bank_account",
      "bank_account_number",
      "npwp",
      "tax_id",
      "personal_documents",
      "medical_record",
    )
}
