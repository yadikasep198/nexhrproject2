package com.example.feature.leave.data.dto

/**
 * Supabase table DTOs for PHASE UI-01E Leave & Permission Management.
 * Security notes:
 * - Every table is scoped by `tenant_id` (UUID) with Row Level Security enabled.
 * - Never embed a Supabase `service_role` key inside the Android APK.
 * - Balance mutations & approvals happen strictly inside atomic Postgres RPC / Edge Functions.
 */

// Table: leave_types
data class LeaveTypeDto(
  val id: String,
  val tenant_id: String,
  val code: String,
  val name: String,
  val description: String = "",
  val unit: String = "DAY",
  val accent_color_key: String = "emerald",
  val is_active: Boolean = true,
  val uses_balance: Boolean = true,
  val allow_half_day: Boolean = false,
  val allow_hourly: Boolean = false,
  val requires_attachment: Boolean = false,
  val attachment_required_after_days: Int? = null,
  val show_in_summary_grid: Boolean = true,
  val sort_order: Int = 0,
)

// Table: leave_policies
data class LeavePolicyDto(
  val id: String,
  val tenant_id: String,
  val leave_type_id: String,
  val version: Int = 1,
  val source_tier: String = "COMPANY_POLICY",
  val source_reference: String,
  val effective_from: String,
  val effective_to: String? = null,
  val min_tenure_months: Int = 0,
  val max_consecutive_days: Int? = null,
  val min_notice_days: Int = 0,
  val allow_negative_balance: Boolean = false,
  val reserve_on_submit: Boolean = true,
  val allow_team_absence_summary: Boolean = false,
  val max_attachment_bytes: Long = 5L * 1024L * 1024L,
  val allowed_attachment_extensions: List<String> = listOf("pdf", "jpg", "jpeg", "png"),
)

// Table: leave_accrual_rules
data class LeaveAccrualRuleDto(
  val id: String,
  val tenant_id: String,
  val leave_policy_id: String,
  val frequency_label: String,
  val amount_per_cycle: Double,
  val max_balance_cap: Double? = null,
  val prorate_on_join: Boolean = true,
)

// Table: leave_transactions (immutable balance ledger)
data class LeaveTransactionDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val leave_type_id: String,
  val transaction_type: String,
  val quantity: Double,
  val effective_date: String,
  val reference_id: String? = null,
  val created_by: String,
  val created_at: String,
  val reason: String,
  val source: String,
  val is_expired: Boolean = false,
)

// Table: leave_balances (read-only derived projection view)
data class LeaveBalanceViewDto(
  val tenant_id: String,
  val employee_id: String,
  val leave_type_id: String,
  val total_quota: Double,
  val permanent_used: Double,
  val pending_reserved: Double,
  val expired_units: Double,
  val available_balance: Double,
)

// Table: leave_requests
data class LeaveRequestDto(
  val id: String,
  val request_number: String,
  val tenant_id: String,
  val employee_id: String,
  val leave_type_id: String,
  val leave_type_name: String,
  val unit: String = "DAY",
  val start_date: String,
  val end_date: String,
  val half_day_period: String = "FULL_DAY",
  val start_time: String? = null,
  val end_time: String? = null,
  val duration_units: Double,
  val working_days_count: Int,
  val reason: String,
  val additional_note: String = "",
  val delegate_name: String = "",
  val status: String,
  val submitted_at: String,
  val approver_name: String,
  val decision_note: String? = null,
  val idempotency_key: String,
)

// Table: leave_request_attachments (private Supabase Storage bucket)
data class LeaveRequestAttachmentDto(
  val id: String,
  val tenant_id: String,
  val leave_request_id: String,
  val file_name: String,
  val extension: String,
  val size_bytes: Long,
  val storage_path: String,
)

// Table: holiday_calendars
data class HolidayCalendarDto(
  val id: String,
  val tenant_id: String?,
  val holiday_date: String,
  val name: String,
  val is_national: Boolean = true,
)

// Table: leave_calendar_entries
data class LeaveCalendarEntryDto(
  val id: String,
  val tenant_id: String,
  val employee_id: String,
  val entry_date: String,
  val kind: String,
  val title: String,
  val subtitle: String? = null,
  val reference_request_id: String? = null,
)
