package com.metaarch.notification.notification;

import java.util.*;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {
  Optional<Notification> findBySourceEventId(UUID sourceEventId);
  Optional<Notification> findFirstByOrderIdAndCustomerIdAndNotificationTypeAndChannelOrderByCreatedAtAsc(
      UUID orderId, UUID customerId, NotificationType notificationType, NotificationChannel channel);
  Page<Notification> findByCustomerId(UUID customerId, Pageable pageable);
  Page<Notification> findByCustomerIdAndClearedAtIsNull(UUID customerId, Pageable pageable);
  Page<Notification> findByOrderId(UUID orderId, Pageable pageable);
  boolean existsByOrderIdAndCustomerId(UUID orderId, UUID customerId);
  Optional<Notification> findByIdAndCustomerIdAndClearedAtIsNull(UUID id, UUID customerId);
  java.util.List<Notification> findAllByCustomerIdAndClearedAtIsNull(UUID customerId);
  java.util.List<Notification> findTop500ByStatusAndScheduledAtLessThanEqualOrderByScheduledAtAsc(NotificationStatus status, java.time.Instant scheduledAt);
  @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
  @org.springframework.data.jpa.repository.Query("select n from Notification n where n.status = :status and n.scheduledAt <= :scheduledAt order by n.scheduledAt asc")
  java.util.List<Notification> findDueForDispatch(@org.springframework.data.repository.query.Param("status") NotificationStatus status,
      @org.springframework.data.repository.query.Param("scheduledAt") java.time.Instant scheduledAt, Pageable pageable);
  @org.springframework.data.jpa.repository.Query("select n from Notification n where n.customerId = :customerId and n.clearedAt is null and (n.scheduledAt is null or n.scheduledAt <= CURRENT_TIMESTAMP)")
  Page<Notification> findVisibleByCustomerId(@org.springframework.data.repository.query.Param("customerId") UUID customerId, Pageable pageable);
  @org.springframework.data.jpa.repository.Query("select n from Notification n where n.customerId = :customerId and n.clearedAt is null and n.readAt is null and (n.scheduledAt is null or n.scheduledAt <= CURRENT_TIMESTAMP)")
  java.util.List<Notification> findVisibleUnreadByCustomerId(@org.springframework.data.repository.query.Param("customerId") UUID customerId);
}
