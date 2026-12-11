package com.metaarch.notification.notification;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ScheduledNotificationDispatcher {
  private final NotificationService notifications;

  public ScheduledNotificationDispatcher(NotificationService notifications) {
    this.notifications = notifications;
  }

  @Scheduled(fixedDelayString = "${notification.broadcast.poll-ms:5000}")
  @Transactional
  public void dispatchDueBroadcasts() {
    notifications.dispatchDueBroadcasts();
  }
}
