package io.agentguard.app.graph;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.app.PostgresContainerSupport;
import io.agentguard.app.fixtures.FixtureCatalog;
import io.agentguard.app.service.SnapshotService;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.graph.ToxicFlowReport;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.GreedyStep;
import io.agentguard.core.model.McpServerRef;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;

/**
 * The phase-4 gate: the real trifecta fixture servers yield exactly the capabilities, path count
 * and minimum cut recorded in {@code fixtures/expected.yaml}, and greedy step 1 removes 100% of
 * paths.
 */
@Tag("fixtures")
@SpringBootTest
@Import(PostgresContainerSupport.class)
class ToxicFlowIT {

  @Autowired SnapshotService snapshots;
  @Autowired CheckEngine checks;
  @Autowired ToxicFlowAnalyzer analyzer;

  @Test
  void trifectaFixtures_matchExpectedFlowsCutAndCapabilities() {
    JsonNode expected = FixtureCatalog.expected().get("toxic_flows");
    List<McpServerRef> refs =
        expected.get("set").values().stream().map(n -> FixtureCatalog.stdio(n.asString())).toList();
    CaptureResult capture = snapshots.fetchAll(refs);
    assertThat(capture.errors()).isEmpty();
    Map<String, McpServerRef> byKey =
        refs.stream().collect(Collectors.toMap(McpServerRef::key, Function.identity()));

    ToxicFlowReport r =
        analyzer.analyze(capture.snapshots(), byKey, checks.scan(capture.snapshots(), byKey));

    assertThat(capabilities(r))
        .as("capabilities")
        .isEqualTo(expectedCapabilities(Set.copyOf(strings(expected.get("set")))));
    assertThat(r.totalPaths()).isEqualTo(expected.get("expected_path_count").asLong());
    assertThat(r.cut().toolIds())
        .map(FixtureCatalog::withoutPrefix)
        .containsExactlyInAnyOrderElementsOf(strings(expected.get("expected_min_cut")));
    assertThat(r.cut().pathsRemovedFraction()).isEqualTo(1.0);
    assertThat(r.greedy()).first().extracting(GreedyStep::fractionRemoved).isEqualTo(1.0);
    assertThat(r.findings()).hasSize((int) r.totalPaths());
  }

  private static Map<String, Set<String>> capabilities(ToxicFlowReport r) {
    Map<String, Set<String>> out = new TreeMap<>();
    r.tagged()
        .forEach(
            t ->
                out.put(
                    FixtureCatalog.withoutPrefix(t.toolId()),
                    t.capabilities().stream()
                        .map(Enum::name)
                        .collect(Collectors.toCollection(TreeSet::new))));
    return out;
  }

  /** expected.yaml capabilities of the tools of {@code fixtures} (the servers this test scans). */
  private static Map<String, Set<String>> expectedCapabilities(Set<String> fixtures) {
    Map<String, Set<String>> out = new TreeMap<>();
    FixtureCatalog.expected().get("capabilities").properties().stream()
        .filter(e -> fixtures.contains(e.getKey().substring(0, e.getKey().indexOf('/'))))
        .forEach(e -> out.put(e.getKey(), new TreeSet<>(strings(e.getValue()))));
    return out;
  }

  private static List<String> strings(JsonNode array) {
    return array.values().stream().map(JsonNode::asString).toList();
  }
}
