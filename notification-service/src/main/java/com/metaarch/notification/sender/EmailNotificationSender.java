package com.metaarch.notification.sender;

import com.metaarch.notification.notification.*;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.springframework.mail.javamail.MimeMessageHelper;
import java.nio.charset.StandardCharsets;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.stereotype.Component;

@Component
public class EmailNotificationSender implements NotificationSender {
  private final JavaMailSender mailSender;
  private final String from;
  public EmailNotificationSender(JavaMailSender mailSender, @Value("${SMTP_FROM:${MAIL_FROM:}}") String from) { this.mailSender = mailSender; this.from = from == null ? "" : from.trim(); }
  public NotificationChannel channel() { return NotificationChannel.EMAIL; }
  public void send(Notification notification) {
    if (notification.getRecipient() == null || notification.getRecipient().isBlank()) {
      throw new EmailDeliveryException("Email recipient is missing", new IllegalArgumentException("Email recipient is missing"));
    }
    try {
      MimeMessage message = mailSender.createMimeMessage();
      MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
      if (!from.isBlank()) helper.setFrom(from);
      helper.setTo(notification.getRecipient());
      helper.setSubject(notification.getSubject());
      boolean htmlOrderEmail = notification.getNotificationType() == NotificationType.ORDER_CONFIRMED
          || notification.getNotificationType() == NotificationType.ORDER_CANCELLED
          || notification.getNotificationType() == NotificationType.ORDER_STATUS_UPDATED;
      boolean deliveryEmail = notification.getNotificationType() == NotificationType.SHIPMENT_DELIVERED
          || notification.getNotificationType() == NotificationType.DELIVERY_OTP;
      // Delivery emails are submitted by another service. Older deployments may
      // contain an HTML body; always convert these messages to readable text.
      boolean htmlMessage = !deliveryEmail && (htmlOrderEmail || isHtmlDocument(notification.getMessage()));
      String body = deliveryEmail ? toReadableText(notification.getMessage()) : notification.getMessage();
      if (htmlMessage) helper.setText(body, true);
      else helper.setText(body, false);
      mailSender.send(message);
    } catch (MessagingException ex) {
      throw new EmailDeliveryException("Email delivery failed", ex);
    } catch (MailException ex) {
      // Provider exceptions can contain SMTP responses or server details. Keep
      // the exception visible to the dispatcher without persisting its message.
      throw new EmailDeliveryException("Email delivery failed", ex);
    }
  }

  private static boolean isHtmlDocument(String body) {
    if (body == null) return false;
    String trimmed = body.stripLeading();
    return trimmed.regionMatches(true, 0, "<!doctype html", 0, 14)
        || trimmed.regionMatches(true, 0, "<html", 0, 5);
  }

  private static String toReadableText(String body) {
    if (body == null || body.isBlank()) return "";
    return body.replaceAll("(?i)<br\\s*/?>", "\\n")
        .replaceAll("(?i)</(p|tr|h1|h2|table|div)>", "\\n")
        .replaceAll("(?i)</td>", "  ")
        .replaceAll("<[^>]*>", "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replace("&#8377;", "INR ").replace("&middot;", "·")
        .replaceAll("(?m)[ \\t]+$", "")
        .replaceAll("\\n{3,}", "\\n\\n").trim();
  }

}
