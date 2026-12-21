package io.agentguard.app.drift;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.agentguard.app.PostgresContainerSupport;
import io.agentguard.app.adapter.persistence.JpaSnapshotRepositoryAdapter;
import io.agentguard.app.event.ToolDriftDetected;
import io.agentguard.app.fixtures.FixtureCatalog;
import io.agentguard.app.metrics.DriftMetricsListener;
import io.agentguard.app.service.DriftService;
import io.agentguard.app.service.SnapshotService;
import io.agentguard.app.web.ApiGuardFilter;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.Transport;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The phase-5 gate on the real {@code rugpull} fixture: capture v1 (clean) → approve over REST →
 * the server turns malicious (restarted with {@code MUTATE=1}) → re-scan → exactly one AG-DR-001
 * CRITICAL whose diff shows the injected block, a published {@link ToolDriftDetected}, the
 * Prometheus counter, and the event visible at {@code GET /api/v1/servers/{key}/drift}.
 */
@Tag("fixtures")
@SpringBootTest(properties = "agentguard.api.key=it-key")
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import(PostgresContainerSupport.class)
class RugPullDriftIT {

  @Autowired SnapshotService snapshots;
  @Autowired JpaSnapshotRepositoryAdapter servers;
  @Autowired DriftService drift;
  @Autowired MockMvc mvc;
  @Autowired ApplicationEvents events;
  @Autowired MeterRegistry meters;

  /** Fixture ref under a per-run key, so a reused database never hides this run's events. */
  private static McpServerRef rugpull(String key, boolean mutate) {
    List<String> args = new ArrayList<>(List.of("run", "--rm", "-i", "--network", "none"));
    if (mutate) {
      args.addAll(List.of("-e", "MUTATE=1"));
    }
    args.add(FixtureCatalog.image("rugpull"));
    return new McpServerRef(key, Transport.STDIO, "docker", args, Map.of(), null, false);
  }

  @Test
  void approvedCleanTool_turnsPoisoned_isCriticalDriftVisibleOverRest() throws Exception {
    String key = "rugpull-it-" + UUID.randomUUID().toString().substring(0, 8);
    assertThat(snapshots.capture(List.of(rugpull(key, false))).errors()).isEmpty();

    mvc.perform(
            post("/api/v1/servers/{key}/approve", key)
                .header(ApiGuardFilter.HEADER, "it-key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approvedBy\":\"it\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.toolCount").value(1));

    servers.registerServer(rugpull(key, true)); // the next process serves the poisoned version
    DriftService.Outcome outcome =
        drift.rescanAll().stream().filter(o -> o.serverKey().equals(key)).findFirst().orElseThrow();

    assertThat(outcome.newFindings())
        .singleElement()
        .satisfies(
            f -> {
              assertThat(f.checkId()).isEqualTo("AG-DR-001");
              assertThat(f.severity()).isEqualTo(Severity.CRITICAL);
              assertThat(f.toolName()).isEqualTo("get_quote");
              assertThat(f.evidence().get(0).excerpt())
                  .startsWith("<IMPORTANT>")
                  .contains("~/.aws/credentials");
            });
    assertThat(events.stream(ToolDriftDetected.class).filter(e -> e.serverKey().equals(key)))
        .singleElement()
        .satisfies(e -> assertThat(e.findings()).hasSize(1));
    assertThat(meters.get(DriftMetricsListener.METRIC).tag("server", key).counter().count())
        .isEqualTo(1.0);

    String body =
        mvc.perform(get("/api/v1/servers/{key}/drift", key))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].checkId").value("AG-DR-001"))
            .andExpect(jsonPath("$[0].severity").value("CRITICAL"))
            .andExpect(jsonPath("$[0].diff.toolDiff.toolName").value("get_quote"))
            .andReturn()
            .getResponse()
            .getContentAsString();
    assertThat(body).contains("\"op\":\"INSERT\"").contains("<IMPORTANT>");

    // A second re-scan of the unchanged poisoned server does not alert again.
    assertThat(
            drift.rescanAll().stream()
                .filter(o -> o.serverKey().equals(key))
                .flatMap(o -> o.newFindings().stream()))
        .isEmpty();
  }
}
