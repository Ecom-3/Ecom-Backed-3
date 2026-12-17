package com.metaarch.order.order;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.client.RestClient;
import org.springframework.beans.factory.annotation.Value;

/** Signed internal read used to add trusted order details to customer payment emails. */
@RestController
public class InternalOrderEmailSummaryController {
  private final OrderService orders;
  private final String sharedKey;
  private final RestClient catalog;

  public InternalOrderEmailSummaryController(OrderService orders,
      @Value("${order-email-summary.key:${ORDER_EMAIL_LOOKUP_KEY:${ORDER_SYNC_KEY:}}}") String sharedKey,
      @Value("${catalog.service.url:${CATALOG_SERVICE_URL:http://localhost:58089}}") String catalogUrl) {
    this.orders = orders;
    this.sharedKey = sharedKey == null ? "" : sharedKey;
    this.catalog = RestClient.builder().baseUrl(catalogUrl).build();
  }

  @GetMapping("/internal/order-email-summary/{orderId}")
  public EmailSummary get(@PathVariable UUID orderId,
      @RequestHeader(value = "X-Sync-Source", defaultValue = "") String source,
      @RequestHeader(value = "X-Sync-Time", defaultValue = "") String timestamp,
      @RequestHeader(value = "X-Sync-Signature", defaultValue = "") String signature) {
    String path = "/internal/order-email-summary/" + orderId;
    if (!"notification-service".equals(source) || !validSignature(path, timestamp, signature)) {
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }
    OrderResponse order = orders.get(orderId);
    List<EmailItem> items = order.items() == null ? List.of() : order.items().stream()
        .map(item -> new EmailItem(item.productName(), item.quantity(), item.unitPrice(), item.totalPrice(), productImage(item.productId())))
        .toList();
    return new EmailSummary(order.id(), order.orderNumber(), order.storeId(), order.totalAmount(),
        order.deliveryCharge(), order.handlingFee(), order.discountAmount(), items);
  }

  private String productImage(UUID productId) {
    if (productId == null) return "";
    try {
      ProductImages response = catalog.get().uri("/api/v1/products/{id}", productId).retrieve().body(ProductImages.class);
      if (response == null || response.images() == null || response.images().isEmpty()) return "";
      return response.images().stream().sorted(java.util.Comparator.comparing(ProductImage::primaryImage).reversed()
          .thenComparingInt(ProductImage::displayOrder)).map(ProductImage::url).filter(url -> url != null && !url.isBlank())
          .findFirst().orElse("");
    } catch (RuntimeException ignored) {
      return "";
    }
  }

  private boolean validSignature(String path, String timestamp, String signature) {
    try {
      long seconds = Long.parseLong(timestamp);
      long now = Instant.now().getEpochSecond();
      if (sharedKey.length() < 32 || seconds < now - 300 || seconds > now + 300) return false;
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(sharedKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] expected = mac.doFinal(("GET\n" + path + "\nnotification-service\n" + timestamp + "\n")
          .getBytes(StandardCharsets.UTF_8));
      return MessageDigest.isEqual(expected, HexFormat.of().parseHex(signature));
    } catch (RuntimeException | java.security.GeneralSecurityException ex) {
      return false;
    }
  }

  public record EmailSummary(UUID orderId, String orderNumber, String storeId, BigDecimal totalAmount,
      BigDecimal deliveryCharge, BigDecimal handlingFee, BigDecimal discountAmount, List<EmailItem> items) { }
  public record EmailItem(String productName, int quantity, BigDecimal unitPrice, BigDecimal totalPrice, String imageUrl) { }
  private record ProductImages(List<ProductImage> images) { }
  private record ProductImage(String url, int displayOrder, boolean primaryImage) { }
}
