package io.agentguard.core.model;

import java.util.List;

/**
 * Toxic-flow totals of a scan: exact path count (DP), paths left after the minimum cut, whether
 * path enumeration hit its cap, and the greedy "remove k tools" curve.
 */
public record FlowMetrics(
    long totalPaths, long pathsAfterCut, boolean truncated, List<GreedyStep> greedy) {

  public FlowMetrics {
    greedy = greedy == null ? List.of() : List.copyOf(greedy);
  }

  /** No toxic paths. */
  public static FlowMetrics none() {
    return new FlowMetrics(0, 0, false, List.of());
  }
}
