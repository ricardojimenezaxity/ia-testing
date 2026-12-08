package com.axity.testexecution.service.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.*;
import org.springframework.stereotype.Service;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

@Service @Profile({"req005internal","req006authenticated"})
public class ExecutionService {
  private final ExecutionTransactions transactions;
  private final RemoteClients remote;
  public ExecutionService(ExecutionTransactions transactions,RemoteClients remote) { this.transactions=transactions; this.remote=remote; }
  public Accepted accept(UUID project,String key,Request request) {
    if(key==null || !key.matches("[a-zA-Z0-9_-]{1,80}") || request==null || request.applicationId()==null
        || request.caseId()==null || request.environmentId()==null || (request.expectedCaseRevision()!=null && request.expectedCaseRevision()<1)) throw new Failure(400,"INVALID_REQUEST");
    String hash=hash(request);
    var existing=transactions.existing(project,key);
    if(existing.isPresent()) return transactions.repeated(existing.get(),hash);
    var snapshot=remote.snapshot(project,request);
    try { return transactions.create(project,key,hash,request,snapshot); }
    catch(DataIntegrityViolationException ex) {
      // Uniqueness race: a new transaction reads the winner; do not reuse a rollback-only transaction.
      var winner=transactions.existing(project,key);
      if(winner.isPresent()) return transactions.repeated(winner.get(),hash);
      throw ex;
    }
  }
  public static String hash(Request r) {
    String canonical=r.applicationId()+"\n"+r.caseId()+"\n"+r.environmentId()+"\n"+(r.expectedCaseRevision()==null?"null":r.expectedCaseRevision());
    try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8))); }
    catch(NoSuchAlgorithmException ex) { throw new IllegalStateException("SHA256_UNAVAILABLE",ex); }
  }
  public View get(UUID project,UUID id) { return transactions.get(project,id); }
  public View cancel(UUID project,UUID id) { return transactions.cancel(project,id); }
  public PageResult list(UUID project,Status status,int page,int size) { page(page,size); return transactions.list(project,status,page,size); }
  public PageResult history(UUID project,UUID id,int page,int size) { page(page,size); return transactions.history(project,id,page,size); }
  private static void page(int page,int size) { if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) throw new Failure(400,"INVALID_PAGE"); }
}
