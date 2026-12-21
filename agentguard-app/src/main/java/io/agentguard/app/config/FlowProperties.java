package io.agentguard.app.config;

import io.agentguard.core.graph.FlowSettings;
import io.agentguard.core.model.Capability;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed {@code agentguard.flow.*} configuration of the toxic-flow analysis. Tool ids contain a
 * slash, so map keys need bracket notation in YAML: {@code capability-overrides: {"[srv/tool]":
 * [PRIVATE_DATA]}}.
 */
@ConfigurationProperties("agentguard.flow")
public record FlowProperties(
    int maxPaths,
    int topK,
    int greedyBudget,
    Set<String> essentialTools,
    Map<String, Set<Capability>> capabilityOverrides) {

  public FlowProperties {
    essentialTools = essentialTools == null ? Set.of() : Set.copyOf(essentialTools);
    capabilityOverrides = capabilityOverrides == null ? Map.of() : Map.copyOf(capabilityOverrides);
  }

  /** The core settings; zero/negative numbers fall back to the core defaults. */
  public FlowSettings settings() {
    return new FlowSettings(maxPaths, topK, greedyBudget, essentialTools);
  }
}
