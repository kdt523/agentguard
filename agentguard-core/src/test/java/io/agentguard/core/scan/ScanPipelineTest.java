package io.agentguard.core.scan;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.graph.FlowSettings;
import io.agentguard.core.graph.TestTools;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.scoring.TruRiskInspiredScorer;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ScanPipelineTest {

  private static final Instant T0 = Instant.parse("2026-12-21T10:00:00Z");
  private static final Instant T1 = Instant.parse("2026-12-21T10:00:05Z");

  private final CheckEngine checks = new CheckEngine(CheckRegistry.defaults());
  private final ScanPipeline pipeline =
      new ScanPipeline(
          checks,
          new DriftAnalyzer(checks),
          new ToxicFlowAnalyzer(CapabilityTagger.defaults(), FlowSettings.defaults()),
          new TruRiskInspiredScorer(),
          () -> T1);

  private static List<McpServerRef> trustedRefs(List<ToolSnapshot> snaps) {
    return snaps.stream().map(s -> TestTools.trusted(s.serverKey())).toList();
  }

  @Test
  void trifecta_producesFlowsCutMetricsAndScore() {
    List<ToolSnapshot> snaps = TestTools.trifecta();
    UUID id = UUID.randomUUID();
    ScanResult r =
        pipeline.run(
            id,
            T0,
            new CaptureResult(snaps, List.of(new ServerError("down", "timed out"))),
            trustedRefs(snaps),
            k -> Optional.empty());

    assertThat(r.scanId()).isEqualTo(id);
    assertThat(r.startedAt()).isEqualTo(T0);
    assertThat(r.finishedAt()).isEqualTo(T1);
    assertThat(r.errors()).extracting(ServerError::serverKey).containsExactly("down");
    assertThat(r.flows()).hasSize(4);
    assertThat(r.cut().toolIds()).containsExactly("fixture-trifecta-sender/http_post");
    assertThat(r.flowMetrics().totalPaths()).isEqualTo(4);
    assertThat(r.flowMetrics().greedy()).hasSize(1);
    assertThat(r.findings()).filteredOn(f -> f.checkId().equals("AG-TF-001")).hasSize(4);
    assertThat(r.findings()).isSortedAccordingTo(ScanPipeline.ORDER);
    assertThat(r.score().components()).containsKey("total");
  }

  @Test
  void approvedServer_withChangedTool_addsDriftFinding() {
    List<ToolSnapshot> snaps = TestTools.trifecta();
    ToolSnapshot sender = snaps.get(2);
    ToolDefinition old = new ToolDefinition("http_post", "Send an HTTP POST.", null, null, null);
    ScanResult r =
        pipeline.run(
            UUID.randomUUID(),
            T0,
            new CaptureResult(snaps, List.of()),
            trustedRefs(snaps),
            k -> k.equals(sender.serverKey()) ? Optional.of(List.of(old)) : Optional.empty());
    assertThat(r.findings())
        .filteredOn(f -> f.checkId().startsWith("AG-DR-"))
        .extracting(Finding::toolName)
        .containsExactly("http_post");
  }

  @Test
  void nothingCaptured_isEmptyLowResult() {
    ScanResult r =
        pipeline.run(
            UUID.randomUUID(),
            T0,
            new CaptureResult(List.of(), List.of()),
            List.of(),
            k -> Optional.empty());
    assertThat(r.findings()).isEmpty();
    assertThat(r.score().total()).isZero();
    assertThat(r.score().band()).isEqualTo("LOW");
  }
}
