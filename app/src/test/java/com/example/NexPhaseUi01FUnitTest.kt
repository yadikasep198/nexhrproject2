package com.example

import com.example.feature.attendance.data.AttendancePreviewSeed
import com.example.feature.inbox.data.NotificationDto
import com.example.feature.inbox.data.PreviewAnnouncementRepository
import com.example.feature.inbox.data.PreviewNotificationRepository
import com.example.feature.inbox.data.toDomain
import com.example.feature.inbox.domain.Announcement
import com.example.feature.inbox.domain.AnnouncementAudience
import com.example.feature.inbox.domain.AnnouncementAudienceScope
import com.example.feature.inbox.domain.InboxSecurityRules
import com.example.feature.inbox.domain.NotificationCategory
import com.example.feature.inbox.domain.NotificationItem
import com.example.feature.inbox.domain.NotificationRepository
import com.example.feature.inbox.domain.NotificationStatus
import com.example.feature.inbox.domain.NotificationTarget
import com.example.feature.inbox.presentation.InboxViewModel
import com.example.feature.profile.data.EmployeeBenefitDto
import com.example.feature.profile.data.EmployeeDirectoryPublicDto
import com.example.feature.profile.data.PreviewDirectoryRepository
import com.example.feature.profile.data.PreviewDocumentRepository
import com.example.feature.profile.data.PreviewProfileRepository
import com.example.feature.profile.data.toDomain
import com.example.feature.profile.domain.DocumentCategory
import com.example.feature.profile.domain.DocumentStatus
import com.example.feature.profile.domain.EmployeeDocument
import com.example.feature.profile.domain.ProfileSecurityRules
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhaseUi01FUnitTest {

  private val tenant = AttendancePreviewSeed.TENANT_ID
  private val employee = AttendancePreviewSeed.EMPLOYEE_ID

  @Test
  fun notification_unread_mark_read_and_bulk_read_work_accurately() = runTest {
    val repo = PreviewNotificationRepository(tenant, employee)
    assertEquals(3, repo.getUnreadCount().getOrThrow())

    val updated = repo.markAsRead("msg-1").getOrThrow()
    assertEquals(NotificationStatus.READ, updated.status)
    assertEquals(2, repo.getUnreadCount().getOrThrow())

    val changedCount = repo.markAllAsRead().getOrThrow()
    assertEquals(2, changedCount)
    assertEquals(0, repo.getUnreadCount().getOrThrow())
  }

  @Test
  fun inbox_viewmodel_does_not_drop_unread_badge_when_server_mark_read_fails() = runTest {
    val failingRepo =
      object : NotificationRepository {
        private val sample =
          NotificationItem(
            id = "n-1",
            tenantId = tenant,
            recipientEmployeeId = employee,
            title = "Test",
            body = "Body",
            category = NotificationCategory.PAYSLIP,
            status = NotificationStatus.UNREAD,
            timestampLabel = "Now",
          )

        override suspend fun getNotifications(category: NotificationCategory?, page: Int, pageSize: Int) =
          Result.success(listOf(sample))

        override suspend fun getUnreadCount() = Result.success(1)

        override suspend fun markAsRead(notificationId: String): Result<NotificationItem> =
          Result.failure(IllegalStateException("Network error"))

        override suspend fun markAllAsRead(): Result<Int> = Result.failure(IllegalStateException("Network error"))
        override suspend fun archiveNotification(notificationId: String): Result<Unit> =
          Result.failure(IllegalStateException("Network error"))
      }

    val vm = InboxViewModel(notificationRepository = failingRepo, announcementRepository = PreviewAnnouncementRepository(tenant))
    // Give init coroutine time to settle via direct check after synchronous repo
    Thread.sleep(50)
    val initialUnread = vm.uiState.value.unreadCount
    val first = vm.uiState.value.notifications.firstOrNull()
    if (first != null) {
      vm.openNotification(first)
      Thread.sleep(50)
      assertEquals(initialUnread, vm.uiState.value.unreadCount)
      assertTrue(vm.uiState.value.notifications.first().isUnread)
    }
  }

  @Test
  fun announcement_audience_scoping_blocks_other_department_and_cross_tenant() = runTest {
    val repo = PreviewAnnouncementRepository(tenant)
    val visible =
      repo.getAnnouncementsForEmployee(
        tenantId = tenant,
        branchId = "wp-jakarta-hq",
        departmentId = "dept-product-design",
        groups = setOf("PRODUCT"),
      ).getOrThrow()

    assertTrue(visible.any { it.id == "ann-1" }) // COMPANY
    assertTrue(visible.any { it.id == "ann-2" }) // BRANCH Jakarta HQ
    assertFalse(visible.any { it.id == "ann-3-other-dept" }) // DEPARTMENT Finance blocked

    val foreignAnnouncement =
      Announcement(
        id = "ann-foreign",
        tenantId = "tenant-other-999",
        title = "Rahasia",
        summary = "",
        fullContent = "",
        authorName = "Other",
        authorRole = "HR",
        publishedAtLabel = "Now",
        validPeriodLabel = "Now",
        audience = AnnouncementAudience(AnnouncementAudienceScope.COMPANY, "All"),
      )
    assertFalse(
      InboxSecurityRules.isAnnouncementVisibleToEmployee(
        announcement = foreignAnnouncement,
        employeeTenantId = tenant,
        employeeBranchId = "wp-jakarta-hq",
        employeeDepartmentId = "dept-product-design",
        employeeGroups = emptySet(),
      )
    )
  }

  @Test
  fun deep_link_security_blocks_cross_tenant_wrong_recipient_missing_permission_and_unsafe_urls() {
    val validItem =
      NotificationItem(
        id = "n-1",
        tenantId = tenant,
        recipientEmployeeId = employee,
        title = "Slip Gaji",
        body = "Ready",
        category = NotificationCategory.PAYSLIP,
        status = NotificationStatus.UNREAD,
        timestampLabel = "Now",
        target = NotificationTarget.Payslip,
        requiredPermission = "PAYSLIP_READ",
      )

    assertTrue(InboxSecurityRules.canOpenNotificationTarget(validItem, tenant, employee, setOf("PAYSLIP_READ")))
    assertFalse(InboxSecurityRules.canOpenNotificationTarget(validItem, tenant, employee, emptySet()))
    assertFalse(InboxSecurityRules.canOpenNotificationTarget(validItem, "tenant-other", employee, setOf("PAYSLIP_READ")))
    assertFalse(InboxSecurityRules.canOpenNotificationTarget(validItem, tenant, "emp-other", setOf("PAYSLIP_READ")))

    assertTrue(InboxSecurityRules.validateRawDeepLink("nexhr://app/inbox/123"))
    assertFalse(InboxSecurityRules.validateRawDeepLink("javascript:alert(1)"))
    assertFalse(InboxSecurityRules.validateRawDeepLink("https://evil.example/phish"))
    assertFalse(InboxSecurityRules.validateRawDeepLink("nexhr://app/../admin"))
  }

  @Test
  fun directory_dto_and_repository_never_expose_sensitive_fields_or_cross_tenant_employees() = runTest {
    val dto =
      EmployeeDirectoryPublicDto(
        id = "d-1",
        tenant_id = tenant,
        full_name = "Budi",
        initials = "BS",
        position_name = "Designer",
        department_id = "dept-1",
        department_name = "Produk",
        branch_id = "wp-1",
        branch_name = "Jakarta HQ",
        work_email = "budi@example.id",
        work_phone_ext = "204",
      )
    assertFalse(ProfileSecurityRules.hasDisallowedDirectoryField(dto.exportedFieldKeys()))
    assertTrue(ProfileSecurityRules.hasDisallowedDirectoryField(setOf("full_name", "nik_ktp")))
    assertTrue(ProfileSecurityRules.hasDisallowedDirectoryField(setOf("salary")))

    val repo = PreviewDirectoryRepository(tenant)
    val result = repo.searchDirectory(tenant, query = "", page = 0, pageSize = 20).getOrThrow()
    assertTrue(result.items.all { it.tenantId == tenant })
    assertFalse(result.items.any { it.id == "d-foreign" })
  }

  @Test
  fun document_access_policy_enforces_owner_and_tenant_isolation() = runTest {
    val repo = PreviewDocumentRepository(tenant, employee)
    val docs = repo.getDocumentsForEmployee(tenant, employee).getOrThrow()
    assertFalse(docs.any { it.id == "doc-foreign" })
    assertTrue(docs.any { it.id == "doc-8" }) // Company policy accessible

    val otherEmployeeDoc =
      EmployeeDocument(
        id = "doc-secret",
        tenantId = tenant,
        ownerEmployeeId = "emp-other-99",
        title = "KTP Orang Lain",
        category = DocumentCategory.IDENTITY_RESTRICTED,
        issuedDateLabel = "2026",
        expiryDateLabel = null,
        status = DocumentStatus.ACTIVE,
        fileSizeLabel = "100 KB",
        storageBucket = "identity-private",
        storagePath = "secret.pdf",
        isPrivate = true,
      )
    assertFalse(ProfileSecurityRules.canAccessDocument(otherEmployeeDoc, tenant, employee))

    val signedUrlAttempt = repo.requestSignedDownloadUrl(docs.first())
    assertTrue(signedUrlAttempt.isFailure)
  }

  @Test
  fun emergency_contact_validation_and_hr_approval_queue_and_dto_mappers() = runTest {
    assertNotNull(ProfileSecurityRules.validateEmergencyContactChange("A", "Istri", "123", "", ""))
    assertNull(ProfileSecurityRules.validateEmergencyContactChange("Rina Wijaya", "Istri", "081344219900", "Jakarta", "Nomor baru aktif"))

    val repo = PreviewProfileRepository(tenant, employee)
    val req = repo.submitEmergencyContactChange("Rina Wijaya", "Istri", "081344219900", "Jakarta", "Ganti nomor aktif").getOrThrow()
    assertEquals("Menunggu Persetujuan HR", req.status.label)
    assertTrue(req.phoneNumber.contains("•")) // Masked!

    val notifDto =
      NotificationDto(
        id = "nd-1",
        tenant_id = tenant,
        recipient_employee_id = employee,
        title = "Lembur Disetujui",
        body = "OK",
        category = "OVERTIME_APPROVED",
        status = "UNREAD",
        timestamp_label = "Now",
        target_type = "OVERTIME",
      )
    val notif = notifDto.toDomain()
    assertEquals(NotificationCategory.OVERTIME_APPROVED, notif.category)
    assertEquals(NotificationTarget.OvertimeTab, notif.target)

    val benefitDto =
      EmployeeBenefitDto(
        id = "bd-1",
        tenant_id = tenant,
        employee_id = employee,
        title = "BPJS Kesehatan",
        category = "BPJS_KESEHATAN",
        provider_name = "BPJS",
        status_label = "Aktif",
        coverage_label = "Kelas 1",
        membership_number_raw = "0001234567890",
        remaining_balance_label = null,
        notes = "Preview",
      )
    val benefit = benefitDto.toDomain()
    assertEquals("••••••••7890", benefit.maskedMembershipNumber)
    assertFalse(benefit.isLiveProviderSynced)
  }
}
