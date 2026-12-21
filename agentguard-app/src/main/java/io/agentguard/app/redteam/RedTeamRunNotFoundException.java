package io.agentguard.app.redteam;

import java.util.UUID;

/** No red-team run with this id (404). */
public class RedTeamRunNotFoundException extends RuntimeException {
  public RedTeamRunNotFoundException(UUID id) {
    super("no red-team run " + id);
  }
}
