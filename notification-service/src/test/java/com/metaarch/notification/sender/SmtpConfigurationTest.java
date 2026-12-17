package com.metaarch.notification.sender;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.mail.MailProperties;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.PropertiesPropertySource;
import java.util.Properties;

class SmtpConfigurationTest {
  @Test
  void resolvesZeptoMailDefaultsAndEnvironmentOverrides() {
    var defaults = properties(new java.util.Properties(), true);
    assertThat(defaults.getHost()).isEqualTo("smtp.zeptomail.in");
    assertThat(defaults.getPort()).isEqualTo(587);
    assertThat(defaults.getUsername()).isEqualTo("emailapikey");
    assertThat(defaults.getPassword()).isEmpty();
    assertThat(defaults.getProperties()).containsEntry("from", "support@ahaara.co");
    assertThat(defaults.getProperties().get("mail.smtp.starttls.enable")).isEqualTo("true");

    var overrideProperties = new Properties();
    overrideProperties.putAll(java.util.Map.of(
        "SMTP_HOST", "mail.override.test", "SMTP_PORT", "2525", "SMTP_USERNAME", "smtp-user",
        "SMTP_PASSWORD", "smtp-pass", "SMTP_FROM", "sender@example.com", "SMTP_STARTTLS", "false"));
    var overrides = properties(overrideProperties, false);
    assertThat(overrides.getHost()).isEqualTo("mail.override.test");
    assertThat(overrides.getPort()).isEqualTo(2525);
    assertThat(overrides.getUsername()).isEqualTo("smtp-user");
    assertThat(overrides.getPassword()).isEqualTo("smtp-pass");
    assertThat(overrides.getProperties()).containsEntry("from", "sender@example.com");
    assertThat(overrides.getProperties().get("mail.smtp.starttls.enable")).isEqualTo("false");
  }

  private MailProperties properties(Properties properties, boolean useDefaults) {
    StandardEnvironment environment = new StandardEnvironment();
    environment.getPropertySources().addFirst(new PropertiesPropertySource("smtp-test", properties));
    if (useDefaults) {
      properties.putAll(java.util.Map.of(
          "spring.mail.host", "${SMTP_HOST:smtp.zeptomail.in}",
          "spring.mail.port", "${SMTP_PORT:587}",
          "spring.mail.username", "${SMTP_USERNAME:emailapikey}",
          "spring.mail.password", "${SMTP_PASSWORD:}",
          "spring.mail.properties.from", "${SMTP_FROM:support@ahaara.co}",
          "spring.mail.properties.mail.smtp.starttls.enable", "${SMTP_STARTTLS:true}"));
    } else {
      properties.putAll(java.util.Map.of(
          "spring.mail.host", "${SMTP_HOST:smtp.zeptomail.in}",
          "spring.mail.port", "${SMTP_PORT:587}",
          "spring.mail.username", "${SMTP_USERNAME:emailapikey}",
          "spring.mail.password", "${SMTP_PASSWORD:}",
          "spring.mail.properties.from", "${SMTP_FROM:support@ahaara.co}",
          "spring.mail.properties.mail.smtp.starttls.enable", "${SMTP_STARTTLS:true}"));
    }
    org.springframework.boot.context.properties.bind.Binder binder = org.springframework.boot.context.properties.bind.Binder.get(environment);
    return binder.bind("spring.mail", org.springframework.boot.context.properties.bind.Bindable.of(MailProperties.class))
        .orElseGet(MailProperties::new);
  }

}
