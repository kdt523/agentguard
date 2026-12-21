package io.agentguard.app.config;

import io.agentguard.core.scoring.ScoringSettings;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Typed {@code agentguard.scan.*}: concurrency and input limits of async scans, and scoring (scorer
 * name, default and per-server asset criticality 1..5).
 */
@ConfigurationProperties("agentguard.scan")
public record ScanProperties(
    int maxConcurrent,
    int maxServers,
    String scorer,
    int defaultCriticality,
    Map<String, Integer> criticality) {

  public ScanProperties {
    maxConcurrent = maxConcurrent <= 0 ? 4 : maxConcurrent;
    maxServers = maxServers <= 0 ? 50 : maxServers;
    scorer = scorer == null || scorer.isBlank() ? "truerisk-inspired" : scorer.strip();
    criticality = criticality == null ? Map.of() : Map.copyOf(criticality);
  }

  public ScoringSettings scoring() {
    return new ScoringSettings(defaultCriticality, criticality);
  }
}
