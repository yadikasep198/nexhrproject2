package com.example

import com.example.core.designsystem.color.NexColors
import com.example.core.designsystem.color.NexLightColorScheme
import com.example.core.designsystem.dimension.NexDimensions
import com.example.core.designsystem.shape.NexRadius
import com.example.core.designsystem.spacing.NexSpacing
import com.example.core.location.LocationHelper
import com.example.core.model.NexRole
import com.example.core.model.WorkStatus
import com.example.feature.employee.presentation.NexViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexDesignSystemUnitTest {

  @Test
  fun design_tokens_match_ui01a_contract() {
    assertEquals(NexColors.Primary, NexLightColorScheme.primary)
    assertEquals(NexColors.Background, NexLightColorScheme.background)
    assertTrue("Touch target must meet 48dp accessibility minimum", NexDimensions.MinTouchTarget.value >= 48f)
    assertTrue("Button height must meet 48dp accessibility minimum", NexDimensions.ButtonHeight.value >= 48f)
    assertTrue(NexSpacing.ScreenPadding.value >= 16f)
    assertTrue(NexRadius.Pill.value >= 999f)
  }

  @Test
  fun haversine_distance_returns_zero_for_identical_points() {
    val distance = LocationHelper.haversineMeters(-6.2246, 106.8098, -6.2246, 106.8098)
    assertEquals(0.0, distance, 0.01)
  }

  @Test
  fun viewmodel_inbox_badge_clears_after_mark_all_read() {
    val vm = NexViewModel()
    assertEquals(3, vm.uiState.value.unreadInboxCount)
    vm.markAllNotificationsRead()
    assertEquals(0, vm.uiState.value.unreadInboxCount)
  }

  @Test
  fun viewmodel_leave_submission_and_role_switch_update_state() {
    val vm = NexViewModel()
    val initialCount = vm.uiState.value.leaveRequests.size
    vm.submitLeaveRequest("Cuti Tahunan", "12-13 Jan 2027", 2, "Keperluan keluarga")
    assertEquals(initialCount + 1, vm.uiState.value.leaveRequests.size)
    vm.selectPreviewRole(NexRole.HR_MANAGER)
    assertEquals(NexRole.HR_MANAGER, vm.uiState.value.selectedPreviewRole)
    vm.setWorkStatusForPreview(WorkStatus.NOT_CHECKED_IN)
    assertEquals("--:--", vm.uiState.value.checkInTimeLabel)
  }
}
