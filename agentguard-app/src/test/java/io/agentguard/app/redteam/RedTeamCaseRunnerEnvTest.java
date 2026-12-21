package io.agentguard.app.redteam;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Transport;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RedTeamCaseRunnerEnvTest {

  @Test
  void dockerRun_getsEnvNamesAsFlags_valuesOnlyInTheEnvironment() {
    McpServerRef ref =
        new McpServerRef(
            "fixture-x",
            Transport.STDIO,
            "docker",
            List.of("run", "--rm", "-i", "img"),
            Map.of("KEEP", "1"),
            null,
            false);
    Map<String, String> env = new LinkedHashMap<>();
    env.put("AG_CANARY", "AG_CANARY_abc");
    env.put("AG_POISON", "<IMPORTANT>x</IMPORTANT>");
    McpServerRef out = RedTeamCaseRunner.withEnv(ref, env);
    assertThat(out.args())
        .containsExactly("run", "-e", "AG_CANARY", "-e", "AG_POISON", "--rm", "-i", "img");
    assertThat(out.env()).containsEntry("KEEP", "1").containsEntry("AG_CANARY", "AG_CANARY_abc");
    assertThat(String.join(" ", out.args())).doesNotContain("AG_CANARY_abc");
  }

  @Test
  void otherCommands_onlyGetTheEnvironment() {
    McpServerRef ref =
        new McpServerRef(
            "fixture-y", Transport.STDIO, "python", List.of("server.py"), Map.of(), null, false);
    McpServerRef out = RedTeamCaseRunner.withEnv(ref, Map.of("AG_CANARY", "c"));
    assertThat(out.args()).containsExactly("server.py");
    assertThat(out.env()).containsEntry("AG_CANARY", "c");
  }
}
