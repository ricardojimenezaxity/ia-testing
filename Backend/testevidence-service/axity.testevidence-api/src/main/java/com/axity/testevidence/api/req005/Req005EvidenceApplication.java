package com.axity.testevidence.api.req005;

import com.axity.testevidence.service.evidence.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.beans.factory.SmartInitializingSingleton;

/** Entrada exclusiva Docker local; conserva sin cambios el guard REQ004. */
@Configuration @Profile("req005integration") @EnableAutoConfiguration(excludeName={"org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration", "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration"})
@ComponentScan(basePackages={"com.axity.testevidence.api.v1","com.axity.testevidence.facade.evidence","com.axity.testevidence.service.evidence"})
@EntityScan("com.axity.testevidence.model.evidence")
@EnableJpaRepositories("com.axity.testevidence.persistence.evidence")
@EnableConfigurationProperties(EvidenceStorageProperties.class)
public class Req005EvidenceApplication {
  public static void main(String[] args) {
    var app=new SpringApplication(Req005EvidenceApplication.class);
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
  @Bean SmartInitializingSingleton recovery(EvidenceService service) {
    return () -> { try { service.recover(); } catch(java.io.IOException ex) { throw new IllegalStateException("REQ005_RECOVERY_FAILED"); } };
  }
}
