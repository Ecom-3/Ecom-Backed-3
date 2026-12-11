package com.metaarch.notification.notification;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.Valid;

public record BroadcastNotificationRequest(
  @NotEmpty @Size(max = 5000) List<@Valid BroadcastRecipient> recipients,
  @NotNull NotificationType notificationType,
  @NotBlank @Size(max = 255) String subject,
  @NotBlank @Size(max = 10000) String message,
  Instant scheduledAt
){
  public record BroadcastRecipient(@NotNull UUID id, @NotNull NotificationChannel channel, String recipient) {}
}
