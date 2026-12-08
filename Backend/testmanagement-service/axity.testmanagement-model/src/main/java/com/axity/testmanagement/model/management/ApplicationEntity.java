package com.axity.testmanagement.model.management;

import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "application", schema = "management")
@Getter
@Setter
public class ApplicationEntity extends ManagedResource {
  @Column(name = "project_id", nullable = false, updatable = false)
  private UUID projectId;
  @Column(nullable = false, length = 200)
  private String name;
}
