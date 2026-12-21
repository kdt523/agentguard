package io.agentguard.core.scoring;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScoreBreakdown;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Baseline for comparison: total = highest finding score × 10 (capped at 1000). */
public final class MaxSeverityScorer implements RiskScorer {

  @Override
  public String name() {
    return "max-severity";
  }

  @Override
  public ScoreBreakdown score(List<Finding> findings, Map<String, McpServerRef> servers) {
    int max = findings.stream().mapToInt(Finding::score).max().orElse(0);
    int total = Math.min(1000, max * 10);
    Map<String, Integer> c = new TreeMap<>();
    c.put("max_finding_score", max);
    c.put("total", total);
    return new ScoreBreakdown(total, RiskScorer.band(total), c);
  }
}
