package com.metaarch.notification.notification;

import com.metaarch.sync.PublicApiSecurity;
import java.util.UUID;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component("notificationAccess")
@Import(PublicApiSecurity.class)
public class NotificationAccess {
  private final NotificationRepository notifications;
  public NotificationAccess(NotificationRepository notifications) { this.notifications = notifications; }

  public boolean customer(UUID customerId) { return PublicApiSecurity.owns(customerId); }
  public boolean ownsNotification(UUID notificationId) {
    return notificationId != null && notifications.findById(notificationId).map(item -> PublicApiSecurity.owns(item.getCustomerId())).orElse(false);
  }

  public boolean ownsOrder(UUID orderId) {
    if (orderId == null) return false;
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (!(authentication instanceof org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken token)) return false;
    try {
      UUID customerId = UUID.fromString(token.getToken().getClaimAsString("customerId"));
      return notifications.existsByOrderIdAndCustomerId(orderId, customerId);
    } catch (RuntimeException ignored) {
      return false;
    }
  }
}
