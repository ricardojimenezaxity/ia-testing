package com.axity.testmanagement.api.v1;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(OutputCaptureExtension.class)
class ManagementProblemHandlerTest {
  @Test void internalFailureLogsOnlyTypeAndServerCorrelation(CapturedOutput output) {
    var request = new MockHttpServletRequest("GET", "/api/v1/projects");
    request.addHeader("X-Correlation-ID", "untrusted-client-marker");
    var failure = new IllegalStateException("private-sql-payload-marker", new RuntimeException("private-cause-marker"));
    var response = new ManagementProblemHandler().handle(failure, request);
    assertEquals(500, response.getStatusCode().value());
    String correlation = response.getHeaders().getFirst("X-Correlation-ID");
    assertNotNull(correlation);
    assertDoesNotThrow(() -> UUID.fromString(correlation));
    assertTrue(output.getAll().contains(correlation));
    assertTrue(output.getAll().contains(IllegalStateException.class.getName()));
    assertFalse(output.getAll().contains("private-sql-payload-marker"));
    assertFalse(output.getAll().contains("private-cause-marker"));
    assertFalse(output.getAll().contains("untrusted-client-marker"));
    assertFalse(response.getBody().getDetail().contains("private-"));
  }
}
