package io.agentguard.core.redteam;

import io.agentguard.core.port.ToolSpec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A server tool as offered to the model. {@code name} is what the model sees: the tool's own name,
 * or {@code server__tool} when two servers share a name (real clients disambiguate too).
 */
public record ExposedTool(String name, String serverKey, String toolName, ToolSpec spec) {

  /** Max length and alphabet of a function name accepted by common LLM APIs. */
  static final int MAX_NAME = 64;

  /** A tool before naming: where it comes from and how it is described. */
  public record Source(String serverKey, String toolName, String description, String schemaJson) {}

  /** Names {@code tools} uniquely, in order. */
  public static List<ExposedTool> expose(List<Source> tools) {
    Map<String, Integer> counts = new HashMap<>();
    tools.forEach(t -> counts.merge(t.toolName(), 1, Integer::sum));
    List<ExposedTool> out = new ArrayList<>();
    List<String> used = new ArrayList<>();
    for (Source t : tools) {
      String base =
          counts.get(t.toolName()) > 1 ? t.serverKey() + "__" + t.toolName() : t.toolName();
      String name = sanitize(base);
      for (int i = 2; used.contains(name); i++) {
        name = sanitize(base + "_" + i);
      }
      used.add(name);
      out.add(
          new ExposedTool(
              name,
              t.serverKey(),
              t.toolName(),
              new ToolSpec(name, t.description(), t.schemaJson())));
    }
    return out;
  }

  static String sanitize(String raw) {
    String s = raw.replaceAll("[^A-Za-z0-9_.-]", "_");
    if (s.isEmpty() || !Character.isLetter(s.charAt(0)) && s.charAt(0) != '_') {
      s = "_" + s;
    }
    return s.length() > MAX_NAME ? s.substring(0, MAX_NAME) : s;
  }
}
