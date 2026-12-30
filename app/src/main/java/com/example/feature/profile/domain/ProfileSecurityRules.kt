package com.example.feature.profile.domain

/**
 * Security & validation rules enforced client-side as defense-in-depth alongside Supabase RLS.
 * Primary authorization MUST always execute on Supabase backend.
 */
object ProfileSecurityRules {

  /** Only returns directory entries belonging to the active tenant and marked active. */
  fun filterDirectoryForTenant(
    items: List<EmployeeDirectoryItem>,
    activeTenantId: String,
  ): List<EmployeeDirectoryItem> =
    items.filter { it.tenantId == activeTenantId && it.isActive }

  /** Only returns organization nodes belonging to the active tenant. */
  fun filterOrgNodesForTenant(
    nodes: List<OrganizationNode>,
    activeTenantId: String,
  ): List<OrganizationNode> =
    nodes.filter { it.tenantId == activeTenantId }

  /**
   * Employee may only view:
   *  - Company policy documents in the same tenant (ownerEmployeeId == null & !isPrivate), OR
   *  - Their own personal documents in the same tenant.
   */
  fun canAccessDocument(
    document: EmployeeDocument,
    activeTenantId: String,
    activeEmployeeId: String,
  ): Boolean {
    if (document.tenantId != activeTenantId) return false
    if (document.category == DocumentCategory.COMPANY_POLICY && document.ownerEmployeeId == null) return true
    return document.ownerEmployeeId == activeEmployeeId
  }

  /** Masks sensitive membership/account/NPWP identifiers, keeping at most last 4 characters visible. */
  fun maskSensitiveIdentifier(raw: String?): String {
    if (raw.isNullOrBlank()) return "Belum tersedia"
    val clean = raw.trim()
    if (clean.length <= 4) return "••••"
    return "•".repeat((clean.length - 4).coerceAtMost(8)) + clean.takeLast(4)
  }

  /** Validates an emergency contact change request before queuing for HR review. */
  fun validateEmergencyContactChange(
    fullName: String,
    relationship: String,
    phoneNumber: String,
    city: String,
    reason: String,
  ): String? {
    if (fullName.trim().length < 3) return "Nama kontak darurat minimal 3 karakter."
    if (relationship.trim().isBlank()) return "Hubungan dengan karyawan wajib diisi."
    val digits = phoneNumber.filter { it.isDigit() }
    if (digits.length < 9 || digits.length > 15) return "Nomor telepon darurat harus 9–15 digit angka."
    if (city.trim().length < 2) return "Kota domisili kontak darurat wajib diisi."
    if (reason.trim().length < 5) return "Alasan pembaruan wajib diisi minimal 5 karakter."
    return null
  }

  /**
   * Exposes safe metadata keys only for client-side directory schema auditing.
   * Ensures sensitive PII fields are never part of the public directory DTO.
   */
  val disallowedDirectoryFieldNames: Set<String> =
    setOf(
      "salary",
      "base_salary",
      "nik",
      "nik_ktp",
      "ktp_number",
      "home_address",
      "private_address",
      "bank_account",
      "bank_account_number",
      "npwp",
      "health_data",
      "medical_record",
      "personal_documents",
      "emergency_phone",
    )

  fun hasDisallowedDirectoryField(exportedKeys: Set<String>): Boolean =
    exportedKeys.any { it.lowercase() in disallowedDirectoryFieldNames }
}
