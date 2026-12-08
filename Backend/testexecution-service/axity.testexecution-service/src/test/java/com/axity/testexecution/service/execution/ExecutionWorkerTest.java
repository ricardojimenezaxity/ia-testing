package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.model.execution.ExecutionEntity;
import org.junit.jupiter.api.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ExecutionWorkerTest {
  final ExecutionTransactions tx=mock(ExecutionTransactions.class);
  final RemoteClients remote=mock(RemoteClients.class);
  final ExecutionWorker worker=new ExecutionWorker(tx,remote);
  final ExecutionEntity e=new ExecutionEntity();
  @BeforeEach void setup() {
    e.setId(UUID.randomUUID()); e.setAttemptId(UUID.randomUUID()); e.setProjectId(UUID.randomUUID());
    e.setCaseId(UUID.randomUUID()); e.setEnvironmentId(UUID.randomUUID()); e.setNodeInstanceId(UUID.randomUUID());
    e.setFence(7); e.setStatus(Status.RUNNING); e.setDispatched(true);
    e.setSnapshot(Map.of("expectedText","Hola, Ana."));
    when(tx.beforeStart(any(),any(),anyLong())).thenReturn(e);
  }
  Map<String,Object> response(String status,boolean cleanup) {
    return new HashMap<>(Map.of("executionId",e.getId().toString(),"attemptId",e.getAttemptId().toString(),"instanceId",e.getNodeInstanceId().toString(),
        "status",status,"cleanupConfirmed",cleanup,"progress",Map.of("sequence",1,"stage",status)));
  }
  Map<String,Object> result() {
    var result=new HashMap<String,Object>(Map.of("schemaVersion",1,"executionId",e.getId().toString(),"caseId",e.getCaseId().toString(),
      "environmentId",e.getEnvironmentId().toString(),"state","PASSED","functionalStatus","PASSED","modelMode","MOCK","cleanup","CONFIRMED"));
    result.put("durationMs",1); result.put("modelRequests",1); result.put("toolCalls",1);
    result.put("expected",List.of(Map.of("kind","semanticTextEquals","target",Map.of("role","status","occurrence","unique"),"value","Hola, Ana.")));
    result.put("observed",List.of("Hola, Ana.")); return result;
  }
  @Test void noDurableClaimMeansNoBrowserOrRemoteCall() { worker.tick(); verifyNoInteractions(remote); }
  @Test void nodeInstanceChangeIsUncertainAndNeverStartsAgain() {
    when(tx.claim(any())).thenReturn(e); when(remote.instance()).thenReturn(UUID.randomUUID()); worker.tick();
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_INSTANCE_CHANGED"),isNull(),isNull());
    verify(remote,never()).start(any());
  }
  @Test void ambiguousDispatchIsRecordedBeforePostAndNeverRetried() {
    e.setDispatched(false); when(tx.claim(any())).thenReturn(e); when(remote.instance()).thenReturn(e.getNodeInstanceId());
    when(tx.dispatch(eq(e.getId()),any(),eq(7L),eq(e.getNodeInstanceId()))).thenAnswer(inv->{e.setDispatched(true);return e;});
    doThrow(new IllegalStateException()).when(remote).start(e); worker.tick();
    when(remote.poll(e,false)).thenReturn(response("RUNNING",false)); worker.tick();
    var order=inOrder(tx,remote); order.verify(tx).claim(any()); order.verify(remote).instance(); order.verify(tx).dispatch(any(),any(),eq(7L),any()); order.verify(remote).start(e);
    verify(remote,times(1)).start(e);
  }
  @Test void cancellationIsNotEffectiveBeforeCleanup() {
    worker.observe(e,response("CANCELLED",false));
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_CLEANUP_UNCONFIRMED"),isNull(),isNull());
  }
  @Test void confirmedCancellationIsTerminal() {
    worker.observe(e,response("CANCELLED",true)); verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.CANCELLED),isNull(),eq("CANCELLED_CONFIRMED"),anyMap(),anyMap());
  }
  @Test void req007RejectsMissingFalseMalformedOrUncertainCancellationAttestation() {
    var strict=new ExecutionWorker(tx,remote,true);
    for(Object cancellation:List.of("malformed",Map.of(),
        Map.of("requested",false,"stopped",true,"uncertainActions",false),
        Map.of("requested",true,"stopped",false,"uncertainActions",false),
        Map.of("requested",true,"stopped",true,"uncertainActions",true),
        Map.of("requested","true","stopped",true,"uncertainActions",false))) {
      var response=response("CANCELLED",true); response.put("cancellation",cancellation); strict.observe(e,response);
    }
    strict.observe(e,response("CANCELLED",true));
    verify(tx,times(7)).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("CANCELLATION_UNCERTAIN"),anyMap(),anyMap());
  }
  @Test void req007AcceptsOnlyConfirmedStoppedCancellationAndCleanup() {
    var response=response("CANCELLED",true);
    response.put("cancellation",Map.of("requested",true,"stopped",true,"uncertainActions",false));
    new ExecutionWorker(tx,remote,true).observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.CANCELLED),isNull(),eq("CANCELLED_CONFIRMED"),anyMap(),anyMap());
    response.put("cleanupConfirmed",false); new ExecutionWorker(tx,remote,true).observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("CANCELLATION_UNCERTAIN"),anyMap(),anyMap());
  }
  @Test void uncertaintyReasonIsAllowlistedAndPreservesValidatedFunctionalResult() {
    var response=response("ERROR",true); response.put("errorCode","CANCELLATION_UNCERTAIN");
    var result=result(); result.put("untrusted","not-persisted"); response.put("result",result);
    new ExecutionWorker(tx,remote,true).observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("CANCELLATION_UNCERTAIN"),anyMap(),
        argThat(saved->"PASSED".equals(saved.get("functionalStatus")) && !saved.containsKey("untrusted")));
  }
  @Test void lostDurablePreflightNeverStartsRemote() {
    e.setDispatched(false); when(tx.claim(any())).thenReturn(e); when(remote.instance()).thenReturn(e.getNodeInstanceId());
    when(tx.dispatch(any(),any(),anyLong(),any())).thenReturn(e); when(tx.beforeStart(any(),any(),anyLong())).thenReturn(null);
    worker.tick(); verify(remote,never()).start(any());
  }
  @Test void completionRacingCancellationRecordsActualCompletionAndChecksEvidence() {
    e.setStatus(Status.CANCEL_REQUESTED); var response=response("COMPLETED",true); response.put("result",result());
    var ref=Map.of("id",UUID.randomUUID().toString()); response.put("evidence",List.of(ref)); when(remote.evidenceMatches(e,ref)).thenReturn(true);
    worker.observe(e,response); verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.COMPLETED),eq(Verdict.PASSED),isNull(),anyMap(),anyMap());
  }
  @Test void evidenceMismatchIsCustodyErrorAndPreservesFunctionalPass() {
    var response=response("COMPLETED",true); response.put("result",result()); response.put("evidence",List.of(Map.of("id","invalid")));
    worker.observe(e,response); verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.COMPLETED),eq(Verdict.ERROR),eq("EVIDENCE_VERIFICATION_FAILED"),anyMap(),
        argThat(saved->"PASSED".equals(saved.get("functionalStatus")) && "PASSED".equals(saved.get("state")) && List.of().equals(saved.get("evidence"))));
  }
  @Test void missingEvidenceIsCustodyErrorNotFunctionalFailure() {
    var response=response("COMPLETED",true); response.put("result",result());
    worker.observe(e,response); verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.COMPLETED),eq(Verdict.ERROR),eq("EVIDENCE_VERIFICATION_FAILED"),anyMap(),
        argThat(saved->"PASSED".equals(saved.get("functionalStatus"))));
  }
  @Test void passedWithDifferentObservedTextIsContradictory() {
    var response=response("COMPLETED",true); var result=result(); result.put("observed",List.of("Hola, otra persona.")); response.put("result",result);
    worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_RESULT_INVALID"),isNull(),isNull());
    verifyNoInteractions(remote);
  }
  @Test void passedRequiresExactTextWithoutTrimming() {
    var response=response("COMPLETED",true); var result=result(); result.put("observed",List.of("Hola, Ana. ")); response.put("result",result);
    worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_RESULT_INVALID"),isNull(),isNull());
  }
  @Test void failedWithMatchingObservedTextIsContradictory() {
    var response=response("COMPLETED",true); var result=result(); result.put("state","FAILED"); result.put("functionalStatus","FAILED"); response.put("result",result);
    worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_RESULT_INVALID"),isNull(),isNull());
  }
  @Test void failedWithoutObservedTextIsNotProvenFunctionalMismatch() {
    var response=response("COMPLETED",true); var result=result(); result.put("state","FAILED"); result.put("functionalStatus","FAILED");
    result.put("observed",Arrays.asList((String)null)); response.put("result",result); worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_RESULT_INVALID"),isNull(),isNull());
  }
  @Test void genuineObservedMismatchRemainsFunctionalFailure() {
    var response=response("COMPLETED",true); var result=result(); result.put("state","FAILED"); result.put("functionalStatus","FAILED");
    result.put("observed",List.of("Hola, otra persona.")); response.put("result",result); worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.COMPLETED),eq(Verdict.FAILED),isNull(),anyMap(),
        argThat(saved->"FAILED".equals(saved.get("functionalStatus"))));
  }
  @Test void wrongAttemptIsRejected() {
    var response=response("COMPLETED",true); response.put("attemptId",UUID.randomUUID().toString()); worker.observe(e,response);
    verify(tx).update(eq(e.getId()),any(),eq(7L),eq(Status.ERROR),eq(Verdict.ERROR),eq("NODE_RESPONSE_INVALID"),isNull(),isNull());
  }
}
