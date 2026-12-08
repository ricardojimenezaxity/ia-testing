package com.axity.testevidence.persistence.evidence;

import com.axity.testevidence.model.evidence.EvidenceEntity;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EvidenceRepository extends JpaRepository<EvidenceEntity, UUID> {
  Optional<EvidenceEntity> findByProjectIdAndExecutionIdAndIdempotencyKey(UUID projectId, String executionId, String key);
  Optional<EvidenceEntity> findByIdAndProjectIdAndExecutionId(UUID id, UUID projectId, String executionId);
  Page<EvidenceEntity> findByProjectIdAndExecutionId(UUID projectId, String executionId, Pageable page);
  Page<EvidenceEntity> findByProjectIdAndExecutionIdAndCaseId(UUID projectId, String executionId, String caseId, Pageable page);
  boolean existsByStorageKey(String key);
}
