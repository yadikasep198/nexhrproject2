package com.example.feature.experience.core.domain

import com.example.core.model.NexRole

/**
 * Granular Permission-Based Access Control (PBAC) for Phase 09G — Employee Experience & Smart Self-Service.
 * Personalization NEVER bypasses permissions or tenant boundaries.
 * Platform Super Admin is strictly excluded from Android tenant experience data.
 */
object ExperiencePermissions {
  const val DAILY_VIEW = "experience.daily.view"
  const val SELF_SERVICE_USE = "experience.self_service.use"
  const val SEARCH_USE = "experience.search.use"
  const val SEARCH_TEAM = "experience.search.team"
  const val SEARCH_ORG_WIDE = "experience.search.org_wide"
  const val DOCUMENTS_OWN = "experience.documents.own"
  const val DOCUMENTS_HR_AUDIT = "experience.documents.hr_audit"
  const val JOURNEY_VIEW = "experience.journey.view"
  const val JOURNEY_HR_MANAGE = "experience.journey.hr_manage"
  const val NOTIFICATIONS_MANAGE = "experience.notifications.manage"
  const val ANALYTICS_VIEW = "experience.analytics.view"
  const val OFFLINE_QUEUE_USE = "experience.offline_queue.use"

  fun permissionsForRole(role: NexRole): Set<String> =
    when (role) {
      NexRole.EMPLOYEE ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          DOCUMENTS_OWN,
          JOURNEY_VIEW,
          NOTIFICATIONS_MANAGE,
          OFFLINE_QUEUE_USE,
        )

      NexRole.SUPERVISOR ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          SEARCH_TEAM,
          DOCUMENTS_OWN,
          JOURNEY_VIEW,
          NOTIFICATIONS_MANAGE,
          OFFLINE_QUEUE_USE,
        )

      NexRole.DEPARTMENT_MANAGER, NexRole.BRANCH_MANAGER ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          SEARCH_TEAM,
          DOCUMENTS_OWN,
          JOURNEY_VIEW,
          NOTIFICATIONS_MANAGE,
          ANALYTICS_VIEW,
          OFFLINE_QUEUE_USE,
        )

      NexRole.HR_ADMIN, NexRole.HR_MANAGER ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          SEARCH_TEAM,
          SEARCH_ORG_WIDE,
          DOCUMENTS_OWN,
          DOCUMENTS_HR_AUDIT,
          JOURNEY_VIEW,
          JOURNEY_HR_MANAGE,
          NOTIFICATIONS_MANAGE,
          ANALYTICS_VIEW,
          OFFLINE_QUEUE_USE,
        )

      NexRole.PAYROLL_ADMIN, NexRole.FINANCE ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          DOCUMENTS_OWN,
          JOURNEY_VIEW,
          NOTIFICATIONS_MANAGE,
          ANALYTICS_VIEW,
          OFFLINE_QUEUE_USE,
        )

      NexRole.TENANT_ADMIN, NexRole.TENANT_OWNER ->
        setOf(
          DAILY_VIEW,
          SELF_SERVICE_USE,
          SEARCH_USE,
          SEARCH_TEAM,
          SEARCH_ORG_WIDE,
          DOCUMENTS_OWN,
          JOURNEY_VIEW,
          NOTIFICATIONS_MANAGE,
          ANALYTICS_VIEW,
          OFFLINE_QUEUE_USE,
        )

      NexRole.PLATFORM_SUPER_ADMIN -> emptySet()
    }
}

data class ExperienceContext(
  val tenantId: String,
  val companyName: String,
  val actorEmployeeId: String,
  val actorName: String,
  val role: NexRole,
  val branchId: String = "wp-jakarta-hq",
  val branchName: String = "Jakarta HQ",
  val departmentId: String = "dept-product-design",
  val departmentName: String = "Product Design",
  val position: String = "Senior Product Designer",
  val employmentStatus: String = "PKWTT",
  val workScheduleLabel: String = "08:00 - 17:00 WIB",
  val timezoneId: String = "Asia/Jakarta",
  val isOnline: Boolean = true,
  val permissions: Set<String> = ExperiencePermissions.permissionsForRole(role),
) {
  fun hasPermission(code: String): Boolean = code in permissions

  val canAccessExperience: Boolean
    get() = role != NexRole.PLATFORM_SUPER_ADMIN && hasPermission(ExperiencePermissions.DAILY_VIEW)

  val canViewAnalytics: Boolean
    get() = hasPermission(ExperiencePermissions.ANALYTICS_VIEW)

  val canSearchTeam: Boolean
    get() = hasPermission(ExperiencePermissions.SEARCH_TEAM)

  val canSearchOrgWide: Boolean
    get() = hasPermission(ExperiencePermissions.SEARCH_ORG_WIDE)
}
