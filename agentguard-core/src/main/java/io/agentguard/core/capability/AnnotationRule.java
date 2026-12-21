package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolAnnotations;
import io.agentguard.core.model.ToolDefinition;
import java.util.List;

/**
 * MCP annotation hints: {@code openWorldHint=true} means the tool talks to the outside world, which
 * is untrusted input when the tool is read-only and a sink when it is not. (The read-only penalty
 * on sink confidence is applied by {@link CapabilityTagger}.)
 */
public final class AnnotationRule implements TaggingRule {

  @Override
  public List<CapabilityTag> tag(ToolDefinition tool) {
    ToolAnnotations a = tool.annotations();
    if (a == null || !Boolean.TRUE.equals(a.openWorldHint())) {
      return List.of();
    }
    if (Boolean.TRUE.equals(a.readOnlyHint())) {
      return List.of(
          new CapabilityTag(
              Capability.UNTRUSTED_INPUT, 0.6, "annotations: openWorldHint and readOnlyHint"));
    }
    if (Boolean.FALSE.equals(a.readOnlyHint())) {
      return List.of(
          new CapabilityTag(
              Capability.EXTERNAL_SINK, 0.55, "annotations: openWorldHint and not read-only"));
    }
    return List.of();
  }
}
