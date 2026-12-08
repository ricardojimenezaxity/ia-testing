package com.axity.testevidence.service.evidence;

import java.io.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.axity.testevidence.commons.evidence.EvidenceFailure;
import static org.junit.jupiter.api.Assertions.*;

class EvidenceStorageTest {
  @TempDir Path root;
  private EvidenceStorage open() throws IOException { return new EvidenceStorage(new EvidenceStorageProperties(root)); }
  @Test void stagesPublishesAndVerifiesExactBytes() throws Exception {
    try(var storage=open()) {
      var bytes=PngFixture.png(); var staged=storage.stage(new ByteArrayInputStream(bytes));
      assertEquals(bytes.length,staged.size()); assertEquals(64,staged.sha256().length());
      assertArrayEquals(bytes,storage.verified(staged,true)); storage.publish(staged);
      assertArrayEquals(bytes,storage.verified(staged,false)); assertFalse(storage.exists(staged.key(),true));
    }
  }
  @Test void refusesSecondWriterAndReleasesOnClose() throws Exception {
    try(var first=open()) { assertThrows(IOException.class,this::open); }
    try(var second=open()) { assertNotNull(second); }
  }
  @Test void neverReplacesExistingFinal() throws Exception {
    try(var storage=open()) {
      var staged=storage.stage(new ByteArrayInputStream(PngFixture.png()));
      var finalPath=root.resolve("files").resolve(staged.key()); Files.write(finalPath,new byte[]{42});
      assertThrows(FileAlreadyExistsException.class,() -> storage.publish(staged));
      assertArrayEquals(new byte[]{42},Files.readAllBytes(finalPath)); assertTrue(storage.exists(staged.key(),true));
    }
  }
  @Test void refusesTraversalFromMetadata() throws Exception {
    try(var storage=open()) { assertThrows(IOException.class,() -> storage.exists("../other.png",false)); }
  }
  @Test void corruptFinalNeverDownloads() throws Exception {
    try(var storage=open()) {
      var staged=storage.stage(new ByteArrayInputStream(PngFixture.png())); storage.publish(staged);
      Files.write(root.resolve("files").resolve(staged.key()),new byte[]{1,2});
      assertThrows(IOException.class,() -> storage.verified(staged,false));
    }
  }
  @Test void preservesOrphansAndCountsBothDirectories() throws Exception {
    try(var storage=open()) {
      var staged=storage.stage(new ByteArrayInputStream(PngFixture.png()));
      assertEquals(1,storage.inventory(key -> false)); assertTrue(storage.exists(staged.key(),true));
      assertEquals(0,storage.inventory(key -> true));
    }
  }
  @Test void cleansOnlyUnreservedInvalidUpload() throws Exception {
    try(var storage=open()) {
      assertThrows(EvidenceFailure.class,() -> storage.stage(new ByteArrayInputStream(new byte[]{1})));
      assertEquals(0,storage.inventory(key -> false));
    }
  }
  @Test void boundsStreamingAndCleansUnreservedFile() throws Exception {
    try(var storage=open()) {
      var input=new ByteArrayInputStream(new byte[PngValidator.MAX_BYTES+1]);
      assertEquals(413,assertThrows(EvidenceFailure.class,() -> storage.stage(input)).status());
      assertEquals(0,storage.inventory(key -> false));
    }
  }
  @Test void writeFailureDoesNotBecomeSuccess() throws Exception {
    try(var storage=open()) {
      var input=new InputStream() { public int read() throws IOException { throw new IOException("synthetic"); } };
      assertThrows(IOException.class,() -> storage.stage(input));
      assertEquals(0,storage.inventory(key -> false));
    }
  }
  @Test void rejectsMissingRootInsteadOfCreatingIt() {
    assertThrows(IOException.class,() -> new EvidenceStorage(new EvidenceStorageProperties(root.resolve("missing"))));
  }
  @Test void rejectsDirectoryInsteadOfLockFile() throws Exception {
    Files.createDirectory(root.resolve(".req004.lock")); assertThrows(IOException.class,this::open);
  }
  @Test void rejectsSymlinkOrReparseWhenPlatformAllowsCreation() throws Exception {
    Path target=Files.createDirectory(root.resolve("target")); Path link=root.resolve("staging");
    try { Files.createSymbolicLink(link,target); }
    catch(IOException | UnsupportedOperationException | SecurityException unsupported) {
      org.junit.jupiter.api.Assumptions.abort("Platform does not permit symbolic link creation");
    }
    assertThrows(IOException.class,this::open);
  }
}
