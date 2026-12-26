package com.metaarch.notification.sender;

import com.metaarch.notification.notification.*;
import org.slf4j.*;
import org.springframework.stereotype.Component;

@Component
public class PushNotificationSender implements NotificationSender {
  private static final Logger log = LoggerFactory.getLogger(PushNotificationSender.class);
  public NotificationChannel channel() { return NotificationChannel.PUSH; }
  public void send(Notification notification) {
    // Do not write message contents to logs: delivery OTPs and customer data
    // can be present in notification bodies.
    log.info("[APP INBOX] notificationId={}, customerId={}, orderId={}, type={}",
        notification.getId(), notification.getCustomerId(), notification.getOrderId(), notification.getNotificationType());
  }
}
