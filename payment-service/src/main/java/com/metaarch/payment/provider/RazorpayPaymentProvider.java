package com.metaarch.payment.provider;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.metaarch.payment.exception.InvalidPaymentStateException;
import com.metaarch.sync.SyncAuthentication;
import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.razorpay.Utils;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.UUID;
import org.json.JSONObject;
import org.springframework.stereotype.Component;

@Component
@org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${razorpay.key-id:}'.length() > 0")
public class RazorpayPaymentProvider implements PaymentProvider {
  private final RazorpayClient client;
  private final RazorpayProperties properties;
  private final ObjectMapper mapper;
  public RazorpayPaymentProvider(RazorpayClient client, RazorpayProperties properties, ObjectMapper mapper) {
    this.client = client; this.properties = properties; this.mapper = mapper;
  }

  public Initiation initiate(PaymentRequest request) {
    try {
      JSONObject order = new JSONObject();
      order.put("amount", paise(request.amount())); order.put("currency", request.currency());
      order.put("receipt", request.idempotencyKey());
      order.put("notes", new JSONObject(Map.of("internal_order_id", request.orderId().toString())));
      com.razorpay.Order created = client.orders.create(order);
      return new Initiation(created.get("id"), null);
    } catch (Exception ex) { throw providerFailure(ex); }
  }

  public Confirmation verify(String providerPaymentId) {
    try {
      if (providerPaymentId.startsWith("order_")) {
        com.razorpay.Order providerOrder = client.orders.fetch(providerPaymentId);
        String internalOrder = providerOrder.get("notes") instanceof JSONObject notes ? notes.optString("internal_order_id", "") : "";
        if (internalOrder.isBlank()) throw unavailableEvidence();
        java.util.List<com.razorpay.Payment> orderPayments = client.orders.fetchPayments(providerPaymentId);
        com.razorpay.Payment selected = orderPayments.stream().filter(item -> "captured".equals(item.get("status"))).findFirst()
            .orElse(orderPayments.isEmpty() ? null : orderPayments.getLast());
        if (selected == null) return new Confirmation(providerPaymentId, UUID.fromString(internalOrder),
            rupees(((Number) providerOrder.get("amount")).intValue()), providerOrder.get("currency"), Status.PENDING,
            providerPaymentId + ":pending", providerPaymentId);
        return confirmation(selected.get("id"), selected, providerOrder, internalOrder);
      }
      com.razorpay.Payment payment = client.payments.fetch(providerPaymentId);
      String orderId = payment.get("order_id");
      com.razorpay.Order order = client.orders.fetch(orderId);
      Object rawNotes = order.get("notes");
      String internalOrder = rawNotes instanceof JSONObject notes ? notes.optString("internal_order_id", "") : "";
      if (internalOrder.isBlank()) throw unavailableEvidence();
      return confirmation(providerPaymentId, payment, order, internalOrder);
    } catch (RazorpayException ex) { throw providerFailure(ex); }
  }

  public Confirmation verifyCheckout(String razorpayOrderId, String providerPaymentId) {
    try {
      com.razorpay.Payment payment = client.payments.fetch(providerPaymentId);
      if (!razorpayOrderId.equals(payment.get("order_id"))) throw unavailableEvidence();
      com.razorpay.Order order = client.orders.fetch(razorpayOrderId);
      Object rawNotes = order.get("notes");
      String internalOrder = rawNotes instanceof JSONObject notes ? notes.optString("internal_order_id", "") : "";
      if (internalOrder.isBlank()) throw unavailableEvidence();
      String state = payment.get("status");
      int orderAmount = ((Number) order.get("amount")).intValue();
      int paymentAmount = ((Number) payment.get("amount")).intValue();
      String currency = payment.get("currency");
      if (paymentAmount != orderAmount || !currency.equals(order.get("currency"))) throw unavailableEvidence();
      Status status = switch (state) { case "captured" -> Status.SUCCEEDED; case "failed" -> Status.FAILED; default -> Status.PENDING; };
      return new Confirmation(providerPaymentId, UUID.fromString(internalOrder), rupees(paymentAmount), currency,
          status, providerPaymentId + ":" + state, razorpayOrderId);
    } catch (RazorpayException ex) { throw providerFailure(ex); }
  }

  public RefundConfirmation refund(RefundRequest request) {
    try {
      JSONObject options = new JSONObject(); options.put("amount", paise(request.amount()));
      options.put("notes", new JSONObject(Map.of("reason", request.reason() == null ? "" : request.reason(), "request_key", request.idempotencyKey())));
      options.put("receipt", request.idempotencyKey());
      com.razorpay.Refund refund = client.payments.refund(request.providerPaymentId(), options);
      String state = refund.get("status");
      Status status = "processed".equals(state) ? Status.SUCCEEDED : "failed".equals(state) ? Status.FAILED : Status.PENDING;
      return new RefundConfirmation(refund.get("id"), request.providerPaymentId(), request.amount(), request.currency(), status, refund.get("id") + ":" + state);
    } catch (Exception ex) { throw providerFailure(ex); }
  }

  public VerifiedWebhook verifyWebhook(byte[] rawBody, String signature) {
    try {
      if (!properties.webhookConfigured()) throw unavailableEvidence();
      String payload = new String(rawBody, StandardCharsets.UTF_8);
      if (signature == null || signature.isBlank() || !Utils.verifyWebhookSignature(payload, signature, properties.webhookSecret()))
        throw unavailableEvidence();
      JsonNode root = mapper.readTree(rawBody);
      String eventId = root.path("id").asText("");
      if (eventId.isBlank()) eventId = SyncAuthentication.digest(rawBody);
      String eventType = root.path("event").asText("");
      JsonNode refund = root.path("payload").path("refund").path("entity");
      if (!refund.isMissingNode()) {
        String paymentId = refund.path("payment_id").asText("");
        String refundId = refund.path("id").asText("");
        if (paymentId.isBlank() || refundId.isBlank()) throw unavailableEvidence();
        BigDecimal amount = BigDecimal.valueOf(refund.path("amount").asLong(), 2);
        return new VerifiedWebhook(eventId, paymentId, eventType, refundId, amount, refund.path("status").asText(""));
      }
      JsonNode payment = root.path("payload").path("payment").path("entity");
      if (payment.isMissingNode()) payment = root.path("payload").path("order").path("entity");
      String paymentId = payment.path("id").asText("");
      if ("order.paid".equals(eventType) && paymentId.startsWith("order_")) return new VerifiedWebhook(eventId, paymentId, eventType, null, null, null);
      if (eventId.isBlank() || paymentId.isBlank()) throw unavailableEvidence();
      return new VerifiedWebhook(eventId, paymentId, eventType, null, null, null);
    } catch (RazorpayException | java.io.IOException ex) { throw providerFailure(ex); }
  }

  private Confirmation confirmation(String paymentId, com.razorpay.Payment payment, com.razorpay.Order order, String internalOrder) {
    String state = payment.get("status");
    int orderAmount = ((Number) order.get("amount")).intValue();
    int paymentAmount = ((Number) payment.get("amount")).intValue();
    String currency = payment.get("currency");
    if (paymentAmount != orderAmount || !currency.equals(order.get("currency"))) throw unavailableEvidence();
    Status status = switch (state) { case "captured" -> Status.SUCCEEDED; case "failed" -> Status.FAILED; default -> Status.PENDING; };
    return new Confirmation(paymentId, UUID.fromString(internalOrder), rupees(paymentAmount), currency,
        status, paymentId + ":" + state, order.get("id"));
  }

  public boolean verifyCheckoutSignature(String razorpayOrderId, String razorpayPaymentId, String signature) {
    try {
      JSONObject attributes = new JSONObject(); attributes.put("razorpay_order_id", razorpayOrderId);
      attributes.put("razorpay_payment_id", razorpayPaymentId); attributes.put("razorpay_signature", signature);
      String expected = com.razorpay.Utils.getHash(razorpayOrderId + "|" + razorpayPaymentId, properties.keySecret());
      return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), signature.getBytes(StandardCharsets.US_ASCII));
    } catch (Exception ex) { return false; }
  }

  private static int paise(BigDecimal rupees) {
    try { return rupees.movePointRight(2).intValueExact(); }
    catch (ArithmeticException ex) { throw new InvalidPaymentStateException("Payment amount must be representable in paise."); }
  }
  private static BigDecimal rupees(int paise) { return BigDecimal.valueOf(paise, 2); }
  private static InvalidPaymentStateException unavailableEvidence() { return new InvalidPaymentStateException("Invalid or incomplete Razorpay evidence."); }
  private static InvalidPaymentStateException providerFailure(Exception ex) {
    return new InvalidPaymentStateException("Razorpay could not complete the payment operation. Check provider configuration and request state.");
  }
}
