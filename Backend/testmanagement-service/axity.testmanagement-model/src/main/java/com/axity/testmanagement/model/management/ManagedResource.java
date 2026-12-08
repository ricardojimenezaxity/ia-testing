package com.axity.testmanagement.model.management;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@MappedSuperclass
@Getter
@Setter
public abstract class ManagedResource {
  @Id
  @Column(nullable = false)
  private UUID id = UUID.randomUUID();
  @Column(nullable = false, length = 80)
  private String code;
  @Version
  @Column(name = "lock_version", nullable = false)
  private Long lockVersion;
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();
}
