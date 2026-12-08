package com.axity.testmanagement.model.management;

import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "environment", schema = "management")
@Getter
@Setter
public class EnvironmentEntity extends ManagedResource {
  @Column(name = "application_id", nullable = false, updatable = false)
  private UUID applicationId;
  @Column(nullable = false, length = 200)
  private String name;
  @Column(name = "base_url", nullable = false, length = 2048)
  private String baseUrl;
}
