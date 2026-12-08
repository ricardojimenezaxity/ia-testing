package com.axity.testmanagement.api.req005;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Entrada exclusiva de integración sintética; no modifica el guard loopback REQ003. */
@Configuration @Profile("req005integration") @EnableAutoConfiguration(excludeName={"org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration", "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration"})
@ComponentScan(basePackages={"com.axity.testmanagement.api.v1","com.axity.testmanagement.facade.management","com.axity.testmanagement.service.management"})
@EntityScan("com.axity.testmanagement.model.management")
@EnableJpaRepositories("com.axity.testmanagement.persistence.management")
public class Req005ManagementApplication {
  public static void main(String[] args) {
    var app=new SpringApplication(Req005ManagementApplication.class);
    app.setAdditionalProfiles("req005integration");
    app.addInitializers(context -> {
      var e=context.getEnvironment();
      if (!java.util.Set.of(e.getActiveProfiles()).equals(java.util.Set.of("req005integration"))
          || !e.getProperty("req005.integration-enabled",Boolean.class,false)
          || !"0.0.0.0".equals(e.getProperty("server.address"))
          || !e.getProperty("spring.datasource.url","").matches("jdbc:postgresql://postgres:5432/[a-zA-Z0-9_-]+"))
        throw new IllegalStateException("REQ005_INTEGRATION_CONFIGURATION_REQUIRED");
    });
    app.run(args);
  }
}
