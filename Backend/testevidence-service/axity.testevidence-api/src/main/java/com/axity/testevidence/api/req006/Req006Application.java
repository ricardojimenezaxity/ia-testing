package com.axity.testevidence.api.req006;

import com.axity.testevidence.service.evidence.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

@Configuration @Profile("req006authenticated") @EnableAutoConfiguration
@ComponentScan(basePackages={"com.axity.testevidence.api.req006", "com.axity.testevidence.api.v1",
    "com.axity.testevidence.facade.evidence", "com.axity.testevidence.service.evidence"})
@EntityScan("com.axity.testevidence.model.evidence")
@EnableJpaRepositories("com.axity.testevidence.persistence.evidence")
@EnableConfigurationProperties(EvidenceStorageProperties.class)
public class Req006Application {
  public static void main(String[] args) {
    var app = new SpringApplication(Req006Application.class); app.setAdditionalProfiles("req006authenticated"); app.run(args);
  }
  @Bean static org.springframework.beans.factory.config.BeanFactoryPostProcessor exclusiveProfile(org.springframework.core.env.Environment e) {
    var profiles = java.util.Set.of(e.getActiveProfiles());
    if (!(profiles.equals(java.util.Set.of("req006authenticated"))
        || profiles.equals(java.util.Set.of("req006authenticated", "req007integration")))
        || !e.getProperty("req006.enabled", Boolean.class, false) || e.getProperty("server.address", "").isBlank()
        || !e.getProperty("spring.datasource.url", "").matches("jdbc:postgresql://[^/?]+/[a-zA-Z0-9_-]+"))
      throw new IllegalStateException("REQ006_EXCLUSIVE_CONFIGURATION_REQUIRED");
    return factory -> { };
  }
  @Bean org.springframework.beans.factory.SmartInitializingSingleton recovery(EvidenceService service) {
    return () -> { try { service.recover(); } catch (java.io.IOException ex) { throw new IllegalStateException("REQ006_RECOVERY_FAILED"); } };
  }
}
