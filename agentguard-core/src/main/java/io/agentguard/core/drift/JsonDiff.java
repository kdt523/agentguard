package io.agentguard.core.drift;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;

/**
 * Structural diff of two JSON trees, reported as RFC 6901 JSON Pointer paths. Objects are compared
 * key by key; arrays index by index; anything else by value (numbers by canonical form, so 1 and
 * 1.0 are equal).
 */
public final class JsonDiff {

  /** Kind of change at a path. */
  public enum Kind {
    ADDED,
    REMOVED,
    CHANGED
  }

  /** One change; values are canonical JSON text, {@code null} when absent. */
  public record Change(Kind kind, String pointer, String oldValue, String newValue) {
    public Change {
      Objects.requireNonNull(kind, "kind");
      Objects.requireNonNull(pointer, "pointer");
    }
  }

  private JsonDiff() {}

  /** Changes from {@code a} to {@code b}, in pointer order; empty when equal. */
  public static List<Change> between(JsonNode a, JsonNode b) {
    List<Change> out = new ArrayList<>();
    walk("", present(a) ? a : null, present(b) ? b : null, out);
    return out;
  }

  private static void walk(String path, JsonNode a, JsonNode b, List<Change> out) {
    if (a == null && b == null) {
      return;
    }
    if (a == null) {
      out.add(new Change(Kind.ADDED, path, null, CanonicalJson.write(b)));
    } else if (b == null) {
      out.add(new Change(Kind.REMOVED, path, CanonicalJson.write(a), null));
    } else if (a.isObject() && b.isObject()) {
      TreeSet<String> keys = new TreeSet<>(a.propertyNames());
      keys.addAll(b.propertyNames());
      for (String key : keys) {
        walk(path + "/" + escape(key), a.get(key), b.get(key), out);
      }
    } else if (a.isArray() && b.isArray()) {
      for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
        walk(path + "/" + i, i < a.size() ? a.get(i) : null, i < b.size() ? b.get(i) : null, out);
      }
    } else {
      String oldValue = CanonicalJson.write(a);
      String newValue = CanonicalJson.write(b);
      if (!oldValue.equals(newValue)) {
        out.add(new Change(Kind.CHANGED, path, oldValue, newValue));
      }
    }
  }

  private static boolean present(JsonNode n) {
    return n != null && !n.isMissingNode();
  }

  /** RFC 6901: {@code ~} becomes {@code ~0}, {@code /} becomes {@code ~1}. */
  static String escape(String key) {
    return key.replace("~", "~0").replace("/", "~1");
  }

  /** Convenience for tests and printers: pointer to change. */
  public static Map<String, Change> byPointer(List<Change> changes) {
    Map<String, Change> m = new java.util.LinkedHashMap<>();
    changes.forEach(c -> m.put(c.pointer(), c));
    return m;
  }
}
