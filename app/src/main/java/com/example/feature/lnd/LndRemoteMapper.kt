package com.example.feature.lnd

import org.json.JSONArray
import org.json.JSONObject

/**
 * NEXHR PHASE 03H — SUPABASE BOOTSTRAP RESPONSE MAPPER
 */
object LndRemoteMapper {

  fun parseBootstrap(root: JSONObject): LndHubSnapshot {
    val settingsObj = root.optJSONObject("settings") ?: JSONObject()
    val permsObj = root.optJSONObject("permissions") ?: JSONObject()
    val analyticsObj = root.optJSONObject("analytics") ?: JSONObject()

    return LndHubSnapshot(
      syncedAt = root.optString("synced_at", ""),
      settings = LndTenantSettings(
        defaultPassingScore = settingsObj.optDouble("default_passing_score", 75.0),
        maxAssessmentRetakes = settingsObj.optInt("max_assessment_retakes", 2),
        scoringScaleMax = settingsObj.optDouble("scoring_scale_max", 100.0),
        allowEmployeeSelfEnrollment = settingsObj.optBoolean("allow_employee_self_enrollment", true),
        requireManagerApproval = settingsObj.optBoolean("require_manager_approval", true),
        defaultCurrency = settingsObj.optString("default_currency", "IDR").ifBlank { "IDR" },
        industryComplianceProfile = settingsObj.optString("industry_compliance_profile", "UMUM_INDONESIA")
          .ifBlank { "UMUM_INDONESIA" },
      ),
      permissions = LndPermissions(
        isInstructor = permsObj.optBoolean("is_instructor", false),
        canViewTeam = permsObj.optBoolean("can_view_team", false),
        canApproveEnrollment = permsObj.optBoolean("can_approve_enrollment", false),
        canManageCatalog = permsObj.optBoolean("can_manage_catalog", false),
        canManageProgram = permsObj.optBoolean("can_manage_program", false),
        canTrainerSession = permsObj.optBoolean("can_trainer_session", false),
        canVerifyAttendance = permsObj.optBoolean("can_verify_attendance", false),
        canManageAssessment = permsObj.optBoolean("can_manage_assessment", false),
        canManageCertification = permsObj.optBoolean("can_manage_certification", false),
        canReviewIdp = permsObj.optBoolean("can_review_idp", false),
        canManageBudget = permsObj.optBoolean("can_manage_budget", false),
        canViewAnalytics = permsObj.optBoolean("can_view_analytics", false),
      ),
      needs = parseArray(root.optJSONArray("needs")) { obj ->
        LndTrainingNeed(
          id = obj.optString("id"),
          needCode = obj.optString("need_code"),
          sourceScope = obj.optString("source_scope", "EMPLOYEE"),
          employeeId = obj.optString("employee_id").takeIf(String::isNotBlank),
          employeeName = obj.optString("employee_name", "Umum"),
          title = obj.optString("title"),
          gapDescription = obj.optString("gap_description", ""),
          priority = obj.optString("priority", "MEDIUM"),
          isMandatoryRegulation = obj.optBoolean("is_mandatory_regulation", false),
          status = obj.optString("status", "SUBMITTED"),
          createdAt = obj.optString("created_at", ""),
        )
      },
      catalog = parseArray(root.optJSONArray("catalog")) { obj ->
        LndCatalogCourse(
          id = obj.optString("id"),
          courseCode = obj.optString("course_code"),
          title = obj.optString("title"),
          description = obj.optString("description", ""),
          categoryName = obj.optString("category_name", "Umum"),
          deliveryType = obj.optString("delivery_type", "INTERNAL"),
          trainingLevel = obj.optString("training_level", "INTERMEDIATE"),
          durationHours = obj.optDouble("duration_hours", 4.0),
          isK3Safety = obj.optBoolean("is_k3_safety", false),
          isMandatoryCompliance = obj.optBoolean("is_mandatory_compliance", false),
          currentVersion = obj.optInt("current_version", 1),
          status = obj.optString("status", "ACTIVE"),
        )
      },
      programs = parseArray(root.optJSONArray("programs")) { obj ->
        LndTrainingProgram(
          id = obj.optString("id"),
          programCode = obj.optString("program_code"),
          title = obj.optString("title"),
          description = obj.optString("description", ""),
          deliveryType = obj.optString("delivery_type", "INTERNAL"),
          maxCapacity = obj.optInt("max_capacity", 25),
          status = obj.optString("status", "DRAFT"),
          revisionNumber = obj.optInt("revision_number", 1),
          instructorName = obj.optString("instructor_name", "-"),
          locationName = obj.optString("location_name", "-"),
          enrolledCount = obj.optInt("enrolled_count", 0),
          waitlistCount = obj.optInt("waitlist_count", 0),
        )
      },
      schedules = parseArray(root.optJSONArray("schedules")) { obj ->
        val conflictsArr = obj.optJSONArray("conflict_flags") ?: JSONArray()
        val msgs = buildList {
          for (i in 0 until conflictsArr.length()) {
            val c = conflictsArr.optJSONObject(i)
            val m = c?.optString("message", "").orEmpty()
            if (m.isNotBlank()) add(m)
          }
        }
        LndTrainingSchedule(
          id = obj.optString("id"),
          sessionId = obj.optString("session_id"),
          programId = obj.optString("program_id"),
          programTitle = obj.optString("program_title", ""),
          sessionDate = obj.optString("session_date", ""),
          startTime = obj.optString("start_time", ""),
          endTime = obj.optString("end_time", ""),
          timezoneId = obj.optString("timezone_id", "Asia/Jakarta"),
          locationName = obj.optString("location_name", "-"),
          onlineMeetingRef = obj.optString("online_meeting_ref").takeIf(String::isNotBlank),
          conflictMessages = msgs,
          status = obj.optString("status", "SCHEDULED"),
        )
      },
      enrollments = parseArray(root.optJSONArray("enrollments")) { obj ->
        LndTrainingEnrollment(
          id = obj.optString("id"),
          programId = obj.optString("program_id"),
          programTitle = obj.optString("program_title", ""),
          employeeId = obj.optString("employee_id"),
          employeeName = obj.optString("employee_name", ""),
          enrollmentSource = obj.optString("enrollment_source", "EMPLOYEE_SELF"),
          status = obj.optString("status", "PENDING_APPROVAL"),
          requestNote = obj.optString("request_note", ""),
          decisionNote = obj.optString("decision_note", ""),
          createdAt = obj.optString("created_at", ""),
        )
      },
      attendance = parseArray(root.optJSONArray("attendance")) { obj ->
        LndTrainingAttendance(
          id = obj.optString("id"),
          programId = obj.optString("program_id"),
          sessionId = obj.optString("session_id"),
          employeeId = obj.optString("employee_id"),
          employeeName = obj.optString("employee_name", ""),
          attendanceStatus = obj.optString("attendance_status", "PRESENT"),
          trainerConfirmed = obj.optBoolean("trainer_confirmed", false),
          hrVerified = obj.optBoolean("hr_verified", false),
          notes = obj.optString("notes", ""),
        )
      },
      assessments = parseArray(root.optJSONArray("assessments")) { obj ->
        LndTrainingAssessment(
          id = obj.optString("id"),
          programId = obj.optString("program_id"),
          programTitle = obj.optString("program_title", ""),
          assessmentType = obj.optString("assessment_type", "POST_TRAINING"),
          title = obj.optString("title"),
          passingScore = obj.optDouble("passing_score", 75.0),
          maxRetakes = obj.optInt("max_retakes", 2),
          latestScore = if (obj.isNull("latest_score")) null else obj.optDouble("latest_score"),
          latestPassed = if (obj.isNull("latest_passed")) null else obj.optBoolean("latest_passed"),
          approvalStatus = obj.optString("approval_status").takeIf(String::isNotBlank),
        )
      },
      assessmentResults = parseArray(root.optJSONArray("assessment_results")) { obj ->
        LndAssessmentResult(
          id = obj.optString("id"),
          assessmentId = obj.optString("assessment_id"),
          assessmentTitle = obj.optString("assessment_title", ""),
          programId = obj.optString("program_id"),
          employeeId = obj.optString("employee_id"),
          employeeName = obj.optString("employee_name", ""),
          finalScore = obj.optDouble("final_score", 0.0),
          passed = obj.optBoolean("passed", false),
          approvalStatus = obj.optString("approval_status", "PENDING_APPROVAL"),
          updatedAt = obj.optString("updated_at", ""),
        )
      },
      certifications = parseArray(root.optJSONArray("certifications")) { obj ->
        LndCertificationCatalog(
          id = obj.optString("id"),
          certCode = obj.optString("cert_code"),
          title = obj.optString("title"),
          origin = obj.optString("certification_origin", "INTERNAL_COMPANY"),
          issuerName = obj.optString("issuer_name", "Internal"),
          validityMonths = if (obj.isNull("validity_months")) null else obj.optInt("validity_months", 24),
          isMandatoryCompliance = obj.optBoolean("is_mandatory_compliance", false),
        )
      },
      employeeCertifications = parseArray(root.optJSONArray("employee_certifications")) { obj ->
        LndEmployeeCertification(
          id = obj.optString("id"),
          certificationId = obj.optString("certification_id"),
          certTitle = obj.optString("cert_title", ""),
          employeeId = obj.optString("employee_id"),
          employeeName = obj.optString("employee_name", ""),
          certificateNumber = obj.optString("certificate_number", ""),
          origin = obj.optString("certification_origin", "INTERNAL_COMPANY"),
          issuerName = obj.optString("issuer_name", "Internal"),
          issueDate = obj.optString("issue_date", ""),
          expirationDate = obj.optString("expiration_date").takeIf(String::isNotBlank),
          verificationStatus = obj.optString("verification_status", "PENDING_VERIFICATION"),
        )
      },
      idps = parseArray(root.optJSONArray("idps")) { obj ->
        LndDevelopmentPlan(
          id = obj.optString("id"),
          planCode = obj.optString("plan_code"),
          employeeId = obj.optString("employee_id"),
          employeeName = obj.optString("employee_name", ""),
          title = obj.optString("title"),
          periodStart = obj.optString("period_start", ""),
          periodEnd = obj.optString("period_end", ""),
          status = obj.optString("status", "PENDING_REVIEW"),
          progressPct = obj.optDouble("progress_pct", 0.0),
        )
      },
      budgets = parseArray(root.optJSONArray("budgets")) { obj ->
        LndTrainingBudget(
          id = obj.optString("id"),
          budgetCode = obj.optString("budget_code"),
          title = obj.optString("title"),
          fiscalYear = obj.optInt("fiscal_year", 2026),
          budgetScope = obj.optString("budget_scope", "ANNUAL_COMPANY"),
          currency = obj.optString("currency", "IDR"),
          allocatedAmount = obj.optDouble("allocated_amount", 0.0),
          spentAmount = obj.optDouble("spent_amount", 0.0),
          status = obj.optString("status", "DRAFT"),
        )
      },
      expenses = parseArray(root.optJSONArray("expenses")) { obj ->
        LndTrainingExpense(
          id = obj.optString("id"),
          budgetId = obj.optString("budget_id"),
          expenseCategory = obj.optString("expense_category", "OTHER"),
          currency = obj.optString("currency", "IDR"),
          amount = obj.optDouble("amount", 0.0),
          expenseDate = obj.optString("expense_date", ""),
          sourceReference = obj.optString("source_reference", ""),
          description = obj.optString("description", ""),
        )
      },
      teamEmployees = parseArray(root.optJSONArray("team_employees")) { obj ->
        LndTeamEmployee(
          id = obj.optString("id"),
          fullName = obj.optString("full_name"),
          departmentId = obj.optString("department_id").takeIf(String::isNotBlank),
        )
      },
      auditLogs = parseArray(root.optJSONArray("audit_logs")) { obj ->
        LndAuditLogEntry(
          id = obj.optString("id"),
          entityType = obj.optString("entity_type"),
          actionType = obj.optString("action_type"),
          reason = obj.optString("reason", ""),
          createdAt = obj.optString("created_at", ""),
        )
      },
      analytics = LndEffectivenessSummary(
        totalCourses = analyticsObj.optInt("total_courses", 0),
        publishedPrograms = analyticsObj.optInt("published_programs", 0),
        totalEnrollments = analyticsObj.optInt("total_enrollments", 0),
        verifiedCerts = analyticsObj.optInt("verified_certs", 0),
        expiringCerts30d = analyticsObj.optInt("expiring_certs_30d", 0),
        completionRatePct = analyticsObj.optDouble("completion_rate_pct", 0.0),
        attendanceRatePct = analyticsObj.optDouble("attendance_rate_pct", 0.0),
        passRatePct = analyticsObj.optDouble("pass_rate_pct", 0.0),
        formulaCompletion = analyticsObj.optString("formula_completion", ""),
        nonCausalNotice = analyticsObj.optString(
          "non_causal_notice",
          "Perbandingan skor pre/post pelatihan tidak otomatis membuktikan hubungan sebab-akibat terhadap kinerja kerja.",
        ),
      ),
    )
  }

  private inline fun <T> parseArray(arr: JSONArray?, mapper: (JSONObject) -> T): List<T> {
    if (arr == null || arr.length() == 0) return emptyList()
    val list = ArrayList<T>(arr.length())
    for (i in 0 until arr.length()) {
      arr.optJSONObject(i)?.let { list.add(mapper(it)) }
    }
    return list
  }
}
