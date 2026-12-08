package com.axity.testevidence.api.v1;

import com.axity.testevidence.model.evidence.EvidenceEntity;
import com.axity.testevidence.persistence.evidence.EvidenceRepository;
import com.axity.testevidence.service.evidence.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Profile;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Separate entry point: never loads legacy controllers, SQL initialization or logging aspects. */
@Profile("req004")
@Configuration
@EnableAutoConfiguration(excludeName={"org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration", "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration"})
@ComponentScan(basePackages={"com.axity.testevidence.api.v1","com.axity.testevidence.facade.evidence",
    "com.axity.testevidence.service.evidence"})
@EntityScan(basePackageClasses=EvidenceEntity.class)
@EnableJpaRepositories(basePackageClasses=EvidenceRepository.class)
@EnableConfigurationProperties(EvidenceStorageProperties.class)
public class Req004Application {
  public static void main(String[] args) {
    SpringApplication application=new SpringApplication(Req004Application.class);
    application.setAdditionalProfiles("req004");
    application.addInitializers(context -> {
      var environment=context.getEnvironment();
      if(!java.util.Set.of(environment.getActiveProfiles()).equals(java.util.Set.of("req004"))
          || !"127.0.0.1".equals(environment.getProperty("server.address"))
          || !environment.getProperty("spring.datasource.url","").matches("jdbc:postgresql://(127\\.0\\.0\\.1|localhost):[0-9]+/[a-zA-Z0-9_-]+"))
        throw new IllegalStateException("REQ004_REQUIRES_EXCLUSIVE_LOCAL_CONFIGURATION");
    });
    try { application.run(args); }
    catch(Exception ex) {
      // Startup diagnostics are safe even if configuration validation occurs before logging setup.
      System.err.println("event=REQ004_STARTUP_FAILED correlation="+java.util.UUID.randomUUID()+" type="+ex.getClass().getSimpleName());
      System.exit(1);
    }
  }
  @Bean SmartInitializingSingleton recovery(EvidenceService service) {
    return () -> {
      try { service.recover(); }
      catch(Exception ex) { throw new IllegalStateException("REQ004_RECOVERY_FAILED"); }
    };
  }
}
