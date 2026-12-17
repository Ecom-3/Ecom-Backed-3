package com.metaarch.notification.recipient;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/** Loads trusted order details over the signed internal service route. */
@Component
public class OrderEmailSummaryClient {
  private final RestClient client;
  private final String sharedKey;

  public OrderEmailSummaryClient(RestClient.Builder builder,
      @Value("${order-service.url:${ORDER_SERVICE_URL:http://localhost:53311}}") String baseUrl,
      @Value("${order-email-summary.key:${ORDER_EMAIL_LOOKUP_KEY:${ORDER_SYNC_KEY:}}}") String sharedKey) {
    this.client = builder.baseUrl(baseUrl.replaceAll("/+$", "")).build();
    this.sharedKey = sharedKey == null ? "" : sharedKey;
  }

  public OrderSummary findSummary(UUID orderId) {
    if (orderId == null || sharedKey.length() < 32) return null;
    try {
      String source = "notification-service";
      String timestamp = Long.toString(Instant.now().getEpochSecond());
      String path = "/internal/order-email-summary/" + orderId;
      String signature = sign(timestamp, path);
      return client.get().uri(path)
          .header("X-Sync-Source", source)
          .header("X-Sync-Time", timestamp)
          .header("X-Sync-Signature", signature)
          .retrieve().body(OrderSummary.class);
    } catch (RuntimeException ignored) {
      return null;
    }
  }

  private String sign(String timestamp, String path) {
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(sharedKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return HexFormat.of().formatHex(mac.doFinal(("GET\n" + path + "\nnotification-service\n" + timestamp + "\n")
          .getBytes(StandardCharsets.UTF_8)));
    } catch (java.security.GeneralSecurityException ex) {
      throw new IllegalStateException("Could not sign internal order lookup", ex);
    }
  }

  public record OrderSummary(UUID orderId, String orderNumber, String storeId, java.math.BigDecimal totalAmount,
      java.math.BigDecimal deliveryCharge, java.math.BigDecimal handlingFee, java.math.BigDecimal discountAmount,
      java.util.List<OrderItem> items) { }
  public record OrderItem(String productName, int quantity, java.math.BigDecimal unitPrice,
      java.math.BigDecimal totalPrice, String imageUrl) { }
}
