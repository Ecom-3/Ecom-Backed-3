package com.metaarch.notification.sender;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.metaarch.notification.notification.Notification;
import com.metaarch.notification.notification.NotificationChannel;
import com.metaarch.notification.notification.NotificationType;
import java.util.UUID;
import java.util.Properties;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.javamail.JavaMailSender;

class EmailNotificationSenderTest {
  @Test
  void appliesConfiguredSenderAndSendsMessage() throws Exception {
    JavaMailSender mail = mock(JavaMailSender.class);
    EmailNotificationSender sender = new EmailNotificationSender(mail, "support@ahaara.co");
    Notification notification = notification();

    when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    sender.send(notification);

    var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
    verify(mail).send(captor.capture());
    assertThat(captor.getValue().getFrom()[0].toString()).isEqualTo("support@ahaara.co");
    assertThat(captor.getValue().getAllRecipients()[0].toString()).isEqualTo("customer@example.com");
    assertThat(captor.getValue().isMimeType("text/plain")).isTrue();
  }

  @Test
  void authenticationFailureDoesNotLeakProviderMessage() {
    JavaMailSender mail = mock(JavaMailSender.class);
    when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    doThrow(new MailAuthenticationException("authentication failed: smtp-secret"))
        .when(mail).send(any(MimeMessage.class));
    EmailNotificationSender sender = new EmailNotificationSender(mail, "support@ahaara.co");

    assertThatThrownBy(() -> sender.send(notification()))
        .isInstanceOf(EmailDeliveryException.class)
        .hasMessage("Email delivery failed")
        .hasMessageNotContaining("smtp-secret");
  }

  @Test void missingRecipientIsAVisibleDeliveryFailure() {
    var notification = new Notification(UUID.randomUUID(), null, NotificationType.PAYMENT_SUCCESS,
        NotificationChannel.EMAIL, null, "Payment received", "Details", UUID.randomUUID());
    assertThatThrownBy(() -> new EmailNotificationSender(mock(JavaMailSender.class), "support@ahaara.co").send(notification))
        .isInstanceOf(EmailDeliveryException.class);
  }

  @Test void skippedPaymentConfirmationTypeRemainsPlainText() throws Exception {
    JavaMailSender mail = mock(JavaMailSender.class);
    when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    Notification notification = new Notification(UUID.randomUUID(), UUID.randomUUID(), NotificationType.PAYMENT_SUCCESS,
        NotificationChannel.EMAIL, "customer@example.com", "Order AHA-123 confirmed", "Order: <AHA-123>\nStore: Central", UUID.randomUUID());
    assertThat(notification.getNotificationType()).isEqualTo(NotificationType.PAYMENT_SUCCESS);

    new EmailNotificationSender(mail, "support@ahaara.co").send(notification);

    var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
    verify(mail).send(captor.capture());
    assertThat(captor.getValue().isMimeType("text/plain")).as(captor.getValue().getContentType()).isTrue();
    assertThat(captor.getValue().getContent().toString()).contains("Order: <AHA-123>", "Store: Central");
  }

  @Test void orderConfirmationUsesHtml() throws Exception {
    JavaMailSender mail = mock(JavaMailSender.class);
    when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    String html = "<!doctype html><html><body><strong>Order confirmed</strong></body></html>";
    Notification notification = new Notification(UUID.randomUUID(), UUID.randomUUID(), NotificationType.ORDER_CONFIRMED,
        NotificationChannel.EMAIL, "customer@example.com", "Order AHA-123 confirmed", html, UUID.randomUUID());
    assertThat(notification.getNotificationType()).isEqualTo(NotificationType.ORDER_CONFIRMED);

    new EmailNotificationSender(mail, "support@ahaara.co").send(notification);

    var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
    verify(mail).send(captor.capture());
    captor.getValue().saveChanges();
    assertThat(captor.getValue().getContentType()).contains("text/html");
    assertThat(captor.getValue().getContent().toString()).contains("Order confirmed");
  }

  @Test void htmlDocumentUsesHtmlMimeTypeEvenWhenNotificationTypeIsGeneric() throws Exception {
    JavaMailSender mail = mock(JavaMailSender.class);
    when(mail.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
    String html = "<!doctype html><html><body><h1>Your order was delivered</h1></body></html>";
    Notification notification = new Notification(UUID.randomUUID(), UUID.randomUUID(), NotificationType.ORDER_STATUS_UPDATED,
        NotificationChannel.EMAIL, "customer@example.com", "Your order was delivered | Ahaara", html, UUID.randomUUID());

    new EmailNotificationSender(mail, "support@ahaara.co").send(notification);

    var captor = org.mockito.ArgumentCaptor.forClass(MimeMessage.class);
    verify(mail).send(captor.capture());
    captor.getValue().saveChanges();
    assertThat(captor.getValue().getContentType()).contains("text/html");
    assertThat(captor.getValue().getContent().toString()).contains("Your order was delivered");
  }

  private static Notification notification() {
    return new Notification(UUID.randomUUID(), null, NotificationType.ORDER_CREATED,
        NotificationChannel.EMAIL, "customer@example.com", "Order update", "Details", null);
  }
}
