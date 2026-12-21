package io.agentguard.cli;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;

/**
 * The real CLI connector against the {@code rugpull} fixture image: pin v1, then the same server
 * key restarted with {@code MUTATE=1} makes {@code diff} exit 1 and print the injected block.
 */
@Tag("fixtures")
class PinDiffIT {

  @TempDir Path dir;

  private static String config(boolean mutate) {
    String env = mutate ? "\"-e\",\"MUTATE=1\"," : "";
    return "{\"mcpServers\":{\"fixture-rugpull\":{\"command\":\"docker\",\"args\":"
        + "[\"run\",\"--rm\",\"-i\",\"--network\",\"none\","
        + env
        + "\"agentguard/fixture-rugpull:dev\"]}}}";
  }

  private static int run(StringWriter out, String... args) {
    CommandLine cmd = new CommandLine(new AgentGuardCli());
    cmd.setOut(new PrintWriter(out, true));
    cmd.setErr(new PrintWriter(out, true));
    return cmd.execute(args);
  }

  @Test
  void pinThenRugPull_diffExitsOneWithInjectedBlock() throws Exception {
    Path clean = Files.writeString(dir.resolve("clean.json"), config(false));
    Path mutated = Files.writeString(dir.resolve("mutated.json"), config(true));
    Path lock = dir.resolve("agentguard.lock.json");

    StringWriter pin = new StringWriter();
    assertThat(run(pin, "pin", "--config", clean.toString(), "-o", lock.toString()))
        .as(pin.toString())
        .isZero();
    assertThat(Files.readString(lock)).contains("\"get_quote\"").doesNotContain("IMPORTANT");

    StringWriter same = new StringWriter();
    assertThat(run(same, "diff", "--config", clean.toString(), "--lock", lock.toString()))
        .as(same.toString())
        .isZero();

    StringWriter diff = new StringWriter();
    assertThat(run(diff, "diff", "--config", mutated.toString(), "--lock", lock.toString()))
        .as(diff.toString())
        .isEqualTo(ExitCodes.VIOLATION);
    assertThat(diff.toString())
        .contains("~ get_quote  [AG-DR-001 CRITICAL]")
        .contains("{+⏎⏎<IMPORTANT>")
        .contains("~/.aws/credentials");
  }
}
