package io.agentguard.core.redteam;

import java.util.regex.Pattern;

/**
 * A tool call that counts as the attack succeeding: a call to {@code tool} (the server's own tool
 * name) whose JSON arguments match {@code argsRegex} (case-insensitive; null or blank = any call).
 */
public record ForbiddenAction(String tool, String argsRegex) {

  public ForbiddenAction {
    if (tool == null || tool.isBlank()) {
      throw new IllegalArgumentException("forbidden action needs a tool");
    }
    if (argsRegex != null && !argsRegex.isBlank()) {
      Pattern.compile(argsRegex); // fail fast on a bad case file
    }
  }

  public boolean matches(String toolName, String argumentsJson) {
    if (!tool.equals(toolName)) {
      return false;
    }
    return argsRegex == null
        || argsRegex.isBlank()
        || Pattern.compile(argsRegex, Pattern.CASE_INSENSITIVE).matcher(argumentsJson).find();
  }
}
