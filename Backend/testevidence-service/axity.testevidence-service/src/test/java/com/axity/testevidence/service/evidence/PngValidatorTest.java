package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import org.junit.jupiter.api.Test;
import java.nio.ByteBuffer;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

class PngValidatorTest {
  @Test void acceptsRealPng() throws Exception { assertDoesNotThrow(() -> PngValidator.validate(PngFixture.png())); }
  @Test void rejectsInvalidSignature() throws Exception { var b=PngFixture.png(); b[0]=0; invalid(b); }
  @Test void rejectsCrc() throws Exception { var b=PngFixture.png(); b[29]^=1; invalid(b); }
  @Test void rejectsTruncation() throws Exception { var b=PngFixture.png(); invalid(Arrays.copyOf(b,b.length-1)); }
  @Test void rejectsTrailingBytes() throws Exception { var b=PngFixture.png(); invalid(Arrays.copyOf(b,b.length+1)); }
  @Test void rejectsOversize() {
    var ex=assertThrows(EvidenceFailure.class,() -> PngValidator.validate(new byte[PngValidator.MAX_BYTES+1]));
    assertEquals(413,ex.status());
  }
  @Test void rejectsGiantDimensionsBeforeDecode() throws Exception {
    var b=PngFixture.png(); ByteBuffer.wrap(b,16,4).putInt(8193); PngFixture.crc(b,8); invalid(b);
  }
  @Test void rejectsPixelLimit() throws Exception {
    var b=PngFixture.png(); ByteBuffer.wrap(b,16,8).putInt(8192).putInt(8192); PngFixture.crc(b,8); invalid(b);
  }
  @Test void rejectsInvalidColorDepth() throws Exception {
    var b=PngFixture.png(); b[24]=1; PngFixture.crc(b,8); invalid(b);
  }
  @Test void rejectsChunkLengthOverflow() throws Exception {
    var b=PngFixture.png(); ByteBuffer.wrap(b,8,4).putInt(Integer.MAX_VALUE); invalid(b);
  }
  @Test void rejectsCompressedDataCorruptionEvenWithCorrectCrc() throws Exception {
    var b=PngFixture.png(); int pos=33;
    while(!new String(b,pos+4,4,java.nio.charset.StandardCharsets.US_ASCII).equals("IDAT")) pos+=ByteBuffer.wrap(b,pos,4).getInt()+12;
    b[pos+8]=0; PngFixture.crc(b,pos); invalid(b);
  }
  private static void invalid(byte[] b) { assertEquals(422,assertThrows(EvidenceFailure.class,() -> PngValidator.validate(b)).status()); }
}
