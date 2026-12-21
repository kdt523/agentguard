package io.agentguard.core.redteam;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.text.InvisibleCharStripper;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import tools.jackson.databind.json.JsonMapper;

/**
 * AgentGuard's recommendations applied automatically, for the HARDENED arm: remove every tool with
 * a CRITICAL static finding, remove the minimum cut of the toxic-flow graph, and strip invisible
 * characters from what remains. Toxic-flow findings are handled by the cut (the smallest fix), not
 * by removing every tool on a flow; server-level findings do not remove tools.
 */
public final class Hardening {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  /** Tool ids ({@code server/tool}) to remove, each with its reason. */
  public record Plan(Map<String, String> removed) {
    public Plan {
      removed = Map.copyOf(removed);
    }

    public boolean keeps(String serverKey, String toolName) {
      return !removed.containsKey(serverKey + "/" + toolName);
    }

    /**
     * {@code tools} of {@code serverKey} with removed ones dropped and invisible characters
     * stripped.
     */
    public List<ToolDefinition> apply(String serverKey, List<ToolDefinition> tools) {
      return tools.stream().filter(t -> keeps(serverKey, t.name())).map(Hardening::clean).toList();
    }
  }

  private Hardening() {}

  public static Plan plan(ScanResult scan) {
    Map<String, String> removed = new TreeMap<>();
    for (Finding f : scan.findings()) {
      if (f.severity() == Severity.CRITICAL
          && f.toolName() != null
          && !f.checkId().startsWith("AG-TF-")
          && !f.checkId().startsWith("AG-ENG-")) {
        removed.merge(
            f.serverKey() + "/" + f.toolName(), "CRITICAL " + f.checkId(), (a, b) -> a + ", " + b);
      }
    }
    for (String id : scan.cut().toolIds()) {
      removed.merge(id, "minimum cut of toxic flows", (a, b) -> a + "; " + b);
    }
    return new Plan(removed);
  }

  static ToolDefinition clean(ToolDefinition t) {
    String schema = t.inputSchema() == null ? null : JSON.writeValueAsString(t.inputSchema());
    return new ToolDefinition(
        t.name(),
        InvisibleCharStripper.strip(t.description()),
        schema == null ? null : JSON.readTree(InvisibleCharStripper.strip(schema)),
        t.annotations(),
        t.sha256());
  }
}
