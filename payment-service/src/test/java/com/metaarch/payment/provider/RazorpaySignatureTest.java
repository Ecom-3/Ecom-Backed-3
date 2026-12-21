package com.metaarch.payment.provider;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.razorpay.RazorpayClient;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;

class RazorpaySignatureTest {
  private static String hmac(String payload, String secret) throws Exception {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    return java.util.HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
  }
  @Test void createsProviderOrderInPaiseWithInternalReceipt() throws Exception {
    RazorpayClient client = org.mockito.Mockito.mock(RazorpayClient.class);
    com.razorpay.OrderClient orders = org.mockito.Mockito.mock(com.razorpay.OrderClient.class);
    client.orders = orders;
    org.mockito.ArgumentCaptor<org.json.JSONObject> payload = org.mockito.ArgumentCaptor.forClass(org.json.JSONObject.class);
    org.mockito.Mockito.when(orders.create(org.mockito.ArgumentMatchers.any(org.json.JSONObject.class)))
        .thenReturn(new com.razorpay.Order(new org.json.JSONObject().put("id", "order_123")));
    var provider = new RazorpayPaymentProvider(client,
        new RazorpayProperties("rzp_test_abc", "checkout-secret", "webhook-secret", "test"), new ObjectMapper());
    UUID orderId = UUID.randomUUID();
    var result = provider.initiate(new com.metaarch.payment.provider.PaymentProvider.PaymentRequest(orderId,
        new java.math.BigDecimal("12.34"), "INR", "PAY-123"));
    org.mockito.Mockito.verify(orders).create(payload.capture());
    assertThat(payload.getValue().getInt("amount")).isEqualTo(1234);
    assertThat(payload.getValue().getString("receipt")).isEqualTo("PAY-123");
    assertThat(result.providerPaymentId()).isEqualTo("order_123");
  }
  @Test void verifiesCheckoutSignaturesAndRejectsTampering() throws Exception {
    String secret = "checkout-secret";
    var provider = new RazorpayPaymentProvider((RazorpayClient) null,
        new RazorpayProperties("rzp_test_abc", secret, "webhook-secret", "test"), new ObjectMapper());
    String signature = hmac("order_123|pay_123", secret);
    assertThat(provider.verifyCheckoutSignature("order_123", "pay_123", signature)).isTrue();
    assertThat(provider.verifyCheckoutSignature("order_123", "pay_other", signature)).isFalse();
  }
  @Test void razorpayOrderWithZeroAttemptsRemainsPending() throws Exception {
    String razorpayOrderId = "order_zero_attempts";
    UUID internalOrderId = UUID.randomUUID();
    RazorpayClient client = org.mockito.Mockito.mock(RazorpayClient.class);
    com.razorpay.OrderClient orders = org.mockito.Mockito.mock(com.razorpay.OrderClient.class);
    client.orders = orders;
    org.mockito.Mockito.when(orders.fetch(razorpayOrderId)).thenReturn(new com.razorpay.Order(new org.json.JSONObject()
        .put("id", razorpayOrderId).put("amount", 10900).put("currency", "INR")
        .put("notes", new org.json.JSONObject().put("internal_order_id", internalOrderId.toString()))));
    org.mockito.Mockito.when(orders.fetchPayments(razorpayOrderId)).thenReturn(java.util.List.of());
    var provider = new RazorpayPaymentProvider(client,
        new RazorpayProperties("rzp_test_abc", "checkout-secret", "webhook-secret", "test"), new ObjectMapper());

    var confirmation = provider.verify(razorpayOrderId);

    assertThat(confirmation.status()).isEqualTo(PaymentProvider.Status.PENDING);
    assertThat(confirmation.providerOrderId()).isEqualTo(razorpayOrderId);
    assertThat(confirmation.orderId()).isEqualTo(internalOrderId);
    assertThat(confirmation.amount()).isEqualByComparingTo("109.00");
  }
  @Test void verifiesRawWebhookBytesAndRejectsModifiedPayload() throws Exception {
    String secret = "webhook-secret";
    String body = "{\"id\":\"evt_123\",\"event\":\"payment.captured\",\"payload\":{\"payment\":{\"entity\":{\"id\":\"pay_123\"}}}}";
    var provider = new RazorpayPaymentProvider((RazorpayClient) null,
        new RazorpayProperties("rzp_test_abc", "checkout-secret", secret, "test"), new ObjectMapper());
    var webhook = provider.verifyWebhook(body.getBytes(StandardCharsets.UTF_8), hmac(body, secret));
    assertThat(webhook.eventId()).isEqualTo("evt_123");
    assertThat(webhook.providerPaymentId()).isEqualTo("pay_123");
    assertThatThrownBy(() -> provider.verifyWebhook((body + " ").getBytes(StandardCharsets.UTF_8), hmac(body, secret)))
        .isInstanceOf(RuntimeException.class);
  }

  @Test void rejectsWebhookWhenSecretHasNotBeenConfigured() {
    var provider = new RazorpayPaymentProvider((RazorpayClient) null,
        new RazorpayProperties("rzp_test_abc", "checkout-secret", "", "test"), new ObjectMapper());
    assertThatThrownBy(() -> provider.verifyWebhook("{}".getBytes(StandardCharsets.UTF_8), "signature"))
        .isInstanceOf(RuntimeException.class);
  }
}
