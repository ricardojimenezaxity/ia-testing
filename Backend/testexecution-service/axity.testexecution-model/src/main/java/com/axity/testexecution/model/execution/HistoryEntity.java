package com.axity.testexecution.model.execution;

import com.axity.testexecution.commons.execution.ExecutionTypes.Status;
import com.axity.testexecution.commons.execution.ExecutionTypes.Verdict;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="history",schema="execution") @Getter @Setter
public class HistoryEntity {
  @Id private UUID id;
  @Column(name="execution_id",nullable=false) private UUID executionId;
  private long sequence;
  @Enumerated(EnumType.STRING) @Column(nullable=false,length=24) private Status status;
  @Enumerated(EnumType.STRING) @Column(length=16) private Verdict verdict;
  @Column(name="detail_code",length=80) private String detailCode;
  @Column(name="created_at",nullable=false) private Instant createdAt;
}
