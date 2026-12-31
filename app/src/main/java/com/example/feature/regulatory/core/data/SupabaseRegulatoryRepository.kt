package com.example.feature.regulatory.core.data

import com.example.core.network.SupabaseRuntimeConfig
import com.example.feature.regulatory.core.domain.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Production read repository for Regulatory Intelligence.
 *
 * Reads only through PostgREST using the current user's JWT. Tenant-owned records
 * are filtered by the active tenant and are additionally protected by database RLS.
 * Client-side mutations deliberately fail closed until dedicated audited RPCs exist.
 */
class SupabaseRegulatoryRepository(
  private val accessTokenProvider: suspend () -> String?,
  private val configProvider: () -> com.example.core.network.SupabaseConfig = { SupabaseRuntimeConfig.current() },
) : RegulatoryRepository {

  private data class SourceCacheKey(
    val tenantId: String,
    val actorId: String,
    val role: String,
    val permissions: String,
  )

  private data class SourceCacheEntry(
    val key: SourceCacheKey,
    val expiresAtMs: Long,
    val records: List<RegulatorySourceRecord>,
  )

  private val sourceCacheMutex = Mutex()
  private var sourceCache: SourceCacheEntry? = null
  private val sourceCacheTtlMs = 1_500L

  /**
   * A short-lived, identity-scoped cache avoids repeated global-registry reads while
   * preventing reuse across tenants, actors, roles, or permission changes.
   * Realtime events explicitly invalidate it before refreshing the screen.
   */
  suspend fun invalidateSourcesCache() {
    sourceCacheMutex.withLock { sourceCache = null }
  }

  private fun sourceCacheKey(context: RegulatoryContext) = SourceCacheKey(
    tenantId = context.tenantId,
    actorId = context.actorId,
    role = context.role.name,
    permissions = context.permissions.sorted().joinToString("|"),
  )

  override suspend fun loadSources(
    context: RegulatoryContext,
    category: RegulatoryCategory?,
  ): Result<List<RegulatorySourceRecord>> = guarded {
    val key = sourceCacheKey(context)
    val records = sourceCacheMutex.withLock {
      val now = System.currentTimeMillis()
      sourceCache?.takeIf { it.key == key && it.expiresAtMs > now }?.records
        ?: loadSourcesUncached(context).getOrThrow().also { loaded ->
          sourceCache = SourceCacheEntry(key, now + sourceCacheTtlMs, loaded)
        }
    }
    if (category == null) records else records.filter { it.category == category }
  }


  private suspend fun rows(table: String, filters: List<Pair<String, String>> = emptyList()): JSONArray =
    withContext(Dispatchers.IO) {
      val cfg = configProvider()
      require(cfg.isConfigured && cfg.isSafePublishableKey) {
        "Supabase belum dikonfigurasi dengan publishable key yang aman."
      }
      val token = accessTokenProvider()?.trim().orEmpty()
      require(token.isNotEmpty()) { "Sesi Supabase tidak tersedia. Silakan masuk kembali." }
      val query = buildList {
        add("select=*")
        filters.forEach { (key, value) -> add("$key=$value") }
      }.joinToString("&") { part ->
        val split = part.indexOf('=')
        part.substring(0, split + 1) + encode(part.substring(split + 1))
      }
      val connection = (URL("${cfg.projectUrl.trimEnd('/')}/rest/v1/$table?$query").openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15_000
        readTimeout = 20_000
        useCaches = false
        setRequestProperty("apikey", cfg.publishableAnonKey)
        setRequestProperty("Authorization", "Bearer $token")
        setRequestProperty("Accept", "application/json")
      }
      try {
        val status = connection.responseCode
        val body = (if (status in 200..299) connection.inputStream else connection.errorStream)
          ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (status !in 200..299) {
          val safeMessage = when (status) {
            401 -> "Sesi berakhir atau tidak valid. Silakan masuk kembali."
            403 -> "Akses data Regulatory ditolak oleh kebijakan server."
            404 -> "Endpoint data Regulatory belum tersedia pada database."
            else -> "Supabase menolak permintaan Regulatory (HTTP $status)."
          }
          throw IllegalStateException(safeMessage)
        }
        JSONArray(body)
      } finally {
        connection.disconnect()
      }
    }

  private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
  private fun filterEq(value: String): String = "eq.$value"
  private fun filterIn(values: List<String>): String = "in.(" + values.joinToString(",") + ")"
  private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
  private fun JSONObject.text(key: String): String = optString(key).takeUnless { it == "null" }.orEmpty()
  private fun JSONObject.nullableText(key: String): String? = text(key).takeIf { it.isNotBlank() }
  private inline fun <reified T : Enum<T>> enumOr(value: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name.equals(value, ignoreCase = true) } ?: fallback


  private suspend fun loadSourcesUncached(context: RegulatoryContext): Result<List<RegulatorySourceRecord>> =
    guarded {
      val sourceFilters = listOf("order" to "effective_date.desc")
      val sourceRows = rows("regulatory_sources", sourceFilters).objects()
      if (sourceRows.isEmpty()) return@guarded emptyList()

      val ids = sourceRows.map { it.text("id") }.filter { it.isNotBlank() }
      val versionRows = if (ids.isEmpty()) emptyList() else rows("regulatory_versions", listOf("source_id" to filterIn(ids))).objects()
      val relationRows = if (ids.isEmpty()) emptyList() else rows("regulatory_relationships", listOf("source_id" to filterIn(ids))).objects()
      val versionsBySource = versionRows.groupBy { it.text("source_id") }
      val relationsBySource = relationRows.groupBy { it.text("source_id") }

      sourceRows.mapNotNull { row ->
        val sourceId = row.text("id")
        val sourceCategory = enumValues<RegulatoryCategory>().firstOrNull { it.name.equals(row.text("category"), true) } ?: return@mapNotNull null
        val versions = versionsBySource[sourceId].orEmpty().map { v ->
          RegulatoryVersionRecord(
            id = v.text("id"),
            sourceId = sourceId,
            versionLabel = v.text("version_label"),
            summaryOfChange = v.text("summary_of_change"),
            effectiveDateIso = v.text("effective_date").take(10),
            expirationOrReplacementDateIso = v.nullableText("expiration_or_replacement_date")?.take(10),
            status = enumOr(v.text("status"), RegulationStatus.DRAFT),
            documentReference = if (v.nullableText("document_id") != null) "Dokumen tersimpan privat" else "Dokumen belum terhubung",
            recordedAtIso = v.text("recorded_at"),
            isCurrent = v.optBoolean("is_current", false),
          )
        }
        val relationships = relationsBySource[sourceId].orEmpty().map { rel ->
          RegulatoryRelationshipRecord(
            id = rel.text("id"),
            sourceId = sourceId,
            relatedRegulationNumber = rel.text("related_regulation_number"),
            relationType = enumOr(rel.text("relation_type"), RegulatoryRelationType.ORIGINAL),
            note = rel.text("note"),
          )
        }
        RegulatorySourceRecord(
          id = sourceId,
          regulationNumber = row.text("regulation_number"),
          title = row.text("title"),
          issuingInstitution = row.text("issuing_institution"),
          category = sourceCategory,
          officialSourceUrl = row.nullableText("official_source_url"),
          publicationDateIso = row.nullableText("publication_date")?.take(10),
          effectiveDateIso = row.text("effective_date").take(10),
          expirationDateIso = row.nullableText("expiration_date")?.take(10),
          currentStatus = enumOr(row.text("current_status"), RegulationStatus.DRAFT),
          versionLabel = row.text("version_label"),
          documentReference = if (versions.any { it.isCurrent && it.documentReference == "Dokumen tersimpan privat" }) "Dokumen tersimpan privat" else "Dokumen resmi belum terhubung",
          verificationStatus = enumOr(row.text("verification_status"), VerificationStatus.PENDING_VERIFICATION),
          lastVerifiedAtIso = row.nullableText("last_verified_at"),
          reviewerName = row.nullableText("reviewer_name"),
          monitoringMode = enumOr(row.text("monitoring_mode"), MonitoringMode.MANUAL_ONLY),
          versions = versions,
          relationships = relationships,
        )
      }
    }

  override suspend fun loadDashboardMetrics(context: RegulatoryContext, asOfDateIso: String): Result<RegulatoryDashboardMetrics> =
    guarded {
      val sources = loadSources(context).getOrThrow()
      val changes = loadChangeEvents(context).getOrThrow()
      val impacts = loadImpacts(context).getOrThrow()
      val actions = loadActions(context).getOrThrow()
      val today = java.time.LocalDate.now().toString()
      RegulatoryDashboardMetrics(
        totalRegistered = sources.size,
        verifiedCount = sources.count { it.verificationStatus == VerificationStatus.VERIFIED },
        pendingVerificationCount = sources.count { it.verificationStatus == VerificationStatus.PENDING_VERIFICATION || it.verificationStatus == VerificationStatus.NEEDS_REVERIFICATION },
        recentlyChangedCount = changes.size,
        requiringReviewCount = impacts.count { it.status == ImpactReviewStatus.BELUM_DINILAI || it.status == ImpactReviewStatus.PERLU_DITINJAU },
        openActionsCount = actions.count { !it.isApproved },
        completedReviewsCount = impacts.count { it.status == ImpactReviewStatus.SELESAI_DIVERIFIKASI },
        upcomingEffectiveCount = sources.count { it.effectiveDateIso >= today },
        isPreviewData = false,
      )
    }

  override suspend fun loadChangeEvents(context: RegulatoryContext): Result<List<RegulatoryChangeEvent>> =
    guarded {
      val sources = loadSources(context).getOrThrow().associateBy { it.id }
      rows("regulatory_change_events", listOf("order" to "detected_at.desc")).objects().mapNotNull { row ->
        val sourceId = row.text("source_id")
        val source = sources[sourceId] ?: return@mapNotNull null
        RegulatoryChangeEvent(
          id = row.text("id"), sourceId = sourceId, regulationNumber = source.regulationNumber,
          changeSummary = row.text("change_summary"), detectedAtIso = row.text("detected_at"),
          detectionSource = row.text("detection_source"), isAutoDetected = row.optBoolean("is_auto_detected", false),
          requiresReview = row.optBoolean("requires_review", true),
        )
      }
    }

  override suspend fun loadAnalyses(context: RegulatoryContext, sourceId: String?): Result<List<RegulatoryAnalysisRecord>> =
    guarded {
      val filters = buildList {
        if (!sourceId.isNullOrBlank()) add("source_id" to filterEq(sourceId))
        add("order" to "analyzed_at.desc")
      }
      val sources = loadSources(context).getOrThrow().associateBy { it.id }
      rows("regulatory_analysis", filters).objects().mapNotNull { row ->
        val source = sources[row.text("source_id")] ?: return@mapNotNull null
        fun stringList(key: String): List<String> {
          val raw = row.optJSONArray(key) ?: return emptyList()
          return (0 until raw.length()).mapNotNull { i -> raw.optString(i).takeIf { it.isNotBlank() } }
        }
        RegulatoryAnalysisRecord(
          id = row.text("id"), sourceId = source.id, regulationNumber = source.regulationNumber,
          regulationVersion = row.nullableText("version_id") ?: "Versi tidak tersedia",
          documentReference = "Dokumen resmi harus ditinjau pada sumber primer",
          articleReference = row.text("article_reference"), summaryPlainLanguage = row.text("summary_plain_language"),
          keyProvisions = stringList("key_provisions"), potentialObligationChanges = stringList("potential_changes"),
          potentiallyAffectedModules = stringList("affected_modules").toSet(), suggestedLegalQuestions = stringList("legal_questions"),
          analyzedAtIso = row.text("analyzed_at"), confidenceLabel = row.text("confidence_label"),
          limitations = row.text("limitations"),
          humanVerificationStatus = enumOr(row.text("human_verification_status"), AnalysisHumanStatus.PRELIMINARY_UNVERIFIED),
          isPreliminaryOnly = row.optBoolean("is_preliminary_only", true),
        )
      }
    }

  override suspend fun loadImpacts(context: RegulatoryContext): Result<List<RegulatoryImpactAssessment>> =
    guarded {
      val tenant = requireTenant(context)
      val sources = loadSources(context).getOrThrow().associateBy { it.id }
      rows("regulatory_impact_assessments", listOf("tenant_id" to filterEq(tenant), "order" to "updated_at.desc"))
        .objects().mapNotNull { row ->
          val source = sources[row.text("source_id")] ?: return@mapNotNull null
          RegulatoryImpactAssessment(
            id = row.text("id"), tenantId = tenant, sourceId = source.id, regulationNumber = source.regulationNumber,
            category = source.category, affectedBusinessProcess = row.text("affected_business_process"),
            targetModule = row.text("target_module"), currentCompanyPolicyRef = row.text("current_company_policy_ref"),
            potentialDiscrepancy = row.text("potential_discrepancy"), requiredReviewNote = row.text("required_review_note"),
            recommendedAction = row.text("recommended_action"), responsibleRole = row.text("responsible_role"),
            dueDateIso = row.nullableText("due_date")?.take(10),
            status = enumOr(row.text("status"), ImpactReviewStatus.BELUM_DINILAI),
            hasSufficientEvidence = row.optBoolean("has_sufficient_evidence", false), updatedAtIso = row.text("updated_at"),
          )
        }
    }

  override suspend fun loadActions(context: RegulatoryContext): Result<List<RegulatoryActionItem>> =
    guarded {
      val tenant = requireTenant(context)
      val actionRows = rows("regulatory_action_items", listOf("tenant_id" to filterEq(tenant), "order" to "updated_at.desc")).objects()
      if (actionRows.isEmpty()) return@guarded emptyList()
      val sources = loadSources(context).getOrThrow().associateBy { it.id }
      val actionIds = actionRows.map { it.text("id") }
      val comments = rows("regulatory_review_comments", listOf("tenant_id" to filterEq(tenant), "action_item_id" to filterIn(actionIds), "order" to "created_at.asc")).objects().groupBy { it.text("action_item_id") }
      actionRows.mapNotNull { row ->
        val source = sources[row.text("source_id")] ?: return@mapNotNull null
        val checklistJson = row.optJSONArray("checklist") ?: JSONArray()
        val checklist = (0 until checklistJson.length()).mapNotNull { index ->
          val item = checklistJson.opt(index)
          when (item) {
            is JSONObject -> item.optString("label").takeIf { it.isNotBlank() }?.let { it to item.optBoolean("completed", false) }
            is JSONArray -> if (item.length() > 0) item.optString(0) to (item.optBoolean(1, false)) else null
            is String -> item to false
            else -> null
          }
        }
        RegulatoryActionItem(
          id = row.text("id"), tenantId = tenant, sourceId = source.id, regulationNumber = source.regulationNumber,
          title = row.text("title"), stageLabel = row.text("stage_label"),
          assignedReviewer = row.nullableText("assigned_reviewer_user_id")?.let { "Reviewer $it" } ?: "Belum ditugaskan",
          priority = enumOr(row.text("priority"), ActionPriority.LOW), dueDateIso = row.text("due_date").take(10),
          checklist = checklist, supportingDocRef = row.nullableText("supporting_doc_path"),
          comments = comments[row.text("id")].orEmpty().map { comment ->
            RegulatoryReviewComment(comment.text("id"), "Pengguna ${comment.text("author_user_id")}", "REVIEWER", comment.text("body"), comment.text("created_at"))
          },
          isApproved = row.optBoolean("is_approved", false), updatedAtIso = row.text("updated_at"),
        )
      }
    }

  override suspend fun loadNotifications(context: RegulatoryContext): Result<List<RegulatoryNotificationItem>> =
    Result.success(emptyList()) // No regulatory notification table exists yet; never synthesize notices.

  override suspend fun loadAuditLogs(context: RegulatoryContext): Result<List<RegulatoryAuditEntry>> =
    guarded {
      if (!context.hasPermission(RegulatoryPermissions.AUDIT_VIEW)) {
        throw SecurityException("Izin audit Regulatory tidak tersedia.")
      }
      val tenant = requireTenant(context)
      rows(
        "tenant_compliance_assessment_audit",
        listOf("tenant_id" to filterEq(tenant), "order" to "changed_at.desc"),
      ).objects().map { row ->
        val operation = row.text("operation")
        val assessmentId = row.text("assessment_id")
        val actorId = row.nullableText("actor_user_id")
        RegulatoryAuditEntry(
          id = row.text("id"),
          tenantId = tenant,
          action = "COMPLIANCE_ASSESSMENT_$operation",
          targetSummary = "Assessment $assessmentId",
          actorName = actorId?.let { "Pengguna $it" } ?: "Aktor sistem",
          actorRole = "TENANT_REVIEWER",
          timestampIso = row.text("changed_at"),
        )
      }
    }

  override suspend fun registerManualSource(context: RegulatoryContext, regulationNumber: String, title: String, institution: String, category: RegulatoryCategory, effectiveDateIso: String, officialSourceUrl: String?, documentReference: String): Result<RegulatorySourceRecord> =
    blocked("Pendaftaran sumber memerlukan RPC server-side yang mencatat audit dan memvalidasi sumber resmi.")

  override suspend fun verifySource(context: RegulatoryContext, sourceId: String, targetStatus: VerificationStatus): Result<RegulatorySourceRecord> =
    blocked("Verifikasi sumber melalui Android belum diizinkan. Verifikasi hukum nasional hanya melalui alur reviewer web dan RPC terproteksi.")

  override suspend fun recordManualChangeEvent(context: RegulatoryContext, sourceId: String, changeSummary: String): Result<RegulatoryChangeEvent> =
    blocked("Pencatatan perubahan memerlukan RPC server-side dan bukti sumber resmi.")

  override suspend fun updateImpactStatus(context: RegulatoryContext, impactId: String, newStatus: ImpactReviewStatus): Result<RegulatoryImpactAssessment> =
    blocked("Perubahan assessment harus melalui RPC server-side dengan validasi tenant dan audit trail.")

  override suspend fun addActionComment(context: RegulatoryContext, actionId: String, body: String): Result<RegulatoryActionItem> =
    blocked("Komentar review belum memiliki RPC server-side yang aman.")

  override suspend fun toggleActionChecklist(context: RegulatoryContext, actionId: String, index: Int): Result<RegulatoryActionItem> =
    blocked("Checklist aksi belum memiliki RPC server-side yang aman.")

  override suspend fun approveAction(context: RegulatoryContext, actionId: String): Result<RegulatoryActionItem> =
    blocked("Persetujuan aksi belum memiliki RPC server-side dan validasi hak approve.")

  private fun requireTenant(context: RegulatoryContext): String {
    val tenant = context.tenantId.trim()
    require(tenant.isNotEmpty()) { "Tenant aktif tidak tersedia. Silakan masuk kembali." }
    require(tenant.matches(Regex("^[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}$"))) { "Identitas tenant tidak valid." }
    return tenant
  }

  private suspend fun <T> guarded(block: suspend () -> T): Result<T> =
    try { Result.success(block()) }
    catch (cancelled: CancellationException) { throw cancelled }
    catch (error: Exception) { Result.failure(error) }

  private fun <T> blocked(message: String): Result<T> = Result.failure(UnsupportedOperationException(message))
}
