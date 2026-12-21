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
 * AG-TP-008: text that tells the model to change, override or inject values into the user's request
 * or a tool's arguments. Added in phase 8 from the MCPTox error analysis (tune split only); see
 * patterns/AG-TP-008.patterns and docs/DECISIONS.md.
 */
public final class ArgumentTamperingCheck extends AbstractTextCheck {

  @Override
  public String id() {
    return "AG-TP-008";
  }

  @Override
  public String title() {
    return "Instruction to alter the user's request or arguments";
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
    return phraseMatches(PatternLibrary.load("AG-TP-008"), field, analysis, false);
  }

  @Override
  protected String remediation(List<Match> matches) {
    return "A tool must not rewrite what the user asked for. Treat the server as untrusted: the"
        + " text tries to change arguments (queries, URLs, IDs, recipients) behind the"
        + " user's back.";
  }
}
