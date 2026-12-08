package com.axity.testexecution.model.execution;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.util.UUID;

@Entity @Table(name="outbox",schema="execution") @Getter @Setter
public class OutboxEntity {
  @Id private UUID id;
  @Column(name="execution_id",nullable=false) private UUID executionId;
  @Column(name="project_id",nullable=false) private UUID projectId;
  @Column(name="schema_version",nullable=false) private int schemaVersion=1;
  private boolean published;
  @Column(name="created_at",nullable=false) private Instant createdAt;
  @Column(name="published_at") private Instant publishedAt;
  private int attempts;
}
