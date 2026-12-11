package com.metaarch.notification.notification;

import java.net.URI;
import java.util.UUID;
import jakarta.validation.Valid;
import com.metaarch.notification.common.PageResponse;
import org.springframework.data.domain.*;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
  private final NotificationService service;
  public NotificationController(NotificationService service) { this.service = service; }

  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN','LOCATION_ADMIN','STORE_MANAGER','DELIVERY_PARTNER')")
  @PostMapping public ResponseEntity<NotificationResponse> create(@Valid @RequestBody CreateNotificationRequest request) { NotificationResponse notification = service.create(request); return ResponseEntity.created(URI.create("/api/v1/notifications/" + notification.id())).body(notification); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN')")
  @PostMapping("/broadcast") public java.util.Map<String, Integer> broadcast(@Valid @RequestBody BroadcastNotificationRequest request, Authentication authentication) { requireAdministrator(authentication); return java.util.Map.of("createdCount", service.broadcast(request)); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN','LOCATION_ADMIN','STORE_MANAGER','DELIVERY_PARTNER') or @notificationAccess.ownsNotification(#notificationId)")
  @GetMapping("/{notificationId}") public NotificationResponse get(@PathVariable UUID notificationId) { return service.get(notificationId); }
  @org.springframework.security.access.prepost.PreAuthorize("@notificationAccess.customer(#customerId)")
  @GetMapping("/customer/{customerId}") public PageResponse<NotificationResponse> getByCustomer(@PathVariable UUID customerId, @PageableDefault(size = 100, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) { return service.getByCustomer(customerId, pageable); }
  @org.springframework.security.access.prepost.PreAuthorize("@notificationAccess.customer(#customerId)")
  @PatchMapping("/customer/{customerId}/read") public java.util.Map<String,Integer> markAllVisibleRead(@PathVariable UUID customerId) { return java.util.Map.of("markedCount",service.markAllVisibleRead(customerId)); }
  @org.springframework.security.access.prepost.PreAuthorize("@notificationAccess.customer(#customerId)")
  @DeleteMapping("/customer/{customerId}/clear") public java.util.Map<String, Integer> clearByCustomer(@PathVariable UUID customerId) { return java.util.Map.of("clearedCount", service.clearByCustomer(customerId)); }
  @org.springframework.security.access.prepost.PreAuthorize("@notificationAccess.ownsNotification(#notificationId)")
  @PatchMapping("/{notificationId}/read") public NotificationResponse markRead(@PathVariable UUID notificationId, @org.springframework.security.core.annotation.AuthenticationPrincipal org.springframework.security.oauth2.jwt.Jwt token) { return service.markRead(UUID.fromString(token.getClaimAsString("customerId")), notificationId); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN','LOCATION_ADMIN','STORE_MANAGER','DELIVERY_PARTNER') or @notificationAccess.ownsOrder(#orderId)")
  @GetMapping("/order/{orderId}") public PageResponse<NotificationResponse> getByOrder(@PathVariable UUID orderId, @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) { return service.getByOrder(orderId, pageable); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN')")
  @GetMapping("/history") public PageResponse<NotificationResponse> history(@PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable, Authentication authentication) { requireAdministrator(authentication); return service.history(pageable); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN')")
  @PatchMapping("/{notificationId}/status") public NotificationResponse updateStatus(@PathVariable UUID notificationId, @Valid @RequestBody UpdateNotificationStatusRequest request) { return service.updateStatus(notificationId, request); }
  @org.springframework.security.access.prepost.PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN','GLOBAL_ADMIN','LOCATION_ADMIN','STORE_MANAGER','DELIVERY_PARTNER')")
  @PostMapping("/{notificationId}/send") public NotificationResponse send(@PathVariable UUID notificationId, @Valid @RequestBody(required = false) SendNotificationRequest request) { return service.send(notificationId, request); }

  private void requireAdministrator(Authentication authentication) {
    if (!com.metaarch.sync.PublicApiSecurity.administrator()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Administrator access is required.");
    }
  }
}
