package com.metaarch.notification.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import com.metaarch.notification.notification.NotificationService;
import com.metaarch.notification.recipient.CustomerEmailClient;
import com.metaarch.notification.recipient.OrderEmailSummaryClient;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class PaymentEventConsumerTest {
  @Test void paymentSuccessDoesNotSendDuplicateCustomerEmail() {
    NotificationService notifications = mock(NotificationService.class);
    CustomerEmailClient customers = mock(CustomerEmailClient.class);
    OrderEmailSummaryClient orders = mock(OrderEmailSummaryClient.class);
    PaymentEventConsumer consumer = new PaymentEventConsumer(notifications, customers, orders, "https://shop.example.com");
    PaymentEvent event = new PaymentEvent(UUID.randomUUID(), PaymentEventType.PAYMENT_SUCCESS,
        UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "PAY-AH-1008",
        new BigDecimal("109.00"), "INR", "SUCCESS", Instant.now(), null);

    consumer.consume(event);

    verifyNoInteractions(notifications, customers, orders);
  }

  @Test void paymentFailureUsesTrustedOrderAndLineItems() {
    NotificationService notifications = mock(NotificationService.class);
    CustomerEmailClient customers = mock(CustomerEmailClient.class);
    OrderEmailSummaryClient orders = mock(OrderEmailSummaryClient.class);
    UUID eventId = UUID.randomUUID();
    UUID paymentId = UUID.randomUUID();
    UUID orderId = UUID.randomUUID();
    UUID customerId = UUID.randomUUID();
    when(customers.findEmail(customerId)).thenReturn("buyer@example.com");
    when(orders.findSummary(orderId)).thenReturn(new OrderEmailSummaryClient.OrderSummary(orderId,
        "AH-2026-1008", "store-hyderabad", new BigDecimal("109.00"), BigDecimal.ZERO,
        new BigDecimal("5.00"), BigDecimal.ZERO,
        java.util.List.of(new OrderEmailSummaryClient.OrderItem("Chaat Masala", 2,
            new BigDecimal("52.00"), new BigDecimal("104.00"), "https://cdn.example.com/chaat.jpg"))));
    PaymentEventConsumer consumer = new PaymentEventConsumer(notifications, customers, orders, "https://shop.example.com/");
    PaymentEvent event = new PaymentEvent(eventId, PaymentEventType.PAYMENT_FAILED, paymentId, orderId,
        customerId, "PAY-AH-1008", new BigDecimal("109.00"), "INR", "FAILED", Instant.now(), null);

    consumer.consume(event);

    ArgumentCaptor<Map> values = ArgumentCaptor.forClass(Map.class);
    verify(notifications).createPaymentFailureFromEvent(eq(eventId), eq(customerId), eq(orderId),
        eq("buyer@example.com"), values.capture());
    assertThat(values.getValue()).containsEntry("orderNumber", "AH-2026-1008")
        .containsEntry("storeId", "store-hyderabad")
        .containsEntry("itemsSubtotal", "104.00")
        .containsEntry("amount", "109.00")
        .containsEntry("itemsText", "- Chaat Masala x 2 - INR 104.00")
        .containsEntry("orderUrl", "https://shop.example.com/order-details/" + orderId);
  }
}
