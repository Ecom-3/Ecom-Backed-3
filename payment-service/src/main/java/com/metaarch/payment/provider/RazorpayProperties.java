package com.metaarch.payment.provider;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "razorpay")
public record RazorpayProperties(String keyId, String keySecret, String webhookSecret, String mode) {
  public RazorpayProperties {
    mode = mode == null || mode.isBlank() ? "test" : mode.trim().toLowerCase(java.util.Locale.ROOT);
    keyId = clean(keyId);
    keySecret = clean(keySecret);
    webhookSecret = clean(webhookSecret);
    if (!java.util.Set.of("test", "live").contains(mode)) throw new IllegalArgumentException("razorpay.mode must be test or live");
    if (keyId.isEmpty() != keySecret.isEmpty() || (!webhookSecret.isEmpty() && keyId.isEmpty()))
      throw new IllegalArgumentException("Set RAZORPAY_KEY_ID and RAZORPAY_KEY_SECRET together; a webhook secret is optional");
    if (!keyId.isEmpty() && ((mode.equals("test") && !keyId.startsWith("rzp_test_"))
        || (mode.equals("live") && !keyId.startsWith("rzp_live_"))))
      throw new IllegalArgumentException("Razorpay key ID does not match RAZORPAY_MODE");
  }
  public boolean configured() { return !keyId.isEmpty() && !keySecret.isEmpty(); }
  public boolean webhookConfigured() { return !webhookSecret.isEmpty(); }
  private static String clean(String value) { return value == null ? "" : value.trim(); }
}
