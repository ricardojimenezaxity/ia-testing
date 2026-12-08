package com.axity.testmanagement.commons.management;

import java.util.List;

/** Safe, client-facing failures; never include database or uploaded content. */
public class ManagementFailure extends RuntimeException {
  private final int status;
  private final List<InputError> errors;

  public ManagementFailure(int status, String message) {
    this(status, message, List.of());
  }

  public ManagementFailure(int status, String message, List<InputError> errors) {
    super(message);
    this.status = status;
    this.errors = List.copyOf(errors);
  }

  public int status() { return status; }
  public List<InputError> errors() { return errors; }

  public record InputError(String sheet, Integer row, String column, String code, String message) { }
}
