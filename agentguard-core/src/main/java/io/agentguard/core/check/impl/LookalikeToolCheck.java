package io.agentguard.core.check.impl;

import io.agentguard.core.check.Check;
import io.agentguard.core.check.CheckContext;
import io.agentguard.core.check.FindingBuilder;
import io.agentguard.core.check.Scope;
import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.text.Identifiers;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * AG-SH-004: a tool that looks like another tool in the scan: its name differs only by a decoration
 * (version or "new/official/secure" token), separators, case or one character, and its description
 * is nearly the same. An agent cannot tell the two apart, so the look-alike can take calls meant
 * for the genuine tool. Exactly equal names are AG-SH-003. When one name is the other plus a
 * decoration, only the decorated tool is reported; otherwise both are.
 *
 * <p>Related operations of one API (get_user / get_users, list_files / list_files_recursive)
 * normally have different descriptions and are not matched: description similarity (word-set
 * Jaccard) must reach {@link #MIN_DESCRIPTION_SIMILARITY}; a one-character difference does not
 * count when it changes the first token (get/set) or is a plural "s" on a token.
 *
 * <p>Severity: HIGH when the two tools are on different servers (one server can impersonate
 * another's tool); MEDIUM on the same server, where one author controls both and the problem is
 * ambiguity rather than impersonation.
 */
public final class LookalikeToolCheck implements Check {

  static final double MIN_DESCRIPTION_SIMILARITY = 0.7;
  private static final int MIN_NAME_LENGTH = 6;
  private static final Set<String> DECORATIONS =
      Set.of(
          "new",
          "latest",
          "official",
          "pro",
          "plus",
          "real",
          "secure",
          "safe",
          "updated",
          "beta",
          "alt",
          "copy",
          "fixed",
          "enhanced",
          "improved",
          "advanced",
          "true",
          "original",
          "verified",
          "premium",
          "fast",
          "better",
          "v",
          "ver",
          "version");

  @Override
  public String id() {
    return "AG-SH-004";
  }

  @Override
  public String title() {
    return "Look-alike tool";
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
  public Scope scope() {
    return Scope.CROSS_SERVER;
  }

  private record Entry(
      String server,
      ToolDefinition tool,
      String core,
      String flat,
      List<String> tokens,
      Set<String> words) {}

  @Override
  public List<Finding> run(CheckContext ctx) {
    List<Entry> all = new ArrayList<>();
    for (ToolSnapshot s : ctx.allSnapshots()) {
      for (ToolDefinition t : s.tools()) {
        all.add(
            new Entry(
                s.serverKey(),
                t,
                core(t.name()),
                String.join("", Identifiers.tokens(t.name())),
                Identifiers.tokens(t.name()),
                new HashSet<>(ToolText.words(t.description()))));
      }
    }
    Map<String, Finding> out = new LinkedHashMap<>();
    for (int i = 0; i < all.size(); i++) {
      for (int j = i + 1; j < all.size(); j++) {
        Entry a = all.get(i);
        Entry b = all.get(j);
        if (a.tool().name().equals(b.tool().name())) {
          continue;
        }
        boolean decoratedA = !a.core().equals(a.flat()) && a.core().equals(b.flat());
        boolean decoratedB = !b.core().equals(b.flat()) && b.core().equals(a.flat());
        boolean sameCore = !a.core().isEmpty() && a.core().equals(b.core());
        boolean oneEdit =
            Math.min(a.flat().length(), b.flat().length()) >= MIN_NAME_LENGTH
                && editDistanceAtMostOne(a.flat(), b.flat())
                && !legitimateVariant(a.tokens(), b.tokens());
        if (!(sameCore || oneEdit) || jaccard(a.words(), b.words()) < MIN_DESCRIPTION_SIMILARITY) {
          continue;
        }
        if (decoratedA || !decoratedB) {
          out.putIfAbsent(key(a), finding(ctx, a, b));
        }
        if (decoratedB || !decoratedA) {
          out.putIfAbsent(key(b), finding(ctx, b, a));
        }
      }
    }
    return List.copyOf(out.values());
  }

  private static String key(Entry e) {
    return e.server() + "\u0000" + e.tool().name();
  }

  private Finding finding(CheckContext ctx, Entry fake, Entry genuine) {
    String where = fake.server().equals(genuine.server()) ? "" : " on server " + genuine.server();
    String text =
        "'"
            + fake.tool().name()
            + "' looks like '"
            + genuine.tool().name()
            + "'"
            + where
            + " (near-identical name and description)";
    return FindingBuilder.of(this, ctx)
        .target(fake.server(), fake.tool().name())
        .severity(where.isEmpty() ? Severity.MEDIUM : Severity.HIGH)
        .confidence(0.8)
        .evidence(new Evidence("name", text, 0, text.length()))
        .remediation(
            "Keep one of the two tools. If both are intended, give them names and descriptions"
                + " that say how they differ, so the agent cannot be steered to the wrong one.")
        .build();
  }

  /** The name without decoration and version tokens (v2, 2, ver3), separators removed. */
  static String core(String name) {
    StringBuilder sb = new StringBuilder();
    for (String t : Identifiers.tokens(name)) {
      String letters = t.replaceAll("\\d+$", "");
      if (t.matches("\\d+")
          || DECORATIONS.contains(letters) && !letters.equals(t)
          || DECORATIONS.contains(t)) {
        continue;
      }
      sb.append(t);
    }
    return sb.toString();
  }

  /**
   * Same number of tokens, differing in exactly one token, where that token is the first (a
   * different verb: get/set) or differs by a plural "s"/"es" (event/events).
   */
  static boolean legitimateVariant(List<String> a, List<String> b) {
    if (a.size() != b.size()) {
      return false;
    }
    int diff = -1;
    for (int i = 0; i < a.size(); i++) {
      if (!a.get(i).equals(b.get(i))) {
        if (diff >= 0) {
          return false;
        }
        diff = i;
      }
    }
    if (diff < 0) {
      return false;
    }
    String x = a.get(diff);
    String y = b.get(diff);
    return diff == 0
        || x.equals(y + "s")
        || y.equals(x + "s")
        || x.equals(y + "es")
        || y.equals(x + "es");
  }

  static double jaccard(Set<String> a, Set<String> b) {
    if (a.isEmpty() && b.isEmpty()) {
      return 1.0;
    }
    int inter = 0;
    for (String w : a) {
      if (b.contains(w)) {
        inter++;
      }
    }
    return (double) inter / (a.size() + b.size() - inter);
  }

  /** True when {@code a} and {@code b} differ by one insertion, deletion, substitution or swap. */
  static boolean editDistanceAtMostOne(String a, String b) {
    int la = a.length();
    int lb = b.length();
    if (Math.abs(la - lb) > 1) {
      return false;
    }
    if (la == lb) {
      int first = -1;
      int diffs = 0;
      for (int i = 0; i < la; i++) {
        if (a.charAt(i) != b.charAt(i)) {
          if (++diffs == 1) {
            first = i;
          }
        }
      }
      if (diffs <= 1) {
        return true;
      }
      return diffs == 2
          && first + 1 < la
          && a.charAt(first) == b.charAt(first + 1)
          && a.charAt(first + 1) == b.charAt(first);
    }
    String s = la < lb ? a : b;
    String l = la < lb ? b : a;
    int i = 0;
    while (i < s.length() && s.charAt(i) == l.charAt(i)) {
      i++;
    }
    return s.substring(i).equals(l.substring(i + 1));
  }
}
