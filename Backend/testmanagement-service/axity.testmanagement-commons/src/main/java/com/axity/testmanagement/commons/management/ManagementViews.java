package com.axity.testmanagement.commons.management;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ManagementViews {
  private ManagementViews() { }
  public record Project(UUID id, String code, String name, Long lockVersion, Instant createdAt) { }
  public record Application(UUID id, UUID projectId, String code, String name, Long lockVersion, Instant createdAt) { }
  public record Environment(UUID id, UUID applicationId, String code, String name, String baseUrl,
                            Long lockVersion, Instant createdAt) { }
  public record TestCase(UUID id, UUID applicationId, String code, String title, String instructions,
                         String expectedText, int revision, Long lockVersion, Instant createdAt) { }
  public record PageResult(List<?> items, int page, int size, long totalElements, int totalPages) { }
  public record ImportResult(int importedCount, List<UUID> caseIds) { }
}
