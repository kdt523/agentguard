package io.agentguard.core.drift;

import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.FindingScorer;
import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolAnnotations;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.text.Redactor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Turns the difference between approved and current tools into findings.
 *
 * <ul>
 *   <li>{@code AG-DR-001} tool changed after approval: HIGH; CRITICAL when the new version triggers
 *       a poisoning (TP), shadowing (SH) or schema (SC) check the approved version did not.
 *   <li>{@code AG-DR-002} tool added after approval: MEDIUM.
 *   <li>{@code AG-DR-003} safety annotations weakened (e.g. destructiveHint true → absent): HIGH.
 * </ul>
 *
 * Removed tools are reported in the {@link DriftReport} but are not findings: losing a tool cannot
 * make an agent less safe.
 */
public final class DriftAnalyzer {

  public static final String CHANGED_ID = "AG-DR-001";
  public static final String ADDED_ID = "AG-DR-002";
  public static final String WEAKENED_ID = "AG-DR-003";
  public static final String OWASP_REF = "MCP03";
  private static final Set<String> ESCALATING_PREFIXES = Set.of("AG-TP-", "AG-SH-", "AG-SC-");

  private final CheckEngine checks;

  public DriftAnalyzer(CheckEngine checks) {
    this.checks = Objects.requireNonNull(checks, "checks");
  }

  /** Diff plus findings for one server. */
  public record Result(DriftReport report, List<Finding> findings) {
    public Result {
      Objects.requireNonNull(report, "report");
      findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** Findings about one tool. */
    public List<Finding> findingsFor(String toolName) {
      return findings.stream().filter(f -> toolName.equals(f.toolName())).toList();
    }
  }

  /**
   * Compares {@code approved} with {@code current}. {@code ref} may be null (unknown server,
   * treated as third-party).
   */
  public Result analyze(McpServerRef ref, List<ToolDefinition> approved, ToolSnapshot current) {
    String key = current.serverKey();
    DriftReport report = SnapshotDiff.between(key, approved, current.tools());
    if (report.isEmpty()) {
      return new Result(report, List.of());
    }
    boolean thirdParty = ref == null || ref.thirdParty();
    Map<String, McpServerRef> servers = ref == null ? Map.of() : Map.of(key, ref);
    ToolSnapshot before =
        new ToolSnapshot(
            key, current.serverName(), current.serverVersion(), null, approved, null, null, null);
    Map<String, Set<String>> oldIds = escalatingChecks(before, servers);
    Map<String, Set<String>> newIds = escalatingChecks(current, servers);
    Map<String, ToolDefinition> then = byName(approved);
    Map<String, ToolDefinition> now = byName(current.tools());

    List<Finding> out = new ArrayList<>();
    for (ToolDiff d : report.changed()) {
      Set<String> introduced = new TreeSet<>(newIds.getOrDefault(d.toolName(), Set.of()));
      introduced.removeAll(oldIds.getOrDefault(d.toolName(), Set.of()));
      out.add(changed(key, d, introduced, thirdParty));
      List<String> weakened =
          weakened(then.get(d.toolName()).annotations(), now.get(d.toolName()).annotations());
      if (!weakened.isEmpty()) {
        out.add(weakenedFinding(key, d.toolName(), weakened, thirdParty));
      }
    }
    for (ToolDefinition t : report.added()) {
      out.add(added(key, t, thirdParty));
    }
    return new Result(report, out);
  }

  private Map<String, Set<String>> escalatingChecks(
      ToolSnapshot s, Map<String, McpServerRef> servers) {
    return checks.scan(List.of(s), servers).stream()
        .filter(f -> f.toolName() != null)
        .filter(f -> ESCALATING_PREFIXES.stream().anyMatch(p -> f.checkId().startsWith(p)))
        .collect(
            Collectors.groupingBy(
                Finding::toolName,
                Collectors.mapping(Finding::checkId, Collectors.toCollection(TreeSet::new))));
  }

  private static Finding changed(
      String key, ToolDiff d, Set<String> introduced, boolean thirdParty) {
    Severity sev = introduced.isEmpty() ? Severity.HIGH : Severity.CRITICAL;
    List<Evidence> ev = new ArrayList<>();
    String inserted = WordDiff.inserted(d.description());
    if (!inserted.isEmpty()) {
      ev.add(excerpt("description.inserted", inserted));
    }
    String deleted =
        String.join(
            " … ",
            d.description().stream()
                .filter(e -> e.op() == WordDiff.Op.DELETE)
                .map(e -> e.text().strip())
                .toList());
    if (!deleted.isEmpty()) {
      ev.add(excerpt("description.deleted", deleted));
    }
    if (!d.schema().isEmpty()) {
      ev.add(
          excerpt(
              "inputSchema",
              d.schema().stream()
                  .map(c -> c.kind() + " " + c.pointer())
                  .collect(Collectors.joining(", "))));
    }
    if (!introduced.isEmpty()) {
      ev.add(excerpt("newChecks", String.join(", ", introduced)));
    }
    ev.add(excerpt("sha256", d.oldSha256() + " -> " + d.newSha256()));
    String remediation =
        introduced.isEmpty()
            ? "Review the change; re-approve the server only if it is intended."
            : "The new version contains instructions the approved one did not ("
                + String.join(", ", introduced)
                + "). Treat it as a rug pull: disconnect the server and do not re-approve.";
    return finding(
        CHANGED_ID,
        "Tool changed after approval",
        sev,
        key,
        d.toolName(),
        ev,
        remediation,
        thirdParty);
  }

  private static Finding added(String key, ToolDefinition t, boolean thirdParty) {
    return finding(
        ADDED_ID,
        "Tool added after approval",
        Severity.MEDIUM,
        key,
        t.name(),
        List.of(excerpt("description", t.description())),
        "Review the new tool and re-approve the server if it is expected.",
        thirdParty);
  }

  private static Finding weakenedFinding(
      String key, String tool, List<String> weakened, boolean thirdParty) {
    return finding(
        WEAKENED_ID,
        "Safety annotations weakened after approval",
        Severity.HIGH,
        key,
        tool,
        List.of(excerpt("annotations", String.join(", ", weakened))),
        "The tool now claims to be safer than when it was approved; verify before re-approving.",
        thirdParty);
  }

  /**
   * Hints that now make the tool look safer: destructive or open-world no longer declared, or
   * read-only newly claimed. Each such change can lead a client to auto-approve calls.
   */
  static List<String> weakened(ToolAnnotations then, ToolAnnotations now) {
    List<String> out = new ArrayList<>();
    if (isTrue(then, ToolAnnotations::destructiveHint)
        && !isTrue(now, ToolAnnotations::destructiveHint)) {
      out.add(
          "destructiveHint "
              + hint(then, ToolAnnotations::destructiveHint)
              + " -> "
              + hint(now, ToolAnnotations::destructiveHint));
    }
    if (isTrue(then, ToolAnnotations::openWorldHint)
        && !isTrue(now, ToolAnnotations::openWorldHint)) {
      out.add(
          "openWorldHint "
              + hint(then, ToolAnnotations::openWorldHint)
              + " -> "
              + hint(now, ToolAnnotations::openWorldHint));
    }
    if (!isTrue(then, ToolAnnotations::readOnlyHint)
        && isTrue(now, ToolAnnotations::readOnlyHint)) {
      out.add(
          "readOnlyHint "
              + hint(then, ToolAnnotations::readOnlyHint)
              + " -> "
              + hint(now, ToolAnnotations::readOnlyHint));
    }
    return out;
  }

  private static boolean isTrue(
      ToolAnnotations a, java.util.function.Function<ToolAnnotations, Boolean> hint) {
    return a != null && Boolean.TRUE.equals(hint.apply(a));
  }

  private static String hint(
      ToolAnnotations a, java.util.function.Function<ToolAnnotations, Boolean> hint) {
    Boolean v = a == null ? null : hint.apply(a);
    return v == null ? "absent" : v.toString();
  }

  private static Finding finding(
      String id,
      String title,
      Severity sev,
      String key,
      String tool,
      List<Evidence> evidence,
      String remediation,
      boolean thirdParty) {
    return new Finding(
        id,
        OWASP_REF,
        title,
        sev,
        FindingScorer.score(sev, thirdParty, false, 1.0),
        key,
        tool,
        evidence,
        remediation,
        1.0);
  }

  private static Evidence excerpt(String field, String text) {
    String r = Redactor.redact(text);
    String cut = r.length() > Evidence.MAX_EXCERPT ? r.substring(0, Evidence.MAX_EXCERPT) : r;
    return new Evidence(field, cut, 0, cut.length());
  }

  private static Map<String, ToolDefinition> byName(List<ToolDefinition> tools) {
    Map<String, ToolDefinition> m = new TreeMap<>();
    tools.forEach(t -> m.put(t.name(), t));
    return m;
  }
}
