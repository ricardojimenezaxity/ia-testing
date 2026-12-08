package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.model.execution.ExecutionEntity;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExecutionServiceTest {
  final ExecutionTransactions tx=mock(ExecutionTransactions.class);
  final RemoteClients remote=mock(RemoteClients.class);
  final ExecutionService service=new ExecutionService(tx,remote);
  final UUID project=UUID.randomUUID();
  final Request request=new Request(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),1);
  @Test void canonicalHashUsesNormalizedIdsAndPreconditionOnly() {
    var r=new Request(UUID.fromString(request.applicationId().toString().toUpperCase()),request.caseId(),request.environmentId(),1);
    assertEquals(ExecutionService.hash(request),ExecutionService.hash(r));
    assertNotEquals(ExecutionService.hash(request),ExecutionService.hash(new Request(r.applicationId(),r.caseId(),r.environmentId(),null)));
    assertTrue(ExecutionService.hash(request).matches("[0-9a-f]{64}"));
  }
  @Test void repeatDoesNotReadManagementEvenIfDefinitionChangedOrUnavailable() {
    var e=new ExecutionEntity(); var accepted=new Accepted(null,false);
    when(tx.existing(project,"key")).thenReturn(Optional.of(e)); when(tx.repeated(e,ExecutionService.hash(request))).thenReturn(accepted);
    assertSame(accepted,service.accept(project,"key",request)); verifyNoInteractions(remote);
  }
  @Test void firstRequestReadsSnapshotThenCommits() {
    when(tx.existing(project,"key")).thenReturn(Optional.empty()); var snapshot=Map.<String,Object>of("caseRevision",1);
    when(remote.snapshot(project,request)).thenReturn(snapshot); var accepted=new Accepted(null,true);
    when(tx.create(project,"key",ExecutionService.hash(request),request,snapshot)).thenReturn(accepted);
    assertSame(accepted,service.accept(project,"key",request));
  }
  @Test void uniquenessRaceReadsWinnerInFreshTransaction() {
    var e=new ExecutionEntity(); var accepted=new Accepted(null,false); var snapshot=Map.<String,Object>of();
    when(tx.existing(project,"key")).thenReturn(Optional.empty(),Optional.of(e)); when(remote.snapshot(project,request)).thenReturn(snapshot);
    when(tx.create(project,"key",ExecutionService.hash(request),request,snapshot)).thenThrow(new org.springframework.dao.DataIntegrityViolationException("synthetic"));
    when(tx.repeated(e,ExecutionService.hash(request))).thenReturn(accepted);
    assertSame(accepted,service.accept(project,"key",request));
  }
  @Test void inputAndPaginationFailBeforeDependencies() {
    for(String key:List.of("","bad key","x".repeat(81))) assertEquals(400,assertThrows(Failure.class,()->service.accept(project,key,request)).status());
    assertThrows(Failure.class,()->service.accept(project,"ok",new Request(null,request.caseId(),request.environmentId(),1)));
    assertThrows(Failure.class,()->service.list(project,null,Integer.MAX_VALUE,100)); verifyNoInteractions(tx,remote);
  }
  @Test void trustedConfigurationRequiresExactInternalServicesAndMockFixture() {
    assertTrue(new ExecutionProperties(true,"http://management:9090","http://evidence:9091","http://aiagent:3000","http://test-fixture:8080","semanticTextEquals").isTrusted());
    assertFalse(new ExecutionProperties(false,"http://management:9090","http://evidence:9091","http://aiagent:3000","http://test-fixture:8080","semanticTextEquals").isTrusted());
    assertFalse(new ExecutionProperties(true,"http://evil:9090","http://evidence:9091","http://aiagent:3000","http://test-fixture:8080","semanticTextEquals").isTrusted());
    assertFalse(new ExecutionProperties(true,"http://management:9090","http://evidence:9091","http://aiagent:3000","http://test-fixture@evil:8080","semanticTextEquals").isTrusted());
  }
}
