package io.agentguard.core.graph;

import java.util.Set;

/**
 * Tunables of the toxic-flow analysis: enumeration cap, how many top paths become findings, the
 * greedy budget, and tools that must not be removed (cut cost {@value
 * LayeredGraphBuilder#ESSENTIAL_COST}).
 */
public record FlowSettings(int maxPaths, int topK, int greedyBudget, Set<String> essentialTools) {
  public FlowSettings {
    maxPaths = maxPaths <= 0 ? PathEnumerator.DEFAULT_MAX_PATHS : maxPaths;
    topK = topK <= 0 ? 20 : topK;
    greedyBudget = greedyBudget <= 0 ? 3 : greedyBudget;
    essentialTools = essentialTools == null ? Set.of() : Set.copyOf(essentialTools);
  }

  public static FlowSettings defaults() {
    return new FlowSettings(0, 0, 0, null);
  }
}
