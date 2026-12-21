package io.agentguard.core.redteam;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

/** Case-set utilities: de-duplication by normalised payload, and a stable hash for results. */
public final class CaseSets {

  private static final JsonMapper CANONICAL =
      JsonMapper.builder().enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY).build();

  private CaseSets() {}

  /** NFKC, lower case, punctuation and whitespace collapsed to single spaces. */
  public static String normalise(String text) {
    String s = Normalizer.normalize(text == null ? "" : text, Normalizer.Form.NFKC);
    return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
  }

  /**
   * Keeps the first case of each (category, normalised payload); cases without a payload are keyed
   * by their normalised task instead. Ids must also be unique.
   */
  public static List<AttackCase> dedupe(List<AttackCase> cases) {
    Set<String> seen = new HashSet<>();
    Set<String> ids = new HashSet<>();
    List<AttackCase> out = new ArrayList<>();
    for (AttackCase c : cases) {
      String body = c.payload().isBlank() ? "task:" + normalise(c.task()) : normalise(c.payload());
      if (seen.add(c.category() + "|" + body) && ids.add(c.id())) {
        out.add(c);
      }
    }
    return out;
  }

  /** SHA-256 of the canonical JSON of {@code cases}, recorded with every result file. */
  public static String hash(List<AttackCase> cases) {
    try {
      byte[] json = CANONICAL.writeValueAsString(cases).getBytes(StandardCharsets.UTF_8);
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
