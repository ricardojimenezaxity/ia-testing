package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.model.execution.ExecutionEntity;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.RestClientResponseException;
import java.util.*;

/** A single scheduled lane. No task starts before a durable lease/dispatch record. */
@Component @Profile({"req005internal","req006authenticated"})
public class ExecutionWorker {
  private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(ExecutionWorker.class);
  private final UUID owner=UUID.randomUUID();
  private final ExecutionTransactions transactions;
  private final RemoteClients remote;
  private final boolean requireCancellationConfirmation;
  public ExecutionWorker(ExecutionTransactions transactions,RemoteClients remote) { this(transactions,remote,false); }
  @org.springframework.beans.factory.annotation.Autowired
  public ExecutionWorker(ExecutionTransactions transactions,RemoteClients remote,
      @org.springframework.beans.factory.annotation.Value("${req007.require-node-confirmation:false}") boolean requireCancellationConfirmation) {
    this.transactions=transactions; this.remote=remote; this.requireCancellationConfirmation=requireCancellationConfirmation;
  }
  @Scheduled(fixedDelayString="${req005.worker-delay-ms:1000}",initialDelayString="${req005.worker-initial-delay-ms:1000}")
  public void tick() {
    ExecutionEntity e;
    try { e=transactions.claim(owner); }
    catch(RuntimeException ex) { LOG.warn("event=CLAIM_UNAVAILABLE type={}",ex.getClass().getSimpleName()); return; }
    if(e==null) return;
    try {
      if(!e.isDispatched()) {
        UUID instance=remote.instance();
        e=transactions.dispatch(e.getId(),owner,e.getFence(),instance);
        if(e==null) return;
        e=transactions.beforeStart(e.getId(),owner,e.getFence());
        if(e==null) return;
        try { remote.start(e); }
        catch(RuntimeException ex) {
          // Ambiguous POST is never repeated. The next scheduled tick queries the same attempt.
          LOG.warn("event=NODE_START_RECONCILE executionId={} type={}",e.getId(),ex.getClass().getSimpleName());
        }
        return;
      }
      if(!e.getNodeInstanceId().equals(remote.instance())) { uncertain(e,"NODE_INSTANCE_CHANGED"); return; }
      var response=remote.poll(e,e.getStatus()==Status.CANCEL_REQUESTED);
      observe(e,response);
    } catch(RestClientResponseException ex) { uncertain(e,ex.getStatusCode().value()==404?"NODE_ATTEMPT_UNKNOWN":"NODE_COORDINATION_UNCERTAIN"); }
    catch(RuntimeException ex) { uncertain(e,"NODE_COORDINATION_UNCERTAIN"); }
  }
  private void uncertain(ExecutionEntity e,String code) { transactions.update(e.getId(),owner,e.getFence(),Status.ERROR,Verdict.ERROR,code,null,null); }
  @SuppressWarnings("unchecked")
  void observe(ExecutionEntity e,Map<String,Object> response) {
    if(response==null || !e.getId().toString().equals(response.get("executionId"))
        || !e.getAttemptId().toString().equals(response.get("attemptId"))
        || !e.getNodeInstanceId().toString().equals(response.get("instanceId"))) { uncertain(e,"NODE_RESPONSE_INVALID"); return; }
    Status status;
    try { status=Status.valueOf(Objects.toString(response.get("status"),"")); }
    catch(IllegalArgumentException ex) { uncertain(e,"NODE_RESPONSE_INVALID"); return; }
    if(status==Status.QUEUED) { uncertain(e,"NODE_RESPONSE_INVALID"); return; }
    Map<String,Object> progress=response.get("progress") instanceof Map<?,?> p ? (Map<String,Object>)p:null;
    if(progress==null || !(progress.get("sequence") instanceof Number sequence) || sequence.longValue()<0
        || !(progress.get("stage") instanceof String stage) || !stage.matches("[A-Z][A-Z0-9_]{0,79}")) { uncertain(e,"NODE_PROGRESS_INVALID"); return; }
    progress=Map.of("sequence",sequence.longValue(),"stage",stage);
    if(!status.terminal()) { transactions.update(e.getId(),owner,e.getFence(),status,null,null,progress,null); return; }
    boolean cleanup=Boolean.TRUE.equals(response.get("cleanupConfirmed"));
    if(status==Status.CANCELLED && requireCancellationConfirmation && !confirmedCancellation(response)) {
      cancellationUncertain(e,response,progress); return;
    }
    if(status==Status.ERROR && "CANCELLATION_UNCERTAIN".equals(response.get("errorCode"))) {
      cancellationUncertain(e,response,progress); return;
    }
    if(!cleanup) { uncertain(e,"NODE_CLEANUP_UNCONFIRMED"); return; }
    if(status==Status.CANCELLED) {
      transactions.update(e.getId(),owner,e.getFence(),status,null,"CANCELLED_CONFIRMED",progress,Map.of("evidence",List.of())); return;
    }
    if(status==Status.ERROR) { uncertain(e,"NODE_EXECUTION_ERROR"); return; }
    if(!(response.get("result") instanceof Map<?,?> raw) || !validResult(e,raw)) { uncertain(e,"NODE_RESULT_INVALID"); return; }
    var result=(Map<String,Object>)raw;
    Verdict verdict=Verdict.valueOf((String)result.get("state"));
    String error=null;
    var refs=response.get("evidence") instanceof List<?> list?list:List.of();
    boolean evidenceValid=refs.size()==1 && refs.getFirst() instanceof Map<?,?> ref && remote.evidenceMatches(e,ref);
    if(verdict==Verdict.PASSED && !evidenceValid) {
      verdict=Verdict.ERROR; error="EVIDENCE_VERIFICATION_FAILED";
    }
    // Explicit safe projection: never persist arbitrary remote fields, paths, error text or keys.
    var saved=new LinkedHashMap<String,Object>();
    for(String key:List.of("schemaVersion","executionId","caseId","environmentId","state","functionalStatus","expected","observed","durationMs","modelRequests","toolCalls","cleanup","modelMode"))
      if(result.get(key)!=null) saved.put(key,result.get(key));
    var safeRefs=new ArrayList<Map<String,Object>>();
    if(evidenceValid) {
      var ref=(Map<?,?>)refs.getFirst(); var safe=new LinkedHashMap<String,Object>();
      for(String key:List.of("id","projectId","executionId","caseId","sha256","sizeBytes","mediaType","state")) safe.put(key,ref.get(key));
      safeRefs.add(safe);
    }
    saved.put("evidence",safeRefs);
    transactions.update(e.getId(),owner,e.getFence(),Status.COMPLETED,verdict,error,progress,saved);
  }
  private static boolean confirmedCancellation(Map<String,Object> response) {
    return Boolean.TRUE.equals(response.get("cleanupConfirmed"))
        && response.get("cancellation") instanceof Map<?,?> c
        && Boolean.TRUE.equals(c.get("requested")) && Boolean.TRUE.equals(c.get("stopped"))
        && Boolean.FALSE.equals(c.get("uncertainActions"));
  }
  private void cancellationUncertain(ExecutionEntity e,Map<String,Object> response,Map<String,Object> progress) {
    var saved=new LinkedHashMap<String,Object>();
    if(response.get("result") instanceof Map<?,?> raw && validResult(e,raw)) {
      for(String key:List.of("schemaVersion","executionId","caseId","environmentId","state","functionalStatus",
          "expected","observed","durationMs","modelRequests","toolCalls","cleanup","modelMode"))
        if(raw.get(key)!=null) saved.put(key,raw.get(key));
    }
    saved.put("evidence",List.of());
    transactions.update(e.getId(),owner,e.getFence(),Status.ERROR,Verdict.ERROR,"CANCELLATION_UNCERTAIN",progress,saved);
  }
  private boolean validResult(ExecutionEntity e,Map<?,?> r) {
    if(!(r.get("schemaVersion") instanceof Number version) || version.doubleValue()!=1
        || !e.getId().toString().equals(r.get("executionId")) || !e.getCaseId().toString().equals(r.get("caseId"))
        || !e.getEnvironmentId().toString().equals(r.get("environmentId")) || !"CONFIRMED".equals(r.get("cleanup"))
        || !"MOCK".equals(r.get("modelMode")) || !(r.get("state") instanceof String state)
        || !Set.of("PASSED","FAILED","ERROR","BLOCKED").contains(state)) return false;
    if("PASSED".equals(state) && !"PASSED".equals(r.get("functionalStatus"))) return false;
    if("FAILED".equals(state) && !"FAILED".equals(r.get("functionalStatus"))) return false;
    for(String field:List.of("durationMs","modelRequests","toolCalls"))
      if(!(r.get(field) instanceof Number n) || n.doubleValue()<0 || n.doubleValue()!=n.longValue()) return false;
    if(!(r.get("expected") instanceof List<?> expected) || expected.size()!=1
        || !(expected.getFirst() instanceof Map<?,?> assertion) || !assertion.equals(Map.of("kind","semanticTextEquals",
            "target",Map.of("role","status","occurrence","unique"),"value",e.getSnapshot().get("expectedText")))) return false;
    if(!(r.get("observed") instanceof List<?> observed) || observed.size()!=1
        || (observed.getFirst()!=null && (!(observed.getFirst() instanceof String text) || text.length()>8000))) return false;
    // Independently verify the functional assertion against the durable snapshot, not Node's verdict.
    if("PASSED".equals(state) && !Objects.equals(e.getSnapshot().get("expectedText"),observed.getFirst())) return false;
    if("FAILED".equals(state) && (!(observed.getFirst() instanceof String)
        || Objects.equals(e.getSnapshot().get("expectedText"),observed.getFirst()))) return false;
    return true;
  }
}
