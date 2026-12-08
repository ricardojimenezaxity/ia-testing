package com.axity.testmanagement.model.management;

import java.util.UUID;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

@Entity
@Table(name = "test_case", schema = "management")
@Getter
@Setter
public class TestCaseEntity extends ManagedResource {
  @Column(name = "application_id", nullable = false, updatable = false)
  private UUID applicationId;
  @Column(nullable = false, length = 200)
  private String title;
  @Column(nullable = false, columnDefinition = "text")
  private String instructions;
  @Column(name = "expected_text", nullable = false, columnDefinition = "text")
  private String expectedText;
  @Column(nullable = false)
  private int revision = 1;
}
