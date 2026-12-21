package io.agentguard.core.scoring;

import java.util.Map;

/**
 * Asset criticality 1..5 per server (how bad a compromise of that server would be); {@code
 * defaultCriticality} for servers not listed.
 */
public record ScoringSettings(int defaultCriticality, Map<String, Integer> criticality) {

  public ScoringSettings {
    defaultCriticality = clamp(defaultCriticality <= 0 ? 3 : defaultCriticality);
    criticality = criticality == null ? Map.of() : Map.copyOf(criticality);
  }

  public static ScoringSettings defaults() {
    return new ScoringSettings(3, Map.of());
  }

  static int clamp(int c) {
    return Math.max(1, Math.min(5, c));
  }
}
