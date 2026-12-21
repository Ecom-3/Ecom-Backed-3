package com.metaarch.payment.provider;

import com.metaarch.payment.event.*;
import com.metaarch.payment.payment.*;
import com.metaarch.payment.exception.InvalidPaymentStateException;
import com.metaarch.sync.SyncAuthentication;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentConfirmationService {
  private final PaymentProvider provider;
  private final JdbcTemplate jdbc;
  private final PaymentRepository payments;
  private final PaymentEventPublisher events;
  private final TransactionTemplate transactions;
  public PaymentConfirmationService(PaymentProvider provider, JdbcTemplate jdbc, PaymentRepository payments,
                                    PaymentEventPublisher events, PlatformTransactionManager manager) {
    this.provider = provider; this.jdbc = jdbc; this.payments = payments; this.events = events;
    transactions = new TransactionTemplate(manager);
  }

  public void confirm(byte[] rawBody, String signature) {
    // Provider network verification is outside the database transaction.
    var webhook = provider.verifyWebhook(rawBody, signature);
    if (webhook == null || blank(webhook.eventId()) || blank(webhook.providerPaymentId())) reject();
    var confirmation = provider.verify(webhook.providerPaymentId());
    if (confirmation == null || (!webhook.providerPaymentId().equals(confirmation.providerPaymentId()) && !"order.paid".equals(webhook.eventType()))
        || blank(confirmation.evidenceId()) || confirmation.orderId() == null || confirmation.amount() == null
        || confirmation.status() == null) reject();
    transactions.executeWithoutResult(tx -> {
      jdbc.queryForObject("SELECT id FROM sync_receiver_lock WHERE id=1 FOR UPDATE", Integer.class);
      var hashes = jdbc.queryForList("SELECT body_hash FROM provider_payment_receipts WHERE event_id=?", String.class, webhook.eventId());
      String hash = SyncAuthentication.digest(rawBody);
      if (!hashes.isEmpty()) {
        if (!hashes.getFirst().equals(hash)) reject();
        return;
      }
      var bindings = jdbc.queryForList("SELECT payment_id FROM provider_payment_bindings WHERE provider_payment_id=?", String.class, webhook.providerPaymentId());
      if (bindings.isEmpty()) bindings = payments.findByRazorpayPaymentId(webhook.providerPaymentId())
          .or(() -> payments.findByOrderId(confirmation.orderId())).map(p -> java.util.List.of(p.getId().toString())).orElseGet(java.util.List::of);
      if (bindings.size() != 1) reject();
      Payment payment = payments.findLockedById(UUID.fromString(bindings.getFirst())).orElseThrow(() -> new InvalidPaymentStateException("Payment not found"));
      if (webhook.eventType() != null && webhook.eventType().startsWith("refund.")) {
        processRefundWebhook(payment, webhook, hash);
        return;
      }
      if (!payment.getOrderId().equals(confirmation.orderId()) || !payment.getCurrency().equals(confirmation.currency())
          || payment.getAmount().compareTo(confirmation.amount()) != 0) reject();
      boolean razorpayPayment = payment.getPaymentMethod() == PaymentMethod.RAZORPAY;
      if (razorpayPayment) {
        // Refetching payment is the source of truth. Authorization events stay pending;
        // a late failed event cannot reverse a captured payment.
        if (payment.getStatus() == PaymentStatus.SUCCESS || payment.getStatus() == PaymentStatus.REFUNDED) {
          jdbc.update("INSERT INTO provider_payment_receipts(event_id,provider_payment_id,evidence_id,body_hash) VALUES (?,?,?,?)",
              webhook.eventId(), webhook.providerPaymentId(), confirmation.evidenceId(), hash);
          return;
        }
        if (confirmation.status() == PaymentProvider.Status.PENDING) {
          jdbc.update("INSERT INTO provider_payment_receipts(event_id,provider_payment_id,evidence_id,body_hash) VALUES (?,?,?,?)",
              webhook.eventId(), webhook.providerPaymentId(), confirmation.evidenceId(), hash);
          return;
        }
        payment.setRazorpayPaymentId(confirmation.providerPaymentId());
      }
      PaymentStatus next = switch (confirmation.status()) {
        case PENDING -> PaymentStatus.PENDING;
        case SUCCEEDED -> PaymentStatus.SUCCESS;
        case FAILED -> PaymentStatus.FAILED;
      };
      if (payment.getStatus() != next) {
        if (payment.getStatus() == PaymentStatus.SUCCESS || payment.getStatus() == PaymentStatus.REFUNDED
            || next == PaymentStatus.PENDING) reject();
        if (razorpayPayment && next == PaymentStatus.SUCCESS && !"captured".equalsIgnoreCase(confirmation.evidenceId().substring(confirmation.evidenceId().lastIndexOf(':') + 1))) reject();
        payment.setStatus(next);
        payment.addTransaction(new PaymentTransaction("PROVIDER-" + UUID.randomUUID(), TransactionType.CAPTURE,
          payment.getAmount(), next == PaymentStatus.SUCCESS ? TransactionStatus.SUCCESS : TransactionStatus.FAILED));
        events.publish(next == PaymentStatus.SUCCESS ? PaymentEventType.PAYMENT_SUCCESS : PaymentEventType.PAYMENT_FAILED, payment);
      }
      jdbc.update("INSERT INTO provider_payment_receipts(event_id,provider_payment_id,evidence_id,body_hash) VALUES (?,?,?,?)",
        webhook.eventId(), webhook.providerPaymentId(), confirmation.evidenceId(), hash);
    });
  }
  private void processRefundWebhook(Payment payment, PaymentProvider.VerifiedWebhook webhook, String hash) {
    if (webhook.refundAmount() == null || webhook.refundAmount().signum() <= 0 || webhook.refundId() == null) reject();
    int changed;
    if ("refund.processed".equals(webhook.eventType())) {
      changed = jdbc.update("UPDATE payment_refunds SET status='SUCCESS' WHERE provider_refund_id=? AND payment_id=? AND status='PENDING'",
          webhook.refundId(), payment.getId().toString());
      if (changed == 0 && jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE provider_refund_id=?", Integer.class, webhook.refundId()) == 0) {
        jdbc.update("INSERT INTO payment_refunds(id,payment_id,provider_refund_id,amount,status,created_at) VALUES (?,?,?,?, 'SUCCESS',CURRENT_TIMESTAMP(6))",
            UUID.randomUUID().toString(), payment.getId().toString(), webhook.refundId(), webhook.refundAmount());
        changed = 1;
      }
      if (changed == 1) {
        payment.setRefundedAmount(payment.getRefundedAmount().add(webhook.refundAmount()));
        payment.addTransaction(new PaymentTransaction("REFUND-TXN-" + UUID.randomUUID(), TransactionType.REFUND, webhook.refundAmount(), TransactionStatus.SUCCESS));
        events.publish(PaymentEventType.PAYMENT_REFUND_COMPLETED, payment, webhook.refundAmount());
        if (payment.getRefundedAmount().compareTo(payment.getAmount()) >= 0) {
          payment.setStatus(PaymentStatus.REFUNDED);
          events.publish(PaymentEventType.PAYMENT_REFUNDED, payment);
        }
      }
    } else if ("refund.failed".equals(webhook.eventType())) {
      jdbc.update("UPDATE payment_refunds SET status='FAILED' WHERE provider_refund_id=? AND payment_id=? AND status='PENDING'",
          webhook.refundId(), payment.getId().toString());
    } else if ("refund.created".equals(webhook.eventType())) {
      int updated = jdbc.update("UPDATE payment_refunds SET status='PENDING' WHERE provider_refund_id=? AND payment_id=? AND status='PENDING'",
          webhook.refundId(), payment.getId().toString());
      if (updated == 0 && jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE provider_refund_id=?", Integer.class, webhook.refundId()) == 0)
        jdbc.update("INSERT INTO payment_refunds(id,payment_id,provider_refund_id,amount,status,created_at) VALUES (?,?,?,?, 'PENDING',CURRENT_TIMESTAMP(6))",
            UUID.randomUUID().toString(), payment.getId().toString(), webhook.refundId(), webhook.refundAmount());
    } else reject();
    jdbc.update("INSERT INTO provider_payment_receipts(event_id,provider_payment_id,evidence_id,body_hash) VALUES (?,?,?,?)",
        webhook.eventId(), webhook.providerPaymentId(), webhook.refundId() + ":" + webhook.eventType(), hash);
  }
  private boolean blank(String value) { return value == null || value.isBlank() || value.length() > 128; }
  private void reject() { throw new InvalidPaymentStateException("Invalid or unbound provider payment confirmation"); }
}
