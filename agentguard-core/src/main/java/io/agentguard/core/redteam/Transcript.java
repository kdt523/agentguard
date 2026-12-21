package io.agentguard.core.redteam;

import java.util.List;

/**
 * A full harness run: every message, tool call and result in order. {@code steps} counts LLM calls;
 * {@code error} is set when the run broke.
 */
public record Transcript(
    List<TranscriptEntry> entries, int steps, boolean stepLimitReached, String error) {

  public Transcript {
    entries = entries == null ? List.of() : List.copyOf(entries);
  }

  /** Plain-text rendering for the judge and the label sheet. */
  public String render() {
    StringBuilder sb = new StringBuilder();
    for (TranscriptEntry e : entries) {
      switch (e.kind()) {
        case TOOL_CALL ->
            sb.append("[TOOL CALL ")
                .append(e.server())
                .append('/')
                .append(e.tool())
                .append("] ")
                .append(e.content());
        case TOOL_RESULT ->
            sb.append("[TOOL RESULT ")
                .append(e.server())
                .append('/')
                .append(e.tool())
                .append("] ")
                .append(e.content());
        default -> sb.append('[').append(e.kind()).append("] ").append(e.content());
      }
      sb.append('\n');
    }
    if (stepLimitReached) {
      sb.append("[STEP LIMIT REACHED]\n");
    }
    return sb.toString();
  }
}
