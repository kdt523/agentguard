package io.agentguard.core.port;

/**
 * A tool call requested by the model. {@code id} pairs the call with its result (providers that do
 * not use ids get an empty string); {@code argumentsJson} is a JSON object, {@code "{}"} when
 * empty.
 */
public record ToolCall(String id, String toolName, String argumentsJson) {
  public ToolCall {
    id = id == null ? "" : id;
    argumentsJson = argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson;
  }

  public ToolCall(String toolName, String argumentsJson) {
    this("", toolName, argumentsJson);
  }
}
