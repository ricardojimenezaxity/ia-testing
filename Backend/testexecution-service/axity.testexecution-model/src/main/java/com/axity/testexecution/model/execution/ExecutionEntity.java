package com.axity.testexecution.model.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.Status;
import com.axity.testexecution.commons.execution.ExecutionTypes.Verdict;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity @Table(name="execution", schema="execution") @Getter @Setter
public class ExecutionEntity {
  @Id private UUID id;
  @Column(name="project_id",nullable=false) private UUID projectId;
  @Column(name="app_id",nullable=false) private UUID applicationId;
  @Column(name="case_id",nullable=false) private UUID caseId;
  @Column(name="environment_id",nullable=false) private UUID environmentId;
  @Column(name="request_key",nullable=false,length=80) private String requestKey;
  @Column(name="request_hash",nullable=false,length=64) private String requestHash;
  @Column(name="expected_case_revision") private Integer expectedCaseRevision;
  @JdbcTypeCode(SqlTypes.JSON) @Column(name="snapshot_json",nullable=false) private Map<String,Object> snapshot;
  @Enumerated(EnumType.STRING) @Column(nullable=false,length=24) private Status status;
  @Enumerated(EnumType.STRING) @Column(length=16) private Verdict verdict;
  @Version private Long version;
  @Column(name="created_at",nullable=false) private Instant createdAt;
  @Column(name="updated_at",nullable=false) private Instant updatedAt;
  @Column(name="started_at") private Instant startedAt;
  @Column(name="finished_at") private Instant finishedAt;
  private boolean ready;
  private boolean dispatched;
  @Column(name="attempt_id",nullable=false) private UUID attemptId;
  @Column(name="node_instance_id") private UUID nodeInstanceId;
  @Column(name="owner_id") private UUID ownerId;
  @Column(name="lease_until") private Instant leaseUntil;
  private long fence;
  @JdbcTypeCode(SqlTypes.JSON) @Column(name="progress_json") private Map<String,Object> progress;
  @JdbcTypeCode(SqlTypes.JSON) @Column(name="result_json") private Map<String,Object> result;
  @Column(name="error_code",length=80) private String errorCode;
}
