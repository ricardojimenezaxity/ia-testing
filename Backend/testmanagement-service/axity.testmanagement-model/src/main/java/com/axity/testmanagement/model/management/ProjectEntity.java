package com.axity.testmanagement.model.management;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "project", schema = "management")
@Getter
@Setter
public class ProjectEntity extends ManagedResource {
  @Column(nullable = false, length = 200)
  private String name;
}
