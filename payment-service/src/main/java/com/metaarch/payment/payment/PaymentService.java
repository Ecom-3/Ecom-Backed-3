package com.metaarch.payment.payment;

import java.math.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import com.metaarch.payment.event.*;
import com.metaarch.payment.exception.*;
import com.metaarch.payment.provider.*;
import com.metaarch.sync.PublicApiSecurity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentService {
  private static final DateTimeFormatter REF_DATE = DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneOffset.UTC);
  private final PaymentRepository payments;
  private final PaymentTransactionRepository transactions;
  private final PaymentEventPublisher events;
  private final RazorpayPaymentProvider razorpay;
  private final RazorpayProperties razorpayProperties;
  private final JdbcTemplate jdbc;

  public PaymentService(PaymentRepository payments, PaymentTransactionRepository transactions, PaymentEventPublisher events,
                        org.springframework.beans.factory.ObjectProvider<RazorpayPaymentProvider> razorpayProvider,
                        RazorpayProperties razorpayProperties, JdbcTemplate jdbc) {
    this.payments = payments;
    this.transactions = transactions;
    this.events = events;
    this.razorpay = razorpayProvider.getIfAvailable();
    this.razorpayProperties = razorpayProperties;
    this.jdbc = jdbc;
  }

  @Transactional
  public PaymentResponse initiate(InitiatePaymentRequest request) {
    Payment existing = findByOrder(request.orderId());
    Payment payment = payments.findLockedById(existing.getId()).orElseThrow(() -> new ResourceNotFoundException("Payment not found for order: " + request.orderId()));
    if (!PublicApiSecurity.administrator() && !PublicApiSecurity.owns(payment.getCustomerId()))
      throw new org.springframework.security.access.AccessDeniedException("Access denied");
    ensureRazorpayEnabled();
    if (payment.getStatus() == PaymentStatus.SUCCESS) return PaymentResponse.from(payment);
    if (payment.getStatus() == PaymentStatus.REFUNDED || payment.getStatus() == PaymentStatus.FAILED)
      throw new InvalidPaymentStateException("This payment is no longer eligible for checkout.");
    if (payment.getRazorpayOrderId() == null) return createRazorpayOrder(payment);
    return PaymentResponse.from(payment);
  }

  @Transactional
  public RazorpayCheckoutResponse initiateCheckout(UUID orderId) {
    PaymentResponse payment = initiate(new InitiatePaymentRequest(orderId));
    return checkout(orderId);
  }

  @Transactional
  public PaymentResponse cancelCheckout(UUID orderId) {
    Payment current = findByOrder(orderId);
    Payment payment = payments.findLockedById(current.getId()).orElseThrow();
    if (!PublicApiSecurity.administrator() && !PublicApiSecurity.owns(payment.getCustomerId()))
      throw new org.springframework.security.access.AccessDeniedException("Access denied");
    ensureRazorpayEnabled();
    if (payment.getStatus() == PaymentStatus.SUCCESS || payment.getStatus() == PaymentStatus.REFUNDED
        || payment.getStatus() == PaymentStatus.FAILED) return PaymentResponse.from(payment);
    if (payment.getRazorpayOrderId() == null) throw new InvalidPaymentStateException("Payment checkout was not initiated.");
    var confirmation = razorpay.verify(payment.getRazorpayOrderId());
    if (confirmation == null || !orderId.equals(confirmation.orderId())
        || !payment.getRazorpayOrderId().equals(confirmation.providerOrderId())
        || payment.getAmount().compareTo(confirmation.amount()) != 0
        || !payment.getCurrency().equalsIgnoreCase(confirmation.currency()))
      throw new InvalidPaymentStateException("Razorpay payment status could not be verified.");
    if (confirmation.status() == PaymentProvider.Status.SUCCEEDED
        && confirmation.evidenceId().toLowerCase(java.util.Locale.ROOT).contains("captured")) {
      payment.setRazorpayPaymentId(confirmation.providerPaymentId());
      payment.setStatus(PaymentStatus.SUCCESS);
      payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.CAPTURE,
          payment.getAmount(), TransactionStatus.SUCCESS));
      events.publish(PaymentEventType.PAYMENT_SUCCESS, payment);
    } else if (confirmation.status() == PaymentProvider.Status.FAILED) {
      payment.setStatus(PaymentStatus.FAILED);
      payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.CAPTURE,
          payment.getAmount(), TransactionStatus.FAILED));
      events.publish(PaymentEventType.PAYMENT_FAILED, payment);
    }
    return PaymentResponse.from(payment);
  }

  private PaymentResponse createRazorpayOrder(Payment payment) {
    var result = razorpay.initiate(new PaymentProvider.PaymentRequest(payment.getOrderId(), payment.getAmount(), payment.getCurrency(), payment.getPaymentReference()));
    if (result == null || result.providerPaymentId() == null || result.providerPaymentId().isBlank()) throw new InvalidPaymentStateException("Razorpay did not return an order ID.");
    try {
      payment.setRazorpayOrderId(result.providerPaymentId());
      payment.setPaymentMethod(PaymentMethod.RAZORPAY);
      jdbc.update("INSERT INTO provider_payment_bindings(provider_payment_id,payment_id) VALUES (?,?)", result.providerPaymentId(), payment.getId().toString());
      payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.AUTHORIZE, payment.getAmount(), TransactionStatus.PENDING));
      events.publish(PaymentEventType.PAYMENT_INITIATED, payment);
      return PaymentResponse.from(payment);
    } catch (org.springframework.dao.DuplicateKeyException ex) {
      return PaymentResponse.from(payments.findByOrderId(payment.getOrderId()).orElseThrow());
    }
  }

  @Transactional(readOnly = true)
  public RazorpayCheckoutResponse checkout(UUID orderId) {
    Payment payment = findByOrder(orderId);
    if (!PublicApiSecurity.administrator() && !PublicApiSecurity.owns(payment.getCustomerId())) throw new org.springframework.security.access.AccessDeniedException("Access denied");
    ensureRazorpayEnabled();
    if (payment.getRazorpayOrderId() == null) throw new InvalidPaymentStateException("Payment order has not been initiated.");
    return new RazorpayCheckoutResponse(payment.getId(), orderId, razorpayProperties.keyId(), payment.getRazorpayOrderId(), payment.getAmount(), payment.getCurrency(), payment.getPaymentReference());
  }

  @Transactional
  public PaymentResponse verifyRazorpay(UUID orderId, VerifyRazorpayPaymentRequest request) {
    Payment payment = payments.findLockedById(findByOrder(orderId).getId()).orElseThrow();
    if (!PublicApiSecurity.administrator() && !PublicApiSecurity.owns(payment.getCustomerId())) throw new org.springframework.security.access.AccessDeniedException("Access denied");
    ensureRazorpayEnabled();
    if (!request.razorpayOrderId().equals(payment.getRazorpayOrderId())) throw new InvalidPaymentStateException("Razorpay order does not belong to this internal order.");
    if (payment.getStatus() == PaymentStatus.SUCCESS) {
      if (request.razorpayPaymentId().equals(payment.getRazorpayPaymentId())) return PaymentResponse.from(payment);
      throw new InvalidPaymentStateException("A different payment is already confirmed for this order.");
    }
    if (payment.getRazorpayPaymentId() != null && !payment.getRazorpayPaymentId().equals(request.razorpayPaymentId()))
      throw new InvalidPaymentStateException("A different Razorpay payment is already associated with this order.");
    if (!razorpay.verifyCheckoutSignature(request.razorpayOrderId(), request.razorpayPaymentId(), request.razorpaySignature()))
      throw new InvalidPaymentStateException("Razorpay payment signature is invalid.");
    var confirmation = razorpay.verifyCheckout(request.razorpayOrderId(), request.razorpayPaymentId());
    if (confirmation == null || !confirmation.providerPaymentId().equals(request.razorpayPaymentId())
        || !payment.getRazorpayOrderId().equals(confirmation.providerOrderId())
        || !confirmation.orderId().equals(payment.getOrderId()) || confirmation.amount().compareTo(payment.getAmount()) != 0
        || !payment.getCurrency().equalsIgnoreCase(confirmation.currency())) throw new InvalidPaymentStateException("Razorpay payment amount, currency, or order does not match.");
    payment.setRazorpayPaymentId(request.razorpayPaymentId());
    payment.setSignatureVerified(true);
    if (confirmation.status() == PaymentProvider.Status.SUCCEEDED
        && "captured".equalsIgnoreCase(confirmation.evidenceId().substring(confirmation.evidenceId().lastIndexOf(':') + 1))) {
      payment.setStatus(PaymentStatus.SUCCESS);
      payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.CAPTURE, payment.getAmount(), TransactionStatus.SUCCESS));
      events.publish(PaymentEventType.PAYMENT_SUCCESS, payment);
    } else if (confirmation.status() == PaymentProvider.Status.FAILED) {
      payment.setStatus(PaymentStatus.FAILED);
      payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.CAPTURE, payment.getAmount(), TransactionStatus.FAILED));
      events.publish(PaymentEventType.PAYMENT_FAILED, payment);
    }
    return PaymentResponse.from(payment);
  }

  @Transactional
  public PaymentResponse refundRazorpay(UUID paymentId, RazorpayRefundRequest request) {
    Payment payment = payments.findLockedById(paymentId).orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + paymentId));
    ensureRazorpayEnabled();
    if (payment.getStatus() != PaymentStatus.SUCCESS || payment.getRazorpayPaymentId() == null)
      throw new InvalidPaymentStateException("Only captured payments can be refunded.");
    BigDecimal amount = request == null || request.amount() == null ? payment.getAmount().subtract(payment.getRefundedAmount()) : money(request.amount());
    if (amount.signum() <= 0 || payment.getRefundedAmount().add(amount).compareTo(payment.getAmount()) > 0)
      throw new InvalidPaymentStateException("Refund amount exceeds the refundable balance.");
    String idem = "refund:" + payment.getPaymentReference() + ":" + payment.getRefundedAmount() + ":" + amount;
    Integer sameRequest = jdbc.queryForObject("SELECT COUNT(*) FROM payment_refunds WHERE payment_id=? AND amount=? AND reason <=> ? AND status='PENDING'",
        Integer.class, payment.getId().toString(), amount, request == null ? null : request.reason());
    if (sameRequest != null && sameRequest > 0) throw new InvalidPaymentStateException("An identical refund is already pending.");
    var refund = provider().refund(new PaymentProvider.RefundRequest(payment.getRazorpayPaymentId(), amount, payment.getCurrency(), idem, request == null ? null : request.reason()));
    if (refund == null || refund.providerRefundId() == null || refund.providerRefundId().isBlank()) throw new InvalidPaymentStateException("Razorpay did not return a refund reference.");
    jdbc.update("INSERT INTO payment_refunds(id,payment_id,provider_refund_id,amount,reason,status,created_at) VALUES (?,?,?,?,?,?,CURRENT_TIMESTAMP(6))",
      UUID.randomUUID().toString(), payment.getId().toString(), refund.providerRefundId(), amount, request == null ? null : request.reason(),
      refund.status() == PaymentProvider.Status.SUCCEEDED ? "SUCCESS" : refund.status() == PaymentProvider.Status.FAILED ? "FAILED" : "PENDING");
    events.publish(PaymentEventType.PAYMENT_REFUND_INITIATED, payment);
    if (refund.status() == PaymentProvider.Status.SUCCEEDED) {
      payment.setRefundedAmount(payment.getRefundedAmount().add(amount));
      events.publish(PaymentEventType.PAYMENT_REFUND_COMPLETED, payment, amount);
    }
    if (payment.getRefundedAmount().compareTo(payment.getAmount()) == 0 && refund.status() == PaymentProvider.Status.SUCCEEDED) {
      payment.setStatus(PaymentStatus.REFUNDED);
      payment.addTransaction(new PaymentTransaction("REFUND-TXN-" + UUID.randomUUID(), TransactionType.REFUND, amount, TransactionStatus.SUCCESS));
      events.publish(PaymentEventType.PAYMENT_REFUNDED, payment);
    } else payment.addTransaction(new PaymentTransaction("REFUND-TXN-" + UUID.randomUUID(), TransactionType.REFUND, amount,
      refund.status() == PaymentProvider.Status.FAILED ? TransactionStatus.FAILED : TransactionStatus.PENDING));
    return PaymentResponse.from(payment);
  }

  @Transactional(readOnly = true)
  public List<PaymentRefundResponse> refunds(UUID paymentId) {
    Payment payment = find(paymentId);
    if (!PublicApiSecurity.administrator() && !PublicApiSecurity.owns(payment.getCustomerId()))
      throw new org.springframework.security.access.AccessDeniedException("Access denied");
    return jdbc.query("SELECT provider_refund_id,amount,reason,status,created_at FROM payment_refunds WHERE payment_id=? ORDER BY created_at DESC",
        (rs, row) -> new PaymentRefundResponse(rs.getString("provider_refund_id"), rs.getBigDecimal("amount"), rs.getString("reason"), rs.getString("status"), rs.getTimestamp("created_at").toInstant()), payment.getId().toString());
  }

  private void ensureRazorpayEnabled() {
    if (razorpay == null || !razorpayProperties.configured()) throw new InvalidPaymentStateException("Razorpay is not configured. Set all three Razorpay environment variables.");
  }

  private PaymentProvider provider() { return razorpay; }

  @Transactional(readOnly = true)
  public PaymentResponse get(UUID paymentId) {
    return PaymentResponse.from(find(paymentId));
  }

  @Transactional(readOnly = true)
  public PaymentResponse getByOrder(UUID orderId) {
    return PaymentResponse.from(findByOrder(orderId));
  }

  @Transactional(readOnly = true)
  public List<PaymentResponse> listForAdministrators() {
    return payments.findTop500ByOrderByCreatedAtDesc().stream().map(PaymentResponse::from).toList();
  }

  @Transactional
  public PaymentResponse recordPendingPayment(ManualPendingPaymentRequest request) {
    var existing=payments.findByOrderId(request.orderId());
    if(existing.isPresent()) {
      Payment payment=existing.get();
      if(payment.getCustomerId().equals(request.customerId())
          && payment.getAmount().compareTo(request.amount())==0
          && payment.getCurrency().equalsIgnoreCase(request.currency().trim())
          && payment.getPaymentMethod()==request.paymentMethod()) return PaymentResponse.from(payment);
      throw new InvalidPaymentStateException("A payment already exists for this order with different details.");
    }
    Payment payment=new Payment(request.orderId(),request.customerId(),nextPaymentReference(),money(request.amount()),normalizeCurrency(request.currency()),request.paymentMethod());
    payment.addTransaction(new PaymentTransaction(nextTransactionReference(),TransactionType.AUTHORIZE,payment.getAmount(),TransactionStatus.PENDING));
    Payment saved=payments.save(payment);
    events.publish(PaymentEventType.PAYMENT_INITIATED,saved);
    return PaymentResponse.from(saved);
  }

  @Transactional
  public PaymentResponse processDemoPayment(UUID paymentId, ProcessDemoPaymentRequest request) {
    throw new InvalidPaymentStateException("Demo settlement is disabled. Verified payment-provider confirmation is required.");
  }

  @Transactional(readOnly = true)
  public PaymentStatusResponse status(UUID paymentId) {
    return PaymentStatusResponse.from(find(paymentId));
  }

  @Transactional
  public PaymentResponse refundDemoPayment(UUID paymentId, RefundPaymentRequest request) {
    throw new InvalidPaymentStateException("Demo refunds are disabled. Verified payment-provider refund confirmation is required.");
  }

  @Transactional(readOnly = true)
  public List<PaymentTransactionResponse> getTransactions(UUID paymentId) {
    if (!payments.existsById(paymentId)) throw new ResourceNotFoundException("Payment not found: " + paymentId);
    return transactions.findByPaymentIdOrderByCreatedAtDesc(paymentId).stream().map(PaymentTransactionResponse::from).toList();
  }

  @Transactional
  public void createPendingPaymentFromOrder(OrderEvent event) {
    if (event.orderId() == null || event.customerId() == null || event.totalAmount() == null || event.totalAmount().signum() <= 0) throw new IllegalArgumentException("Invalid order payment details");
    var existing = payments.findByOrderId(event.orderId());
    if (existing.isPresent()) {
      if (!existing.get().getCustomerId().equals(event.customerId()) || existing.get().getAmount().compareTo(event.totalAmount()) != 0) {
        throw new InvalidPaymentStateException("Order payment details changed");
      }
      return;
    }
    Payment payment = new Payment(event.orderId(), event.customerId(), nextPaymentReference(), money(event.totalAmount()), "INR", PaymentMethod.DEMO_CARD);
    payment.addTransaction(new PaymentTransaction(nextTransactionReference(), TransactionType.AUTHORIZE, payment.getAmount(), TransactionStatus.PENDING));
    Payment saved = payments.save(payment);
    events.publish(PaymentEventType.PAYMENT_INITIATED, saved);
  }

  @Transactional
  public void refundSuccessfulPaymentForCancelledOrder(UUID orderId) {
    Payment payment = payments.findByOrderId(orderId).orElse(null);
    if (payment == null || payment.getStatus() == PaymentStatus.REFUNDED) return;
    if (payment.getStatus() != PaymentStatus.SUCCESS) return;

    Integer pendingRefunds = jdbc.queryForObject(
        "SELECT COUNT(*) FROM payment_refunds WHERE payment_id=? AND status='PENDING'",
        Integer.class, payment.getId().toString());
    if (pendingRefunds != null && pendingRefunds > 0) return;

    if (payment.getRazorpayPaymentId() == null || payment.getRazorpayPaymentId().isBlank())
      throw new InvalidPaymentStateException("A verified Razorpay payment reference is required to refund this cancelled order.");

    refundRazorpay(payment.getId(), new RazorpayRefundRequest(null, "Customer cancelled order"));
  }

  private Payment find(UUID id) {
    return payments.findById(id).orElseThrow(() -> new ResourceNotFoundException("Payment not found: " + id));
  }

  private Payment findByOrder(UUID orderId) {
    return payments.findByOrderId(orderId).orElseThrow(() -> new ResourceNotFoundException("Payment not found for order: " + orderId));
  }

  private BigDecimal money(BigDecimal value) {
    return value.setScale(2, RoundingMode.HALF_UP);
  }

  private String normalizeCurrency(String currency) {
    return currency.trim().toUpperCase(Locale.ROOT);
  }

  private String nextPaymentReference() {
    String reference;
    do {
      reference = "PAY-" + REF_DATE.format(Instant.now()) + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    } while (payments.existsByPaymentReference(reference));
    return reference;
  }

  private String nextTransactionReference() {
    String reference;
    do {
      reference = "TXN-DEMO-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
    } while (transactions.existsByTransactionReference(reference));
    return reference;
  }
}
