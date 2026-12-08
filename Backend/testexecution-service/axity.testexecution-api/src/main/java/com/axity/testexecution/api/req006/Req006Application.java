package com.axity.testexecution.api.req006;

import com.axity.testexecution.service.execution.ExecutionProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration @Profile("req006authenticated") @EnableAutoConfiguration @EnableScheduling
@ComponentScan(basePackages={"com.axity.testexecution.api.req006", "com.axity.testexecution.api.req005",
    "com.axity.testexecution.facade.execution", "com.axity.testexecution.service.execution"})
@EntityScan("com.axity.testexecution.model.execution")
@EnableJpaRepositories("com.axity.testexecution.persistence.execution")
@EnableConfigurationProperties(ExecutionProperties.class)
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
}
