package com.metaarch.notification.notification;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.metaarch.notification.common.PageResponse;
import com.metaarch.notification.exception.*;
import com.metaarch.notification.sender.NotificationSender;
import com.metaarch.notification.sender.EmailDeliveryException;
import com.metaarch.notification.template.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {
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
        recipient.recipient(), request.subject(), request.message(), null,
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
      notification.markFailed(ex instanceof EmailDeliveryException ? "Email delivery failed" : "Notification delivery failed");
      meterRegistry.counter(NOTIFICATIONS_FAILED, CHANNEL_TAG, notification.getChannel().name()).increment();
    }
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
