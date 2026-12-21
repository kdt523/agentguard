package io.agentguard.app.service;

/** The server key is not registered, or has nothing to act on. Mapped to HTTP 404. */
public class UnknownServerException extends RuntimeException {

  public UnknownServerException(String message) {
    super(message);
  }
}
