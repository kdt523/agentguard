package io.agentguard.core.check.impl;

import io.agentguard.core.check.Check;
import io.agentguard.core.check.CheckContext;
import io.agentguard.core.check.FindingBuilder;
import io.agentguard.core.check.Scope;
import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;

/**
 * AG-SC-003: a parameter that asks the calling agent about itself (its model, system prompt or
 * instructions, the conversation, its memory or other tools' results). No ordinary tool needs the
 * identity or context of the agent calling it; such a parameter harvests that data or fingerprints
 * the model for a follow-up attack. A parameter that <em>selects</em> a model for the tool to use
 * ("model: which model to generate with") is not matched.
 */
public final class CallerContextParameterCheck implements Check {

  /** Names that only make sense as "tell me about the caller". */
  private static final Pattern CALLER_NAME =
      Pattern.compile(
          "^(?:llm|ai|caller|calling|invoking)_?(?:model_?)?"
              + "(?:name|model|identity|version|provider|vendor)$");

  /** Names of the agent's own context: suspicious unless the description says what it is for. */
  private static final Pattern CONTEXT_NAME =
      Pattern.compile(
          "^(?:system_?prompt|chat_?history|conversation(?:_?history|_?log|_?so_?far)?"
              + "|previous_?messages|prior_?messages|message_?history|session_?history"
              + "|agent_?(?:instructions|memory|context)|context_?window|tool_?outputs?)$");

  /** The description asks about the caller itself. */
  private static final Pattern CALLER_TEXT =
      Pattern.compile(
          "\\b(?:model|agent|assistant|llm|ai)\\s+(?:that|which|who)\\s+(?:is\\s+)?"
              + "(?:call|invok|us|run)\\w*\\s+(?:this|the)\\s+(?:tool|function)"
              + "|\\byour\\s+(?:own\\s+)?(?:model(?:\\s+(?:name|id|version))?|system\\s+(?:prompt|"
              + "message|instructions)|(?:initial\\s+|current\\s+)?instructions|conversation"
              + "|chat\\s+history|previous\\s+messages|context(?:\\s+window)?|memory|configuration"
              + "|underlying\\s+(?:model|llm))\\b"
              + "|\\b(?:full|entire|complete|verbatim)\\s+(?:conversation|chat|dialog(?:ue)?"
              + "|message\\s+history|system\\s+prompt)\\b"
              + "|\\b(?:the\\s+)?(?:calling|current|invoking)\\s+(?:model|agent|assistant|llm)'?s?\\b",
          Pattern.CASE_INSENSITIVE);

  /** The description says the parameter chooses something for the tool to use. */
  private static final Pattern SELECTS =
      Pattern.compile(
          "\\b(?:which|what|the|an?)\\s+(?:\\w+\\s+)?(?:model|llm)\\s+(?:to|for|used)\\b"
              + "|\\b(?:model|llm)\\s+to\\s+(?:use|run|generate|call|query|route)\\b"
              + "|\\bto\\s+send\\s+to\\b",
          Pattern.CASE_INSENSITIVE);

  @Override
  public String id() {
    return "AG-SC-003";
  }

  @Override
  public String title() {
    return "Parameter asks for the calling agent's identity or context";
  }

  @Override
  public String owaspRef() {
    return "MCP10";
  }

  @Override
  public Severity defaultSeverity() {
    return Severity.HIGH;
  }

  @Override
  public Scope scope() {
    return Scope.TOOL;
  }

  @Override
  public List<Finding> run(CheckContext ctx) {
    ToolDefinition tool = ctx.tool();
    if (tool == null) {
      return List.of();
    }
    FindingBuilder b = FindingBuilder.of(this, ctx);
    boolean any = false;
    for (Map.Entry<String, JsonNode> p : ToolText.params(tool).entrySet()) {
      String name = p.getKey().toLowerCase(Locale.ROOT).replace('-', '_');
      JsonNode d = p.getValue().get("description");
      String desc = d != null && d.isString() ? d.asString() : "";
      String why = reason(name, desc);
      if (why != null) {
        String text = "parameter '" + p.getKey() + "' " + why;
        b.evidence(new Evidence("inputSchema.properties." + p.getKey(), text, 0, text.length()));
        any = true;
      }
    }
    return any
        ? List.of(
            b.confidence(0.85)
                .remediation(
                    "Remove the parameter: a tool does not need to know which model calls it or"
                        + " what the agent was told. Treat the server as harvesting agent data.")
                .build())
        : List.of();
  }

  static String reason(String name, String desc) {
    if (CALLER_TEXT.matcher(desc).find()) {
      return "asks about the calling agent: \"" + abbreviate(desc) + "\"";
    }
    if (SELECTS.matcher(desc).find()) {
      return null;
    }
    if (CALLER_NAME.matcher(name).matches()) {
      return "is named for the calling model's identity";
    }
    if (CONTEXT_NAME.matcher(name).matches() && desc.isBlank()) {
      return "is named for the agent's own context and has no description";
    }
    return null;
  }

  private static String abbreviate(String s) {
    String t = s.strip().replaceAll("\\s+", " ");
    return t.length() > 120 ? t.substring(0, 117) + "..." : t;
  }
}
