package com.example.feature.tenant.billing.domain

import com.example.feature.tenant.lifecycle.domain.TenantLifecycleState

data class SubscriptionTransitionRule(
  val from: SubscriptionLifecycleState,
  val to: SubscriptionLifecycleState,
  val allowedActors: Set<SubscriptionActorClass>,
)

data class SubscriptionTransitionCommand(
  val subscriptionId: String,
  val targetState: SubscriptionLifecycleState,
  val expectedRevision: Int,
  val actorClass: SubscriptionActorClass,
  val actorUserId: String,
  val reason: String,
  val serverPaymentConfirmed: Boolean = false,
)

/**
 * 11-state Subscription Lifecycle Machine (Phase 10D), mapped cleanly to
 * Phase 10C TenantLifecycleState WITHOUT equating every billing failure to immediate closure.
 */
object SubscriptionStateMachine {
  val operationalStates: Set<SubscriptionLifecycleState> =
    setOf(
      SubscriptionLifecycleState.TRIALING,
      SubscriptionLifecycleState.ACTIVE,
      SubscriptionLifecycleState.PAST_DUE,
      SubscriptionLifecycleState.PAYMENT_RETRY,
      SubscriptionLifecycleState.GRACE_PERIOD,
      SubscriptionLifecycleState.CANCEL_AT_PERIOD_END,
    )

  val rules: List<SubscriptionTransitionRule> =
    listOf(
      SubscriptionTransitionRule(SubscriptionLifecycleState.DRAFT, SubscriptionLifecycleState.PENDING, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.DRAFT, SubscriptionLifecycleState.CANCELED, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.TRIALING, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.EXPIRED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.CANCELED, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.TRIALING, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.TRIALING, SubscriptionLifecycleState.PAST_DUE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.TRIALING, SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.TRIALING, SubscriptionLifecycleState.EXPIRED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.ACTIVE, SubscriptionLifecycleState.PAST_DUE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.ACTIVE, SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.ACTIVE, SubscriptionLifecycleState.SUSPENDED, setOf(SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB, SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.PAYMENT_RETRY, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.GRACE_PERIOD, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.SUSPENDED, setOf(SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB, SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAYMENT_RETRY, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAYMENT_RETRY, SubscriptionLifecycleState.GRACE_PERIOD, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.PAYMENT_RETRY, SubscriptionLifecycleState.SUSPENDED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.GRACE_PERIOD, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.GRACE_PERIOD, SubscriptionLifecycleState.SUSPENDED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.GRACE_PERIOD, SubscriptionLifecycleState.EXPIRED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.SUSPENDED, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.SUSPENDED, SubscriptionLifecycleState.CANCELED, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.SUSPENDED, SubscriptionLifecycleState.EXPIRED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, SubscriptionLifecycleState.ACTIVE, setOf(SubscriptionActorClass.TENANT_OWNER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, SubscriptionLifecycleState.CANCELED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER, SubscriptionActorClass.PLATFORM_SUPER_ADMIN_WEB)),
      SubscriptionTransitionRule(SubscriptionLifecycleState.CANCEL_AT_PERIOD_END, SubscriptionLifecycleState.EXPIRED, setOf(SubscriptionActorClass.SYSTEM_BILLING_SERVER)),
    )

  fun validateTransition(
    currentState: SubscriptionLifecycleState,
    currentRevision: Int,
    command: SubscriptionTransitionCommand,
  ): Result<SubscriptionTransitionRule> {
    if (command.reason.trim().length < 8) {
      return Result.failure(IllegalArgumentException("Alasan transisi langganan minimal 8 karakter."))
    }
    if (command.expectedRevision != currentRevision) {
      return Result.failure(IllegalStateException("Konflik revisi langganan (expected=${command.expectedRevision}, actual=$currentRevision)."))
    }
    val rule =
      rules.firstOrNull { it.from == currentState && it.to == command.targetState }
        ?: return Result.failure(IllegalStateException("Transisi langganan tidak valid: ${currentState.label} -> ${command.targetState.label}."))
    if (command.actorClass !in rule.allowedActors) {
      return Result.failure(SecurityException("Aktor ${command.actorClass.label} tidak berwenang mengubah langganan ke ${command.targetState.label}."))
    }
    // Paid activation MUST be server-confirmed
    if (command.targetState == SubscriptionLifecycleState.ACTIVE &&
      currentState in setOf(SubscriptionLifecycleState.PENDING, SubscriptionLifecycleState.PAST_DUE, SubscriptionLifecycleState.PAYMENT_RETRY, SubscriptionLifecycleState.GRACE_PERIOD, SubscriptionLifecycleState.SUSPENDED) &&
      !command.serverPaymentConfirmed
    ) {
      return Result.failure(SecurityException("Aktivasi langganan berbayar wajib dikonfirmasi server/webhook resmi (bukan klaim client)."))
    }
    return Result.success(rule)
  }

  /**
   * Maps subscription state to recommended Phase 10C TenantLifecycleState.
   * Crucially: billing failures NEVER map to CLOSED!
   */
  fun recommendedTenantLifecycleState(subState: SubscriptionLifecycleState): TenantLifecycleState? =
    when (subState) {
      SubscriptionLifecycleState.TRIALING -> TenantLifecycleState.TRIAL
      SubscriptionLifecycleState.ACTIVE,
      SubscriptionLifecycleState.CANCEL_AT_PERIOD_END -> TenantLifecycleState.ACTIVE
      SubscriptionLifecycleState.PAST_DUE,
      SubscriptionLifecycleState.PAYMENT_RETRY,
      SubscriptionLifecycleState.GRACE_PERIOD -> TenantLifecycleState.PAYMENT_RESTRICTED
      SubscriptionLifecycleState.SUSPENDED -> TenantLifecycleState.SUSPENDED
      else -> null
    }
}
