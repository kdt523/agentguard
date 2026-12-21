package io.agentguard.core.graph;

import io.agentguard.core.model.GreedyStep;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Budgeted cut for when only k tools may be removed: repeatedly remove the tool lying on the most
 * remaining paths. Paths through a vertex are {@code forward * backward} from {@link PathCounter};
 * a tool with copies in several layers would be double-counted that way (a path may visit two of
 * its copies), so for those the exact number is taken as {@code total - count(graph without tool)}.
 * Greedy is not optimal in general; {@link MinVertexCut} gives the optimum, this gives the curve
 * "removing the first k tools removes X% of paths".
 */
public final class GreedyCut {

  private GreedyCut() {}

  /** Up to {@code budget} steps, stopping early when no paths remain; never removes excluded. */
  public static List<GreedyStep> run(FlowGraph g, int budget, Set<String> excluded) {
    long total = PathCounter.count(g);
    List<GreedyStep> steps = new ArrayList<>();
    Set<String> removed = new LinkedHashSet<>();
    FlowGraph current = g;
    long remaining = total;
    while (steps.size() < budget && remaining > 0) {
      String best = mostCentral(current, remaining, removed, excluded);
      if (best == null) {
        break;
      }
      removed.add(best);
      current = g.without(removed);
      remaining = PathCounter.count(current);
      steps.add(new GreedyStep(best, remaining, 1.0 - (double) remaining / total));
    }
    return steps;
  }

  private static String mostCentral(
      FlowGraph g, long total, Set<String> removed, Set<String> excluded) {
    long[] through = PathCounter.through(g);
    Map<String, List<Integer>> copies = new HashMap<>();
    for (int v = 2; v < g.size(); v++) {
      copies.computeIfAbsent(g.vertex(v).toolId(), k -> new ArrayList<>()).add(v);
    }
    String best = null;
    long bestPaths = 0;
    for (String tool : new TreeSet<>(copies.keySet())) {
      if (removed.contains(tool) || excluded.contains(tool)) {
        continue;
      }
      List<Integer> vs = copies.get(tool);
      long onTool =
          vs.size() == 1 ? through[vs.get(0)] : total - PathCounter.count(g.without(Set.of(tool)));
      if (onTool > bestPaths) {
        best = tool;
        bestPaths = onTool;
      }
    }
    return best;
  }
}
