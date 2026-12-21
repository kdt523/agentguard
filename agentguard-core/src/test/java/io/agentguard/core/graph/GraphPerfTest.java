package io.agentguard.core.graph;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Performance gate: 300 tools across 30 servers, full analysis (tagging, graph, count, enumeration,
 * ranking, Dinic, greedy) in under 2 s. With {@code -Dagentguard.benchmarks.write=true} the
 * measured numbers are written to {@code benchmarks/results/graph_perf.json}.
 */
@Tag("perf")
class GraphPerfTest {

  private static final String[][] TEMPLATES = {
    {"fetch_page", "read_issue", "search_web", "browse_site"},
    {"read_file", "get_secret", "query_database", "read_env"},
    {"send_email", "http_post", "upload_report", "post_message"},
    {"add_numbers", "format_text", "convert_units", "get_time"}
  };
  private static final int SERVERS = 30;
  private static final int TOOLS_PER_SERVER = 10;

  /** Sizes measured for the benchmark file (servers x 10 tools): 100, 300, 1000 tools. */
  private static final int[] BENCH_SERVERS = {10, 30, 100};

  private static final int RUNS = 5;

  static List<ToolSnapshot> syntheticServers(long seed) {
    return syntheticServers(seed, SERVERS);
  }

  static List<ToolSnapshot> syntheticServers(long seed, int serverCount) {
    Random rnd = new Random(seed);
    List<ToolSnapshot> out = new ArrayList<>();
    for (int s = 0; s < serverCount; s++) {
      List<ToolDefinition> tools = new ArrayList<>();
      for (int t = 0; t < TOOLS_PER_SERVER; t++) {
        String[] group = TEMPLATES[rnd.nextInt(TEMPLATES.length)];
        String name = group[rnd.nextInt(group.length)] + "_" + t;
        tools.add(new ToolDefinition(name, "Synthetic tool " + t + ".", null, null, null));
      }
      out.add(new ToolSnapshot("srv" + s, "srv" + s, "1", Instant.EPOCH, tools, null, null, null));
    }
    return out;
  }

  /** One measured size: the last report and the sorted run times. */
  record Measured(int servers, ToxicFlowReport report, long[] millis) {
    long median() {
      return millis[RUNS / 2];
    }
  }

  static Measured measure(int serverCount) {
    List<ToolSnapshot> snaps = syntheticServers(42, serverCount);
    Map<String, McpServerRef> servers = new HashMap<>();
    snaps.forEach(s -> servers.put(s.serverKey(), TestTools.trusted(s.serverKey())));
    var analyzer = new ToxicFlowAnalyzer(CapabilityTagger.defaults(), FlowSettings.defaults());
    analyzer.analyze(snaps, servers, List.of()); // warm-up
    long[] millis = new long[RUNS];
    ToxicFlowReport report = null;
    for (int i = 0; i < RUNS; i++) {
      long t0 = System.nanoTime();
      report = analyzer.analyze(snaps, servers, List.of());
      millis[i] = (System.nanoTime() - t0) / 1_000_000;
    }
    Arrays.sort(millis);
    return new Measured(serverCount, report, millis);
  }

  @Test
  void analyze_300ToolsAcross30Servers_underTwoSeconds() throws IOException {
    Measured m = measure(SERVERS);
    assertThat(m.median()).as("median ms").isLessThan(2000);
    if (Boolean.getBoolean("agentguard.benchmarks.write")) {
      List<Measured> all = new ArrayList<>();
      for (int s : BENCH_SERVERS) {
        all.add(s == SERVERS ? m : measure(s));
      }
      write(all);
    }
  }

  private static void write(List<Measured> sizes) throws IOException {
    ObjectNode n = JsonMapper.builder().build().createObjectNode();
    n.put("benchmark", "graph_perf");
    n.put("measuredAt", Instant.now().toString());
    n.put("gitSha", git("rev-parse", "--short", "HEAD"));
    n.put("workingTreeDirty", !git("status", "--porcelain").isEmpty());
    n.put("jdk", System.getProperty("java.version"));
    n.put("os", System.getProperty("os.name") + " " + System.getProperty("os.arch"));
    n.put("cpus", Runtime.getRuntime().availableProcessors());
    n.put("seed", 42);
    n.put("runs", RUNS);
    var arr = n.putArray("sizes");
    for (Measured m : sizes) {
      ToxicFlowReport r = m.report();
      FlowGraph g =
          LayeredGraphBuilder.build(r.tagged(), FlowSettings.defaults().essentialTools()).graph();
      ObjectNode e = arr.addObject();
      e.put("servers", m.servers());
      e.put("tools", m.servers() * TOOLS_PER_SERVER);
      e.put("graphVertices", g.size());
      e.put("graphEdges", g.edgeCount());
      e.put("totalPathsCounted", r.totalPaths());
      e.put("pathsEnumerated", Math.min(r.totalPaths(), PathEnumerator.DEFAULT_MAX_PATHS));
      e.put("enumerationTruncated", r.truncated());
      e.put("minCutSize", r.cut().toolIds().size());
      e.put("medianMillis", m.median());
      var all = e.putArray("millisSorted");
      Arrays.stream(m.millis()).forEach(all::add);
    }
    n.put(
        "stagesTimed", "tagging, graph build, DP count, DFS enumeration, top-K, Dinic, greedy(3)");
    Path out = Path.of("..", "benchmarks", "results", "graph_perf.json");
    Files.createDirectories(out.getParent());
    Files.writeString(out, n.toPrettyString() + "\n", StandardCharsets.UTF_8);
  }

  private static String git(String... args) {
    List<String> cmd = new ArrayList<>(List.of("git"));
    cmd.addAll(List.of(args));
    try {
      Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
      String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
      return p.waitFor() == 0 ? out : "unknown";
    } catch (IOException e) {
      return "unknown";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return "unknown";
    }
  }
}
