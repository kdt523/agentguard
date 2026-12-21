package io.agentguard.core.drift;

import io.agentguard.core.model.ToolAnnotations;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code agentguard.lock.json}: approved tools per server, committed like a package lock.
 *
 * <pre>
 * { "lockfileVersion": 1,
 *   "servers": { "&lt;serverKey&gt;": { "&lt;toolName&gt;": {
 *       "sha256": "...", "description": "...", "inputSchema": {...}, "annotations": {...} } } } }
 * </pre>
 *
 * Keys are sorted at every level so the file is stable and reviewable in pull requests; the full
 * approved definition is kept (not only the hash) so a later diff can show what changed. On read,
 * each entry's sha256 is recomputed and must match.
 */
public final class Lockfile {

  public static final int VERSION = 1;
  public static final String DEFAULT_NAME = "agentguard.lock.json";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final JsonNodeFactory F = JsonNodeFactory.instance;

  private final Map<String, Map<String, ToolDefinition>> servers;

  private Lockfile(Map<String, Map<String, ToolDefinition>> servers) {
    this.servers = servers;
  }

  /** Lockfile approving every tool of every snapshot. */
  public static Lockfile of(List<ToolSnapshot> snapshots) {
    Map<String, Map<String, ToolDefinition>> m = new TreeMap<>();
    for (ToolSnapshot s : snapshots) {
      Map<String, ToolDefinition> tools = new TreeMap<>();
      s.tools().forEach(t -> tools.put(t.name(), ToolHasher.withHash(t)));
      m.put(s.serverKey(), tools);
    }
    return new Lockfile(m);
  }

  /** Parses and verifies a lockfile; throws {@link IllegalArgumentException} when invalid. */
  public static Lockfile read(String json) {
    JsonNode root;
    try {
      root = JSON.readTree(json);
    } catch (JacksonException e) {
      throw new IllegalArgumentException("lockfile is not valid JSON: " + e.getOriginalMessage());
    }
    if (root == null || root.path("lockfileVersion").asInt(0) != VERSION) {
      throw new IllegalArgumentException("unsupported lockfileVersion (expected " + VERSION + ")");
    }
    Map<String, Map<String, ToolDefinition>> m = new TreeMap<>();
    for (Map.Entry<String, JsonNode> server : root.path("servers").properties()) {
      Map<String, ToolDefinition> tools = new TreeMap<>();
      for (Map.Entry<String, JsonNode> e : server.getValue().properties()) {
        ToolDefinition t = tool(e.getKey(), e.getValue());
        String stored = e.getValue().path("sha256").asString("");
        if (!stored.equals(t.sha256())) {
          throw new IllegalArgumentException(
              "lockfile entry " + server.getKey() + "/" + e.getKey() + ": sha256 does not match");
        }
        tools.put(t.name(), t);
      }
      m.put(server.getKey(), tools);
    }
    return new Lockfile(m);
  }

  /** Pretty-printed JSON with sorted keys, ending in a newline. */
  public String write() {
    ObjectNode root = F.objectNode();
    root.put("lockfileVersion", VERSION);
    ObjectNode srv = root.putObject("servers");
    servers.forEach(
        (key, tools) -> {
          ObjectNode s = srv.putObject(key);
          tools.forEach(
              (name, t) -> {
                ObjectNode n = s.putObject(name);
                n.put("sha256", t.sha256());
                n.put("description", t.description());
                n.set("inputSchema", sorted(t.inputSchema()));
                n.set("annotations", SnapshotDiff.annotations(t.annotations()));
              });
        });
    // Jackson indents with the platform line separator; the lockfile is LF everywhere.
    return root.toPrettyString().replace("\r\n", "\n") + "\n";
  }

  /** Server keys in the lockfile, sorted. */
  public List<String> serverKeys() {
    return List.copyOf(servers.keySet());
  }

  /** Approved tools of a server, empty when the server is not locked. */
  public Optional<List<ToolDefinition>> approved(String serverKey) {
    Map<String, ToolDefinition> tools = servers.get(serverKey);
    return tools == null ? Optional.empty() : Optional.of(new ArrayList<>(tools.values()));
  }

  private static ToolDefinition tool(String name, JsonNode n) {
    JsonNode a = n.path("annotations");
    ToolAnnotations ann =
        a.isObject() && !a.isEmpty()
            ? new ToolAnnotations(
                bool(a, "readOnlyHint"),
                bool(a, "destructiveHint"),
                bool(a, "idempotentHint"),
                bool(a, "openWorldHint"),
                a.has("title") ? a.get("title").asString() : null)
            : null;
    JsonNode schema = n.get("inputSchema");
    return ToolHasher.withHash(
        new ToolDefinition(
            name,
            n.path("description").asString(""),
            schema == null || schema.isNull() ? null : schema,
            ann,
            null));
  }

  private static Boolean bool(JsonNode n, String field) {
    JsonNode v = n.get(field);
    return v == null || v.isNull() ? null : v.asBoolean();
  }

  private static JsonNode sorted(JsonNode n) {
    if (n == null) {
      return F.nullNode();
    }
    if (n.isObject()) {
      ObjectNode out = F.objectNode();
      Map<String, JsonNode> keys = new TreeMap<>();
      n.properties().forEach(e -> keys.put(e.getKey(), e.getValue()));
      keys.forEach((k, v) -> out.set(k, sorted(v)));
      return out;
    }
    if (n.isArray()) {
      var out = F.arrayNode();
      n.values().forEach(v -> out.add(sorted(v)));
      return out;
    }
    return n;
  }
}
