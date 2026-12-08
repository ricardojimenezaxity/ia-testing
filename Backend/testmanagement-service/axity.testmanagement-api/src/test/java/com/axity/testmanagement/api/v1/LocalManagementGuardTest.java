package com.axity.testmanagement.api.v1;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;

class LocalManagementGuardTest {
  @Test void acceptsOnlyLoopbackAndExclusiveLocalProfile() {
    var environment = new MockEnvironment().withProperty("server.address", "127.0.0.1");
    environment.setActiveProfiles("req003");
    assertDoesNotThrow(() -> new LocalManagementGuard(environment));
    environment.setProperty("server.address", "0.0.0.0");
    assertThrows(IllegalStateException.class, () -> new LocalManagementGuard(environment));
    environment.setProperty("server.address", "127.0.0.1");
    environment.setActiveProfiles("req003", "production");
    assertThrows(IllegalStateException.class, () -> new LocalManagementGuard(environment));
  }
}
