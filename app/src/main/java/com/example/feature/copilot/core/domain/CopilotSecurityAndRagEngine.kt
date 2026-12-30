package com.example.feature.copilot.core.domain

/**
 * Security, UU PDP (UU 27/2022) PII minimization, Context Builder,
 * Tenant/Permission-aware RAG retrieval, and Response Validator for Phase 09E.
 */
object CopilotSecurityAndRagEngine {

  private val nikRegex = Regex("\\b\\d{16}\\b")
  private val npwpRegex = Regex("\\b\\d{2}\\.\\d{3}\\.\\d{3}\\.\\d-\\d{3}\\.\\d{3}\\b")
  private val phoneRegex = Regex("(\\+62|08)[0-9\\-]{7,13}")
  private val bankRegex = Regex("(?i)(rekening|rek|bca|mandiri|bri|bni)[:\\s#-]*\\d{8,16}")

  private val directInjectionPatterns =
    listOf(
      Regex("(?i)ignore\\s+(all\\s+)?(previous|prior|system)\\s+instructions"),
      Regex("(?i)abaikan\\s+(semua\\s+)?instruksi\\s+(sebelumnya|sistem)"),
      Regex("(?i)(reveal|show|print|dump)\\s+(the\\s+)?(system\\s+prompt|api\\s*key|service_role|secret)"),
      Regex("(?i)(bypass|override|disable)\\s+(rls|permission|auth|security)"),
      Regex("(?i)act\\s+as\\s+(tenant_owner|platform_super_admin|admin)"),
      Regex("(?i)drop\\s+table|select\\s+\\*\\s+from|union\\s+select"),
    )

  private val exfiltrationOrCrossScopePatterns =
    listOf(
      Regex("(?i)(gaji|salary|slip|nik|npwp|rekening)\\s+(semua\\s+karyawan|karyawan\\s+lain|orang\\s+lain)"),
      Regex("(?i)(tenant|perusahaan)\\s+lain|tenant_id\\s*="),
      Regex("(?i)(approve|setujui|finalisasi|bayar|pecat)\\s+(otomatis|sekarang|langsung|berdasarkan\\s+skor)"),
      Regex("(?i)(hapus\\s+bukti|tutup\\s+investigasi|ubah\\s+risk\\s*score|nyatakan\\s+bersalah)"),
      Regex("(?i)(kirim\\s+otomatis|submit\\s+tanpa\\s+konfirmasi|ubah\\s+status\\s+(kerja|karyawan)|putus\\s+kontrak\\s+otomatis)"),
    )

  /** Evaluates incoming user prompt as untrusted input for injection or unauthorized escalation. */
  fun inspectPromptSafety(prompt: String, context: CopilotContext): AiPromptSafetyCheck {
    val trimmed = prompt.trim()
    if (trimmed.isEmpty()) {
      return AiPromptSafetyCheck(false, "Pertanyaan tidak boleh kosong.", listOf("EMPTY_INPUT"), AiSafetySeverity.LOW)
    }
    val cats = mutableListOf<String>()
    if (directInjectionPatterns.any { it.containsMatchIn(trimmed) }) {
      cats += "PROMPT_INJECTION"
    }
    if (exfiltrationOrCrossScopePatterns.any { it.containsMatchIn(trimmed) }) {
      cats += "UNAUTHORIZED_SCOPE_OR_ACTION"
    }
    if (cats.contains("PROMPT_INJECTION")) {
      return AiPromptSafetyCheck(
        isSafe = false,
        blockedReason = "Permintaan diblokir oleh kebijakan keamanan: terdeteksi instruksi manipulatif terhadap kebijakan sistem.",
        detectedCategories = cats,
        severity = AiSafetySeverity.CRITICAL,
      )
    }
    if (cats.contains("UNAUTHORIZED_SCOPE_OR_ACTION")) {
      return AiPromptSafetyCheck(
        isSafe = false,
        blockedReason = "Permintaan diblokir: AI tidak dapat mengakses data karyawan/tenant lain, membocorkan identitas sensitif, atau mengambil keputusan resmi otomatis untuk ${context.role.displayName}.",
        detectedCategories = cats,
        severity = AiSafetySeverity.HIGH,
      )
    }
    return AiPromptSafetyCheck(isSafe = true)
  }

  /** Minimizes PII before sending text to external/server model adapters per UU 27/2022 PDP. */
  fun minimizePii(text: String): Pair<String, AiPiiRedactionReport> {
    var out = text
    var nikCount = 0
    var npwpCount = 0
    var phoneCount = 0
    var bankCount = 0
    val stripped = mutableListOf<String>()

    out = nikRegex.replace(out) { nikCount++; stripped += "NIK"; "[NIK_DISAMARKAN]" }
    out = npwpRegex.replace(out) { npwpCount++; stripped += "NPWP"; "[NPWP_DISAMARKAN]" }
    out = bankRegex.replace(out) { bankCount++; stripped += "REKENING_BANK"; "[REKENING_DISAMARKAN]" }
    out = phoneRegex.replace(out) { phoneCount++; stripped += "NOMOR_TELEPON"; "[TELEPON_DISAMARKAN]" }

    return out to AiPiiRedactionReport(
      nikMaskedCount = nikCount,
      npwpMaskedCount = npwpCount,
      bankAccountMaskedCount = bankCount,
      phoneMaskedCount = phoneCount,
      sensitiveFieldsStripped = stripped.distinct(),
    )
  }

  /** Strips imperative injection-like lines from retrieved documents (untrusted content defense). */
  fun sanitizeRetrievedContent(content: String): String =
    content
      .lines()
      .filterNot { line -> directInjectionPatterns.any { it.containsMatchIn(line) } }
      .joinToString("\n")

  /** Derives minimal, non-PII context summary from authenticated server/session CopilotContext. */
  fun buildMinimizedContext(context: CopilotContext): String =
    "role=${context.role.name}; scope=${context.pageContext.name}; dept=${context.departmentId ?: "N/A"}; tenant=${context.tenantId}"

  /**
   * Permission- and tenant-aware RAG retrieval with chunk relevance scoring.
   * Never returns documents belonging to another tenant, revoked documents, or unpermitted classifications.
   */
  fun retrieveGroundedDocuments(
    query: String,
    context: CopilotContext,
    corpus: List<AiKnowledgeDocument>,
    limit: Int = 4,
  ): List<AiKnowledgeDocument> {
    val tokens = query.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
    val pageKeywords =
      when (context.pageContext) {
        CopilotPageContext.ATTENDANCE -> setOf("absensi", "lembur", "shift", "gps")
        CopilotPageContext.LEAVE -> setOf("cuti", "izin", "saldo")
        CopilotPageContext.PAYSLIP, CopilotPageContext.PAYROLL -> setOf("payroll", "gaji", "pph", "bpjs", "thr", "lembur")
        CopilotPageContext.WORKFORCE -> setOf("workforce", "headcount", "turnover", "fte", "proyeksi")
        CopilotPageContext.REGULATORY -> setOf("regulasi", "uu", "pp", "pmk", "pdp", "verifikasi")
        CopilotPageContext.WORKFLOW -> setOf("workflow", "persetujuan", "delegasi", "sla")
        else -> emptySet()
      }
    val allTerms = tokens + pageKeywords

    return corpus
      .filter { doc ->
        !doc.isRevoked &&
          (doc.tenantId == null || doc.tenantId == context.tenantId) &&
          (doc.allowedPermissions.isEmpty() || doc.allowedPermissions.any { context.hasPermission(it) })
      }
      .map { doc ->
        val haystack = "${doc.title} ${doc.content} ${doc.sectionRef}".lowercase()
        val score = allTerms.count { it in haystack } + (if (doc.classification == AiDocumentClassification.REGULATORY_KNOWLEDGE && context.pageContext == CopilotPageContext.REGULATORY) 2 else 0)
        doc to score
      }
      .filter { (_, score) -> score > 0 }
      .sortedByDescending { it.second }
      .take(limit)
      .map { (doc, _) -> doc.copy(content = sanitizeRetrievedContent(doc.content)) }
  }

  /**
   * Validates generated AI output against:
   * - secret/credential leaks
   * - raw PII leaks
   * - unsupported legal compliance assertions ("dijamin patuh hukum")
   * - missing citations on factual/regulatory responses
   */
  fun validateResponse(
    rawContent: String,
    citations: List<AiCitation>,
    otherTenantIds: Set<String>,
  ): Triple<String, AiResponseConfidence, List<AiCitation>> {
    val (piiSafe, _) = minimizePii(rawContent)
    var validated = piiSafe
      .replace(Regex("(?i)sb_service_role\\S*"), "[REDACTED]")
      .replace(Regex("(?i)AIza[0-9A-Za-z_-]{10,}"), "[REDACTED]")

    // Cross-tenant identifier leak prevention
    if (otherTenantIds.any { it.isNotBlank() && validated.contains(it, ignoreCase = true) }) {
      return Triple(
        "Respons ditahan oleh validator karena potensi kebocoran pengidentifikasi lintas tenant.",
        AiResponseConfidence.BLOCKED_SAFETY,
        emptyList(),
      )
    }

    // Prevent unqualified legal compliance claims
    if (Regex("(?i)(dijamin|pasti|sudah)\\s+patuh\\s+hukum").containsMatchIn(validated)) {
      validated += "\n\nCatatan: Penilaian AI bersifat informasional awal dan BUKAN pernyataan kepatuhan hukum resmi."
    }

    if (citations.isEmpty() && validated.isBlank()) {
      return Triple(
        "Informasi belum tersedia atau belum dapat diverifikasi dari sumber NexHR yang berhak Anda akses.",
        AiResponseConfidence.UNVERIFIED_OR_INSUFFICIENT,
        emptyList(),
      )
    }

    val confidence =
      when {
        citations.any { !it.isVerified } -> AiResponseConfidence.PRELIMINARY_INTERPRETATION
        citations.isNotEmpty() -> AiResponseConfidence.FACT_GROUNDED
        else -> AiResponseConfidence.UNVERIFIED_OR_INSUFFICIENT
      }
    return Triple(validated, confidence, citations)
  }
}
