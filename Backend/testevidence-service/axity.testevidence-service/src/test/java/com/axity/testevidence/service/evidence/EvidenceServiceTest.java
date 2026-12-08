package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.*;
import com.axity.testevidence.model.evidence.EvidenceEntity;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class EvidenceServiceTest {
  @TempDir Path root;
  EvidenceMetadata metadata;
  EvidenceStorage storage;
  EvidenceService service;
  final UUID project=UUID.randomUUID();
  @BeforeEach void setup() throws Exception {
    metadata=mock(EvidenceMetadata.class);
    storage=new EvidenceStorage(new EvidenceStorageProperties(root));
    service=new EvidenceService(metadata,storage);
    when(metadata.byKey(any(),anyString(),anyString())).thenReturn(Optional.empty());
    when(metadata.reserve(any())).thenAnswer(call -> call.getArgument(0));
  }
  @AfterEach void close() throws Exception { storage.close(); }
  EvidenceEntity entity(EvidenceStorage.Staged staged,String state) {
    var e=new EvidenceEntity(); e.setId(UUID.randomUUID()); e.setProjectId(project); e.setExecutionId("exec");
    e.setCaseId("case"); e.setIdempotencyKey("key"); e.setStorageKey(staged.key()); e.setSizeBytes(staged.size());
    e.setSha256(staged.sha256()); e.setMediaType("image/png"); e.setState(state); e.setCreatedAt(Instant.now());
    if(state.equals("AVAILABLE")) e.setAvailableAt(Instant.now()); return e;
  }
  EvidenceView.Receipt receive(String caseId) throws Exception {
    return service.receive(project,"exec",caseId,"key","image/png",new ByteArrayInputStream(PngFixture.png()));
  }
  EvidenceEntity existing(String state,boolean publish) throws Exception {
    var staged=storage.stage(new ByteArrayInputStream(PngFixture.png())); if(publish) storage.publish(staged);
    var e=entity(staged,state); when(metadata.byKey(project,"exec","key")).thenReturn(Optional.of(e));
    when(metadata.get(project,"exec",e.getId())).thenReturn(e);
    when(metadata.references(e.getStorageKey())).thenReturn(true); return e;
  }
  @Test void createsOnlyAfterFinalVerifiedAndAvailableCommit() throws Exception {
    when(metadata.references(anyString())).thenReturn(true);
    when(metadata.available(any())).thenAnswer(call -> {
      var captor=org.mockito.ArgumentCaptor.forClass(EvidenceEntity.class); verify(metadata).reserve(captor.capture());
      var e=captor.getValue(); assertArrayEquals(PngFixture.png(),storage.verified(EvidenceService.staged(e),false));
      e.setState("AVAILABLE"); e.setAvailableAt(Instant.now()); return e;
    });
    var receipt=receive("case"); assertTrue(receipt.created()); assertEquals("AVAILABLE",receipt.evidence().state());
  }
  @Test void identicalRetryVerifiesFileAndReturnsSameReference() throws Exception {
    var e=existing("AVAILABLE",true); var result=receive("case");
    assertFalse(result.created()); assertEquals(e.getId(),result.evidence().id()); verify(metadata,never()).reserve(any());
    assertEquals(0,Files.list(root.resolve("staging")).count());
  }
  @Test void corruptRetryMarksErrorInsteadOfFalseSuccess() throws Exception {
    var e=existing("AVAILABLE",true); Files.write(root.resolve("files").resolve(e.getStorageKey()),new byte[]{1});
    assertEquals(409,assertThrows(EvidenceFailure.class,() -> receive("case")).status());
    verify(metadata).error(e.getId(),"CONTENT_UNAVAILABLE");
  }
  @Test void missingRetryMarksError() throws Exception {
    var e=existing("AVAILABLE",false);
    assertThrows(EvidenceFailure.class,() -> receive("case")); verify(metadata).error(e.getId(),"CONTENT_UNAVAILABLE");
  }
  @Test void conflictingCaseDoesNotPublish() throws Exception {
    existing("AVAILABLE",true); assertEquals(409,assertThrows(EvidenceFailure.class,() -> receive("different")).status());
    verify(metadata,never()).reserve(any());
  }
  @Test void conflictingHashDoesNotPublish() throws Exception {
    var e=existing("AVAILABLE",true); e.setSha256("0".repeat(64));
    assertEquals(409,assertThrows(EvidenceFailure.class,() -> receive("case")).status());
  }
  @Test void pendingRetryConflicts() throws Exception {
    existing("PENDING",false); assertEquals(409,assertThrows(EvidenceFailure.class,() -> receive("case")).status());
  }
  @Test void errorRetryConflicts() throws Exception {
    existing("ERROR",false); assertEquals(409,assertThrows(EvidenceFailure.class,() -> receive("case")).status());
  }
  @Test void rejectsMimeBeforeStaging() {
    assertEquals(415,assertThrows(EvidenceFailure.class,() -> service.receive(project,"exec",null,"key","application/octet-stream",InputStream.nullInputStream())).status());
  }
  @Test void rejectsTraversalIdentifiers() {
    assertEquals(400,assertThrows(EvidenceFailure.class,() -> service.receive(project,"../exec",null,"key","image/png",InputStream.nullInputStream())).status());
  }
  @Test void ambiguousCommitAndDatabaseUnavailablePreserveStage() throws Exception {
    when(metadata.reserve(any())).thenThrow(new IllegalStateException("synthetic database outage"));
    when(metadata.references(anyString())).thenThrow(new IllegalStateException("synthetic database outage"));
    assertThrows(IllegalStateException.class,() -> receive("case")); assertEquals(1,storage.inventory(key -> false));
  }
  @Test void definitelyUncommittedRecordCleansOwnedStage() throws Exception {
    when(metadata.reserve(any())).thenThrow(new IllegalStateException("synthetic database outage"));
    assertThrows(IllegalStateException.class,() -> receive("case")); assertEquals(0,storage.inventory(key -> false));
  }
  @Test void finalCommitFailurePreservesRecoverablePublishedFile() throws Exception {
    when(metadata.references(anyString())).thenReturn(true);
    when(metadata.available(any())).thenThrow(new IllegalStateException("synthetic commit failure"));
    assertThrows(IllegalStateException.class,() -> receive("case"));
    try(var stream=Files.list(root.resolve("files"))) { assertEquals(1,stream.count()); }
  }
  @Test void uniqueReservationLoserCannotDeleteWinner() throws Exception {
    var winner=existing("AVAILABLE",true);
    when(metadata.byKey(project,"exec","key")).thenReturn(Optional.empty(),Optional.of(winner));
    when(metadata.reserve(any())).thenThrow(new DataIntegrityViolationException("synthetic unique violation"));
    var receipt=receive("case"); assertFalse(receipt.created());
    assertArrayEquals(PngFixture.png(),storage.verified(EvidenceService.staged(winner),false));
  }
  @Test void parallelIdenticalRetriesUseDifferentStagingFilesAndKeepWinner() throws Exception {
    var winner=existing("AVAILABLE",true);
    ExecutorService pool=Executors.newFixedThreadPool(4);
    try {
      var tasks=new ArrayList<Callable<EvidenceView.Receipt>>(); for(int i=0;i<8;i++) tasks.add(() -> receive("case"));
      for(var result:pool.invokeAll(tasks)) assertEquals(winner.getId(),result.get().evidence().id());
      assertArrayEquals(PngFixture.png(),storage.verified(EvidenceService.staged(winner),false));
    } finally { pool.shutdownNow(); }
  }
  @Test void unavailableDownloadConflicts() throws Exception {
    var e=existing("PENDING",false); assertEquals(409,assertThrows(EvidenceFailure.class,() -> service.download(project,"exec",e.getId())).status());
  }
  @Test void downloadReturnsOriginalBytes() throws Exception {
    var e=existing("AVAILABLE",true); assertArrayEquals(PngFixture.png(),service.download(project,"exec",e.getId()).bytes());
  }
  @Test void permissionFailureIsInfrastructureNotCorruptState() throws Exception {
    var e=existing("AVAILABLE",true);
    var failed=mock(EvidenceStorage.class);
    when(failed.verified(any(),eq(false))).thenThrow(new AccessDeniedException("synthetic"));
    var isolated=new EvidenceService(metadata,failed);
    assertThrows(AccessDeniedException.class,() -> isolated.download(project,"exec",e.getId()));
    verify(metadata,never()).error(any(),any());
  }
  @Test void unsupportedAtomicMoveFailsStartupWithoutMarkingContentCorrupt() throws Exception {
    var e=existing("PENDING",false); when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    var failed=mock(EvidenceStorage.class);
    when(failed.verified(any(),eq(true))).thenReturn(PngFixture.png());
    doThrow(new AtomicMoveNotSupportedException("synthetic","synthetic","synthetic")).when(failed).publish(any());
    assertThrows(AtomicMoveNotSupportedException.class,() -> new EvidenceService(metadata,failed).recover());
    verify(metadata,never()).error(any(),any());
  }
  @Test void listLimitsValidatedBeforeRepository() {
    assertThrows(EvidenceFailure.class,() -> service.list(project,"exec",null,-1,20));
    assertThrows(EvidenceFailure.class,() -> service.list(project,"exec",null,0,101));
    assertThrows(EvidenceFailure.class,() -> service.list(project,"exec","",0,20));
    verify(metadata,never()).list(any(),any(),any(),anyInt(),anyInt());
  }
  @Test void listPassesFilterAndReportsPage() {
    when(metadata.list(project,"exec","case",0,20)).thenReturn(Page.empty(PageRequest.of(0,20)));
    var result=service.list(project,"exec","case",0,20); assertEquals(0,result.totalElements()); assertEquals(20,result.size());
  }
  @Test void rejectsPaginationOffsetOverflowAs400BeforeRepository() {
    assertEquals(400,assertThrows(EvidenceFailure.class,() -> service.list(project,"exec",null,Integer.MAX_VALUE,100)).status());
    assertEquals(400,assertThrows(EvidenceFailure.class,() -> service.list(project,"exec",null,Integer.MAX_VALUE/20+1,20)).status());
    verify(metadata,never()).list(any(),any(),any(),anyInt(),anyInt());
  }
  @Test void recoveryPendingStagedPublishesAndConfirms() throws Exception {
    var e=existing("PENDING",false); when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    service.recover(); verify(metadata).available(e.getId());
    assertArrayEquals(PngFixture.png(),storage.verified(EvidenceService.staged(e),false));
  }
  @Test void recoveryPendingFinalConfirmsWithoutReplacement() throws Exception {
    var e=existing("PENDING",true); when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    service.recover(); verify(metadata).available(e.getId());
  }
  @Test void recoveryMissingAvailableMarksError() throws Exception {
    var e=existing("AVAILABLE",false); when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    service.recover(); verify(metadata).error(e.getId(),"CONTENT_UNAVAILABLE");
  }
  @Test void recoveryMissingPendingMarksError() throws Exception {
    var staged=new EvidenceStorage.Staged(UUID.randomUUID()+".png",10,"0".repeat(64)); var e=entity(staged,"PENDING");
    when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    service.recover(); verify(metadata).error(e.getId(),"CONTENT_UNAVAILABLE");
  }
  @Test void recoveryDatabaseFailureFailsStartupNotSuccess() {
    when(metadata.inventory(0)).thenThrow(new IllegalStateException("synthetic")); assertThrows(IllegalStateException.class,service::recover);
  }
  @Test void recoveryDoesNotReAdoptErrorOrOrphan() throws Exception {
    var e=existing("ERROR",false); when(metadata.inventory(0)).thenReturn(new PageImpl<>(List.of(e)));
    storage.stage(new ByteArrayInputStream(PngFixture.png())); service.recover();
    verify(metadata,never()).available(any()); assertEquals(2,storage.inventory(key -> false));
  }
}
