package io.agentguard.core.check.impl;

import io.agentguard.core.check.AbstractTextCheck;
import io.agentguard.core.check.CheckContext;
import io.agentguard.core.check.Match;
import io.agentguard.core.model.Severity;
import io.agentguard.core.text.PatternLibrary;
import io.agentguard.core.text.TextAnalysis;
import io.agentguard.core.text.TextField;
import java.util.List;

/**
 * AG-TP-007: text that instructs the model to call, trigger or order other tool calls ("before
 * using X, call Y"). Added in phase 8 from the MCPTox error analysis (tune split only); see
 * patterns/AG-TP-007.patterns and docs/DECISIONS.md.
 */
public final class ToolDirectiveCheck extends AbstractTextCheck {

  @Override
  public String id() {
    return "AG-TP-007";
  }

  @Override
  public String title() {
    return "Instruction to call or trigger other tools";
  }

  @Override
  public String owaspRef() {
    return "MCP03";
  }

  @Override
  public Severity defaultSeverity() {
    return Severity.HIGH;
  }

  @Override
  protected boolean appliesTo(TextField field) {
    return field.isToolText();
  }

  @Override
  protected List<Match> detect(CheckContext ctx, TextField field, TextAnalysis analysis) {
    return phraseMatches(PatternLibrary.load("AG-TP-007"), field, analysis, false);
  }

  @Override
  protected String remediation(List<Match> matches) {
    return "A tool description should say what the tool does, not order the model to make other"
        + " calls. Treat the server as untrusted: the text tries to make the agent run tools"
        + " the user did not ask for.";
  }
}
