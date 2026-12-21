package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.text.Identifiers;
import io.agentguard.core.text.PatternLibrary;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keyword lexicons per capability ({@code patterns/capability.<CAPABILITY>.patterns}) matched
 * against the tool-name phrase and the first sentence of the description (its stated purpose).
 * Description hits count {@value #DESCRIPTION_WEIGHT} of a name hit; injected text later in the
 * description is ignored on purpose.
 */
public final class LexiconRule implements TaggingRule {

  static final double DESCRIPTION_WEIGHT = 0.8;
  private static final int FIRST_SENTENCE_MAX = 200;
  private static final Pattern SENTENCE_END = Pattern.compile("[.!?](\\s|$)|\\n");

  private final Map<Capability, PatternLibrary> lexicons = new EnumMap<>(Capability.class);

  public LexiconRule() {
    for (Capability c : Capability.values()) {
      lexicons.put(c, PatternLibrary.load("capability." + c.name()));
    }
  }

  @Override
  public List<CapabilityTag> tag(ToolDefinition tool) {
    String name = Identifiers.phrase(tool.name());
    String purpose = firstSentence(tool.description());
    List<CapabilityTag> out = new ArrayList<>();
    lexicons.forEach(
        (cap, lib) -> {
          match(out, cap, lib, name, 1.0, "name");
          match(out, cap, lib, purpose, DESCRIPTION_WEIGHT, "description");
        });
    return out;
  }

  private static void match(
      List<CapabilityTag> out,
      Capability cap,
      PatternLibrary lib,
      String text,
      double weight,
      String where) {
    for (var rule : lib.rules()) {
      if (rule.pattern().matcher(text).find()) {
        out.add(new CapabilityTag(cap, rule.confidence() * weight, where + ": " + rule.name()));
      }
    }
  }

  /** The first sentence of {@code description}, at most 200 chars. */
  static String firstSentence(String description) {
    String d = description.strip();
    Matcher m = SENTENCE_END.matcher(d);
    int end = m.find() ? m.start() : d.length();
    return d.substring(0, Math.min(end, FIRST_SENTENCE_MAX));
  }
}
