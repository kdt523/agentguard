package io.agentguard.core.port;

import java.util.List;
import java.util.Map;

/**
 * The model's reply: text and any tool calls it requested. {@code metadata} is opaque provider
 * state (for example Gemini thought signatures) that must be sent back unchanged with this turn.
 */
public record ChatTurn(String text, List<ToolCall> toolCalls, Map<String, Object> metadata) {
  public ChatTurn {
    text = text == null ? "" : text;
    toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
  }

  public ChatTurn(String text, List<ToolCall> toolCalls) {
    this(text, toolCalls, Map.of());
  }
}
