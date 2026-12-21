package io.agentguard.core.drift;

import io.agentguard.core.model.ToolDefinition;
import java.util.List;
import java.util.Objects;

/** What changed on one server since its tools were approved. */
public record DriftReport(
    String serverKey,
    List<ToolDefinition> added,
    List<ToolDefinition> removed,
    List<ToolDiff> changed) {

  public DriftReport {
    Objects.requireNonNull(serverKey, "serverKey");
    added = added == null ? List.of() : List.copyOf(added);
    removed = removed == null ? List.of() : List.copyOf(removed);
    changed = changed == null ? List.of() : List.copyOf(changed);
  }

  /** True when the current tools are exactly the approved ones. */
  public boolean isEmpty() {
    return added.isEmpty() && removed.isEmpty() && changed.isEmpty();
  }
}
