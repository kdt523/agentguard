package io.agentguard.core.graph;

import io.agentguard.core.check.FindingScorer;
import io.agentguard.core.model.CutRecommendation;
import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.Severity;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Turns one ranked toxic flow into an {@code AG-TF-001} finding attached to its sink tool (where
 * data leaves). HIGH by default; CRITICAL when a tool on the path is third-party or already has a
 * tool-poisoning (TP) or shadowing (SH) finding, because then the attacker may not even need to
 * control the input.
 */
final class ToxicFlowFindings {

  static final String CHECK_ID = "AG-TF-001";
  static final String OWASP_REF = "MCP06";
  static final String TITLE = "Toxic data flow: untrusted input, private data and external sink";

  private ToxicFlowFindings() {}

  static Finding of(
      List<String> roles,
      double confidence,
      String narrative,
      Predicate<String> thirdPartyTool,
      Set<String> poisonedTools,
      CutRecommendation cut) {
    String sink = roles.get(roles.size() - 1);
    boolean thirdParty = roles.stream().anyMatch(thirdPartyTool);
    boolean poisoned = roles.stream().anyMatch(poisonedTools::contains);
    Severity sev = thirdParty || poisoned ? Severity.CRITICAL : Severity.HIGH;
    String flow = String.join(" -> ", roles);
    int slash = sink.indexOf('/');
    return new Finding(
        CHECK_ID,
        OWASP_REF,
        TITLE,
        sev,
        FindingScorer.score(sev, thirdParty, false, confidence),
        sink.substring(0, slash),
        sink.substring(slash + 1),
        List.of(
            new Evidence("flow", flow, 0, flow.length()),
            new Evidence("narrative", narrative, 0, narrative.length())),
        remediation(cut),
        confidence);
  }

  private static String remediation(CutRecommendation cut) {
    String fix =
        cut.toolIds().isEmpty()
            ? "Remove or gate one tool of each role."
            : "Smallest fix that breaks every toxic flow: remove or require human approval for "
                + String.join(", ", cut.toolIds())
                + ".";
    return fix
        + " Avoid giving one agent untrusted input, private data and an outbound channel at the"
        + " same time.";
  }
}
