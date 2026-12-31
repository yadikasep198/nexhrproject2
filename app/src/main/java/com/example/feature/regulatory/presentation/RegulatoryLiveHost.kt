package com.example.feature.regulatory.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.model.NexRole
import com.example.core.realtime.SupabaseRealtimeClient
import com.example.feature.auth.presentation.UnifiedAuthViewModel
import com.example.feature.regulatory.core.data.RegulatoryEvidenceGateway
import com.example.feature.regulatory.core.data.SupabaseRegulatoryRepository
import com.example.feature.regulatory.core.domain.RegulatoryContext

/**
 * Shared live Regulatory host for every tenant role shell.
 * Identity and tenant scope are resolved from the current authenticated Android session,
 * never from the role preview/demo state held by an individual feature ViewModel.
 */
@Composable
fun RegulatoryLiveHost(
  authViewModel: UnifiedAuthViewModel?,
  onBack: () -> Unit,
) {
  val authUiState = authViewModel?.uiState?.collectAsStateWithLifecycle()?.value
  val repository = remember(authViewModel) {
    SupabaseRegulatoryRepository(accessTokenProvider = { authViewModel?.currentAccessToken() })
  }
  val evidenceGateway = remember(authViewModel) {
    RegulatoryEvidenceGateway(accessTokenProvider = { authViewModel?.currentAccessToken() })
  }
  val regulatoryViewModel = remember(repository) {
    RegulatoryViewModel(repository = repository)
  }
  val realtimeClient = remember { SupabaseRealtimeClient() }
  val session = authUiState?.activeSession
  val membership = session?.activeMembership
  val authorized =
    session != null &&
      membership != null &&
      session.surface.name == "ANDROID" &&
      session.isValidAt(System.currentTimeMillis()) &&
      membership.isUsableAt(System.currentTimeMillis()) &&
      membership.role != NexRole.PLATFORM_SUPER_ADMIN
  val context =
    if (authorized && session != null && membership != null) {
      RegulatoryContext(
        tenantId = membership.tenantId,
        companyName = membership.tenantName,
        actorId = membership.linkedEmployeeId ?: session.authUserId,
        actorName = session.fullName,
        role = membership.role,
        permissions = membership.permissionCodes.filter { it.startsWith("regulatory.") }.toSet(),
      )
    } else {
      RegulatoryContext(
        tenantId = "",
        companyName = "",
        actorId = "",
        actorName = "",
        role = NexRole.EMPLOYEE,
        permissions = emptySet(),
      )
    }

  LaunchedEffect(authorized, membership?.tenantId, authViewModel) {
    if (!authorized || membership == null) return@LaunchedEffect
    var lastRefreshAt = 0L
    realtimeClient.observeTenantChanges(membership.tenantId) {
      authViewModel?.currentAccessToken()
    }.collect { change ->
      when {
        change.table == "memberships" || change.table == "tenants" -> {
          // Membership/role permission epoch changed: resolve a fresh server auth context.
          // The refreshed context replaces cached permission codes and tenant status.
          authViewModel?.refreshCurrentSession()
        }
        change.table.startsWith("regulatory_") -> {
          repository.invalidateSourcesCache()
          val now = System.currentTimeMillis()
          if (now - lastRefreshAt >= 750L) {
            lastRefreshAt = now
            regulatoryViewModel.refreshAll()
          }
        }
      }
    }
  }

  DisposableEffect(realtimeClient) {
    onDispose { realtimeClient.close() }
  }

  RegulatoryIntelligenceScreen(
    context = context,
    viewModel = regulatoryViewModel,
    onBack = onBack,
    evidenceGateway = evidenceGateway,
  )
}
