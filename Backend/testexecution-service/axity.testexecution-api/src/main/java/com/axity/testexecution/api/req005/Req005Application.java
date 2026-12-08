package com.axity.testexecution.api.req005;

import com.axity.testexecution.service.execution.ExecutionProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.annotation.*;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration @Profile("req005internal") @EnableAutoConfiguration(excludeName={"org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration", "org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration", "org.springframework.boot.security.oauth2.server.resource.autoconfigure.OAuth2ResourceServerAutoConfiguration"}) @EnableScheduling
@ComponentScan(basePackages={"com.axity.testexecution.api.req005","com.axity.testexecution.facade.execution","com.axity.testexecution.service.execution"})
@EntityScan("com.axity.testexecution.model.execution")
@EnableJpaRepositories("com.axity.testexecution.persistence.execution")
@EnableConfigurationProperties(ExecutionProperties.class)
public class Req005Application {
  public static void main(String[] args) {
    var app=new SpringApplication(Req005Application.class); app.setAdditionalProfiles("req005internal");
    app.addInitializers(context -> {
      var e=context.getEnvironment();
      if(!java.util.Set.of(e.getActiveProfiles()).equals(java.util.Set.of("req005internal"))
          || !e.getProperty("req005.integration-enabled",Boolean.class,false)
          || !"0.0.0.0".equals(e.getProperty("server.address"))
          || !e.getProperty("spring.datasource.url","").matches("jdbc:postgresql://postgres:5432/[a-zA-Z0-9_-]+"))
        throw new IllegalStateException("REQ005_INTERNAL_CONFIGURATION_REQUIRED");
    });
    app.run(args);
  }
}
