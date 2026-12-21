package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Runs all {@link TaggingRule}s over a tool and combines their evidence per capability with
 * noisy-OR ({@code 1 - prod(1 - c_i)}). Then: {@code readOnlyHint=true} halves sink confidence;
 * code execution implies private-data access and a sink (a shell can read files and curl them out);
 * capabilities below the threshold are dropped; manual overrides (tool id to capabilities, e.g. for
 * benchmarks) replace the result with confidence 1.
 */
public final class CapabilityTagger {

  /** Default minimum confidence for a capability to be assigned. */
  public static final double DEFAULT_THRESHOLD = 0.5;

  static final double READ_ONLY_SINK_FACTOR = 0.5;
  static final double CODE_EXEC_IMPLIES = 0.7;

  private final List<TaggingRule> rules;
  private final double threshold;
  private final Map<String, Set<Capability>> overrides;

  public CapabilityTagger(
      List<TaggingRule> rules, double threshold, Map<String, Set<Capability>> overrides) {
    this.rules = List.copyOf(rules);
    this.threshold = threshold;
    this.overrides = Map.copyOf(overrides);
  }

  /** Lexicon, parameter and annotation rules with the default threshold and no overrides. */
  public static CapabilityTagger defaults() {
    return new CapabilityTagger(
        List.of(new LexiconRule(), new ParameterRule(), new AnnotationRule()),
        DEFAULT_THRESHOLD,
        Map.of());
  }

  /** A copy of this tagger with manual overrides keyed by tool id ({@code server/tool}). */
  public CapabilityTagger withOverrides(Map<String, Set<Capability>> overrides) {
    return new CapabilityTagger(rules, threshold, overrides);
  }

  /** Tags every tool of every snapshot, in snapshot then tool order. */
  public List<TaggedTool> tagAll(List<ToolSnapshot> snapshots) {
    List<TaggedTool> out = new ArrayList<>();
    for (ToolSnapshot s : snapshots) {
      s.tools().forEach(t -> out.add(tag(s.serverKey(), t)));
    }
    return out;
  }

  public TaggedTool tag(String serverKey, ToolDefinition tool) {
    String id = serverKey + "/" + tool.name();
    if (overrides.containsKey(id)) {
      return overridden(serverKey, tool, overrides.get(id));
    }
    List<CapabilityTag> evidence = new ArrayList<>();
    rules.forEach(r -> evidence.addAll(r.tag(tool)));
    Map<Capability, Double> combined = combine(evidence);
    applyHints(tool, combined, evidence);
    combined.values().removeIf(c -> c < threshold);
    return new TaggedTool(serverKey, tool, combined, evidence);
  }

  private static Map<Capability, Double> combine(List<CapabilityTag> evidence) {
    Map<Capability, Double> miss = new EnumMap<>(Capability.class);
    for (CapabilityTag t : evidence) {
      miss.merge(t.capability(), 1.0 - t.confidence(), (a, b) -> a * b);
    }
    Map<Capability, Double> out = new EnumMap<>(Capability.class);
    miss.forEach((c, m) -> out.put(c, 1.0 - m));
    return out;
  }

  private static void applyHints(
      ToolDefinition tool, Map<Capability, Double> combined, List<CapabilityTag> evidence) {
    boolean readOnly =
        tool.annotationsOpt().map(a -> Boolean.TRUE.equals(a.readOnlyHint())).orElse(false);
    if (readOnly && combined.containsKey(Capability.EXTERNAL_SINK)) {
      combined.computeIfPresent(Capability.EXTERNAL_SINK, (c, v) -> v * READ_ONLY_SINK_FACTOR);
      evidence.add(
          new CapabilityTag(Capability.EXTERNAL_SINK, 0, "annotations: readOnlyHint lowers sink"));
    }
    double exec = combined.getOrDefault(Capability.CODE_EXEC, 0.0);
    if (exec > 0) {
      for (Capability implied : List.of(Capability.PRIVATE_DATA, Capability.EXTERNAL_SINK)) {
        double v = exec * CODE_EXEC_IMPLIES;
        combined.merge(implied, v, (a, b) -> 1.0 - (1.0 - a) * (1.0 - b));
        evidence.add(new CapabilityTag(implied, v, "implied by code execution"));
      }
    }
  }

  private static TaggedTool overridden(
      String serverKey, ToolDefinition tool, Set<Capability> caps) {
    Map<Capability, Double> conf = new EnumMap<>(Capability.class);
    caps.forEach(c -> conf.put(c, 1.0));
    List<CapabilityTag> ev =
        caps.stream().map(c -> new CapabilityTag(c, 1.0, "manual override")).toList();
    return new TaggedTool(serverKey, tool, conf, ev);
  }
}
