package com.metaarch.notification.notification;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.metaarch.notification.common.PageResponse;
import com.metaarch.notification.exception.*;
import com.metaarch.notification.sender.NotificationSender;
import com.metaarch.notification.sender.EmailDeliveryException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import com.metaarch.notification.template.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {
  private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
  private static final String CHANNEL_TAG = "channel";
  private static final String NOTIFICATIONS_FAILED = "notifications.failed";

  private final NotificationRepository repository;
  private final NotificationTemplateService templateService;
  private final TemplateRenderer renderer;
  private final Map<NotificationChannel, NotificationSender> senders;
  private final boolean sendingEnabled;
  private final MeterRegistry meterRegistry;

  public NotificationService(
    NotificationRepository repository,
    NotificationTemplateService templateService,
    TemplateRenderer renderer,
    List<NotificationSender> senders,
    @Value("${notification.sending.enabled:true}") boolean sendingEnabled,
    MeterRegistry meterRegistry) {
    this.repository = repository;
    this.templateService = templateService;
    this.renderer = renderer;
    this.senders = senders.stream().collect(Collectors.toMap(NotificationSender::channel, Function.identity()));
    this.sendingEnabled = sendingEnabled;
    this.meterRegistry = meterRegistry;
  }

  @Transactional
  public NotificationResponse create(CreateNotificationRequest request) {
    Notification notification = new Notification(request.customerId(), request.orderId(), request.notificationType(), request.channel(), request.recipient(), request.subject(), request.message(), null);
    Notification saved = repository.save(notification);
    meterRegistry.counter("notifications.created", "type", saved.getNotificationType().name(), CHANNEL_TAG, saved.getChannel().name()).increment();
    return NotificationResponse.from(saved);
  }

  @Transactional
  public int broadcast(BroadcastNotificationRequest request) {
    Instant now=Instant.now();
    List<Notification> notifications = request.recipients().stream().distinct()
      .map(recipient -> new Notification(recipient.id(), null, request.notificationType(), recipient.channel(),
        recipient.recipient(), recipient.channel()==NotificationChannel.EMAIL ? emailSubject(request.subject()) : request.subject(),
        recipient.channel()==NotificationChannel.EMAIL ? broadcastEmailBody(request.subject(),request.message()) : request.message(), null,
        request.scheduledAt()!=null?request.scheduledAt():recipient.channel()==NotificationChannel.EMAIL?now:null))
      .toList();
    List<Notification> saved=repository.saveAll(notifications);
    if (request.scheduledAt() == null || !request.scheduledAt().isAfter(now)) {
      // Keep SMTP I/O out of the request transaction. The dispatcher will send
      // due email rows and persist SENT/FAILED asynchronously.
      saved.stream().filter(notification -> notification.getChannel() != NotificationChannel.EMAIL)
        .forEach(notification -> notification.markSent(now));
    }
    meterRegistry.counter("notifications.broadcast.created", "type", request.notificationType().name()).increment(saved.size());
    return saved.size();
  }

  private String emailSubject(String subject) {
    String value=Objects.toString(subject, "").trim();
    return value.regionMatches(true,0,"Ahaara:",0,7) ? value : "Ahaara: " + value;
  }

  private String broadcastEmailBody(String subject,String message) {
    String heading=Objects.toString(subject, "Ahaara notification").trim();
    String content=Objects.toString(message, "").trim()
        .replaceAll("(?i)<br\\s*/?>", "\n")
        .replaceAll("(?i)</(p|div|h[1-6]|li|tr)>", "\n")
        .replaceAll("<[^>]*>", "")
        .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
        .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
        .replaceAll("\n{3,}", "\n\n").trim();
    String safeHeading=escapeHtml(heading);
    String safeContent=escapeHtml(content).replace("\r\n", "\n").replace("\n", "<br>");
    return "<!doctype html><html lang=\"en\"><body style=\"margin:0;padding:24px;background:#f5f7f5;font-family:Arial,Helvetica,sans-serif;color:#20332b\">"
        + "<table role=\"presentation\" width=\"100%\" cellspacing=\"0\" cellpadding=\"0\"><tr><td align=\"center\">"
        + "<table role=\"presentation\" width=\"600\" cellspacing=\"0\" cellpadding=\"0\" style=\"max-width:600px;width:100%;background:#ffffff;border:1px solid #e2ebe5;border-radius:12px;overflow:hidden\">"
        + "<tr><td style=\"padding:22px 28px;background:#087451;color:#ffffff\"><div style=\"font-size:13px;font-weight:bold;letter-spacing:2px\">AHAARA</div><div style=\"font-size:13px;margin-top:5px;color:#e5f4ec\">SPICES &amp; PICKLES</div></td></tr>"
        + "<tr><td style=\"padding:28px\"><h1 style=\"margin:0 0 18px;font-size:24px;line-height:1.3;color:#153d2f\">" + safeHeading + "</h1>"
        + "<div style=\"font-size:16px;line-height:1.7;color:#34443b\">" + safeContent + "</div>"
        + "<p style=\"margin:28px 0 0;font-size:14px;line-height:1.6;color:#52645a\">Thank you,<br><strong>Ahaara Support</strong><br><a href=\"mailto:support@ahaara.co\" style=\"color:#087451\">support@ahaara.co</a></p></td></tr>"
        + "<tr><td style=\"padding:14px 28px;background:#f6faf7;color:#718078;font-size:12px\">Ahaara · Authentic taste, thoughtfully made.</td></tr>"
        + "</table></td></tr></table></body></html>";
  }

  private String escapeHtml(String value) {
    return Objects.toString(value, "").replace("&", "&amp;").replace("<", "&lt;")
        .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
  }

  @Transactional
  public int dispatchDueBroadcasts() {
    Instant now=Instant.now();
    List<Notification> scheduled=repository.findDueForDispatch(NotificationStatus.PENDING,now, PageRequest.of(0, 500));
    List<Notification> due=List.copyOf(scheduled);
    due.forEach(notification->{if(notification.getChannel()==NotificationChannel.EMAIL)sendExisting(notification,false,null);else notification.markSent(now);});
    return due.size();
  }

  @Transactional(readOnly = true)
  public NotificationResponse get(UUID id) {
    return NotificationResponse.from(find(id));
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationResponse> getByCustomer(UUID customerId, Pageable pageable) {
    return PageResponse.from(repository.findVisibleByCustomerId(customerId, pageable).map(NotificationResponse::from));
  }

  @Transactional
  public NotificationResponse markRead(UUID customerId, UUID notificationId) {
    Notification notification = repository.findByIdAndCustomerIdAndClearedAtIsNull(notificationId, customerId)
      .orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + notificationId));
    notification.markRead(Instant.now());
    return NotificationResponse.from(notification);
  }

  @Transactional
  public int markAllVisibleRead(UUID customerId) {
    List<Notification> unread=repository.findVisibleUnreadByCustomerId(customerId);
    Instant readAt=Instant.now();
    unread.forEach(notification->notification.markRead(readAt));
    return unread.size();
  }

  @Transactional
  public int clearByCustomer(UUID customerId) {
    var notifications = repository.findAllByCustomerIdAndClearedAtIsNull(customerId);
    Instant clearedAt = Instant.now();
    notifications.forEach(notification -> notification.clear(clearedAt));
    return notifications.size();
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationResponse> getByOrder(UUID orderId, Pageable pageable) {
    return PageResponse.from(repository.findByOrderId(orderId, pageable).map(NotificationResponse::from));
  }

  @Transactional(readOnly = true)
  public PageResponse<NotificationResponse> history(Pageable pageable) {
    return PageResponse.from(repository.findAll(pageable).map(NotificationResponse::from));
  }

  @Transactional
  public NotificationResponse updateStatus(UUID id, UpdateNotificationStatusRequest request) {
    Notification notification = find(id);
    if (notification.getStatus() != NotificationStatus.PENDING) {
      throw new InvalidNotificationStateException("Only PENDING notifications can change status");
    }
    if (request.status() == NotificationStatus.SENT) {
      notification.markSent(Instant.now());
      meterRegistry.counter("notifications.sent", CHANNEL_TAG, notification.getChannel().name()).increment();
    } else if (request.status() == NotificationStatus.FAILED) {
      notification.markFailed("Status updated manually");
      meterRegistry.counter(NOTIFICATIONS_FAILED, CHANNEL_TAG, notification.getChannel().name()).increment();
    } else if (request.status() == NotificationStatus.CANCELLED) {
      notification.cancel();
      meterRegistry.counter("notifications.cancelled", CHANNEL_TAG, notification.getChannel().name()).increment();
    } else {
      throw new InvalidNotificationStateException("Unsupported notification status transition: " + request.status());
    }
    return NotificationResponse.from(notification);
  }

  @Transactional
  public NotificationResponse send(UUID id, SendNotificationRequest request) {
    Notification notification = find(id);
    sendExisting(notification, Boolean.TRUE.equals(request == null ? null : request.simulateFailure()), request == null ? null : request.failureReason());
    return NotificationResponse.from(notification);
  }

  @Transactional
  public NotificationResponse createFromEvent(UUID sourceEventId, NotificationType type, NotificationChannel channel, UUID customerId, UUID orderId, String recipient, Map<String, ?> templateValues) {
    if (sourceEventId != null) {
      Optional<Notification> existing = repository.findBySourceEventId(sourceEventId);
      if (existing.isPresent()) return NotificationResponse.from(existing.get());
    }
    RenderedTemplate rendered = render(type, channel, templateValues);
    Notification notification = new Notification(customerId, orderId, type, channel, recipient, rendered.subject(), rendered.message(), sourceEventId);
    Notification saved = repository.save(notification);
    meterRegistry.counter("notifications.created", "type", saved.getNotificationType().name(), CHANNEL_TAG, saved.getChannel().name()).increment();
    sendExisting(saved, false, null);
    return NotificationResponse.from(saved);
  }

  @Transactional
  public NotificationResponse createPaymentFailureFromEvent(UUID eventId, UUID customerId, UUID orderId,
      String recipient, Map<String, ?> templateValues) {
    if (orderId != null && customerId != null) {
      Optional<Notification> existing = repository.findFirstByOrderIdAndCustomerIdAndNotificationTypeAndChannelOrderByCreatedAtAsc(
          orderId, customerId, NotificationType.PAYMENT_FAILED, NotificationChannel.EMAIL);
      if (existing.isPresent()) return NotificationResponse.from(existing.get());
    }
    UUID notificationEventId = orderId == null ? eventId : UUID.nameUUIDFromBytes(
        ("ahaara-payment-failed:" + orderId).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    return createFromEvent(notificationEventId, NotificationType.PAYMENT_FAILED, NotificationChannel.EMAIL,
        customerId, orderId, recipient, templateValues);
  }

  public NotificationResponse createPaymentConfirmationFromEvent(UUID sourceEventId, UUID customerId, UUID orderId,
      String recipient, Map<String, ?> templateValues) {
    if (sourceEventId != null) {
      Optional<Notification> existing = repository.findBySourceEventId(sourceEventId);
      if (existing.isPresent()) return NotificationResponse.from(existing.get());
    }
    RenderedTemplate rendered = render(NotificationType.PAYMENT_SUCCESS, NotificationChannel.EMAIL, templateValues);
    String html = Objects.toString(templateValues.get("paymentConfirmationHtml"), "");
    Notification notification = new Notification(customerId, orderId, NotificationType.PAYMENT_SUCCESS,
        NotificationChannel.EMAIL, recipient, rendered.subject(), html.isBlank() ? rendered.message() : html, sourceEventId);
    Notification saved = repository.save(notification);
    meterRegistry.counter("notifications.created", "type", saved.getNotificationType().name(), CHANNEL_TAG, saved.getChannel().name()).increment();
    sendExisting(saved, false, null);
    return NotificationResponse.from(saved);
  }

  @Transactional
  public NotificationResponse createHtmlFromEvent(UUID sourceEventId, NotificationType type, UUID customerId,
      UUID orderId, String recipient, Map<String, ?> templateValues, String htmlMessage) {
    if (type == NotificationType.ORDER_CONFIRMED && orderId != null && customerId != null) {
      Optional<Notification> existingConfirmation = repository.findFirstByOrderIdAndCustomerIdAndNotificationTypeAndChannelOrderByCreatedAtAsc(
          orderId, customerId, NotificationType.ORDER_CONFIRMED, NotificationChannel.EMAIL);
      if (existingConfirmation.isPresent()) return NotificationResponse.from(existingConfirmation.get());
    }
    if (sourceEventId != null) {
      Optional<Notification> existing = repository.findBySourceEventId(sourceEventId);
      if (existing.isPresent()) return NotificationResponse.from(existing.get());
    }
    RenderedTemplate rendered = render(type, NotificationChannel.EMAIL, templateValues);
    // Persist order confirmation first; SMTP is dispatched asynchronously after
    // the durable source event transaction commits. This prevents event retries
    // from resending an email whose SMTP call succeeded before a DB rollback.
    Instant scheduledAt = type == NotificationType.ORDER_CONFIRMED ? Instant.now() : null;
    Notification notification = new Notification(customerId, orderId, type, NotificationChannel.EMAIL,
        recipient, rendered.subject(), htmlMessage, sourceEventId, scheduledAt);
    Notification saved = repository.save(notification);
    meterRegistry.counter("notifications.created", "type", saved.getNotificationType().name(), CHANNEL_TAG, saved.getChannel().name()).increment();
    if (type != NotificationType.ORDER_CONFIRMED) sendExisting(saved, false, null);
    return NotificationResponse.from(saved);
  }

  private void sendExisting(Notification notification, boolean simulateFailure, String failureReason) {
    if (notification.getStatus() != NotificationStatus.PENDING) {
      throw new InvalidNotificationStateException("Only PENDING notifications can be sent");
    }
    if (simulateFailure) {
      notification.markFailed(failureReason == null || failureReason.isBlank() ? "Simulated notification failure" : failureReason);
      meterRegistry.counter(NOTIFICATIONS_FAILED, CHANNEL_TAG, notification.getChannel().name()).increment();
      return;
    }
    if (!sendingEnabled) {
      return;
    }
    NotificationSender sender = senders.get(notification.getChannel());
    if (sender == null) {
      throw new InvalidNotificationStateException("No sender configured for channel " + notification.getChannel());
    }
    try {
      sender.send(notification);
      notification.markSent(Instant.now());
      meterRegistry.counter("notifications.sent", CHANNEL_TAG, notification.getChannel().name()).increment();
    } catch (RuntimeException ex) {
      String reason = deliveryFailureReason(notification, ex);
      notification.markFailed(reason);
      log.warn("Notification delivery failed. notificationId={}, channel={}, reason={}",
          notification.getId(), notification.getChannel(), reason, ex);
      meterRegistry.counter(NOTIFICATIONS_FAILED, CHANNEL_TAG, notification.getChannel().name()).increment();
    }
  }

  private String deliveryFailureReason(Notification notification, RuntimeException error) {
    if (notification.getChannel() != NotificationChannel.EMAIL) return "Notification could not be delivered by the configured channel.";
    for (Throwable cause = error; cause != null; cause = cause.getCause()) {
      if (cause instanceof MailAuthenticationException) {
        return "Email provider authentication failed. Check the SMTP username and password.";
      }
      if (cause instanceof MailSendException) {
        return "The email provider rejected the message. Check the recipient, verified sender, and provider limits.";
      }
    }
    if (error instanceof EmailDeliveryException) {
      return "Email delivery failed. Check the SMTP configuration and notification-service logs.";
    }
    return "Notification delivery failed. Check the notification-service logs.";
  }

  private RenderedTemplate render(NotificationType type, NotificationChannel channel, Map<String, ?> values) {
    return templateService.findActive(type, channel)
      .map(template -> new RenderedTemplate(renderer.render(template.getSubjectTemplate(), values), renderer.render(template.getMessageTemplate(), values)))
      .orElseGet(() -> fallbackTemplate(type, values));
  }

  private RenderedTemplate fallbackTemplate(NotificationType type, Map<String, ?> values) {
    String orderId = Objects.toString(values.get("orderId"), "");
    String subject = "E-commerce update: " + type;
    String message = "Notification " + type + " received" + (orderId.isBlank() ? "." : " for order " + orderId + ".");
    return new RenderedTemplate(subject, message);
  }

  private Notification find(UUID id) {
    return repository.findById(id).orElseThrow(() -> new ResourceNotFoundException("Notification not found: " + id));
  }

  private record RenderedTemplate(String subject, String message) { }
}
