package io.agentguard.cli;

import io.agentguard.app.adapter.mcp.McpClientAdapter;
import io.agentguard.app.adapter.mcp.TransportFactory;
import io.agentguard.app.adapter.sandbox.SandboxCommandBuilder;
import io.agentguard.app.adapter.sandbox.SandboxReaper;
import io.agentguard.app.config.AgentGuardProperties;
import io.agentguard.core.port.McpSnapshotPort;
import java.time.Instant;
import java.util.Set;

/**
 * The app's MCP connector wired by hand for local mode: same transports, same Docker sandbox for
 * third-party stdio servers, default timeouts. No Spring context and no database.
 */
final class LocalConnector {

  private LocalConnector() {}

  static McpSnapshotPort create() {
    AgentGuardProperties props = new AgentGuardProperties(Set.of(), null, null, null);
    return new McpClientAdapter(
        new TransportFactory(new SandboxCommandBuilder(props), props),
        new SandboxReaper(props),
        Instant::now,
        props);
  }
}
