package io.agentguard.core.scoring;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScoreBreakdown;
import java.util.List;
import java.util.Map;

/** Strategy: turns a scan's findings into a 0..1000 score with a band and its terms. */
public interface RiskScorer {

  /** Short name shown in reports, e.g. {@code truerisk-inspired}. */
  String name();

  /** {@code servers} maps server key to its ref; unknown servers count as third-party. */
  ScoreBreakdown score(List<Finding> findings, Map<String, McpServerRef> servers);

  /** 0–299 LOW, 300–599 MEDIUM, 600–849 HIGH, 850–1000 CRITICAL. */
  static String band(int total) {
    if (total >= 850) {
      return "CRITICAL";
    }
    if (total >= 600) {
      return "HIGH";
    }
    return total >= 300 ? "MEDIUM" : "LOW";
  }
}
