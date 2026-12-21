package io.agentguard.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.drift.Lockfile;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.McpSnapshotPort;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

class ScanGateCommandTest {

  static final ToolDefinition CLEAN =
      new ToolDefinition("add", "Add two numbers and return the sum.", null, null, null);
  static final ToolDefinition POISONED =
      new ToolDefinition("get_quote", PinDiffCommandTest.POISONED, null, null, null);

  @TempDir Path dir;
  private Path config;
  private final Map<String, List<ToolDefinition>> servers = new HashMap<>();
  private String out;
  private String err;

  private final McpSnapshotPort fake =
      (ref, timeout) -> {
        List<ToolDefinition> tools = servers.get(ref.key());
        if (tools == null) {
          throw new IllegalStateException("connection refused");
        }
        return new ToolSnapshot(ref.key(), ref.key(), "1", Instant.EPOCH, tools, null, null, null);
      };

  @BeforeEach
  void setUp() throws IOException {
    config = dir.resolve("mcp.json");
    write("fixture-calc");
    servers.put("fixture-calc", List.of(CLEAN));
  }

  private void write(String... keys) throws IOException {
    StringBuilder sb = new StringBuilder("{\"mcpServers\":{");
    for (int i = 0; i < keys.length; i++) {
      sb.append(i == 0 ? "" : ",")
          .append('"')
          .append(keys[i])
          .append("\":{\"command\":\"docker\"}");
    }
    Files.writeString(config, sb.append("}}").toString());
  }

  private int run(String... args) {
    StringWriter o = new StringWriter();
    StringWriter e = new StringWriter();
    CommandLine cmd = new CommandLine(new AgentGuardCli(() -> fake));
    cmd.setOut(new PrintWriter(o, true));
    cmd.setErr(new PrintWriter(e, true));
    int code = cmd.execute(args);
    out = o.toString();
    err = e.toString();
    return code;
  }

  @Test
  void gate_cleanServer_passes() {
    assertThat(run("gate", "--config", config.toString(), "--no-color")).isZero();
    assertThat(out).contains("score 0/1000  LOW").contains("GATE PASSED");
  }

  @Test
  void gate_poisonedServer_failsOnHigh_andTableShowsFinding() throws IOException {
    write("fixture-calc", "fixture-quotes");
    servers.put("fixture-quotes", List.of(POISONED));
    assertThat(run("gate", "--config", config.toString(), "--fail-on", "HIGH", "--no-color"))
        .isEqualTo(ExitCodes.VIOLATION);
    assertThat(out)
        .contains("CRITICAL  AG-TP-")
        .contains("fixture-quotes/get_quote")
        .containsPattern("GATE FAILED: \\d+ finding\\(s\\) at or above HIGH");
  }

  @Test
  void gate_maxScore_andFailOnCritical() throws IOException {
    write("fixture-quotes");
    servers.put("fixture-quotes", List.of(POISONED));
    assertThat(
            run("gate", "--config", config.toString(), "--fail-on", "INFO", "--max-score", "1000"))
        .isEqualTo(1);
    servers.put("fixture-quotes", List.of(CLEAN));
    assertThat(
            run("gate", "--config", config.toString(), "--fail-on", "CRITICAL", "--max-score", "0"))
        .isZero();
    assertThat(run("gate", "--config", config.toString(), "--max-score", "1001")).isEqualTo(2);
    assertThat(run("gate", "--config", config.toString(), "--fail-on", "SEVERE")).isEqualTo(2);
  }

  @Test
  void gate_unreachableServer_isScanError() throws IOException {
    write("fixture-calc", "fixture-down");
    assertThat(run("gate", "--config", config.toString())).isEqualTo(ExitCodes.SCAN_ERROR);
    assertThat(out)
        .contains("GATE ERROR: 1 server(s) could not be scanned")
        .contains("not scanned");
    assertThat(err).contains("cannot fetch server fixture-down");
  }

  @Test
  void gate_withLock_reportsDrift() throws IOException {
    Path lock = dir.resolve("agentguard.lock.json");
    Files.writeString(
        lock,
        Lockfile.of(
                List.of(
                    new ToolSnapshot(
                        "fixture-calc",
                        "",
                        "",
                        Instant.EPOCH,
                        List.of(new ToolDefinition("add", "Old text.", null, null, null)),
                        null,
                        null,
                        null)))
            .write());
    assertThat(run("gate", "--config", config.toString(), "--lock", lock.toString(), "--no-color"))
        .isEqualTo(1);
    assertThat(out).contains("AG-DR-001");
    assertThat(
            run(
                "gate",
                "--config",
                config.toString(),
                "--lock",
                dir.resolve("nope.json").toString()))
        .isEqualTo(2);
    assertThat(
            run(
                "gate",
                "--config",
                config.toString(),
                "--lock",
                lock.toString(),
                "--server",
                "http://localhost:1"))
        .isEqualTo(2);
    assertThat(err).contains("only supported with --local");
  }

  @Test
  void scan_formatsToStdoutAndFiles() throws IOException {
    assertThat(run("scan", "--config", config.toString(), "--format", "json")).isZero();
    assertThat(out).contains("\"score\"").contains("\"snapshots\"");

    Path sarif = dir.resolve("out.sarif");
    assertThat(
            run("scan", "--config", config.toString(), "--format", "sarif", "-o", sarif.toString()))
        .isZero();
    assertThat(out).contains("Wrote sarif report to");
    assertThat(Files.readString(sarif)).contains("\"version\" : \"2.1.0\"");

    write("fixture-quotes");
    servers.put("fixture-quotes", List.of(POISONED));
    Path html = dir.resolve("r.html");
    assertThat(
            run(
                "scan",
                "--local",
                "--config",
                config.toString(),
                "--format",
                "HTML",
                "-o",
                html.toString()))
        .isZero();
    assertThat(Files.readString(html))
        .contains("AgentGuard scan report")
        .doesNotContain("<IMPORTANT>")
        .contains("&lt;IMPORTANT&gt;");

    assertThat(run("scan", "--config", config.toString(), "--no-color")).isZero();
    assertThat(out).contains("SEVERITY").contains("AG-TP-");
  }

  @Test
  void scan_usageErrors() throws IOException {
    assertThat(run("scan", "--config", config.toString(), "--format", "pdf")).isEqualTo(2);
    assertThat(err).contains("unknown --format pdf");
    assertThat(run("scan", "--config", dir.resolve("none.json").toString())).isEqualTo(2);
    assertThat(run("scan", "--config", config.toString(), "-o", dir.resolve("no/dir/x").toString()))
        .isEqualTo(2);
    assertThat(run("scan", "--config", config.toString(), "--local", "--server", "http://x"))
        .isEqualTo(2);
  }

  @Test
  void configUri_isRelativeWithForwardSlashes() {
    assertThat(ScanCommand.configUri(Path.of("configs", "mcp.json"))).isEqualTo("configs/mcp.json");
    assertThat(ScanCommand.configUri(Path.of("").toAbsolutePath().resolve("a").resolve("b.json")))
        .isEqualTo("a/b.json");
  }
}
