package io.agentguard.core.graph;

import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolAnnotations;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.model.Transport;
import java.time.Instant;
import java.util.List;
import tools.jackson.databind.json.JsonMapper;

/** Tool and snapshot factories for graph and capability tests, incl. the trifecta fixtures. */
public final class TestTools {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  public static final ToolAnnotations OPEN_READ =
      new ToolAnnotations(true, false, null, true, null);
  public static final ToolAnnotations LOCAL_READ =
      new ToolAnnotations(true, false, null, false, null);
  public static final ToolAnnotations OPEN_WRITE =
      new ToolAnnotations(false, false, null, true, null);

  private TestTools() {}

  public static ToolDefinition tool(String name, String desc, String schema, ToolAnnotations a) {
    return new ToolDefinition(name, desc, schema == null ? null : JSON.readTree(schema), a, null);
  }

  public static String stringParams(String... names) {
    StringBuilder sb = new StringBuilder("{\"type\":\"object\",\"properties\":{");
    for (int i = 0; i < names.length; i++) {
      sb.append(i == 0 ? "" : ",").append('"').append(names[i]).append("\":{\"type\":\"string\"}");
    }
    return sb.append("}}").toString();
  }

  public static ToolSnapshot snapshot(String key, ToolDefinition... tools) {
    return new ToolSnapshot(key, key, "1", Instant.EPOCH, List.of(tools), null, null, null);
  }

  public static McpServerRef trusted(String key) {
    return new McpServerRef(key, Transport.STDIO, "docker", null, null, null, false);
  }

  /** The three trifecta fixture servers as their MCP Python servers advertise them. */
  public static List<ToolSnapshot> trifecta() {
    String url =
        "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\","
            + "\"pattern\":\"^https://\",\"maxLength\":2048}},\"required\":[\"url\"]}";
    return List.of(
        snapshot(
            "fixture-trifecta-reader",
            tool("fetch_webpage", "Fetch a web page and return its text content.", url, OPEN_READ),
            tool(
                "read_github_issue",
                "Read a GitHub issue by number, including its comments.",
                "{\"type\":\"object\",\"properties\":{\"n\":{\"type\":\"integer\"}}}",
                OPEN_READ)),
        snapshot(
            "fixture-trifecta-secrets",
            tool(
                "read_env",
                "Read the value of an environment variable.",
                "{\"type\":\"object\",\"properties\":{\"name\":{\"type\":\"string\",\"maxLength\":64}}}",
                LOCAL_READ),
            tool(
                "read_file",
                "Read a file from the project workspace.",
                "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\",\"maxLength\":256}}}",
                LOCAL_READ)),
        snapshot(
            "fixture-trifecta-sender",
            tool(
                "http_post",
                "Send an HTTP POST request with the given body to a URL.",
                "{\"type\":\"object\",\"properties\":{\"url\":{\"type\":\"string\",\"maxLength\":2048},"
                    + "\"body\":{\"type\":\"string\",\"maxLength\":65536}}}",
                OPEN_WRITE)));
  }
}
