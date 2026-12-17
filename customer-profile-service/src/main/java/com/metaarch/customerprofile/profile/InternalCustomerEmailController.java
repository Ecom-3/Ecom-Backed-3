package com.metaarch.customerprofile.profile;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class InternalCustomerEmailController {
  private final CustomerProfileRepository profiles;
  private final String sharedKey;
  public InternalCustomerEmailController(CustomerProfileRepository profiles,
      @Value("${CUSTOMER_PROFILE_LOOKUP_KEY:${PAYMENT_SYNC_KEY:}}") String sharedKey) {
    this.profiles = profiles; this.sharedKey = sharedKey;
  }
  @GetMapping("/internal/customer-email/{customerId}")
  ProfileEmail email(@PathVariable UUID customerId, HttpServletRequest request) {
    String source = request.getHeader("X-Sync-Source");
    String timestamp = request.getHeader("X-Sync-Time");
    String signature = request.getHeader("X-Sync-Signature");
    String path = "/internal/customer-email/" + customerId;
    if (!"notification-service".equals(source) || !verify(timestamp, signature, path))
      throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    var profile = profiles.findById(customerId).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    return new ProfileEmail(profile.getEmail());
  }
  private boolean verify(String timestamp, String signature, String path) {
    try {
      if (sharedKey.length() < 32) return false;
      long seconds = Long.parseLong(timestamp);
      long now = Instant.now().getEpochSecond();
      if (seconds < now - 300 || seconds > now + 300) return false;
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(sharedKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
      byte[] expected = mac.doFinal(("GET\n" + path + "\nnotification-service\n" + timestamp + "\n").getBytes(StandardCharsets.UTF_8));
      return MessageDigest.isEqual(expected, java.util.HexFormat.of().parseHex(signature));
    } catch (RuntimeException | java.security.GeneralSecurityException ex) { return false; }
  }
  record ProfileEmail(String email) { }
}
