package io.agentguard.app.service;

/** The submitted config or options are not acceptable. Mapped to HTTP 400. */
public class InvalidScanRequestException extends RuntimeException {

  public InvalidScanRequestException(String message) {
    super(message);
  }
}
