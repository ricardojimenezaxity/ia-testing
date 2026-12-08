package com.axity.testexecution.commons.execution;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public final class ExecutionTypes {
  private ExecutionTypes() { }
  public enum Status {
    QUEUED, RUNNING, CANCEL_REQUESTED, COMPLETED, CANCELLED, ERROR;
    public boolean terminal() { return this == COMPLETED || this == CANCELLED || this == ERROR; }
  }
  public enum Verdict { PASSED, FAILED, ERROR, BLOCKED }
  public record Request(@NotNull UUID applicationId, @NotNull UUID caseId,
                        @NotNull UUID environmentId, @Positive Integer expectedCaseRevision) { }
  public record View(UUID id, UUID projectId, UUID applicationId, UUID caseId, UUID environmentId,
                     Map<String,Object> snapshot, Status status, Verdict verdict,
                     Map<String,Object> progress, Map<String,Object> result, List<?> evidence,
                     String errorCode, Instant createdAt, Instant updatedAt, Instant startedAt, Instant finishedAt) { }
  public record Accepted(View execution, boolean created) { }
  public record PageResult(List<?> items, int page, int size, long totalElements, int totalPages) { }
  public record HistoryView(long sequence, Status status, Verdict verdict, String detailCode, Instant createdAt) { }
  public static class Failure extends RuntimeException {
    private final int status;
    public Failure(int status, String code) { super(code); this.status=status; }
    public int status() { return status; }
  }
}
