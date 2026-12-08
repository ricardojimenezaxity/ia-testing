package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import com.axity.testexecution.model.execution.*;
import com.axity.testexecution.persistence.execution.*;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.domain.*;
import java.time.Instant;
import java.util.*;

/** Short DB-only units. Entity locks plus @Version protect cancellation; fence rejects stale owners. */
@Service
@org.springframework.context.annotation.Profile({"req005internal","req006authenticated"})
public class ExecutionTransactions {
  private final ExecutionRepository executions;
  private final OutboxRepository outbox;
  private final HistoryRepository history;
  private final EntityManager em;
  public ExecutionTransactions(ExecutionRepository executions,OutboxRepository outbox,HistoryRepository history,EntityManager em) {
    this.executions=executions; this.outbox=outbox; this.history=history; this.em=em;
  }
  @Transactional(readOnly=true) public Optional<ExecutionEntity> existing(UUID project,String key) { return executions.findByProjectIdAndRequestKey(project,key); }
  @Transactional public Accepted create(UUID project,String key,String hash,Request r,Map<String,Object> snapshot) {
    var previous=executions.findByProjectIdAndRequestKey(project,key);
    if(previous.isPresent()) return repeated(previous.get(),hash);
    var e=new ExecutionEntity(); e.setId(UUID.randomUUID()); e.setProjectId(project); e.setApplicationId(r.applicationId());
    e.setCaseId(r.caseId()); e.setEnvironmentId(r.environmentId()); e.setExpectedCaseRevision(r.expectedCaseRevision());
    e.setRequestKey(key); e.setRequestHash(hash); e.setSnapshot(snapshot); e.setStatus(Status.QUEUED);
    e.setAttemptId(UUID.randomUUID()); e.setCreatedAt(Instant.now()); e.setUpdatedAt(e.getCreatedAt());
    executions.saveAndFlush(e); append(e,"ACCEPTED",1);
    var event=new OutboxEntity(); event.setId(UUID.randomUUID()); event.setExecutionId(e.getId()); event.setProjectId(project); event.setCreatedAt(e.getCreatedAt());
    outbox.saveAndFlush(event); return new Accepted(view(e),true);
  }
  public Accepted repeated(ExecutionEntity e,String hash) {
    if(!e.getRequestHash().equals(hash)) throw new Failure(409,"IDEMPOTENCY_CONFLICT");
    return new Accepted(view(e),false);
  }
  @Transactional(readOnly=true) public View get(UUID project,UUID id) { return view(scoped(project,id)); }
  private ExecutionEntity scoped(UUID project,UUID id) { return executions.findByIdAndProjectId(id,project).orElseThrow(()->new Failure(404,"EXECUTION_NOT_FOUND")); }
  @Transactional(readOnly=true) public PageResult list(UUID project,Status status,int page,int size) {
    var pageable=PageRequest.of(page,size,Sort.by("createdAt","id"));
    var result=status==null?executions.findByProjectId(project,pageable):executions.findByProjectIdAndStatus(project,status,pageable);
    return new PageResult(result.getContent().stream().map(ExecutionTransactions::view).toList(),page,size,result.getTotalElements(),result.getTotalPages());
  }
  @Transactional(readOnly=true) public PageResult history(UUID project,UUID id,int page,int size) {
    scoped(project,id); var result=history.findByExecutionIdOrderBySequenceAsc(id,PageRequest.of(page,size));
    return new PageResult(result.getContent().stream().map(h->new HistoryView(h.getSequence(),h.getStatus(),h.getVerdict(),h.getDetailCode(),h.getCreatedAt())).toList(),page,size,result.getTotalElements(),result.getTotalPages());
  }
  @Transactional public View cancel(UUID project,UUID id) {
    var e=executions.locked(id).orElseThrow(()->new Failure(404,"EXECUTION_NOT_FOUND"));
    if(!e.getProjectId().equals(project)) throw new Failure(404,"EXECUTION_NOT_FOUND");
    if(e.getStatus().terminal() || e.getStatus()==Status.CANCEL_REQUESTED) return view(e);
    if(e.getStatus()==Status.QUEUED) transition(e,Status.CANCELLED,null,"CANCELLED_BEFORE_CLAIM");
    else transition(e,Status.CANCEL_REQUESTED,null,"CANCELLATION_REQUESTED");
    return view(e);
  }
  @Transactional public boolean ready(UUID event,UUID id,UUID project) {
    var e=executions.locked(id).orElse(null); var o=outbox.findById(event).orElse(null);
    if(e==null || o==null || !e.getProjectId().equals(project) || !o.getExecutionId().equals(id) || !o.getProjectId().equals(project)) return false;
    if(!e.isReady()) { e.setReady(true); e.setUpdatedAt(Instant.now()); }
    return true;
  }
  @Transactional public ExecutionEntity claim(UUID owner) {
    // Fixed lock namespace, not an extra table/inbox; serializes candidate selection only.
    em.createNativeQuery("select pg_advisory_xact_lock(5005005)").getSingleResult();
    var ids=executions.candidate(); if(ids.isEmpty()) return null;
    var e=executions.locked(ids.getFirst()).orElseThrow(); var now=Instant.now();
    if(e.getStatus().terminal() || (e.getStatus()==Status.QUEUED && !e.isReady())) return null;
    if(e.getOwnerId()!=null && e.getLeaseUntil()!=null && e.getLeaseUntil().isAfter(now) && !owner.equals(e.getOwnerId())) return null;
    if(!owner.equals(e.getOwnerId()) || e.getLeaseUntil()==null || !e.getLeaseUntil().isAfter(now)) e.setFence(e.getFence()+1);
    e.setOwnerId(owner); e.setLeaseUntil(now.plusSeconds(30)); e.setUpdatedAt(now);
    if(e.getStatus()==Status.QUEUED) { e.setStartedAt(now); transition(e,Status.RUNNING,null,"CLAIMED"); }
    executions.flush(); return e;
  }
  private boolean owned(ExecutionEntity e,UUID owner,long fence) {
    return owner.equals(e.getOwnerId()) && e.getFence()==fence && e.getLeaseUntil()!=null && e.getLeaseUntil().isAfter(Instant.now()) && !e.getStatus().terminal();
  }
  @Transactional public ExecutionEntity dispatch(UUID id,UUID owner,long fence,UUID instance) {
    var e=executions.locked(id).orElseThrow();
    if(!owned(e,owner,fence) || e.isDispatched()) return null;
    if(e.getStatus()==Status.CANCEL_REQUESTED) { transition(e,Status.CANCELLED,null,"CANCELLED_BEFORE_DISPATCH"); return null; }
    e.setDispatched(true); e.setNodeInstanceId(instance); e.setUpdatedAt(Instant.now()); executions.flush(); return e;
  }
  @Transactional public void update(UUID id,UUID owner,long fence,Status status,Verdict verdict,String code,Map<String,Object> progress,Map<String,Object> result) {
    var e=executions.locked(id).orElseThrow(); if(!owned(e,owner,fence)) return;
    e.setLeaseUntil(Instant.now().plusSeconds(30)); e.setUpdatedAt(Instant.now());
    if(progress!=null) e.setProgress(progress);
    if(result!=null) e.setResult(result);
    // Never erase a concurrently requested cancellation on an ordinary RUNNING poll.
    if(status==Status.RUNNING && e.getStatus()==Status.CANCEL_REQUESTED) return;
    if(status!=e.getStatus()) transition(e,status,verdict,code);
  }
  /** Last durable preflight; does not extend the original dispatch admission deadline. */
  @Transactional public ExecutionEntity beforeStart(UUID id,UUID owner,long fence) {
    var e=executions.locked(id).orElseThrow();
    if(!owned(e,owner,fence) || !e.isDispatched()) return null;
    // dispatched=true is already an ambiguous boundary. Do not manufacture CANCELLED;
    // subsequent reconciliation must establish whether Node admitted the attempt.
    if(e.getStatus()==Status.CANCEL_REQUESTED) return null;
    executions.flush(); return e;
  }
  private void transition(ExecutionEntity e,Status status,Verdict verdict,String code) {
    long sequence=e.getVersion()+2;
    e.setStatus(status); e.setVerdict(verdict); e.setUpdatedAt(Instant.now());
    if(status.terminal()) { e.setFinishedAt(e.getUpdatedAt()); e.setErrorCode(code!=null && (status==Status.ERROR || verdict==Verdict.FAILED)?code:null); }
    append(e,code,sequence);
  }
  private void append(ExecutionEntity e,String code,long sequence) {
    var h=new HistoryEntity(); h.setId(UUID.randomUUID()); h.setExecutionId(e.getId()); h.setSequence(sequence);
    h.setStatus(e.getStatus()); h.setVerdict(e.getVerdict()); h.setDetailCode(code); h.setCreatedAt(Instant.now()); history.save(h);
  }
  @Transactional(readOnly=true) public List<OutboxEntity> pending() { return outbox.findTop20ByPublishedFalseOrderByCreatedAtAsc(); }
  @Transactional public void publishing(UUID id) { var o=outbox.findById(id).orElseThrow(); o.setAttempts(o.getAttempts()+1); }
  @Transactional public void published(UUID id) { var o=outbox.findById(id).orElseThrow(); o.setPublished(true); o.setPublishedAt(Instant.now()); }
  public static View view(ExecutionEntity e) {
    var refs=e.getResult()==null?List.of():e.getResult().get("evidence") instanceof List<?> l?l:List.of();
    return new View(e.getId(),e.getProjectId(),e.getApplicationId(),e.getCaseId(),e.getEnvironmentId(),e.getSnapshot(),e.getStatus(),e.getVerdict(),e.getProgress(),e.getResult(),refs,e.getErrorCode(),e.getCreatedAt(),e.getUpdatedAt(),e.getStartedAt(),e.getFinishedAt());
  }
}
