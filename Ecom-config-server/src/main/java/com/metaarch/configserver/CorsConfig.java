package com.metaarch.configserver;

import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {
  private final String[] allowedOrigins;

  public CorsConfig(@Value("${FRONTEND_ALLOWED_ORIGINS:http://91.90.82.210:55174,http://192.168.29.56:55173,http://localhost:55173,http://127.0.0.1:55173}") String origins) {
    this.allowedOrigins = java.util.Arrays.stream(origins.split(","))
        .map(String::trim).filter(origin -> !origin.isEmpty()).toArray(String[]::new);
  }

  @Override
  public void addCorsMappings(CorsRegistry registry) {
    registry
        .addMapping("/**")
        .allowedOrigins(allowedOrigins)
        .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
        .allowedHeaders("*")
        .exposedHeaders("Authorization", "Location", "Content-Disposition")
        .allowCredentials(true)
        .maxAge(3600);
  }
}
