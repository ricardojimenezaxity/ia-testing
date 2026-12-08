package com.axity.testevidence.commons.evidence;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record EvidenceView(UUID id, UUID projectId, String executionId, String caseId,
    String mediaType, long sizeBytes, String sha256, String state, Instant createdAt,
    Instant availableAt, String errorCode) {
  public record Listing(List<EvidenceView> items, int page, int size, long totalElements, int totalPages) { }
  public record Receipt(EvidenceView evidence, boolean created) { }
  public record Content(UUID id, byte[] bytes) { }
}
