package io.agentguard.core.scan;

import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.graph.ToxicFlowReport;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowMetrics;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ScoreBreakdown;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.scoring.RiskScorer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/**
 * One scan over already-captured snapshots: static checks → drift against approved tools (when a
 * server has pins) → toxic flows (which use the earlier findings for severity) → score. Shared by
 * the app's async scan service and the CLI's local mode.
 */
public final class ScanPipeline {

  /** Findings sorted most severe first, then by id, server and tool, so output is stable. */
  public static final Comparator<Finding> ORDER =
      Comparator.comparingInt(Finding::score)
          .reversed()
          .thenComparing(Finding::checkId)
          .thenComparing(f -> f.serverKey() == null ? "" : f.serverKey())
          .thenComparing(f -> f.toolName() == null ? "" : f.toolName());

  private final CheckEngine checks;
  private final DriftAnalyzer drift;
  private final ToxicFlowAnalyzer flows;
  private final RiskScorer scorer;
  private final ClockPort clock;

  public ScanPipeline(
      CheckEngine checks,
      DriftAnalyzer drift,
      ToxicFlowAnalyzer flows,
      RiskScorer scorer,
      ClockPort clock) {
    this.checks = checks;
    this.drift = drift;
    this.flows = flows;
    this.scorer = scorer;
    this.clock = clock;
  }

  /**
   * Analyses {@code capture}. {@code approved} returns a server's pinned tools (empty when the
   * server was never approved: no drift analysis for it).
   */
  public ScanResult run(
      UUID scanId,
      Instant startedAt,
      CaptureResult capture,
      List<McpServerRef> refs,
      Function<String, Optional<List<ToolDefinition>>> approved) {
    Map<String, McpServerRef> servers = new LinkedHashMap<>();
    refs.forEach(r -> servers.put(r.key(), r));
    List<ToolSnapshot> snapshots = capture.snapshots();

    List<Finding> findings = new ArrayList<>(checks.scan(snapshots, servers));
    for (ToolSnapshot s : snapshots) {
      approved
          .apply(s.serverKey())
          .ifPresent(
              pins ->
                  findings.addAll(drift.analyze(servers.get(s.serverKey()), pins, s).findings()));
    }
    ToxicFlowReport flow = flows.analyze(snapshots, servers, findings);
    findings.addAll(flow.findings());
    findings.sort(ORDER);
    ScoreBreakdown score = scorer.score(findings, servers);
    return new ScanResult(
        scanId,
        startedAt,
        clock.now(),
        snapshots,
        capture.errors(),
        findings,
        flow.flows(),
        flow.cut(),
        new FlowMetrics(flow.totalPaths(), flow.pathsAfterCut(), flow.truncated(), flow.greedy()),
        score);
  }
}
