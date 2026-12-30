package com.example

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexIndonesiaLaborComplianceFoundationTest {
  private fun source(path: String): String {
    val candidates = listOf(File(path), File("app/$path"))
    return candidates.firstOrNull { it.exists() }?.readText()
      ?: error("Missing compliance source: $path")
  }

  @Test
  fun legal_obligations_require_verified_official_version_and_checksummed_evidence() {
    val migration = source("supabase/migrations/20261231_phase09a_indonesia_labor_compliance_foundation.sql")
    assertTrue(migration.contains("CREATE TABLE IF NOT EXISTS public.regulatory_obligations"))
    assertTrue(migration.contains("verification_status = 'VERIFIED'"))
    assertTrue(migration.contains("official_source_url IS NULL"))
    assertTrue(migration.contains("v_version.document_id IS NULL"))
    assertTrue(migration.contains("evidence_checksum_sha256 IS DISTINCT FROM v_document.checksum_sha256"))
    assertTrue(migration.contains("verified_by_user_id IS NOT NULL"))
    assertTrue(migration.contains("CREATE TABLE IF NOT EXISTS public.tenant_compliance_profiles"))
    assertTrue(migration.contains("CREATE TABLE IF NOT EXISTS public.tenant_compliance_assessments"))
  }

  @Test
  fun compliance_assessments_cannot_claim_compliance_from_unverified_law() {
    val migration = source("supabase/migrations/20261231_phase09a_indonesia_labor_compliance_foundation.sql")
    assertTrue(migration.contains("Compliance assessment blocked: legal obligation is not verified"))
    assertTrue(migration.contains("BLOCKED_UNVERIFIED"))
    assertTrue(migration.contains("ENABLE ROW LEVEL SECURITY"))
    assertTrue(migration.contains("rpc_check_tenant_permission_v2"))
    assertFalse(migration.contains("verification_status text NOT NULL DEFAULT 'VERIFIED'"))
  }

  @Test
  fun regulatory_inventory_never_fabricates_verified_law_seed_data() {
    val migration = source("supabase/migrations/20261231_phase09a_indonesia_labor_compliance_foundation.sql")
    assertTrue(migration.contains("No legal rule is inserted or marked verified"))
    assertFalse(migration.contains("INSERT INTO public.regulatory_obligations"))
  }
}
