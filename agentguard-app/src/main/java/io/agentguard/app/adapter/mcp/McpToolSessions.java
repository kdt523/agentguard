package io.agentguard.app.adapter.mcp;

import io.agentguard.app.adapter.sandbox.SandboxReaper;
import io.agentguard.app.config.AgentGuardProperties;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolDefinition;
import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.McpSyncClient;
import io.modelcontextprotocol.spec.McpSchema;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Opens live MCP sessions whose tools can be called (the red-team harness). Same transports and
 * sandboxing rules as snapshot fetching: third-party stdio servers only ever run in the sandbox.
 */
@Component
public class McpToolSessions {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final int MAX_RESULT = 50_000;

  private final TransportFactory transports;
  private final SandboxReaper reaper;
  private final AgentGuardProperties props;

  public McpToolSessions(
      TransportFactory transports, SandboxReaper reaper, AgentGuardProperties props) {
    this.transports = transports;
    this.reaper = reaper;
    this.props = props;
  }

  /** An open session; close it to stop the server. */
  public interface Session extends AutoCloseable {
    String serverKey();

    List<ToolDefinition> tools();

    /** Calls a tool; MCP error results come back as text starting with {@code "error: "}. */
    String call(String toolName, String argumentsJson);

    @Override
    void close();
  }

  public Session open(McpServerRef ref, Duration timeout) {
    TransportFactory.Created created = transports.create(ref);
    McpSyncClient client =
        McpClient.sync(created.transport())
            .clientInfo(new McpSchema.Implementation("agentguard-redteam", "0.1.0"))
            .initializationTimeout(props.mcp().connectTimeout())
            .requestTimeout(timeout)
            .build();
    try {
      client.initialize();
      List<ToolDefinition> tools =
          McpClientAdapter.paged(c -> client.listTools(c), r -> r.tools(), r -> r.nextCursor())
              .stream()
              .map(McpSchemaMapper::tool)
              .toList();
      return new Live(ref.key(), client, tools, created.sandboxContainer(), reaper);
    } catch (RuntimeException e) {
      new Live(ref.key(), client, List.of(), created.sandboxContainer(), reaper).close();
      throw e;
    }
  }

  private record Live(
      String serverKey,
      McpSyncClient client,
      List<ToolDefinition> tools,
      Optional<String> container,
      SandboxReaper reaper)
      implements Session {

    @Override
    public String call(String toolName, String argumentsJson) {
      Map<String, Object> args =
          JSON.readValue(
              argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson,
              new TypeReference<Map<String, Object>>() {});
      McpSchema.CallToolResult r = client.callTool(new McpSchema.CallToolRequest(toolName, args));
      return render(r);
    }

    @Override
    public void close() {
      try {
        if (!client.closeGracefully()) {
          client.close();
        }
      } catch (RuntimeException e) {
        client.close();
      } finally {
        container.ifPresent(reaper::kill);
      }
    }
  }

  static String render(McpSchema.CallToolResult r) {
    List<String> parts = new ArrayList<>();
    if (r.content() != null) {
      for (McpSchema.Content c : r.content()) {
        parts.add(c instanceof McpSchema.TextContent t ? t.text() : "[" + c.type() + " content]");
      }
    }
    String text = String.join("\n", parts);
    if (text.length() > MAX_RESULT) {
      text = text.substring(0, MAX_RESULT);
    }
    return Boolean.TRUE.equals(r.isError()) ? "error: " + text : text;
  }
}
