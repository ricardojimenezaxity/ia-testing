package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import com.axity.testevidence.commons.evidence.EvidenceView;
import com.axity.testevidence.model.evidence.EvidenceEntity;
import java.io.*;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
@org.springframework.context.annotation.Profile({"req004","req005integration","req006authenticated"})
public class EvidenceService {
  private static final Logger LOG=LoggerFactory.getLogger(EvidenceService.class);
  private final EvidenceMetadata metadata;
  private final EvidenceStorage storage;
  public EvidenceService(EvidenceMetadata metadata,EvidenceStorage storage) { this.metadata=metadata; this.storage=storage; }

  public EvidenceView.Receipt receive(UUID project,String execution,String caseId,String key,String media,InputStream input)
      throws IOException {
    external(execution); external(key); if(caseId!=null) external(caseId);
    if(!"image/png".equals(media)) throw new EvidenceFailure(415);
    var staged=storage.stage(input);
    boolean reservationAttempted=false;
    try {
      var existing=metadata.byKey(project,execution,key);
      if(existing.isPresent()) return repeat(existing.get(),caseId,staged);
      var entity=new EvidenceEntity();
      entity.setId(UUID.randomUUID()); entity.setProjectId(project); entity.setExecutionId(execution);
      entity.setCaseId(caseId); entity.setIdempotencyKey(key); entity.setMediaType("image/png");
      entity.setSizeBytes(staged.size()); entity.setSha256(staged.sha256()); entity.setStorageKey(staged.key());
      entity.setState("PENDING"); entity.setCreatedAt(Instant.now());
      reservationAttempted=true;
      try { metadata.reserve(entity); }
      catch(DataIntegrityViolationException collision) {
        var winner=metadata.byKey(project,execution,key);
        if(winner.isEmpty()) throw collision;
        return repeat(winner.get(),caseId,staged);
      }
      storage.publish(staged);
      // Verify again after publication; availability never means only a successful DB insert.
      storage.verified(staged,false);
      return new EvidenceView.Receipt(view(metadata.available(entity.getId())),true);
    } finally {
      // Ambiguous commit: query by the unique storage key, not by request key (could be a winner).
      // If the query fails, preserve staging and log only safe diagnostic identifiers.
      try {
        if(!reservationAttempted || !metadata.references(staged.key())) storage.discardUnreferenced(staged);
      } catch(Exception cleanup) { safeLog("STAGING_PRESERVED",cleanup); }
    }
  }
  private EvidenceView.Receipt repeat(EvidenceEntity entity,String caseId,EvidenceStorage.Staged staged) throws IOException {
    if(!Objects.equals(caseId,entity.getCaseId()) || staged.size()!=entity.getSizeBytes()
        || !staged.sha256().equals(entity.getSha256()) || !"image/png".equals(entity.getMediaType())
        || !"AVAILABLE".equals(entity.getState())) throw new EvidenceFailure(409);
    verified(entity);
    return new EvidenceView.Receipt(view(entity),false);
  }
  public EvidenceView get(UUID project,String execution,UUID id) {
    external(execution); return view(metadata.get(project,execution,id));
  }
  public EvidenceView.Listing list(UUID project,String execution,String caseId,int page,int size) {
    external(execution); if(caseId!=null) external(caseId);
    if(page<0 || size<1 || size>100 || (long)page*size>Integer.MAX_VALUE) throw new EvidenceFailure(400);
    var found=metadata.list(project,execution,caseId,page,size);
    return new EvidenceView.Listing(found.getContent().stream().map(EvidenceService::view).toList(),page,size,
        found.getTotalElements(),found.getTotalPages());
  }
  public EvidenceView.Content download(UUID project,String execution,UUID id) throws IOException {
    external(execution);
    var entity=metadata.get(project,execution,id);
    if(!"AVAILABLE".equals(entity.getState())) throw new EvidenceFailure(409);
    return new EvidenceView.Content(entity.getId(),verified(entity));
  }
  private byte[] verified(EvidenceEntity entity) throws IOException {
    try { return storage.verified(staged(entity),false); }
    catch(IOException | EvidenceFailure corrupt) {
      if(corrupt instanceof IOException io && !(io instanceof java.nio.file.NoSuchFileException)
          && !(io instanceof ContentIntegrityException)) throw io;
      safeLog("CONTENT_UNAVAILABLE",corrupt);
      metadata.error(entity.getId(),"CONTENT_UNAVAILABLE");
      throw new EvidenceFailure(409);
    }
  }
  /** Startup only, under root FileLock and before web server acceptance. Never deletes/adopts orphans. */
  public void recover() throws IOException {
    int page=0;
    org.springframework.data.domain.Page<EvidenceEntity> batch;
    do {
      batch=metadata.inventory(page++);
      for(var entity:batch) {
        if("ERROR".equals(entity.getState())) continue;
        try {
          var expected=staged(entity);
          if("PENDING".equals(entity.getState())) {
            if(storage.exists(expected.key(),false)) storage.verified(expected,false);
            else { storage.verified(expected,true); storage.publish(expected); storage.verified(expected,false); }
          } else storage.verified(expected,false);
        } catch(IOException | EvidenceFailure corrupt) {
          if(corrupt instanceof IOException io && !(io instanceof java.nio.file.NoSuchFileException)
              && !(io instanceof ContentIntegrityException)) throw io;
          safeLog("RECOVERY_CONTENT_UNAVAILABLE",corrupt);
          metadata.error(entity.getId(),"CONTENT_UNAVAILABLE");
          continue;
        }
        if("PENDING".equals(entity.getState())) metadata.available(entity.getId());
      }
    } while(batch.hasNext());
    long orphans=storage.inventory(metadata::references);
    LOG.info("event=ORPHAN_INVENTORY correlation={} count={}",UUID.randomUUID(),orphans);
  }
  static EvidenceStorage.Staged staged(EvidenceEntity e) { return new EvidenceStorage.Staged(e.getStorageKey(),e.getSizeBytes(),e.getSha256()); }
  static EvidenceView view(EvidenceEntity e) {
    return new EvidenceView(e.getId(),e.getProjectId(),e.getExecutionId(),e.getCaseId(),e.getMediaType(),
        e.getSizeBytes(),e.getSha256(),e.getState(),e.getCreatedAt(),e.getAvailableAt(),e.getErrorCode());
  }
  public static void external(String value) {
    if(value==null || !value.matches("[a-zA-Z0-9_-]{1,80}")) throw new EvidenceFailure(400);
  }
  private static void safeLog(String event,Exception ex) {
    LOG.warn("event={} correlation={} type={}",event,UUID.randomUUID(),ex.getClass().getSimpleName());
  }
}
