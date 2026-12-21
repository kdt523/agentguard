package io.agentguard.app.adapter.llm;

/** The LLM answered, but not with something usable (truncated or malformed structured output). */
public class LlmOutputException extends RuntimeException {
  public LlmOutputException(String message, Throwable cause) {
    super(message, cause);
  }
}
