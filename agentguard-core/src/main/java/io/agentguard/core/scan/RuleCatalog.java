package io.agentguard.core.scan;

import io.agentguard.core.check.Check;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.Severity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Every rule a scan can report: the registered static checks plus the drift, toxic-flow and engine
 * rules produced outside the check engine. Used by {@code GET /checks} and SARIF {@code rules}.
 */
public final class RuleCatalog {

  /** One rule. {@code scope} is TOOL, SERVER, CROSS_SERVER, DRIFT, FLOW or ENGINE. */
  public record Rule(
      String id, String title, String owaspRef, Severity defaultSeverity, String scope) {
    public Rule {
      Objects.requireNonNull(id, "id");
      title = title == null ? "" : title;
      owaspRef = owaspRef == null ? "" : owaspRef;
    }
  }

  private RuleCatalog() {}

  /** All rules sorted by id. */
  public static List<Rule> all(CheckRegistry registry) {
    List<Rule> out = new ArrayList<>();
    for (Check c : registry.all()) {
      out.add(new Rule(c.id(), c.title(), c.owaspRef(), c.defaultSeverity(), c.scope().name()));
    }
    out.add(
        new Rule(
            DriftAnalyzer.CHANGED_ID,
            "Tool changed after approval",
            DriftAnalyzer.OWASP_REF,
            Severity.HIGH,
            "DRIFT"));
    out.add(
        new Rule(
            DriftAnalyzer.ADDED_ID,
            "Tool added after approval",
            DriftAnalyzer.OWASP_REF,
            Severity.MEDIUM,
            "DRIFT"));
    out.add(
        new Rule(
            DriftAnalyzer.WEAKENED_ID,
            "Safety annotations weakened after approval",
            DriftAnalyzer.OWASP_REF,
            Severity.HIGH,
            "DRIFT"));
    out.add(
        new Rule(
            ToxicFlowAnalyzer.CHECK_ID,
            ToxicFlowAnalyzer.TITLE,
            ToxicFlowAnalyzer.OWASP_REF,
            Severity.HIGH,
            "FLOW"));
    out.add(
        new Rule(
            CheckEngine.ENGINE_FAILURE_ID, "Check failed to run", "", Severity.INFO, "ENGINE"));
    out.sort(Comparator.comparing(Rule::id));
    return List.copyOf(out);
  }
}
