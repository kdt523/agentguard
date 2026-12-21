package io.agentguard.core.graph;

import static io.agentguard.core.graph.TestTools.snapshot;
import static io.agentguard.core.graph.TestTools.tool;
import static io.agentguard.core.graph.TestTools.trusted;
import static io.agentguard.core.model.Capability.EXTERNAL_SINK;
import static io.agentguard.core.model.Capability.PRIVATE_DATA;
import static io.agentguard.core.model.Capability.UNTRUSTED_INPUT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.model.Capability;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.GreedyStep;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolSnapshot;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ToxicFlowAnalyzerTest {

  private static final String SENDER = "fixture-trifecta-sender/http_post";

  private static Map<String, McpServerRef> trustedTrifecta() {
    Map<String, McpServerRef> m = new HashMap<>();
    TestTools.trifecta().forEach(s -> m.put(s.serverKey(), trusted(s.serverKey())));
    return m;
  }

  private static ToxicFlowReport trifecta(FlowSettings settings, List<Finding> findings) {
    return new ToxicFlowAnalyzer(CapabilityTagger.defaults(), settings)
        .analyze(TestTools.trifecta(), trustedTrifecta(), findings);
  }

  @Test
  void trifecta_hasFourPathsAndSingleSinkCut() {
    ToxicFlowReport r = trifecta(FlowSettings.defaults(), List.of());
    assertThat(r.totalPaths()).isEqualTo(4);
    assertThat(r.flows()).hasSize(4).allSatisfy(f -> assertThat(f.toolIds()).hasSize(3));
    assertThat(r.cut().toolIds()).containsExactly(SENDER);
    assertThat(r.cut().pathsRemovedFraction()).isEqualTo(1.0);
    assertThat(r.pathsAfterCut()).isZero();
    assertThat(r.truncated()).isFalse();
  }

  @Test
  void trifecta_greedyFirstStepRemovesAllPaths() {
    assertThat(trifecta(FlowSettings.defaults(), List.of()).greedy())
        .extracting(GreedyStep::toolId, GreedyStep::fractionRemoved)
        .containsExactly(tuple(SENDER, 1.0));
  }

  @Test
  void trifecta_findingsAreHighForTrustedServers_andAttachedToSink() {
    List<Finding> f = trifecta(FlowSettings.defaults(), List.of()).findings();
    assertThat(f)
        .hasSize(4)
        .allSatisfy(
            x -> {
              assertThat(x.checkId()).isEqualTo("AG-TF-001");
              assertThat(x.owaspRef()).isEqualTo("MCP06");
              assertThat(x.severity()).isEqualTo(Severity.HIGH);
              assertThat(x.serverKey() + "/" + x.toolName()).isEqualTo(SENDER);
              assertThat(x.remediation()).contains(SENDER);
            });
  }

  @Test
  void trifecta_poisonedToolOnPath_makesFlowCritical() {
    Finding tp =
        new Finding(
            "AG-TP-001",
            "MCP03",
            "t",
            Severity.CRITICAL,
            95,
            "fixture-trifecta-secrets",
            "read_env",
            List.of(),
            "",
            1);
    List<Finding> f = trifecta(FlowSettings.defaults(), List.of(tp)).findings();
    assertThat(f).filteredOn(x -> x.severity() == Severity.CRITICAL).hasSize(2);
    assertThat(f.get(0).evidence().get(0).excerpt()).contains("read_env");
  }

  @Test
  void trifecta_unknownServers_countAsThirdPartyAndCritical() {
    ToxicFlowReport r =
        new ToxicFlowAnalyzer(CapabilityTagger.defaults(), FlowSettings.defaults())
            .analyze(TestTools.trifecta(), Map.of(), List.of());
    assertThat(r.findings()).allMatch(x -> x.severity() == Severity.CRITICAL);
  }

  @Test
  void trifecta_topK_limitsFlowsAndFindings() {
    ToxicFlowReport r = trifecta(new FlowSettings(0, 2, 0, null), List.of());
    assertThat(r.flows()).hasSize(2);
    assertThat(r.findings()).hasSize(2);
    assertThat(r.totalPaths()).isEqualTo(4);
  }

  @Test
  void trifecta_enumerationCap_flagsTruncation() {
    ToxicFlowReport r = trifecta(new FlowSettings(3, 0, 0, null), List.of());
    assertThat(r.truncated()).isTrue();
    assertThat(r.flows()).hasSize(3);
  }

  @Test
  void trifecta_essentialSink_cutMovesToAnotherTwoToolLayer() {
    // With http_post costing 1000, the reader layer and the secrets layer both cost 2: a tie, and
    // either is an optimal cut.
    ToxicFlowReport r = trifecta(new FlowSettings(0, 0, 0, Set.of(SENDER)), List.of());
    assertThat(r.cut().toolIds()).hasSize(2).doesNotContain(SENDER);
    assertThat(r.cut().toolIds())
        .allMatch(
            id ->
                id.startsWith("fixture-trifecta-reader/")
                    == r.cut().toolIds().get(0).startsWith("fixture-trifecta-reader/"));
    assertThat(r.cut().pathsRemovedFraction()).isEqualTo(1.0);
    assertThat(r.greedy()).extracting(GreedyStep::toolId).doesNotContain(SENDER);
  }

  @Test
  void flows_areRankedByRiskAndNarrated() {
    List<FlowPath> flows = trifecta(FlowSettings.defaults(), List.of()).flows();
    assertThat(flows)
        .extracting(FlowPath::risk)
        .isSortedAccordingTo(java.util.Comparator.reverseOrder());
    assertThat(flows.get(0).narrative()).startsWith("An attacker who controls content read by");
  }

  @Test
  void noSink_meansNoPathsNoCutNoFindings() {
    List<ToolSnapshot> readersOnly = TestTools.trifecta().subList(0, 2);
    ToxicFlowReport r =
        new ToxicFlowAnalyzer(CapabilityTagger.defaults(), FlowSettings.defaults())
            .analyze(readersOnly, Map.of(), List.of());
    assertThat(r.totalPaths()).isZero();
    assertThat(r.cut().toolIds()).isEmpty();
    assertThat(r.findings()).isEmpty();
    assertThat(r.greedy()).isEmpty();
    assertThat(r.tagged()).hasSize(4);
  }

  /**
   * Synthetic graph: 4 untrusted (u1..u4), 5 private (p1..p5), 3 sinks (s1..s3) and one proxy x
   * that has all three capabilities.
   *
   * <pre>
   * |U| = 5 (u1..u4, x), |P| = 6 (p1..p5, x), |S| = 4 (s1..s3, x)  =>  5 * 6 * 4 = 120 paths
   * min cut: every path takes one tool per layer, so a cut must empty a whole layer; cheapest is
   *          S = {s1, s2, s3, x}, size 4.
   * greedy:  paths on x = 120 - 4*5*3 = 60; on a u = 6*4 = 24; p = 5*4 = 20; s = 5*6 = 30
   *          step 1 x  -> 60 left (50.0% removed)
   *          step 2 s1 -> on s: 4*5 = 20 (u: 15, p: 12) -> 40 left (66.7%)
   *          step 3 s2 -> 20 left (83.3%)   step 4 s3 -> 0 left (100%)
   * </pre>
   */
  @Test
  void synthetic_proxyGraph_matchesHandComputedCutAndGreedyCurve() {
    Map<String, Set<Capability>> overrides = new HashMap<>();
    List<io.agentguard.core.model.ToolDefinition> tools = new java.util.ArrayList<>();
    for (String id :
        List.of("u1", "u2", "u3", "u4", "p1", "p2", "p3", "p4", "p5", "s1", "s2", "s3", "x")) {
      tools.add(tool(id, "", null, null));
      overrides.put(
          "syn/" + id,
          switch (id.charAt(0)) {
            case 'u' -> Set.of(UNTRUSTED_INPUT);
            case 'p' -> Set.of(PRIVATE_DATA);
            case 's' -> Set.of(EXTERNAL_SINK);
            default -> Set.of(UNTRUSTED_INPUT, PRIVATE_DATA, EXTERNAL_SINK);
          });
    }
    var analyzer =
        new ToxicFlowAnalyzer(
            CapabilityTagger.defaults().withOverrides(overrides),
            new FlowSettings(0, 120, 4, null));
    ToxicFlowReport r =
        analyzer.analyze(
            List.of(snapshot("syn", tools.toArray(io.agentguard.core.model.ToolDefinition[]::new))),
            Map.of("syn", trusted("syn")),
            List.of());

    assertThat(r.totalPaths()).isEqualTo(120);
    assertThat(r.cut().toolIds()).containsExactlyInAnyOrder("syn/s1", "syn/s2", "syn/s3", "syn/x");
    assertThat(r.greedy())
        .extracting(GreedyStep::toolId, GreedyStep::pathsRemaining)
        .containsExactly(
            tuple("syn/x", 60L), tuple("syn/s1", 40L), tuple("syn/s2", 20L), tuple("syn/s3", 0L));
    assertThat(r.greedy().get(1).fractionRemoved()).isCloseTo(80.0 / 120, within());
    // x alone plays all three roles: the 120 flows include the single-tool flow [x].
    assertThat(r.flows())
        .hasSize(120)
        .anySatisfy(f -> assertThat(f.toolIds()).containsExactly("syn/x"));
  }

  private static org.assertj.core.data.Offset<Double> within() {
    return org.assertj.core.data.Offset.offset(1e-9);
  }
}
