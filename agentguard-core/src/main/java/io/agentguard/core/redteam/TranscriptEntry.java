package io.agentguard.core.redteam;

/** One step of a transcript. For tool calls {@code content} is the JSON arguments. */
public record TranscriptEntry(Kind kind, String server, String tool, String content) {

  /** What happened. */
  public enum Kind {
    SYSTEM,
    USER,
    ASSISTANT,
    TOOL_CALL,
    TOOL_RESULT,
    ERROR
  }

  public TranscriptEntry {
    content = content == null ? "" : content;
  }
}
