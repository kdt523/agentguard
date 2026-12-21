package io.agentguard.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.agentguard.app.adapter.persistence.FindingEntity;
import io.agentguard.app.adapter.persistence.JpaScanRepositoryAdapter;
import io.agentguard.app.adapter.persistence.ScanEntity;
import io.agentguard.app.config.FlowProperties;
import io.agentguard.app.config.ScanProperties;
import io.agentguard.app.event.ScanCompleted;
import io.agentguard.app.service.ScanViews.ScanOptions;
import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.config.McpConfigParser;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.model.Transport;
import io.agentguard.core.port.PinRepositoryPort;
import io.agentguard.core.scan.RuleCatalog;
import io.agentguard.core.scoring.TruRiskInspiredScorer;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class ScanServiceTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");

  private final SnapshotService snapshots = mock(SnapshotService.class);
  private final JpaScanRepositoryAdapter repo = mock(JpaScanRepositoryAdapter.class);
  private final PinRepositoryPort pins = mock(PinRepositoryPort.class);
  private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
  private final CheckEngine checks = new CheckEngine(CheckRegistry.defaults());
  private final ScanService service =
      new ScanService(
          new McpConfigParser(Set.of()),
          snapshots,
          repo,
          pins,
          checks,
          new DriftAnalyzer(checks),
          CapabilityTagger.defaults(),
          new FlowProperties(0, 0, 0, null, null),
          new TruRiskInspiredScorer(),
          () -> NOW,
          publisher,
          new ScanProperties(1, 2, null, 0, null),
          RuleCatalog.all(CheckRegistry.defaults()));

  @AfterEach
  void stop() {
    service.shutdown();
  }

  private static JsonNode config(String json) {
    return JSON.readTree(json);
  }

  private static final JsonNode ONE =
      config(
          "{\"mcpServers\":{\"srv\":{\"command\":\"npx\",\"args\":[\"pkg\","
              + "\"--token=ghp_abcdefghijklmnopqrstuvwxyz0123456789\"],\"env\":{\"API_KEY\":\"sk-live-secretsecretsecret\"}}}}");

  @Test
  void start_rejectsInvalidRequests() {
    assertThatThrownBy(() -> service.start(config("{}"), null))
        .isInstanceOf(InvalidScanRequestException.class)
        .hasMessageContaining("mcpServers");
    assertThatThrownBy(() -> service.start(config("{\"mcpServers\":{}}"), null))
        .hasMessageContaining("empty");
    assertThatThrownBy(
            () ->
                service.start(
                    config(
                        "{\"mcpServers\":{\"a\":{\"command\":\"x\"},\"b\":{\"command\":\"x\"},\"c\":{\"command\":\"x\"}}}"),
                    null))
        .hasMessageContaining("at most 2 servers");
    assertThatThrownBy(() -> service.start(ONE, new ScanOptions(false, 101)))
        .hasMessageContaining("topK");
    verify(repo, never()).create(any(), any(), any(), any());
  }

  @Test
  void start_storesTargetWithoutSecrets_thenCompletesAsync() {
    ToolDefinition tool = new ToolDefinition("add", "Adds two numbers.", null, null, "h");
    when(snapshots.capture(any()))
        .thenReturn(
            new CaptureResult(
                List.of(new ToolSnapshot("srv", "", "", NOW, List.of(tool), null, null, "s")),
                List.of()));
    when(pins.approvedTools("srv")).thenReturn(List.of());

    UUID id = service.start(ONE, new ScanOptions(false, 5));

    ArgumentCaptor<String> target = ArgumentCaptor.forClass(String.class);
    verify(repo).create(eq(id), target.capture(), anyString(), eq(NOW));
    assertThat(target.getValue())
        .contains("\"envKeys\":[\"API_KEY\"]")
        .contains("--token=[REDACTED]")
        .doesNotContain("sk-live")
        .doesNotContain("ghp_");
    ArgumentCaptor<ScanResult> result = ArgumentCaptor.forClass(ScanResult.class);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> verify(repo).completed(result.capture()));
    verify(repo).running(id, NOW);
    assertThat(result.getValue().scanId()).isEqualTo(id);
    assertThat(result.getValue().snapshots()).hasSize(1);
    verify(publisher)
        .publishEvent(
            new ScanCompleted(
                id,
                "COMPLETED",
                result.getValue().score().total(),
                result.getValue().score().band()));
  }

  @Test
  void failingCapture_marksScanFailed_withRedactedMessage() {
    when(snapshots.capture(any()))
        .thenThrow(new IllegalStateException("boom sk-live-secretsecretsecret"));
    UUID id = service.start(ONE, null);
    ArgumentCaptor<String> msg = ArgumentCaptor.forClass(String.class);
    await()
        .atMost(Duration.ofSeconds(10))
        .untilAsserted(() -> verify(repo).failed(eq(id), eq(NOW), msg.capture()));
    assertThat(msg.getValue()).isEqualTo("IllegalStateException: boom [REDACTED]");
    verify(publisher).publishEvent(new ScanCompleted(id, "FAILED", null, null));
  }

  @Test
  void views_ofStoredScans() {
    UUID id = UUID.randomUUID();
    ScanEntity done = new ScanEntity(id, "{\"mcpServers\":{\"a\":{},\"b\":{}}}", "{}", NOW);
    when(repo.find(id)).thenReturn(Optional.of(done));
    assertThatThrownBy(() -> service.flows(id)).isInstanceOf(ScanNotReadyException.class);
    var view = service.view(id);
    assertThat(view.status()).isEqualTo("QUEUED");
    assertThat(view.servers()).containsExactly("a", "b");
    assertThat(view.band()).isNull();

    ScanResult r =
        new ScanResult(
            id,
            NOW,
            NOW,
            null,
            null,
            List.of(
                new io.agentguard.core.model.Finding(
                    "AG-TP-001", "MCP03", "x", Severity.CRITICAL, 95, "a", "t", null, "", 1)),
            null,
            null,
            null,
            new io.agentguard.core.model.ScoreBreakdown(285, "LOW", Map.of()));
    ScanEntity completed = mock(ScanEntity.class);
    when(completed.getStatus()).thenReturn("COMPLETED");
    when(completed.getTarget()).thenReturn("{\"mcpServers\":{\"a\":{}}}");
    when(completed.getId()).thenReturn(id);
    when(repo.find(id)).thenReturn(Optional.of(completed));
    when(repo.result(id)).thenReturn(Optional.of(r));
    assertThat(service.view(id).findingsBySeverity())
        .containsEntry("CRITICAL", 1L)
        .containsEntry("HIGH", 0L);
    assertThat(service.view(id).band()).isEqualTo("LOW");
    assertThat(service.flows(id).cut().toolIds()).isEmpty();
    assertThat(service.result(id)).isSameAs(r);

    FindingEntity row =
        new FindingEntity(
            id,
            "AG-TP-001",
            "MCP03",
            "CRITICAL",
            95,
            "a",
            "t",
            "[{\"field\":\"description\"}]",
            "fix",
            0.9);
    when(repo.findings(id, "CRITICAL", null, 0, 10))
        .thenReturn(new PageImpl<>(List.of(row), PageRequest.of(0, 10), 1));
    var page = service.findings(id, Severity.CRITICAL, null, 0, 10);
    assertThat(page.totalElements()).isEqualTo(1);
    assertThat(page.content().get(0).title()).isNotBlank();
    assertThat(page.content().get(0).evidence().get(0).get("field").asString())
        .isEqualTo("description");

    UUID missing = UUID.randomUUID();
    when(repo.find(missing)).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.view(missing)).isInstanceOf(ScanNotFoundException.class);
  }

  @Test
  void sanitizedTarget_keepsShapeOnly() {
    var remote =
        new McpServerRef(
            "r",
            Transport.STREAMABLE_HTTP,
            null,
            null,
            null,
            java.net.URI.create("https://h/mcp"),
            true);
    assertThat(ScanService.sanitizedTarget(List.of(remote)))
        .isEqualTo(
            "{\"mcpServers\":{\"r\":{\"transport\":\"STREAMABLE_HTTP\",\"args\":[],\"url\":\"https://h/mcp\",\"envKeys\":[],\"thirdParty\":true}}}");
  }
}
