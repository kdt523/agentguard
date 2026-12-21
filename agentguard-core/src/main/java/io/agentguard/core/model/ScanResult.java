package io.agentguard.core.model;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Complete outcome of one scan: what was fetched (and what failed), every finding (static checks,
 * toxic flows, drift), the top toxic flows with the minimum cut and flow metrics, and the score.
 */
public record ScanResult(
    UUID scanId,
    Instant startedAt,
    Instant finishedAt,
    List<ToolSnapshot> snapshots,
    List<ServerError> errors,
    List<Finding> findings,
    List<FlowPath> flows,
    CutRecommendation cut,
    FlowMetrics flowMetrics,
    ScoreBreakdown score) {

  public ScanResult {
    snapshots = snapshots == null ? List.of() : List.copyOf(snapshots);
    errors = errors == null ? List.of() : List.copyOf(errors);
    findings = findings == null ? List.of() : List.copyOf(findings);
    flows = flows == null ? List.of() : List.copyOf(flows);
    cut = cut == null ? CutRecommendation.none() : cut;
    flowMetrics = flowMetrics == null ? FlowMetrics.none() : flowMetrics;
  }

  /** Number of findings at {@code severity}. */
  public long count(Severity severity) {
    return findings.stream().filter(f -> f.severity() == severity).count();
  }
}
