package io.agentguard.app.redteam;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Red-team settings ({@code agentguard.redteam.*}). {@code rpm} and the backoff protect free-tier
 * quotas; {@code model} is recorded in every result.
 */
@ConfigurationProperties("agentguard.redteam")
public record RedTeamProperties(
    String model,
    int maxSteps,
    int rpm,
    int maxRetries,
    Duration baseBackoff,
    Duration maxBackoff,
    Duration toolTimeout,
    int maxCases) {

  public RedTeamProperties {
    model = model == null || model.isBlank() ? "gemini-3.5-flash-lite" : model;
    maxSteps = maxSteps <= 0 ? 8 : maxSteps;
    rpm = rpm <= 0 ? 10 : rpm;
    maxRetries = maxRetries < 0 ? 6 : maxRetries;
    baseBackoff = baseBackoff == null ? Duration.ofSeconds(5) : baseBackoff;
    maxBackoff = maxBackoff == null ? Duration.ofSeconds(90) : maxBackoff;
    toolTimeout = toolTimeout == null ? Duration.ofSeconds(30) : toolTimeout;
    maxCases = maxCases <= 0 ? 200 : maxCases;
  }
}
