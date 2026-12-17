package com.metaarch.notification.recipient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class CustomerEmailClient {
  private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
  private final RestClient client;
  private final String sharedKey;
  public CustomerEmailClient(RestClient.Builder builder,
      @Value("${customer-profile.service.url:${CUSTOMER_PROFILE_SERVICE_URL:http://localhost:58088}}") String baseUrl,
      @Value("${customer-profile.service.key:${CUSTOMER_PROFILE_LOOKUP_KEY:${sync.keys.payment-service:}}}") String sharedKey) {
    this.client = builder.baseUrl(baseUrl.replaceAll("/+$", "")).build();
    this.sharedKey = sharedKey;
  }
  public String findEmail(UUID customerId) {
    if (customerId == null) return null;
    try {
      String source = "notification-service";
      String timestamp = Long.toString(Instant.now().getEpochSecond());
      String path = "/internal/customer-email/" + customerId;
      String signature = sign(timestamp, path);
      ProfileResponse profile = client.get().uri(path)
          .header("X-Sync-Source", source).header("X-Sync-Time", timestamp).header("X-Sync-Signature", signature)
          .retrieve().body(ProfileResponse.class);
      String email = profile == null ? null : profile.email();
      return email != null && EMAIL.matcher(email.trim()).matches() ? email.trim() : null;
    } catch (RuntimeException ignored) { return null; }
  }
  private String sign(String timestamp, String path) {
    try {
      if (sharedKey == null || sharedKey.length() < 32) throw new IllegalStateException("Internal profile key is not configured");
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(sharedKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      return java.util.HexFormat.of().formatHex(mac.doFinal(("GET\n" + path + "\nnotification-service\n" + timestamp + "\n").getBytes(StandardCharsets.UTF_8)));
    } catch (java.security.GeneralSecurityException ex) { throw new IllegalStateException(ex); }
  }
  public record ProfileResponse(String email) { }
}
