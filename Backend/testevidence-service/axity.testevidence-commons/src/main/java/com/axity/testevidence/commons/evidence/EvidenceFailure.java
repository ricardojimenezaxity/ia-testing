package com.axity.testevidence.commons.evidence;

/** Safe public error category; never carries external input or infrastructure messages. */
public class EvidenceFailure extends RuntimeException {
  private final int status;
  public EvidenceFailure(int status) { super("Evidence operation failed"); this.status = status; }
  public int status() { return status; }
}
