package io.agentguard.app.adapter.sandbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.agentguard.app.config.AgentGuardProperties;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Transport;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SandboxInstallerTest {

  final AgentGuardProperties props = new AgentGuardProperties(null, null, null, null);
  final SandboxReaper reaper = mock(SandboxReaper.class);
  final List<List<String>> started = new ArrayList<>();

  static McpServerRef ref(String version) {
    return new McpServerRef(
        "memory",
        Transport.STDIO,
        "npx",
        List.of("-y", "@modelcontextprotocol/server-memory@" + version),
        Map.of("TOKEN", "secret"),
        null,
        true);
  }

  Process process(boolean finishes) throws InterruptedException {
    Process p = mock(Process.class);
    when(p.getOutputStream()).thenReturn(new ByteArrayOutputStream());
    when(p.waitFor(anyLong(), any())).thenReturn(finishes);
    return p;
  }

  @Test
  void installsOncePerCommand_withNetworkButWithoutSecrets() throws Exception {
    Process p = process(true);
    var installer =
        new SandboxInstaller(
            new SandboxCommandBuilder(props),
            reaper,
            props,
            cmd -> {
              started.add(cmd);
              return p;
            });
    installer.ensureInstalled(ref("2.2.4"));
    installer.ensureInstalled(ref("2.2.4"));
    assertThat(started).hasSize(1);
    assertThat(started.get(0)).contains("bridge").doesNotContain("TOKEN", "secret", "none");
    installer.ensureInstalled(ref("2.2.5")); // a different version is a different install
    assertThat(started).hasSize(2);
    verify(reaper, never()).kill(any());
  }

  @Test
  void timeoutKillsTheContainer_andFailuresToStartAreRetriedLater() throws Exception {
    Process hung = process(false);
    var installer =
        new SandboxInstaller(new SandboxCommandBuilder(props), reaper, props, cmd -> hung);
    installer.ensureInstalled(ref("1"));
    verify(hung).destroyForcibly();
    verify(reaper).kill(startsWith("agentguard-sbx-memory-"));

    int[] calls = {0};
    var broken =
        new SandboxInstaller(
            new SandboxCommandBuilder(props),
            reaper,
            props,
            cmd -> {
              calls[0]++;
              throw new IOException("docker not found");
            });
    broken.ensureInstalled(ref("1"));
    broken.ensureInstalled(ref("1"));
    assertThat(calls[0]).isEqualTo(2);
  }
}
