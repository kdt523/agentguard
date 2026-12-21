package io.agentguard.cli;

import io.agentguard.app.adapter.mcp.McpClientAdapter;
import io.agentguard.app.adapter.mcp.TransportFactory;
import io.agentguard.app.adapter.sandbox.SandboxCommandBuilder;
import io.agentguard.app.adapter.sandbox.SandboxInstaller;
import io.agentguard.app.adapter.sandbox.SandboxReaper;
import io.agentguard.app.config.AgentGuardProperties;
import io.agentguard.core.port.McpSnapshotPort;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * The app's MCP connector wired by hand for local mode: same transports, same Docker sandbox for
 * third-party stdio servers, default timeouts. No Spring context and no database. Third-party
 * remote servers are refused unless their host is listed in {@code AG_ALLOWED_HOSTS}
 * (comma-separated), the local-mode counterpart of {@code agentguard.remote.allowed-hosts}.
 */
final class LocalConnector {

  private LocalConnector() {}

  static McpSnapshotPort create() {
    return create(System.getenv("AG_ALLOWED_HOSTS"));
  }

  static McpSnapshotPort create(String allowedHosts) {
    AgentGuardProperties props =
        new AgentGuardProperties(
            Set.of(), null, null, new AgentGuardProperties.Remote(hosts(allowedHosts)));
    SandboxCommandBuilder builder = new SandboxCommandBuilder(props);
    SandboxReaper reaper = new SandboxReaper(props);
    return new McpClientAdapter(
        new TransportFactory(builder, props, new SandboxInstaller(builder, reaper, props)),
        reaper,
        Instant::now,
        props);
  }

  static List<String> hosts(String csv) {
    return csv == null
        ? List.of()
        : Arrays.stream(csv.split(",")).map(String::strip).filter(h -> !h.isEmpty()).toList();
  }
}
