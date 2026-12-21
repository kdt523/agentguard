package io.agentguard.app.service;

import java.util.UUID;

/** No scan with this id. Mapped to HTTP 404. */
public class ScanNotFoundException extends RuntimeException {

  public ScanNotFoundException(UUID id) {
    super("no scan " + id);
  }
}
