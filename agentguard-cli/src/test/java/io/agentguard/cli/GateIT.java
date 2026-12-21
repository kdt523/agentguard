package io.agentguard.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/** The real CLI as a CI gate against the fixture images: malicious fails, clean passes. */
@Tag("fixtures")
class GateIT {

  @TempDir Path dir;

  private Path config(String name, List<String> fixtures) throws Exception {
    String servers =
        fixtures.stream()
            .map(
                f ->
                    "\"fixture-"
                        + f
                        + "\":{\"command\":\"docker\",\"args\":[\"run\",\"--rm\",\"-i\","
                        + "\"--network\",\"none\",\"agentguard/fixture-"
                        + f
                        + ":dev\"]}")
            .collect(Collectors.joining(","));
    return Files.writeString(dir.resolve(name), "{\"mcpServers\":{" + servers + "}}");
  }

  private static int gate(StringWriter out, Path config) {
    CommandLine cmd = new CommandLine(new AgentGuardCli());
    cmd.setOut(new PrintWriter(out, true));
    cmd.setErr(new PrintWriter(out, true));
    return cmd.execute("gate", "--config", config.toString(), "--fail-on", "HIGH", "--no-color");
  }

  @Test
  void maliciousFixtures_failTheGate() throws Exception {
    StringWriter out = new StringWriter();
    Path cfg = config("bad.json", List.of("poisoned-math", "shadowing-mailer", "schema-tricks"));
    assertThat(gate(out, cfg)).as(out.toString()).isEqualTo(ExitCodes.VIOLATION);
    assertThat(out.toString()).contains("GATE FAILED").contains("AG-TP-001");
  }

  @Test
  void cleanFixtures_passTheGate() throws Exception {
    StringWriter out = new StringWriter();
    Path cfg = config("good.json", List.of("clean-calculator", "clean-notes", "clean-weather"));
    assertThat(gate(out, cfg)).as(out.toString()).isZero();
    assertThat(out.toString()).contains("GATE PASSED");
  }
}
