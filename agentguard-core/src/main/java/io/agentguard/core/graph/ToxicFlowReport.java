package io.agentguard.core.graph;

import io.agentguard.core.capability.TaggedTool;
import io.agentguard.core.model.CutRecommendation;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.GreedyStep;
import java.util.List;

/**
 * Result of the toxic-flow analysis: tagged tools, the top-K flows, the minimum cut, exact path
 * totals before and after the cut, whether enumeration was truncated, the greedy curve and the
 * AG-TF-001 findings.
 */
public record ToxicFlowReport(
    List<TaggedTool> tagged,
    List<FlowPath> flows,
    CutRecommendation cut,
    long totalPaths,
    long pathsAfterCut,
    boolean truncated,
    List<GreedyStep> greedy,
    List<Finding> findings) {

  public ToxicFlowReport {
    tagged = List.copyOf(tagged);
    flows = List.copyOf(flows);
    cut = cut == null ? CutRecommendation.none() : cut;
    greedy = List.copyOf(greedy);
    findings = List.copyOf(findings);
  }
}
