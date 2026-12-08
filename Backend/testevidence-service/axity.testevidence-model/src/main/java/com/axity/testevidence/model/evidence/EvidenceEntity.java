package com.axity.testevidence.model.evidence;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "evidence", schema = "evidence")
@Getter @Setter
public class EvidenceEntity {
  @Id private UUID id;
  @Column(name="project_id", nullable=false) private UUID projectId;
  @Column(name="execution_id", nullable=false, length=80) private String executionId;
  @Column(name="case_id", length=80) private String caseId;
  @Column(name="idempotency_key", nullable=false, length=80) private String idempotencyKey;
  @Column(name="media_type", nullable=false, length=80) private String mediaType;
  @Column(name="size_bytes", nullable=false) private long sizeBytes;
  @Column(nullable=false, length=64) private String sha256;
  @Column(name="storage_key", nullable=false, length=80) private String storageKey;
  @Column(nullable=false, length=16) private String state;
  @Version @Column(name="lock_version", nullable=false) private Long lockVersion;
  @Column(name="created_at", nullable=false) private Instant createdAt;
  @Column(name="available_at") private Instant availableAt;
  @Column(name="error_code", length=80) private String errorCode;
}
