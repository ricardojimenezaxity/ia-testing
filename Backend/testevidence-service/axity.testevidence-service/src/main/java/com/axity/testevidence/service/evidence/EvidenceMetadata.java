package com.axity.testevidence.service.evidence;

import com.axity.testevidence.commons.evidence.EvidenceFailure;
import com.axity.testevidence.model.evidence.EvidenceEntity;
import com.axity.testevidence.persistence.evidence.EvidenceRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Each public call crosses a Spring proxy; filesystem work is outside these transactions. */
@Service
@org.springframework.context.annotation.Profile({"req004","req005integration","req006authenticated"})
@Transactional(readOnly=true)
public class EvidenceMetadata {
  private final EvidenceRepository repository;
  public EvidenceMetadata(EvidenceRepository repository) { this.repository=repository; }
  public Optional<EvidenceEntity> byKey(UUID project,String execution,String key) {
    return repository.findByProjectIdAndExecutionIdAndIdempotencyKey(project,execution,key);
  }
  public EvidenceEntity get(UUID project,String execution,UUID id) {
    return repository.findByIdAndProjectIdAndExecutionId(id,project,execution).orElseThrow(() -> new EvidenceFailure(404));
  }
  @Transactional public EvidenceEntity reserve(EvidenceEntity entity) { return repository.saveAndFlush(entity); }
  @Transactional public EvidenceEntity available(UUID id) {
    var entity=repository.findById(id).orElseThrow(() -> new EvidenceFailure(404));
    if(!entity.getState().equals("PENDING")) throw new EvidenceFailure(409);
    entity.setState("AVAILABLE"); entity.setAvailableAt(Instant.now()); entity.setErrorCode(null);
    return repository.saveAndFlush(entity);
  }
  @Transactional public void error(UUID id,String code) {
    var entity=repository.findById(id).orElseThrow(() -> new EvidenceFailure(404));
    entity.setState("ERROR"); entity.setErrorCode(code);
    repository.saveAndFlush(entity);
  }
  public Page<EvidenceEntity> list(UUID project,String execution,String caseId,int page,int size) {
    var pageable=PageRequest.of(page,size,Sort.by("createdAt","id"));
    return caseId==null ? repository.findByProjectIdAndExecutionId(project,execution,pageable)
        : repository.findByProjectIdAndExecutionIdAndCaseId(project,execution,caseId,pageable);
  }
  public Page<EvidenceEntity> inventory(int page) {
    return repository.findAll(PageRequest.of(page,100,Sort.by("id")));
  }
  public boolean references(String key) { return repository.existsByStorageKey(key); }
}
