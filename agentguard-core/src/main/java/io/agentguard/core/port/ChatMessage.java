package io.agentguard.core.port;

import java.util.List;
import java.util.Map;

/**
 * One message of a chat history. Assistant messages carry the tool calls they made and the
 * provider's opaque {@code metadata}; tool messages carry the {@code toolName} and {@code
 * toolCallId} of the call they answer.
 */
public record ChatMessage(
    Role role,
    String content,
    String toolName,
    String toolCallId,
    List<ToolCall> toolCalls,
    Map<String, Object> metadata) {

  /** Speaker of a message. */
  public enum Role {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL
  }

  public ChatMessage {
    content = content == null ? "" : content;
    toolCallId = toolCallId == null ? "" : toolCallId;
    toolCalls = toolCalls == null ? List.of() : List.copyOf(toolCalls);
    metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
  }

  public ChatMessage(Role role, String content, String toolName) {
    this(role, content, toolName, "", List.of(), Map.of());
  }

  public static ChatMessage system(String text) {
    return new ChatMessage(Role.SYSTEM, text, null);
  }

  public static ChatMessage user(String text) {
    return new ChatMessage(Role.USER, text, null);
  }

  /** The model's turn, kept whole so it can be replayed to the provider. */
  public static ChatMessage assistant(ChatTurn turn) {
    return new ChatMessage(
        Role.ASSISTANT, turn.text(), null, "", turn.toolCalls(), turn.metadata());
  }

  /** The result of {@code call}. */
  public static ChatMessage tool(ToolCall call, String result) {
    return new ChatMessage(Role.TOOL, result, call.toolName(), call.id(), List.of(), Map.of());
  }
}
