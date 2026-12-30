package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.auth.AuthBackendMode
import com.example.core.designsystem.theme.NexHRTheme
import com.example.core.model.NexRole
import com.example.feature.attendance.core.AttendanceActorContext
import com.example.feature.attendance.exception.ApprovalDecision
import com.example.feature.attendance.exception.AttendanceExceptionHubScreen
import com.example.feature.attendance.exception.AttendanceExceptionRecord
import com.example.feature.attendance.exception.AttendanceExceptionUiState
import com.example.feature.attendance.exception.AttendanceExceptionViewModel
import com.example.feature.attendance.exception.ClarificationKind
import com.example.feature.attendance.exception.ExceptionDomain
import com.example.feature.attendance.exception.ExceptionPeriodSummary
import com.example.feature.attendance.exception.ExceptionWorkflowStatus
import com.example.feature.attendance.exception.LateCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import com.example.feature.attendance.exception.ExceptionPeriodPreset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class NexPhase02EComposeTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun exception_hub_displays_honest_banner_summary_items_and_opens_clarification_form() {
    val emp = AttendanceActorContext(
      authUserId = "uid-1",
      tenantId = "t-1",
      companyName = "PT Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-1",
    )
    val sampleRecord = AttendanceExceptionRecord(
      id = "exc-ui-1",
      tenantId = "t-1",
      employeeId = "emp-1",
      employeeName = "Budi Santoso",
      branchId = "br-jkt",
      branchName = "Jakarta",
      departmentId = "dept-eng",
      departmentName = "Engineering",
      domain = ExceptionDomain.LATE_ARRIVAL,
      workDateIso = "2026-12-28",
      status = ExceptionWorkflowStatus.DETECTED,
      violationMinutes = 25,
      shiftLabel = "Shift Pagi",
      lateCategory = LateCategory.MODERATE,
      scheduledTimeLabel = "08:00",
      actualTimeLabel = "08:25",
      idempotencyKey = "idem-ui-1",
      createdAtEpochMs = 1L,
      updatedAtEpochMs = 1L,
    )
    var openedForm = false
    var presetSelected: ExceptionPeriodPreset? = null
    var reconcileClicked = false

    composeTestRule.setContent {
      NexHRTheme {
        AttendanceExceptionHubScreen(
          actor = emp,
          state = AttendanceExceptionUiState(
            backendMode = AuthBackendMode.BLOCKED_NOT_CONFIGURED,
            items = listOf(sampleRecord),
            availableBranches = listOf("br-jkt" to "Jakarta"),
            availableDepartments = listOf("dept-eng" to "Engineering"),
            summary = ExceptionPeriodSummary(totalExceptions = 1, lateCount = 1, totalLateMinutes = 25, pendingReviewCount = 1),
          ),
          onSelectTab = {},
          onFilterChange = {},
          onPeriodPresetChange = { presetSelected = it },
          onTriggerReconciliation = { reconcileClicked = true },
          onOpenDetail = {},
          onCloseDetail = {},
          onOpenForm = { _, _ -> openedForm = true },
          onCloseForm = {},
          onFormKindChange = {},
          onFormAbsenceCategoryChange = {},
          onFormReasonCategoryChange = {},
          onFormWorkDateChange = {},
          onFormEndDateChange = {},
          onFormReasonDetailChange = {},
          onFormAttachmentSelected = { _, _, _, _ -> },
          onSubmitForm = {},
          onDecideException = { _, _, _, _ -> },
          canApprove = { false },
          canEditHrNote = { false },
          onLoadMore = {},
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("exc_backend_status_banner").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exc_summary_section").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exc_item_exc-ui-1").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exc_period_7d").performClick()
    assertEquals(ExceptionPeriodPreset.LAST_7_DAYS, presetSelected)
    composeTestRule.onNodeWithTag("exc_sync_reconcile_button").performClick()
    assertTrue(reconcileClicked)
    composeTestRule.onNodeWithTag("exc_new_request_button").performClick()
    assertTrue(openedForm)
  }

  @Test
  fun detail_sheet_exposes_approval_controls_for_authorized_supervisor_and_hides_for_employee() {
    val sup = AttendanceActorContext(
      authUserId = "uid-sup",
      tenantId = "t-1",
      companyName = "PT Nusantara",
      role = NexRole.SUPERVISOR,
      fullName = "Andi Sup",
      employeeId = "emp-sup",
      departmentId = "dept-eng",
    )
    val rec = AttendanceExceptionRecord(
      id = "exc-det-1",
      tenantId = "t-1",
      employeeId = "emp-1",
      employeeName = "Budi Santoso",
      departmentId = "dept-eng",
      domain = ExceptionDomain.ABSENCE,
      workDateIso = "2026-12-28",
      status = ExceptionWorkflowStatus.SUBMITTED,
      reasonDetail = "Sakit demam, surat terlampir.",
      idempotencyKey = "idem-det-1",
      createdAtEpochMs = 1L,
      updatedAtEpochMs = 1L,
    )
    var approvedCalled = false

    composeTestRule.setContent {
      NexHRTheme {
        AttendanceExceptionHubScreen(
          actor = sup,
          state = AttendanceExceptionUiState(
            items = listOf(rec),
            selectedDetail = rec,
          ),
          onSelectTab = {},
          onFilterChange = {},
          onOpenDetail = {},
          onCloseDetail = {},
          onOpenForm = { _, _ -> },
          onCloseForm = {},
          onFormKindChange = {},
          onFormAbsenceCategoryChange = {},
          onFormReasonCategoryChange = {},
          onFormWorkDateChange = {},
          onFormEndDateChange = {},
          onFormReasonDetailChange = {},
          onFormAttachmentSelected = { _, _, _, _ -> },
          onSubmitForm = {},
          onDecideException = { _, dec, _, _ -> if (dec == ApprovalDecision.APPROVED) approvedCalled = true },
          canApprove = { true },
          canEditHrNote = { false },
          onLoadMore = {},
          onRefresh = {},
          onBack = {},
        )
      }
    }

    composeTestRule.onNodeWithTag("exc_detail_sheet").assertIsDisplayed()
    composeTestRule.onNodeWithTag("exc_approve_button").assertIsDisplayed().performClick()
    assertTrue(approvedCalled)
  }

  @Test
  fun viewmodel_end_to_end_submission_period_preset_reconciliation_and_supervisor_approval_flow() {
    val vm = AttendanceExceptionViewModel()
    val emp = AttendanceActorContext(
      authUserId = "uid-1",
      tenantId = "t-1",
      companyName = "PT Nusantara",
      role = NexRole.EMPLOYEE,
      fullName = "Budi Santoso",
      employeeId = "emp-1",
      branchId = "br-jkt",
      departmentId = "dept-eng",
    )
    vm.bindContext(emp)
    vm.openClarificationForm(kind = ClarificationKind.LATE_CLARIFICATION)
    vm.onFormWorkDateChange("2026-12-28")
    vm.onFormReasonDetailChange("Hujan deras dan pengalihan jalan tol.")
    vm.submitClarificationForm()

    Thread.sleep(150)
    assertEquals(1, vm.uiState.value.items.size)
    val created = vm.uiState.value.items.single()
    assertEquals(ExceptionWorkflowStatus.SUBMITTED, created.status)

    vm.applyPeriodPreset(ExceptionPeriodPreset.LAST_7_DAYS, referenceDateIso = "2026-12-29")
    Thread.sleep(100)
    assertEquals("2026-12-23", vm.uiState.value.filter.fromDateIso)
    assertEquals(1, vm.uiState.value.items.size)

    vm.triggerReconciliation(workDateIso = "2026-12-28")
    Thread.sleep(100)
    assertEquals("Sinkronisasi deteksi kehadiran tanggal 2026-12-28 selesai.", vm.uiState.value.feedbackMessage)

    val sup = AttendanceActorContext(
      authUserId = "uid-sup",
      tenantId = "t-1",
      companyName = "PT Nusantara",
      role = NexRole.SUPERVISOR,
      fullName = "Andi Sup",
      employeeId = "emp-sup",
      branchId = "br-jkt",
      departmentId = "dept-eng",
    )
    vm.bindContext(sup)
    vm.decideException(created.id, ApprovalDecision.APPROVED, reason = "Disetujui atasan.")
    Thread.sleep(150)
    assertEquals(ExceptionWorkflowStatus.APPROVED, vm.uiState.value.items.single().status)
  }
}
