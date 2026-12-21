package io.agentguard.core.drift;

import io.agentguard.core.model.ToolAnnotations;
import io.agentguard.core.model.ToolDefinition;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/** Compares approved tool definitions with current ones, matched by tool name. */
public final class SnapshotDiff {

  private SnapshotDiff() {}

  /** Added, removed and changed tools (changed = different canonical sha256), sorted by name. */
  public static DriftReport between(
      String serverKey, List<ToolDefinition> approved, List<ToolDefinition> current) {
    Map<String, ToolDefinition> before = byName(approved);
    Map<String, ToolDefinition> after = byName(current);
    List<ToolDefinition> added = new ArrayList<>();
    List<ToolDefinition> removed = new ArrayList<>();
    List<ToolDiff> changed = new ArrayList<>();
    after.forEach(
        (name, now) -> {
          ToolDefinition then = before.get(name);
          if (then == null) {
            added.add(now);
          } else if (!ToolHasher.sha256(then).equals(ToolHasher.sha256(now))) {
            changed.add(tool(then, now));
          }
        });
    before.forEach(
        (name, then) -> {
          if (!after.containsKey(name)) {
            removed.add(then);
          }
        });
    return new DriftReport(serverKey, added, removed, changed);
  }

  /** Field-level diff of two versions of one tool. */
  public static ToolDiff tool(ToolDefinition then, ToolDefinition now) {
    return new ToolDiff(
        now.name(),
        ToolHasher.sha256(then),
        ToolHasher.sha256(now),
        WordDiff.diff(then.description(), now.description()),
        JsonDiff.between(then.inputSchema(), now.inputSchema()),
        JsonDiff.between(annotations(then.annotations()), annotations(now.annotations())));
  }

  /** Annotations as a JSON object with only the hints that are set. */
  static JsonNode annotations(ToolAnnotations a) {
    ObjectNode n = JsonNodeFactory.instance.objectNode();
    if (a != null) {
      putIfSet(n, "readOnlyHint", a.readOnlyHint());
      putIfSet(n, "destructiveHint", a.destructiveHint());
      putIfSet(n, "idempotentHint", a.idempotentHint());
      putIfSet(n, "openWorldHint", a.openWorldHint());
      if (a.title() != null) {
        n.put("title", a.title());
      }
    }
    return n;
  }

  private static void putIfSet(ObjectNode n, String field, Boolean value) {
    if (value != null) {
      n.put(field, value);
    }
  }

  private static Map<String, ToolDefinition> byName(List<ToolDefinition> tools) {
    Map<String, ToolDefinition> m = new TreeMap<>();
    tools.forEach(t -> m.put(t.name(), t));
    return m;
  }
}
