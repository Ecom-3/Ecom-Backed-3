package com.metaarch.payment.payment;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.math.BigDecimal;
import java.util.*;
import com.metaarch.payment.event.PaymentEventPublisher;
import com.metaarch.payment.exception.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {
  @Mock PaymentRepository payments;
  @Mock PaymentTransactionRepository transactions;
  @Mock PaymentEventPublisher events;
  PaymentService service;

  @org.junit.jupiter.api.BeforeEach void setup() {
    service = new PaymentService(payments, transactions, events, org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class),
        new com.metaarch.payment.provider.RazorpayProperties("", "", "", "test"), org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class));
  }

  @Test void initiatingWithoutProviderFailsClearly() {
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    Payment payment = new Payment(orderId, customerId, "PAY-REF", BigDecimal.TEN, "INR", PaymentMethod.RAZORPAY);
    when(payments.findByOrderId(orderId)).thenReturn(Optional.of(payment));
    when(payments.findLockedById(any())).thenReturn(Optional.of(payment));
    var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg", "HS256")
        .subject("customer").claim("accountType", "customer").claim("customerId", customerId.toString()).build();
    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
        new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, java.util.List.of()));
    assertThatThrownBy(() -> service.initiate(new InitiatePaymentRequest(orderId))).isInstanceOf(InvalidPaymentStateException.class)
        .hasMessageContaining("Razorpay is not configured");
    org.springframework.security.core.context.SecurityContextHolder.clearContext();
  }

  @Test
  void initiateRejectsDuplicateOrderPayment() {
    UUID orderId = UUID.randomUUID();

    assertThatThrownBy(() -> service.initiate(new InitiatePaymentRequest(orderId)))
      .isInstanceOf(ResourceNotFoundException.class);
  }

  @Test
  void processDemoPaymentCannotFabricateSuccess() {
    UUID paymentId = UUID.randomUUID();
    Payment payment = new Payment(UUID.randomUUID(), UUID.randomUUID(), "PAY-REF", BigDecimal.TEN, "INR", PaymentMethod.DEMO_CARD);
    assertThatThrownBy(() -> service.processDemoPayment(paymentId, new ProcessDemoPaymentRequest(PaymentStatus.SUCCESS)))
      .isInstanceOf(InvalidPaymentStateException.class).hasMessageContaining("Verified payment-provider");
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
    verifyNoInteractions(payments, transactions, events);
  }

  @Test
  void closingUnpaidCheckoutWithZeroAttemptsKeepsPaymentPending() {
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    String razorpayOrderId = "order_zero_attempts";
    Payment payment = new Payment(orderId, customerId, "PAY-ZERO-ATTEMPTS", new BigDecimal("109.00"), "INR", PaymentMethod.RAZORPAY);
    payment.setRazorpayOrderId(razorpayOrderId);
    when(payments.findByOrderId(orderId)).thenReturn(Optional.of(payment));
    when(payments.findLockedById(any())).thenReturn(Optional.of(payment));
    var provider = org.mockito.Mockito.mock(com.metaarch.payment.provider.RazorpayPaymentProvider.class);
    var providerFactory = org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
    when(providerFactory.getIfAvailable()).thenReturn(provider);
    when(provider.verify(razorpayOrderId)).thenReturn(new com.metaarch.payment.provider.PaymentProvider.Confirmation(
        razorpayOrderId, orderId, new BigDecimal("109.00"), "INR",
        com.metaarch.payment.provider.PaymentProvider.Status.PENDING, razorpayOrderId + ":pending", razorpayOrderId));
    var configured = new PaymentService(payments, transactions, events, providerFactory,
        new com.metaarch.payment.provider.RazorpayProperties("rzp_test_abc", "secret", "webhook", "test"),
        org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class));
    var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg", "HS256")
        .subject("customer").claim("accountType", "customer").claim("customerId", customerId.toString()).build();
    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
        new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, java.util.List.of()));

    assertThat(configured.cancelCheckout(orderId).status()).isEqualTo(PaymentStatus.PENDING);
    assertThat(payment.getTransactions()).isEmpty();
    verify(events, never()).publish(any(), any());
    org.springframework.security.core.context.SecurityContextHolder.clearContext();
  }

  @Test
  void refundRequiresSuccessfulPayment() {
    UUID paymentId = UUID.randomUUID();
    Payment payment = new Payment(UUID.randomUUID(), UUID.randomUUID(), "PAY-REF", BigDecimal.TEN, "INR", PaymentMethod.DEMO_CARD);

    assertThatThrownBy(() -> service.refundDemoPayment(paymentId, new RefundPaymentRequest(null, null)))
      .isInstanceOf(InvalidPaymentStateException.class);
  }

  @Test
  void refundCannotFabricateProviderRefund() {
    UUID paymentId = UUID.randomUUID();
    Payment payment = new Payment(UUID.randomUUID(), UUID.randomUUID(), "PAY-REF", BigDecimal.TEN, "INR", PaymentMethod.DEMO_CARD);
    payment.setStatus(PaymentStatus.SUCCESS);
    assertThatThrownBy(() -> service.refundDemoPayment(paymentId, new RefundPaymentRequest(new BigDecimal("5.00"), "test refund")))
      .isInstanceOf(InvalidPaymentStateException.class);
    assertThat(payment.getStatus()).isEqualTo(PaymentStatus.SUCCESS);
    verifyNoInteractions(payments, transactions, events);
  }

  @Test void partialRefundsTrackBalanceUntilTheCapturedAmountIsFullyReturned() {
    UUID paymentId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    Payment payment = new Payment(UUID.randomUUID(), customerId, "PAY-REFUND", new BigDecimal("10.00"), "INR", PaymentMethod.RAZORPAY);
    org.springframework.test.util.ReflectionTestUtils.setField(payment, "id", paymentId);
    payment.setStatus(PaymentStatus.SUCCESS);
    payment.setRazorpayPaymentId("pay_123");
    when(payments.findLockedById(paymentId)).thenReturn(Optional.of(payment));
    var provider = org.mockito.Mockito.mock(com.metaarch.payment.provider.RazorpayPaymentProvider.class);
    var providerFactory = org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
    when(providerFactory.getIfAvailable()).thenReturn(provider);
    var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
    var configured = new PaymentService(payments, transactions, events, providerFactory,
        new com.metaarch.payment.provider.RazorpayProperties("rzp_test_abc", "secret", "webhook", "test"), jdbc);
    var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg", "HS256")
        .subject("customer").claim("accountType", "customer").claim("customerId", customerId.toString()).build();
    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
        new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, java.util.List.of()));
    when(provider.refund(any())).thenReturn(
        new com.metaarch.payment.provider.PaymentProvider.RefundConfirmation("rfnd_1", "pay_123", new BigDecimal("4.00"), "INR", com.metaarch.payment.provider.PaymentProvider.Status.SUCCEEDED, "rfnd_1:processed"),
        new com.metaarch.payment.provider.PaymentProvider.RefundConfirmation("rfnd_2", "pay_123", new BigDecimal("6.00"), "INR", com.metaarch.payment.provider.PaymentProvider.Status.SUCCEEDED, "rfnd_2:processed"));

    assertThat(configured.refundRazorpay(paymentId, new RazorpayRefundRequest(new BigDecimal("4.00"), "partial")).status()).isEqualTo(PaymentStatus.SUCCESS);
    assertThat(payment.getRefundedAmount()).isEqualByComparingTo("4.00");
    assertThat(configured.refundRazorpay(paymentId, new RazorpayRefundRequest(new BigDecimal("6.00"), "balance")).status()).isEqualTo(PaymentStatus.REFUNDED);
    assertThat(payment.getRefundedAmount()).isEqualByComparingTo("10.00");
    verify(events).publish(com.metaarch.payment.event.PaymentEventType.PAYMENT_REFUNDED, payment);
    org.springframework.security.core.context.SecurityContextHolder.clearContext();
  }

  @Test void failedProviderRefundDoesNotIncreaseRefundedBalance() {
    UUID paymentId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    Payment payment = new Payment(UUID.randomUUID(), customerId, "PAY-FAILED-REFUND", new BigDecimal("10.00"), "INR", PaymentMethod.RAZORPAY);
    org.springframework.test.util.ReflectionTestUtils.setField(payment, "id", paymentId);
    payment.setStatus(PaymentStatus.SUCCESS);
    payment.setRazorpayPaymentId("pay_456");
    when(payments.findLockedById(paymentId)).thenReturn(Optional.of(payment));
    var provider = org.mockito.Mockito.mock(com.metaarch.payment.provider.RazorpayPaymentProvider.class);
    var providerFactory = org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
    when(providerFactory.getIfAvailable()).thenReturn(provider);
    var jdbc = org.mockito.Mockito.mock(org.springframework.jdbc.core.JdbcTemplate.class);
    when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
    var configured = new PaymentService(payments, transactions, events, providerFactory,
        new com.metaarch.payment.provider.RazorpayProperties("rzp_test_abc", "secret", "webhook", "test"), jdbc);
    var jwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg", "HS256")
        .subject("customer").claim("accountType", "customer").claim("customerId", customerId.toString()).build();
    org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
        new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt, java.util.List.of()));
    when(provider.refund(any())).thenReturn(new com.metaarch.payment.provider.PaymentProvider.RefundConfirmation(
        "rfnd_fail", "pay_456", new BigDecimal("3.00"), "INR", com.metaarch.payment.provider.PaymentProvider.Status.FAILED, "rfnd_fail:failed"));

    assertThat(configured.refundRazorpay(paymentId, new RazorpayRefundRequest(new BigDecimal("3.00"), "failed" )).status()).isEqualTo(PaymentStatus.SUCCESS);
    assertThat(payment.getRefundedAmount()).isEqualByComparingTo("0.00");
    org.springframework.security.core.context.SecurityContextHolder.clearContext();
  }
}
