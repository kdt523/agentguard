package io.agentguard.core.capability;

import io.agentguard.core.model.ToolDefinition;
import java.util.List;

/** Strategy: derives capability evidence for a tool from one kind of signal. */
public interface TaggingRule {

  /** Evidence found in {@code tool}; empty when the rule has nothing to say. */
  List<CapabilityTag> tag(ToolDefinition tool);
}
