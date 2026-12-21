package io.agentguard.cli.output;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.Severity;
import java.io.PrintWriter;
import java.util.Locale;
import picocli.CommandLine.Help.Ansi;

/** Human-readable scan summary for the terminal; colours via picocli's ANSI support. */
public final class TablePrinter {

  static final int MAX_TITLE = 60;
  static final int MAX_FLOWS = 5;

  private TablePrinter() {}

  public static void print(ScanResult r, Ansi ansi, PrintWriter out) {
    int tools = r.snapshots().stream().mapToInt(s -> s.tools().size()).sum();
    out.println(
        ansi.string(
            "@|bold AgentGuard|@  score @|bold "
                + r.score().total()
                + "|@/1000  "
                + colour(r.score().band(), r.score().band())
                + "  ("
                + r.snapshots().size()
                + " servers, "
                + tools
                + " tools)"));
    StringBuilder counts = new StringBuilder();
    for (Severity s : Severity.values()) {
      counts.append(String.format(Locale.ROOT, "%s %d   ", s.name(), r.count(s)));
    }
    out.println(counts.toString().strip());
    for (ServerError e : r.errors()) {
      out.println(ansi.string("@|red not scanned|@ " + e.serverKey() + ": " + e.message()));
    }
    if (!r.findings().isEmpty()) {
      out.println();
      out.printf("%-9s %-11s %-40s %s%n", "SEVERITY", "CHECK", "SERVER/TOOL", "TITLE");
      for (Finding f : r.findings()) {
        String target = f.serverKey() + (f.toolName() == null ? "" : "/" + f.toolName());
        String sev = String.format(Locale.ROOT, "%-9s", f.severity().name());
        out.println(
            ansi.string(colour(f.severity().name(), sev))
                + String.format(
                    Locale.ROOT,
                    " %-11s %-40s %s",
                    f.checkId(),
                    cut(target, 40),
                    cut(f.title(), MAX_TITLE)));
      }
    }
    if (!r.flows().isEmpty()) {
      out.println();
      out.printf(
          "Toxic flows: %d paths in total%s%n",
          r.flowMetrics().totalPaths(), r.flowMetrics().truncated() ? " (enumeration capped)" : "");
      int n = 0;
      for (FlowPath p : r.flows()) {
        if (n++ == MAX_FLOWS) {
          out.printf("  … %d more (see --format json)%n", r.flows().size() - MAX_FLOWS);
          break;
        }
        out.printf(Locale.ROOT, "  %.2f  %s%n", p.risk(), String.join(" -> ", p.toolIds()));
      }
      out.printf(
          Locale.ROOT,
          "Smallest fix: remove or gate %s (breaks %.0f%% of paths)%n",
          String.join(", ", r.cut().toolIds()),
          r.cut().pathsRemovedFraction() * 100);
    }
  }

  private static String colour(String severity, String text) {
    String style =
        switch (severity) {
          case "CRITICAL" -> "bold,red";
          case "HIGH" -> "red";
          case "MEDIUM" -> "yellow";
          case "LOW" -> "green";
          default -> "faint";
        };
    return "@|" + style + " " + text.replace("|@", "") + "|@";
  }

  static String cut(String s, int max) {
    String one = s == null ? "" : s.replace('\n', ' ');
    return one.length() <= max ? one : one.substring(0, max - 1) + "…";
  }
}
