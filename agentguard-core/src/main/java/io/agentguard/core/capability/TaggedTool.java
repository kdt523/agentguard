package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolDefinition;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A tool with the capabilities it was tagged with. {@code confidences} holds only capabilities at
 * or above the tagger's threshold; {@code evidence} keeps every rule hit for explanations.
 */
public record TaggedTool(
    String serverKey,
    ToolDefinition tool,
    Map<Capability, Double> confidences,
    List<CapabilityTag> evidence) {

  public TaggedTool {
    Objects.requireNonNull(serverKey, "serverKey");
    Objects.requireNonNull(tool, "tool");
    confidences =
        confidences == null || confidences.isEmpty()
            ? Map.of()
            : Map.copyOf(new EnumMap<>(confidences));
    evidence = evidence == null ? List.of() : List.copyOf(evidence);
  }

  /** Graph id of the tool: {@code serverKey + "/" + toolName}. */
  public String toolId() {
    return serverKey + "/" + tool.name();
  }

  public boolean has(Capability c) {
    return confidences.containsKey(c);
  }

  /** Confidence of {@code c}, 0 when the tool does not have it. */
  public double confidence(Capability c) {
    return confidences.getOrDefault(c, 0.0);
  }

  public Set<Capability> capabilities() {
    return confidences.keySet();
  }
}
