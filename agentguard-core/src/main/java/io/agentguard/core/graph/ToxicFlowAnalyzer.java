package io.agentguard.core.graph;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.capability.TaggedTool;
import io.agentguard.core.model.CutRecommendation;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.GreedyStep;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolSnapshot;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The toxic-flow engine: tag capabilities, build the layered graph, count all paths (DP), enumerate
 * up to the cap (DFS), rank the top K (min-heap), compute the minimum vertex cut (Dinic) and the
 * greedy curve, and emit AG-TF-001 findings. Path risk = product of the role confidences x (0.5 +
 * 0.5 x highest finding severity on the path / 100) x (1.0 if any tool is third-party, else 0.8).
 */
public final class ToxicFlowAnalyzer {

  /** Rule id, OWASP reference and title of toxic-flow findings. */
  public static final String CHECK_ID = ToxicFlowFindings.CHECK_ID;

  public static final String OWASP_REF = ToxicFlowFindings.OWASP_REF;
  public static final String TITLE = ToxicFlowFindings.TITLE;

  private final CapabilityTagger tagger;
  private final FlowSettings settings;

  public ToxicFlowAnalyzer(CapabilityTagger tagger, FlowSettings settings) {
    this.tagger = tagger;
    this.settings = settings;
  }

  /**
   * Analyses the snapshots. {@code servers} tells which servers are third-party (unknown ones count
   * as third-party); {@code findings} are the static-check results used for risk and severity.
   */
  public ToxicFlowReport analyze(
      List<ToolSnapshot> snapshots, Map<String, McpServerRef> servers, List<Finding> findings) {
    List<TaggedTool> tagged = tagger.tagAll(snapshots);
    FlowGraph g = LayeredGraphBuilder.build(tagged, settings.essentialTools()).graph();
    long total = PathCounter.count(g);
    CutRecommendation cut = cut(g, total);
    long after = PathCounter.count(g.without(Set.copyOf(cut.toolIds())));
    PathEnumerator.Result paths = PathEnumerator.enumerate(g, settings.maxPaths());
    Context ctx = new Context(g, servers, findings);
    List<PathRanker.Ranked> top = PathRanker.topK(paths.paths(), ctx::risk, settings.topK());
    List<FlowPath> flows = new ArrayList<>();
    List<Finding> out = new ArrayList<>();
    for (PathRanker.Ranked r : top) {
      List<String> roles = ctx.roles(r.path());
      String narrative = FlowNarrator.narrate(roles.get(0), roles.get(1), roles.get(2));
      flows.add(new FlowPath(collapse(roles), r.risk(), narrative));
      out.add(
          ToxicFlowFindings.of(
              roles, ctx.confidence(r.path()), narrative, ctx::thirdParty, ctx.poisoned, cut));
    }
    List<GreedyStep> greedy = GreedyCut.run(g, settings.greedyBudget(), settings.essentialTools());
    return new ToxicFlowReport(tagged, flows, cut, total, after, paths.truncated(), greedy, out);
  }

  private static CutRecommendation cut(FlowGraph g, long total) {
    if (total == 0) {
      return CutRecommendation.none();
    }
    MinVertexCut.Cut c = MinVertexCut.compute(g);
    Set<String> ids = new LinkedHashSet<>();
    c.vertices().forEach(v -> ids.add(g.vertex(v).toolId()));
    long after = PathCounter.count(g.without(ids));
    return new CutRecommendation(List.copyOf(ids), 1.0 - (double) after / total);
  }

  /** Tool ids of a path with consecutive repeats removed (one tool playing two roles). */
  static List<String> collapse(List<String> roles) {
    List<String> out = new ArrayList<>();
    for (String r : roles) {
      if (out.isEmpty() || !out.get(out.size() - 1).equals(r)) {
        out.add(r);
      }
    }
    return out;
  }

  /** Per-analysis lookups used to score paths. */
  private static final class Context {
    private final FlowGraph g;
    private final Map<String, McpServerRef> servers;
    private final Map<String, Integer> maxSeverity = new HashMap<>();
    private final Set<String> poisoned = new HashSet<>();

    Context(FlowGraph g, Map<String, McpServerRef> servers, List<Finding> findings) {
      this.g = g;
      this.servers = servers;
      for (Finding f : findings) {
        if (f.toolName() == null || f.checkId().startsWith("AG-ENG")) {
          continue;
        }
        String id = f.serverKey() + "/" + f.toolName();
        maxSeverity.merge(id, f.severity().base(), Math::max);
        if (f.checkId().startsWith("AG-TP-") || f.checkId().startsWith("AG-SH-")) {
          poisoned.add(id);
        }
      }
    }

    List<String> roles(int[] path) {
      List<String> out = new ArrayList<>(path.length);
      for (int v : path) {
        out.add(g.vertex(v).toolId());
      }
      return out;
    }

    boolean thirdParty(String toolId) {
      McpServerRef ref = servers.get(toolId.substring(0, toolId.indexOf('/')));
      return ref == null || ref.thirdParty();
    }

    double confidence(int[] path) {
      double c = 1.0;
      for (int v : path) {
        c *= g.vertex(v).confidence();
      }
      return c;
    }

    double risk(int[] path) {
      List<String> roles = roles(path);
      int sev = roles.stream().mapToInt(id -> maxSeverity.getOrDefault(id, 0)).max().orElse(0);
      double third = roles.stream().anyMatch(this::thirdParty) ? 1.0 : 0.8;
      return confidence(path) * (0.5 + 0.5 * sev / 100.0) * third;
    }
  }
}
