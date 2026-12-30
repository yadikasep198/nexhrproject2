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
  @Test
  fun tenant_compliance_configuration_requires_tenant_wide_scope_and_effective_dates() {
    val migration = source("supabase/migrations/20261231_phase09a_tenant_scope_and_effective_dates.sql")
    assertTrue(migration.contains("rpc_check_tenant_wide_permission"))
    assertTrue(migration.contains("m.scope_type = 'TENANT'"))
    assertTrue(migration.contains("m.lifecycle_state = 'ACTIVE'"))
    assertTrue(migration.contains("m.expires_at IS NULL OR m.expires_at > now()"))
    assertTrue(migration.contains("NEW.as_of_date < v_obligation.effective_date"))
    assertTrue(migration.contains("NEW.as_of_date >= v_obligation.expiration_date"))
  }

  @Test
  fun verified_obligations_are_immutable_and_audited_with_independent_reviewer() {
    val migration = source("supabase/migrations/20261231_phase09a_immutable_legal_obligations.sql")
    assertTrue(migration.contains("Verified legal obligations are immutable"))
    assertTrue(migration.contains("The obligation creator cannot verify their own legal obligation"))
    assertTrue(migration.contains("NEW.verified_by_user_id IS DISTINCT FROM auth.uid()"))
    assertTrue(migration.contains("regulatory_obligation_verification_events"))
    assertTrue(migration.contains("NEW.assessed_by_user_id := auth.uid()"))
    assertTrue(migration.contains("NEW.updated_by_user_id := auth.uid()"))
  }
  @Test
  fun legal_verification_rpc_is_web_super_admin_only_and_requires_independent_actor() {
    val migration = source("supabase/migrations/20261231_phase09a_legal_verification_rpc.sql")
    assertTrue(migration.contains("WEB_SUPER_ADMIN"))
    assertTrue(migration.contains("is_platform_super_admin()"))
    assertTrue(migration.contains("The obligation creator cannot verify their own legal obligation"))
    assertTrue(migration.contains("GRANT EXECUTE ON FUNCTION public.rpc_verify_regulatory_obligation(uuid,text) TO authenticated"))
    assertFalse(migration.contains("GRANT EXECUTE ON FUNCTION public.rpc_verify_regulatory_obligation(uuid,text) TO anon"))
  }
}
