package com.metaarch.payment.provider;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class RazorpayPropertiesTest {
  @Test void emptyCredentialsLeaveProviderSafelyDisabled() {
    var properties = new RazorpayProperties("", "", "", null);
    assertThat(properties.configured()).isFalse();
    assertThat(properties.mode()).isEqualTo("test");
  }
  @Test void rejectsPartialOrWrongModeCredentials() {
    assertThatThrownBy(() -> new RazorpayProperties("rzp_test_abc", "", "", "test"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RazorpayProperties("", "", "webhook", "test"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new RazorpayProperties("rzp_test_abc", "secret", "webhook", "live"))
        .isInstanceOf(IllegalArgumentException.class);
  }
  @Test void apiCredentialsCanEnableCheckoutBeforeWebhookIsConfigured() {
    var properties = new RazorpayProperties("rzp_test_abc", "secret", "", "test");
    assertThat(properties.configured()).isTrue();
    assertThat(properties.webhookConfigured()).isFalse();
  }
}
