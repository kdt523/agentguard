package io.agentguard.cli;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ScoreBreakdown;
import io.agentguard.core.model.Severity;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;
import tools.jackson.databind.json.JsonMapper;

class RemoteScanClientTest {

  private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
  @TempDir Path dir;
  private WireMockServer wm;
  private Path config;
  private final StringWriter err = new StringWriter();

  @BeforeEach
  void start() throws Exception {
    wm = new WireMockServer(wireMockConfig().dynamicPort());
    wm.start();
    config =
        Files.writeString(
            dir.resolve("mcp.json"),
            "{\"mcpServers\":{\"a\":{\"command\":\"x\",\"env\":{\"K\":\"v\"}}}}");
  }

  @AfterEach
  void stop() {
    wm.stop();
  }

  private RemoteScanClient client(String key) {
    return new RemoteScanClient(wm.baseUrl() + "/", key, Duration.ofMillis(10));
  }

  private void stubCompletedScan() {
    Finding f =
        new Finding(
            "AG-TP-001",
            "MCP03",
            "Hidden instruction",
            Severity.CRITICAL,
            95,
            "a",
            "t",
            null,
            "",
            1);
    ScanResult r =
        new ScanResult(
            ID,
            null,
            null,
            null,
            null,
            List.of(f),
            null,
            null,
            null,
            new ScoreBreakdown(285, "LOW", Map.of()));
    wm.stubFor(
        post("/api/v1/scans")
            .willReturn(
                aResponse()
                    .withStatus(202)
                    .withBody("{\"id\":\"" + ID + "\",\"status\":\"QUEUED\"}")));
    wm.stubFor(
        get("/api/v1/scans/" + ID)
            .inScenario("s")
            .whenScenarioStateIs(Scenario.STARTED)
            .willReturn(aResponse().withBody("{\"status\":\"RUNNING\"}"))
            .willSetStateTo("done"));
    wm.stubFor(
        get("/api/v1/scans/" + ID)
            .inScenario("s")
            .whenScenarioStateIs("done")
            .willReturn(aResponse().withBody("{\"status\":\"COMPLETED\"}")));
    wm.stubFor(
        get("/api/v1/scans/" + ID + "/report.json")
            .willReturn(aResponse().withBody(JsonMapper.builder().build().writeValueAsString(r))));
  }

  @Test
  void scan_postsConfigWithKey_pollsAndReturnsResult() {
    stubCompletedScan();
    ScanRunner.Outcome o = client("secret-key").scan(config, new PrintWriter(err));
    assertThat(o.exitCode()).isZero();
    assertThat(o.result().scanId()).isEqualTo(ID);
    assertThat(o.result().findings()).extracting(Finding::checkId).containsExactly("AG-TP-001");
    wm.verify(
        postRequestedFor(urlEqualTo("/api/v1/scans"))
            .withHeader("X-AgentGuard-Key", equalTo("secret-key"))
            .withRequestBody(matchingJsonPath("$.config.mcpServers.a.command", equalTo("x"))));
  }

  @Test
  void gate_throughServer_usesTheRemoteResult() {
    stubCompletedScan();
    StringWriter out = new StringWriter();
    CommandLine cmd =
        new CommandLine(
            new AgentGuardCli(
                () -> {
                  throw new AssertionError("no local fetch in server mode");
                }));
    cmd.setOut(new PrintWriter(out, true));
    int code =
        cmd.execute(
            "gate",
            "--config",
            config.toString(),
            "--server",
            wm.baseUrl(),
            "--api-key",
            "k",
            "--no-color");
    assertThat(code).isEqualTo(1);
    assertThat(out.toString()).contains("GATE FAILED");
  }

  @Test
  void refusedOrFailedScans_mapToExitCodes() {
    wm.stubFor(
        post("/api/v1/scans")
            .willReturn(
                aResponse()
                    .withStatus(401)
                    .withBody("{\"detail\":\"send header X-AgentGuard-Key\"}")));
    assertThat(client(null).scan(config, new PrintWriter(err, true)).exitCode()).isEqualTo(3);
    assertThat(err.toString()).contains("HTTP 401 send header X-AgentGuard-Key");

    wm.stubFor(post("/api/v1/scans").willReturn(aResponse().withStatus(400).withBody("not json")));
    assertThat(client("k").scan(config, new PrintWriter(err, true)).exitCode()).isEqualTo(2);

    wm.stubFor(
        post("/api/v1/scans")
            .willReturn(aResponse().withStatus(202).withBody("{\"id\":\"" + ID + "\"}")));
    wm.stubFor(
        get("/api/v1/scans/" + ID).willReturn(aResponse().withBody("{\"status\":\"FAILED\"}")));
    assertThat(client("k").scan(config, new PrintWriter(err, true)).exitCode()).isEqualTo(3);
    assertThat(err.toString()).contains("did not complete: FAILED");

    wm.stubFor(get("/api/v1/scans/" + ID).willReturn(aResponse().withStatus(500)));
    assertThat(client("k").scan(config, new PrintWriter(err, true)).exitCode()).isEqualTo(3);

    assertThat(client("k").scan(dir.resolve("missing.json"), new PrintWriter(err, true)).exitCode())
        .isEqualTo(2);
    int port = wm.port();
    wm.stop();
    assertThat(
            new RemoteScanClient("http://localhost:" + port, "k")
                .scan(config, new PrintWriter(err, true))
                .exitCode())
        .isEqualTo(3);
  }
}
