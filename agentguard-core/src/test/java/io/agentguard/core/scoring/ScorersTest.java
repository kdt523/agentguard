package io.agentguard.core.scoring;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScoreBreakdown;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.Transport;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.jqwik.api.Arbitraries;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.Combinators;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.junit.jupiter.api.Test;

class ScorersTest {

  private static final McpServerRef TRUSTED_STDIO =
      new McpServerRef("a", Transport.STDIO, "python", List.of(), Map.of(), null, false);
  private static final McpServerRef THIRD_PARTY_REMOTE =
      new McpServerRef(
          "b", Transport.STREAMABLE_HTTP, null, List.of(), Map.of(), URI.create("https://x"), true);
  private static final Map<String, McpServerRef> SERVERS =
      Map.of("a", TRUSTED_STDIO, "b", THIRD_PARTY_REMOTE);

  static Finding f(String id, Severity sev, int score, String server) {
    return new Finding(id, "MCP03", "t", sev, score, server, "tool", List.of(), "", 1.0);
  }

  private static ScoreBreakdown tru(Finding... findings) {
    return new TruRiskInspiredScorer().score(List.of(findings), SERVERS);
  }

  @Test
  void singleCritical_onTrustedStdio_is285Low() {
    // criticality 3 × (1.0 × 95 × 1^0.01) = 285
    ScoreBreakdown s = tru(f("AG-TP-001", Severity.CRITICAL, 95, "a"));
    assertThat(s.total()).isEqualTo(285);
    assertThat(s.band()).isEqualTo("LOW");
    assertThat(s.components())
        .containsEntry("server/a", 285)
        .containsEntry("server/a/criticality", 3)
        .containsEntry("server/a/critical", 95)
        .containsEntry("server/a/remote", 0);
  }

  @Test
  void thirdPartyRemoteServer_handComputed() {
    // criticality 3 + 1 (third-party) = 4; remote ×1.2
    // CRITICAL 1.0 × max(100, 90) × 2^0.01 = 100.6955; HIGH 0.6 × 85 = 51; MEDIUM 0.3 × 55 = 16.5;
    // LOW 0.1 × 25 = 2.5. Sum 170.6955 × 4 × 1.2 = 819.34 -> 819 (HIGH)
    Finding[] base = {
      f("AG-TP-001", Severity.CRITICAL, 100, "b"),
      f("AG-TP-002", Severity.CRITICAL, 90, "b"),
      f("AG-PE-001", Severity.HIGH, 85, "b"),
      f("AG-PE-003", Severity.MEDIUM, 55, "b"),
      f("AG-PE-004", Severity.LOW, 25, "b"),
      f("AG-XX-000", Severity.INFO, 5, "b")
    };
    ScoreBreakdown s = tru(base);
    assertThat(s.total()).isEqualTo(819);
    assertThat(s.band()).isEqualTo("HIGH");
    assertThat(s.components())
        .containsEntry("server/b/criticality", 4)
        .containsEntry("server/b/remote", 1)
        .containsEntry("server/b/critical", 101)
        .containsEntry("server/b/high", 51)
        .containsEntry("toxic_flow_component", 0);

    // + 3 CRITICAL toxic flows: 819 + min(200, 150) = 969 (CRITICAL)
    List<Finding> withFlows = new ArrayList<>(List.of(base));
    for (int i = 0; i < 3; i++) {
      withFlows.add(f("AG-TF-001", Severity.CRITICAL, 95, "a"));
    }
    withFlows.add(f("AG-TF-001", Severity.HIGH, 80, "a")); // HIGH flows do not add points
    ScoreBreakdown flows = new TruRiskInspiredScorer().score(withFlows, SERVERS);
    assertThat(flows.total()).isEqualTo(969);
    assertThat(flows.band()).isEqualTo("CRITICAL");
    assertThat(flows.components())
        .containsEntry("critical_toxic_flows", 3)
        .containsEntry("toxic_flow_component", 150)
        .doesNotContainKey("server/a");

    // 5 critical flows cap at 200; the total caps at 1000
    for (int i = 0; i < 2; i++) {
      withFlows.add(f("AG-TF-001", Severity.CRITICAL, 95, "a"));
    }
    assertThat(new TruRiskInspiredScorer().score(withFlows, SERVERS).total()).isEqualTo(1000);
  }

  @Test
  void criticality_overrideAndClamp_andUnknownServerIsThirdParty() {
    var five = new TruRiskInspiredScorer(new ScoringSettings(3, Map.of("a", 5, "b", 5)));
    // trusted a at 5: 5 × 95 = 475; unknown server c: 3 + 1 = 4 → 4 × 95 = 380
    assertThat(five.score(List.of(f("AG-TP-001", Severity.CRITICAL, 95, "a")), SERVERS).total())
        .isEqualTo(475);
    assertThat(
            five.score(List.of(f("AG-TP-001", Severity.CRITICAL, 95, "c")), SERVERS).components())
        .containsEntry("server/c/criticality", 4);
    // b is third-party: 5 + 1 clamps to 5
    assertThat(five.score(List.of(f("AG-TP-001", Severity.LOW, 25, "b")), SERVERS).components())
        .containsEntry("server/b/criticality", 5);
    assertThat(new ScoringSettings(0, null).defaultCriticality()).isEqualTo(3);
    assertThat(new ScoringSettings(9, null).defaultCriticality()).isEqualTo(5);
  }

  @Test
  void engineFailures_andEmptyInput_scoreZero() {
    assertThat(tru().total()).isZero();
    assertThat(tru().band()).isEqualTo("LOW");
    assertThat(tru(f("AG-ENG-000", Severity.CRITICAL, 95, "a")).total()).isZero();
    assertThat(
            new TruRiskInspiredScorer()
                .score(List.of(f("AG-SH-003", Severity.HIGH, 80, null)), SERVERS)
                .components())
        .containsKey("server/(global)");
  }

  @Test
  void bands_atBoundaries() {
    assertThat(List.of(0, 299, 300, 599, 600, 849, 850, 1000).stream().map(RiskScorer::band))
        .containsExactly("LOW", "LOW", "MEDIUM", "MEDIUM", "HIGH", "HIGH", "CRITICAL", "CRITICAL");
  }

  @Test
  void maxSeverity_isTenTimesHighestScore() {
    var s =
        new MaxSeverityScorer()
            .score(
                List.of(f("A", Severity.HIGH, 80, "a"), f("B", Severity.CRITICAL, 95, "a")),
                SERVERS);
    assertThat(s.total()).isEqualTo(950);
    assertThat(s.band()).isEqualTo("CRITICAL");
    assertThat(new MaxSeverityScorer().name()).isEqualTo("max-severity");
    assertThat(new TruRiskInspiredScorer().name()).isEqualTo("truerisk-inspired");
  }

  @Provide
  Arbitrary<Finding> findings() {
    return Combinators.combine(
            Arbitraries.of("AG-TP-001", "AG-PE-002", "AG-TF-001", "AG-ENG-000", "AG-DR-001"),
            Arbitraries.of(Severity.class),
            Arbitraries.integers().between(1, 100),
            Arbitraries.of("a", "b", "c"))
        .as(ScorersTest::f);
  }

  @Property(tries = 500, seed = "6")
  void addingAFinding_neverLowersTheScore(
      @ForAll("findingLists") List<Finding> base, @ForAll("findings") Finding extra) {
    List<Finding> more = new ArrayList<>(base);
    more.add(extra);
    for (RiskScorer s : List.of(new TruRiskInspiredScorer(), new MaxSeverityScorer())) {
      assertThat(s.score(more, SERVERS).total())
          .as(s.name())
          .isGreaterThanOrEqualTo(s.score(base, SERVERS).total());
    }
  }

  @Provide
  Arbitrary<List<Finding>> findingLists() {
    return findings().list().ofMaxSize(15);
  }
}
