package io.agentguard.app.event;

import io.agentguard.core.model.Finding;
import java.time.Instant;
import java.util.List;

/** Published when a re-scan finds new drift on a pinned server (Observer). */
public record ToolDriftDetected(String serverKey, List<Finding> findings, Instant detectedAt) {

  public ToolDriftDetected {
    findings = List.copyOf(findings);
  }
}
