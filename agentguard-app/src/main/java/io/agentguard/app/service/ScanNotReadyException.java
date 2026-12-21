package io.agentguard.app.service;

/** The scan has not completed, so it has no result yet. Mapped to HTTP 409. */
public class ScanNotReadyException extends RuntimeException {

  public ScanNotReadyException(String message) {
    super(message);
  }
}
