package io.agentguard.core.text;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Splits tool and parameter identifiers (snake, kebab and camel case) into lower-case words. */
public final class Identifiers {

  private Identifiers() {}

  /** Lower-case tokens of {@code name}, e.g. {@code readGithub_issue -> [read, github, issue]}. */
  public static List<String> tokens(String name) {
    String spaced = name.replaceAll("([a-z0-9])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    List<String> out = new ArrayList<>();
    for (String t : spaced.split("[^a-z0-9]+")) {
      if (!t.isEmpty()) {
        out.add(t);
      }
    }
    return out;
  }

  /** The tokens joined by single spaces, so phrase patterns can match identifiers. */
  public static String phrase(String name) {
    return String.join(" ", tokens(name));
  }
}
