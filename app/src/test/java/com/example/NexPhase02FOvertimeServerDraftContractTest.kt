package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexPhase02FOvertimeServerDraftContractTest {
  private fun repoFile(path: String): File {
    val candidates = listOf(File(path), File("app/$path"))
    return candidates.firstOrNull { it.exists() } ?: error("Missing $path")
  }

  @Test
  fun overtime_server_contract_persists_work_done_and_supports_drafts_without_fake_local_storage() {
    val migration = repoFile("supabase/migrations/20261231_phase02f_overtime_work_done_and_drafts.sql").readText()
    val gateway = repoFile("supabase/functions/nexhr-attendance-gateway/index.ts").readText()
    assertTrue(migration.contains("ADD COLUMN IF NOT EXISTS work_done text NOT NULL DEFAULT ''"))
    assertTrue(migration.contains("rpc_submit_overtime_request_v2"))
    assertTrue(migration.contains("p_work_done text DEFAULT ''"))
    assertTrue(migration.contains("p_save_as_draft boolean DEFAULT false"))
    assertTrue(migration.contains("OVERTIME_DRAFT_SAVED"))
    assertTrue(migration.contains("v_existing.work_done IS DISTINCT FROM"))
    assertTrue(gateway.contains("rpc_submit_overtime_request_v2"))
    assertTrue(gateway.contains("p_work_done: String(payload.work_done ?? \"\")"))
    assertTrue(gateway.contains("p_save_as_draft: Boolean(payload.save_as_draft ?? false)"))
    assertFalse(gateway.contains("rpc_submit_overtime_request\", {"))
  }
}
