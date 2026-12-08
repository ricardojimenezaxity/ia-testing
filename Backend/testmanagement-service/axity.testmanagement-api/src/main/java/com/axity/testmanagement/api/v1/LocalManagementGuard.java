package com.axity.testmanagement.api.v1;

import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** Fail closed if unauthenticated local mode is accidentally configured for a network. */
@Component
@Profile("req003")
public class LocalManagementGuard {
  public LocalManagementGuard(Environment environment) {
    if (!"127.0.0.1".equals(environment.getProperty("server.address"))) {
      throw new IllegalStateException("req003 requires server.address=127.0.0.1");
    }
    for (String profile : environment.getActiveProfiles()) {
      if (!"req003".equals(profile)) throw new IllegalStateException("req003 must be the only active profile");
    }
  }
}
