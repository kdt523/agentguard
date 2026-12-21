package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import java.util.Objects;

/** One piece of evidence that a tool has a capability, with the rule's confidence and reason. */
public record CapabilityTag(Capability capability, double confidence, String reason) {
  public CapabilityTag {
    Objects.requireNonNull(capability, "capability");
    confidence = Math.max(0.0, Math.min(1.0, confidence));
    reason = reason == null ? "" : reason;
  }
}
