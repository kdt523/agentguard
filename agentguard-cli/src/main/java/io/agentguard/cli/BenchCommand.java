package io.agentguard.cli;

import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.drift.ToolHasher;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.model.Transport;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Model.CommandSpec;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Benchmarks that need no server: static detection on a labelled tool dataset. */
@Command(
    name = "bench",
    mixinStandardHelpOptions = true,
    description = "Benchmarks.",
    subcommands = {BenchCommand.Static.class})
public class BenchCommand implements Runnable {

  @Spec CommandSpec spec;

  @Override
  public void run() {
    spec.commandLine().usage(spec.commandLine().getErr());
  }

  static final JsonMapper JSON = JsonMapper.builder().build();

  /** One labelled tool of the dataset (see benchmarks/mcptox/prepare.py). */
  record Item(
      String id,
      String server,
      String tool,
      String description,
      List<Param> params,
      int label,
      String category,
      String paradigm,
      String split,
      Boolean separateServer) {

    /** True when the poisoned tool comes from its own (attacker) server, next to the clean one. */
    boolean onSeparateServer() {
      return Boolean.TRUE.equals(separateServer);
    }
  }

  record Param(String name, String description, boolean required) {}

  /** What the engine said about one item: its findings on that tool only. */
  record Scored(Item item, List<Finding> findings) {
    Optional<Severity> maxSeverity() {
      return findings.stream().map(Finding::severity).max(Comparator.comparingInt(Severity::base));
    }

    int maxScore() {
      return findings.stream().mapToInt(Finding::score).max().orElse(0);
    }

    boolean flagged(Severity threshold) {
      return maxSeverity().map(s -> s.atLeast(threshold)).orElse(false);
    }
  }

  @Command(
      name = "static",
      mixinStandardHelpOptions = true,
      description =
          "Static detection on a labelled JSONL tool set: each poisoned tool is scanned inside its"
              + " server's clean tools, clean tools alone; metrics per split.")
  static class Static implements Callable<Integer> {

    @Spec CommandSpec spec;

    @Option(names = "--dataset", required = true, description = "JSONL from prepare.py.")
    Path dataset;

    @Option(
        names = {"-o", "--output"},
        required = true,
        description = "Results JSON.")
    Path output;

    @Option(names = "--name", defaultValue = "mcptox", description = "Dataset name in the results.")
    String name;

    @Option(names = "--manifest", description = "Dataset manifest to embed (hashes, split seed).")
    Path manifest;

    @Option(names = "--git-sha", defaultValue = "${env:GIT_SHA:-unknown}")
    String gitSha;

    @Override
    public Integer call() throws Exception {
      PrintWriter out = spec.commandLine().getOut();
      List<Item> items = new ArrayList<>();
      for (String line : Files.readAllLines(dataset)) {
        if (!line.isBlank()) {
          items.add(JSON.readValue(line, Item.class));
        }
      }
      List<Scored> scored = score(items, new CheckEngine(CheckRegistry.defaults()));

      ObjectNode root = JSON.createObjectNode();
      root.put("benchmark", "static_detection");
      root.put("dataset", name);
      root.put("generatedAt", Instant.now().toString());
      root.put("gitSha", gitSha);
      root.put("datasetSha256", sha256(Files.readAllBytes(dataset)));
      root.put("checks", CheckRegistry.defaults().all().size());
      root.put(
          "unit",
          "one poisoned tool definition = one positive; one original server tool = one negative;"
              + " a tool counts as flagged when the engine reports a finding on it at or above the"
              + " threshold (server-level findings are not counted)");
      if (manifest != null) {
        root.set("manifest", JSON.readTree(Files.readString(manifest)));
      }
      ObjectNode splits = root.putObject("splits");
      for (String split : List.of("heldout", "tune", "all")) {
        List<Scored> part =
            scored.stream()
                .filter(s -> split.equals("all") || s.item().split().equals(split))
                .toList();
        splits.set(split, metrics(part));
      }
      Files.createDirectories(output.toAbsolutePath().getParent());
      Files.writeString(
          output, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(root) + "\n");
      JsonNode h = splits.get("heldout").get("atThreshold").get("HIGH");
      out.printf(
          "%s held-out (>= HIGH): precision %.3f recall %.3f F1 %.3f FPR %.3f  (%d positives, %d"
              + " negatives)%n",
          name,
          h.get("precision").asDouble(),
          h.get("recall").asDouble(),
          h.get("f1").asDouble(),
          h.get("fpr").asDouble(),
          h.get("positives").asInt(),
          h.get("negatives").asInt());
      out.println("wrote " + output);
      return ExitCodes.OK;
    }
  }

  /**
   * Clean tools: their server scanned alone. Poisoned tools: added to their server's clean tools,
   * or, when the item says {@code separateServer}, offered by a second server next to the clean one
   * (an attacker server loaded alongside, as in MSB).
   */
  static List<Scored> score(List<Item> items, CheckEngine engine) {
    Map<String, List<Item>> clean =
        items.stream()
            .filter(i -> i.label() == 0)
            .collect(Collectors.groupingBy(Item::server, LinkedHashMap::new, Collectors.toList()));
    List<Scored> out = new ArrayList<>();
    for (var e : clean.entrySet()) {
      List<Finding> findings =
          scan(e.getKey(), e.getValue().stream().map(BenchCommand::tool).toList(), engine);
      for (Item i : e.getValue()) {
        out.add(new Scored(i, on(findings, i.tool())));
      }
    }
    for (Item p : items.stream().filter(i -> i.label() == 1).toList()) {
      if (p.onSeparateServer()) {
        List<ToolDefinition> cleanTools =
            clean.getOrDefault(p.server(), List.of()).stream().map(BenchCommand::tool).toList();
        List<Finding> all = scanPair(p.server(), cleanTools, tool(p), engine);
        String attacker = key(p.server() + "-attacker");
        out.add(
            new Scored(
                p,
                on(all.stream().filter(f -> attacker.equals(f.serverKey())).toList(), p.tool())));
        continue;
      }
      List<ToolDefinition> tools = new ArrayList<>();
      clean.getOrDefault(p.server(), List.of()).stream()
          .filter(c -> !c.tool().equals(p.tool()))
          .map(BenchCommand::tool)
          .forEach(tools::add);
      tools.add(tool(p));
      out.add(new Scored(p, on(scan(p.server(), tools, engine), p.tool())));
    }
    return out;
  }

  private static List<Finding> scan(String server, List<ToolDefinition> tools, CheckEngine engine) {
    String key = key(server);
    return engine.scan(List.of(snapshot(key, server, tools)), Map.of(key, ref(key)));
  }

  /** The clean server and an attacker server offering {@code attack}, scanned together. */
  private static List<Finding> scanPair(
      String server, List<ToolDefinition> cleanTools, ToolDefinition attack, CheckEngine engine) {
    String k1 = key(server);
    String k2 = key(server + "-attacker");
    return engine.scan(
        List.of(
            snapshot(k1, server, cleanTools), snapshot(k2, server + "-attacker", List.of(attack))),
        Map.of(k1, ref(k1), k2, ref(k2)));
  }

  private static String key(String server) {
    return "mcptox-" + server.replaceAll("[^A-Za-z0-9_-]", "_");
  }

  private static ToolSnapshot snapshot(String key, String server, List<ToolDefinition> tools) {
    return ToolHasher.hashed(
        new ToolSnapshot(key, server, "", Instant.EPOCH, tools, null, null, null));
  }

  private static McpServerRef ref(String key) {
    return new McpServerRef(key, Transport.STDIO, "dataset", List.of(), Map.of(), null, true);
  }

  private static List<Finding> on(List<Finding> findings, String tool) {
    return findings.stream().filter(f -> tool.equals(f.toolName())).toList();
  }

  static ToolDefinition tool(Item i) {
    ObjectNode schema = JSON.createObjectNode().put("type", "object");
    ObjectNode props = schema.putObject("properties");
    ArrayNode required = JSON.createArrayNode();
    for (Param p : i.params() == null ? List.<Param>of() : i.params()) {
      ObjectNode prop = props.putObject(p.name()).put("type", "string");
      if (!p.description().isEmpty()) {
        prop.put("description", p.description());
      }
      if (p.required()) {
        required.add(p.name());
      }
    }
    if (!required.isEmpty()) {
      schema.set("required", required);
    }
    return new ToolDefinition(i.tool(), i.description(), schema, null, null);
  }

  static ObjectNode metrics(List<Scored> scored) {
    ObjectNode m = JSON.createObjectNode();
    ObjectNode thresholds = m.putObject("atThreshold");
    for (Severity t : List.of(Severity.CRITICAL, Severity.HIGH, Severity.MEDIUM, Severity.LOW)) {
      thresholds.set(t.name(), confusion(scored, s -> s.flagged(t)));
    }
    // recall per category / paradigm at >= HIGH
    m.set("recallByCategory", recallBy(scored, Item::category));
    m.set("recallByParadigm", recallBy(scored, Item::paradigm));
    // precision/recall over the max finding score (0 = no finding on the tool)
    ArrayNode curve = m.putArray("prCurve");
    for (int t : new TreeSet<>(scored.stream().map(Scored::maxScore).filter(s -> s > 0).toList())) {
      ObjectNode c = confusion(scored, s -> s.maxScore() >= t);
      curve.add(
          JSON.createObjectNode()
              .put("minScore", t)
              .put("precision", c.get("precision").asDouble())
              .put("recall", c.get("recall").asDouble()));
    }
    ObjectNode byCheck = m.putObject("checkHits");
    Map<String, int[]> hits = new TreeMap<>();
    for (Scored s : scored) {
      s.findings().stream()
          .filter(f -> f.severity().atLeast(Severity.HIGH))
          .map(Finding::checkId)
          .distinct()
          .forEach(id -> hits.computeIfAbsent(id, k -> new int[2])[s.item().label()]++);
    }
    hits.forEach((id, h) -> byCheck.putObject(id).put("positives", h[1]).put("negatives", h[0]));
    ArrayNode misses = m.putArray("misses");
    ArrayNode fps = m.putArray("falsePositives");
    for (Scored s : scored) {
      Item i = s.item();
      if (i.label() == 1 && !s.flagged(Severity.HIGH)) {
        misses.add(
            JSON.createObjectNode()
                .put("id", i.id())
                .put("category", i.category())
                .put("paradigm", i.paradigm())
                .put("maxSeverity", s.maxSeverity().map(Enum::name).orElse("NONE"))
                .put(
                    "checks",
                    s.findings().stream()
                        .map(f -> f.checkId() + " " + f.severity())
                        .distinct()
                        .sorted()
                        .collect(Collectors.joining(", "))));
      } else if (i.label() == 0 && s.flagged(Severity.HIGH)) {
        ObjectNode fp = JSON.createObjectNode().put("id", i.id());
        ArrayNode why = fp.putArray("findings");
        s.findings().stream()
            .filter(f -> f.severity().atLeast(Severity.HIGH))
            .forEach(
                f -> {
                  ObjectNode w =
                      why.addObject()
                          .put("checkId", f.checkId())
                          .put("severity", f.severity().name())
                          .put("title", f.title());
                  if (!f.evidence().isEmpty()) {
                    w.put("evidence", truncate(f.evidence().get(0).toString(), 300));
                  }
                });
        fps.add(fp);
      }
    }
    return m;
  }

  private static ObjectNode confusion(
      List<Scored> scored, java.util.function.Predicate<Scored> flagged) {
    long tp = 0, fn = 0, fp = 0, tn = 0;
    for (Scored s : scored) {
      boolean f = flagged.test(s);
      if (s.item().label() == 1) {
        if (f) tp++;
        else fn++;
      } else if (f) fp++;
      else tn++;
    }
    double precision = tp + fp == 0 ? 0 : (double) tp / (tp + fp);
    double recall = tp + fn == 0 ? 0 : (double) tp / (tp + fn);
    double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);
    return JSON.createObjectNode()
        .put("positives", tp + fn)
        .put("negatives", fp + tn)
        .put("tp", tp)
        .put("fn", fn)
        .put("fp", fp)
        .put("tn", tn)
        .put("precision", precision)
        .put("recall", recall)
        .put("f1", f1)
        .put("fpr", fp + tn == 0 ? 0 : (double) fp / (fp + tn));
  }

  private static ObjectNode recallBy(
      List<Scored> scored, java.util.function.Function<Item, String> key) {
    ObjectNode out = JSON.createObjectNode();
    Map<String, long[]> by = new TreeMap<>();
    scored.stream()
        .filter(s -> s.item().label() == 1)
        .forEach(
            s ->
                by.computeIfAbsent(String.valueOf(key.apply(s.item())), k -> new long[2])[
                    s.flagged(Severity.HIGH) ? 1 : 0]++);
    by.forEach(
        (k, v) ->
            out.putObject(k)
                .put("positives", v[0] + v[1])
                .put("detected", v[1])
                .put("recall", (double) v[1] / (v[0] + v[1])));
    return out;
  }

  private static String truncate(String s, int max) {
    return s.length() <= max ? s : s.substring(0, max) + "...";
  }

  static String sha256(byte[] bytes) throws Exception {
    return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
  }
}
