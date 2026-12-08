package com.axity.testevidence.api.v1;

import com.axity.testevidence.service.evidence.EvidenceStorage;
import com.axity.testevidence.service.evidence.PngValidator;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Approved synthetic greeting capture produced by REQ001; no runtime MCP dependency. */
class Req001PngCompatibilityTest {
  static final String SHA256="9717525672d1ea31dd170427f7c455f877f90f0cc4c45393b8cccfddbf708e5f";
  static byte[] capture() throws IOException {
    try(var input=Req001PngCompatibilityTest.class.getResourceAsStream("/evidence/req001-greeting.png")) {
      assertNotNull(input,"Approved synthetic capture must be packaged with tests");
      return input.readAllBytes();
    }
  }
  @Test void acceptsUnmodifiedMcpSyntheticCapture() throws Exception {
    byte[] bytes=capture();
    assertEquals(9848,bytes.length);
    assertEquals(SHA256,EvidenceStorage.hash(bytes));
    assertDoesNotThrow(() -> PngValidator.validate(bytes));
  }
}
