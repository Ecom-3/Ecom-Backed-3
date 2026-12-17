package com.metaarch.payment.provider;

import com.razorpay.RazorpayClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(RazorpayProperties.class)
public class RazorpayConfiguration {
  @Bean
  @org.springframework.boot.autoconfigure.condition.ConditionalOnExpression("'${razorpay.key-id:}'.length() > 0")
  RazorpayClient razorpayClient(RazorpayProperties properties) throws Exception {
    return new RazorpayClient(properties.keyId(), properties.keySecret());
  }
}
