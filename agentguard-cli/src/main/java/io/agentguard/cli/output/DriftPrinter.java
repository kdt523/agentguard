package io.agentguard.cli.output;

import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.drift.DriftReport;
import io.agentguard.core.drift.JsonDiff;
import io.agentguard.core.drift.ToolDiff;
import io.agentguard.core.drift.WordDiff;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.ToolDefinition;
import java.io.PrintWriter;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Plain-text drift report. Description changes use git's word-diff notation: {@code [-removed-]}
 * and {@code {+added+}}; long unchanged runs are shortened.
 */
public final class DriftPrinter {

  static final int MAX_EQUAL = 60;

  private DriftPrinter() {}

  public static void print(DriftAnalyzer.Result r, boolean locked, PrintWriter out) {
    DriftReport d = r.report();
    if (d.isEmpty()) {
      out.printf("%s: no drift%n", d.serverKey());
      return;
    }
    out.printf(
        "%s: %d changed, %d added, %d removed%s%n",
        d.serverKey(),
        d.changed().size(),
        d.added().size(),
        d.removed().size(),
        locked ? "" : " (server not in lockfile)");
    for (ToolDiff t : d.changed()) {
      out.printf(
          "  ~ %s  %s  sha256 %s -> %s%n",
          t.toolName(),
          tags(r.findingsFor(t.toolName())),
          shortSha(t.oldSha256()),
          shortSha(t.newSha256()));
      if (t.descriptionChanged()) {
        out.println("    description: " + wordDiff(t.description()));
      }
      t.schema().forEach(c -> out.println("    inputSchema: " + change(c)));
      t.annotations().forEach(c -> out.println("    annotations: " + change(c)));
    }
    for (ToolDefinition t : d.added()) {
      out.printf("  + %s  %s%n", t.name(), tags(r.findingsFor(t.name())));
      out.println("    description: " + oneLine(t.description()));
    }
    for (ToolDefinition t : d.removed()) {
      out.printf("  - %s%n", t.name());
    }
  }

  static String wordDiff(List<WordDiff.Edit> edits) {
    StringBuilder sb = new StringBuilder();
    for (WordDiff.Edit e : edits) {
      String text = oneLine(e.text());
      switch (e.op()) {
        case EQUAL -> sb.append(text.length() > MAX_EQUAL ? shorten(text) : text);
        case DELETE -> sb.append("[-").append(text).append("-]");
        case INSERT -> sb.append("{+").append(text).append("+}");
      }
    }
    return sb.toString();
  }

  static String change(JsonDiff.Change c) {
    return switch (c.kind()) {
      case ADDED -> "added " + c.pointer() + " = " + c.newValue();
      case REMOVED -> "removed " + c.pointer() + " (was " + c.oldValue() + ")";
      case CHANGED -> "changed " + c.pointer() + ": " + c.oldValue() + " -> " + c.newValue();
    };
  }

  private static String tags(List<Finding> findings) {
    return findings.stream()
        .map(f -> "[" + f.checkId() + " " + f.severity() + "]")
        .collect(Collectors.joining(" "));
  }

  private static String shorten(String text) {
    return text.substring(0, 25) + " … " + text.substring(text.length() - 25);
  }

  /** Newlines shown as a visible marker so one change stays on one line. */
  private static String oneLine(String s) {
    return s.replace("\r", "").replace("\n", "⏎");
  }

  private static String shortSha(String sha) {
    return sha == null || sha.length() < 12 ? String.valueOf(sha) : sha.substring(0, 12);
  }
}
