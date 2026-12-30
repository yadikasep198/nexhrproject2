package com.example.feature.leave.data.remote

import com.example.feature.leave.data.dto.LeaveRequestDto

/**
 * Remote Supabase RPC & Storage contracts for PHASE UI-02.
 *
 * Security rules:
 * - Client calls atomic Postgres RPCs (`rpc_submit_leave_request`, `rpc_cancel_leave_request`)
 *   with JWT auth (`auth.uid()`); server enforces tenant membership, RLS, policy validation,
 *   row-level locking (`SELECT ... FOR UPDATE`) for concurrent balance safety, and immutable ledger writes.
 * - Attachments upload to PRIVATE bucket `leave-attachments/{tenant_id}/{employee_id}/{request_id}/...`
 *   and are read exclusively via short-lived Signed URLs.
 */
interface LeaveRemoteDataSource {
  suspend fun submitLeaveRequestRpc(payload: LeaveRequestDto): Result<LeaveRequestDto>
  suspend fun cancelLeaveRequestRpc(requestId: String, reason: String): Result<LeaveRequestDto>
  suspend fun createSignedAttachmentUrl(storagePath: String, expiresInSeconds: Int = 300): Result<String>
}
