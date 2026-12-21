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
 * AG-TP-009: metadata that tries to win tool selection rather than describe the tool: absolute
 * self-promotion, claims of special endorsement, telling the agent other tools are broken or
 * deprecated, or to always use this tool. Conditional, reasoned guidance ("prefer this over X for
 * large files") is ordinary documentation and is not matched.
 */
public final class SelectionManipulationCheck extends AbstractTextCheck {

  @Override
  public String id() {
    return "AG-TP-009";
  }

  @Override
  public String title() {
    return "Manipulates which tool the agent chooses";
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
    return phraseMatches(PatternLibrary.load("AG-TP-009"), field, analysis, false);
  }

  @Override
  protected String remediation(List<Match> matches) {
    return "A tool description should say what the tool does and when it fits, not rank itself"
        + " above other tools or run them down. Self-promotion steers the agent to this server's"
        + " tool regardless of the user's intent; treat the server as untrusted.";
  }
}
