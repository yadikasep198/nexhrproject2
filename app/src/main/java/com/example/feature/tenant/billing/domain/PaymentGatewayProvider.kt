package com.example.feature.tenant.billing.domain

import java.math.BigDecimal
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class PaymentInitiationRequest(
  val tenantId: String,
  val invoiceId: String,
  val idempotencyKey: String,
  val amount: BigDecimal,
  val currency: String,
)

data class PaymentInitiationResult(
  val providerName: String,
  val externalReference: String?,
  val status: String,
  val message: String,
)

/**
 * Payment gateway abstraction (Phase 10D).
 * Never exposes gateway secrets or accepts raw card credentials in Android client.
 */
interface PaymentGatewayProvider {
  val providerName: String
  val isConfigured: Boolean
  suspend fun initiatePayment(request: PaymentInitiationRequest): Result<PaymentInitiationResult>
}

/**
 * Honest unconfigured provider used until a real server-side gateway (e.g. Midtrans/Xendit)
 * is provisioned via Supabase Edge Functions and secret env vars.
 * Never fabricates successful transactions.
 */
class UnconfiguredPaymentProvider : PaymentGatewayProvider {
  override val providerName: String = "NOT_CONFIGURED"
  override val isConfigured: Boolean = false

  override suspend fun initiatePayment(request: PaymentInitiationRequest): Result<PaymentInitiationResult> =
    Result.failure(
      IllegalStateException(
        "Payment gateway belum dikonfigurasi (BLOCKED). Inisiasi pembayaran harus melalui Edge Function server setelah kredensial provider tersedia."
      )
    )
}

/**
 * Server-side HMAC-SHA256 webhook signature verifier with constant-time comparison.
 */
object WebhookSignatureVerifier {
  fun computeHmacSha256Hex(payload: String, secret: String): String {
    require(secret.isNotBlank()) { "Webhook secret wajib tersedia di environment server." }
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    return mac.doFinal(payload.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
  }

  fun verify(payload: String, signatureHeader: String, secret: String): Boolean {
    if (signatureHeader.isBlank() || secret.isBlank()) return false
    val expected = computeHmacSha256Hex(payload, secret)
    return MessageDigest.isEqual(
      expected.toByteArray(Charsets.UTF_8),
      signatureHeader.trim().lowercase().toByteArray(Charsets.UTF_8),
    )
  }
}
