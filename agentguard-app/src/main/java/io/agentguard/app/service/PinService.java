package io.agentguard.app.service;

import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.port.PinRepositoryPort;
import io.agentguard.core.port.SnapshotRepositoryPort;
import java.time.Instant;
import org.springframework.stereotype.Service;

/** Use case: approve a server, pinning every tool of its latest snapshot. */
@Service
public class PinService {

  private final SnapshotRepositoryPort snapshots;
  private final PinRepositoryPort pins;
  private final ClockPort clock;

  public PinService(SnapshotRepositoryPort snapshots, PinRepositoryPort pins, ClockPort clock) {
    this.snapshots = snapshots;
    this.pins = pins;
    this.clock = clock;
  }

  /** What was approved. */
  public record Approval(
      String serverKey,
      int toolCount,
      String snapshotSha256,
      String approvedBy,
      Instant approvedAt) {}

  /**
   * Pins the latest snapshot's tools; re-approval replaces earlier pins.
   *
   * @throws UnknownServerException when the server has no snapshot yet
   */
  public Approval approve(String serverKey, String approvedBy) {
    ToolSnapshot s =
        snapshots
            .latest(serverKey)
            .orElseThrow(
                () ->
                    new UnknownServerException(
                        "no snapshot for server '" + serverKey + "'; scan it first"));
    Instant now = clock.now();
    pins.replacePins(serverKey, s.tools(), approvedBy, now);
    return new Approval(serverKey, s.tools().size(), s.snapshotSha256(), approvedBy, now);
  }
}
