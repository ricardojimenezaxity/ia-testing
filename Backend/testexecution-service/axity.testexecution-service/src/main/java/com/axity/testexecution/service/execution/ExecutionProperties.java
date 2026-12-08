package com.axity.testexecution.service.execution;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.AssertTrue;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import java.net.URI;

@ConfigurationProperties("req005") @Validated
public record ExecutionProperties(boolean integrationEnabled, @NotBlank String managementUrl,
    @NotBlank String evidenceUrl, @NotBlank String nodeUrl, @NotBlank String fixtureUrl,
    @NotBlank String assertionMode) {
  @AssertTrue(message="REQ005_TRUSTED_CONFIGURATION_REQUIRED")
  public boolean isTrusted() {
    return integrationEnabled && endpoint(managementUrl,"management",9090)
        && endpoint(evidenceUrl,"evidence",9091) && endpoint(nodeUrl,"aiagent",3000)
        && fixture(fixtureUrl) && "semanticTextEquals".equals(assertionMode);
  }
  private static boolean endpoint(String value,String host,int port) {
    return ("http://"+host+":"+port).equals(value);
  }
  private static boolean fixture(String value) {
    try {
      var u=URI.create(value);
      return "http".equals(u.getScheme()) && "test-fixture".equals(u.getHost())
          && u.getUserInfo()==null && u.getFragment()==null && u.getQuery()==null;
    } catch (RuntimeException ex) { return false; }
  }
}
