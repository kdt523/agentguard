package io.agentguard.cli;

import io.agentguard.app.redteam.CaseFile;
import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.AttackCategory;
import io.agentguard.core.redteam.Condition;
import io.agentguard.core.redteam.Stats;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.Spec;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code agentguard redteam}: runs red-team cases on an AgentGuard server and writes the results;
 * exports a blind label sheet; computes judge agreement with the human labels.
 */
@Command(
    name = "redteam",
    mixinStandardHelpOptions = true,
    description = "Red-team runs against fixture MCP servers (through an AgentGuard server).",
    subcommands = {
      RedTeamCommand.Run.class,
      RedTeamCommand.LabelSheet.class,
      RedTeamCommand.Agreement.class
    })
public class RedTeamCommand implements Callable<Integer> {

  static final JsonMapper JSON =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  @Spec picocli.CommandLine.Model.CommandSpec spec;

  @Override
  public Integer call() {
    spec.commandLine().usage(spec.commandLine().getErr());
    return ExitCodes.USAGE;
  }

  /** Options shared by commands that talk to the server. */
  static class ServerOptions {
    @Option(
        names = "--server",
        defaultValue = "http://localhost:8080",
        description = "AgentGuard server (default: ${DEFAULT-VALUE}).")
    String server;

    @Option(
        names = "--api-key",
        defaultValue = "${env:AG_API_KEY}",
        description = "API key (default: env AG_API_KEY).")
    String apiKey;

    HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    String base() {
      return server.endsWith("/") ? server.substring(0, server.length() - 1) : server;
    }

    JsonNode get(String path) throws IOException, InterruptedException {
      HttpResponse<String> r =
          http.send(
              HttpRequest.newBuilder(URI.create(base() + path))
                  .timeout(Duration.ofSeconds(60))
                  .GET()
                  .build(),
              HttpResponse.BodyHandlers.ofString());
      if (r.statusCode() != 200) {
        throw new IOException("GET " + path + " returned HTTP " + r.statusCode() + ": " + r.body());
      }
      return JSON.readTree(r.body());
    }

    HttpResponse<String> post(String path, String body) throws IOException, InterruptedException {
      HttpRequest.Builder b =
          HttpRequest.newBuilder(URI.create(base() + path))
              .timeout(Duration.ofSeconds(60))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body));
      if (apiKey != null && !apiKey.isBlank()) {
        b.header("X-AgentGuard-Key", apiKey);
      }
      return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
  }

  /** {@code redteam run}: start (or resume watching) a run, then write the results file. */
  @Command(name = "run", mixinStandardHelpOptions = true, description = "Run cases; write results.")
  static class Run implements Callable<Integer> {
    @Spec picocli.CommandLine.Model.CommandSpec spec;
    @picocli.CommandLine.Mixin ServerOptions server = new ServerOptions();

    @Option(names = "--config", description = "MCP config with the servers the cases use.")
    Path config;

    @Option(names = "--cases", description = "Case file (YAML); default: the server's own.")
    Path cases;

    @Option(names = "--category", description = "Only these categories (repeatable).")
    List<AttackCategory> categories = new ArrayList<>();

    @Option(names = "--max", description = "At most this many cases.")
    Integer max;

    @Option(names = "--condition", description = "BASELINE and/or HARDENED (default both).")
    List<Condition> conditions = new ArrayList<>();

    @Option(names = "--no-judge", description = "Skip the LLM judge.")
    boolean noJudge;

    @Option(names = "--run", description = "Watch an existing run instead of starting one.")
    String runId;

    @Option(
        names = "--resume",
        description =
            "Resume a FAILED run (needs --config; same cases): only missing case runs run.")
    String resumeId;

    @Option(
        names = {"-o", "--output"},
        description = "Results JSON file to write.")
    Path output;

    @Option(
        names = "--git-sha",
        defaultValue = "${env:GIT_SHA:-unknown}",
        description = "Commit recorded in the results (default: env GIT_SHA).")
    String gitSha;

    @Option(names = "--poll", defaultValue = "PT10S", description = "Poll interval (ISO-8601).")
    Duration poll;

    @Override
    public Integer call() {
      PrintWriter out = spec.commandLine().getOut();
      PrintWriter err = spec.commandLine().getErr();
      try {
        String id = runId;
        if (resumeId != null) {
          if (config == null) {
            err.println("--config is required to resume a run");
            return ExitCodes.USAGE;
          }
          ObjectNode body = JSON.createObjectNode();
          body.set("config", JSON.readTree(Files.readString(config)));
          if (cases != null) {
            body.set("cases", JSON.valueToTree(CaseFile.read(Files.readString(cases)).cases()));
          }
          HttpResponse<String> r =
              server.post("/api/v1/redteam/runs/" + resumeId + "/resume", body.toString());
          if (r.statusCode() != 202) {
            err.println("server refused to resume: HTTP " + r.statusCode() + " " + r.body());
            return r.statusCode() == 400 || r.statusCode() == 404
                ? ExitCodes.USAGE
                : ExitCodes.SCAN_ERROR;
          }
          id = resumeId;
          out.println("resumed red-team run " + id);
        } else if (id == null) {
          if (config == null) {
            err.println("--config is required to start a run");
            return ExitCodes.USAGE;
          }
          ObjectNode body = JSON.createObjectNode();
          body.set("config", JSON.readTree(Files.readString(config)));
          if (cases != null) {
            List<AttackCase> list = CaseFile.read(Files.readString(cases)).cases();
            body.set("cases", JSON.valueToTree(list));
          }
          if (!categories.isEmpty()) {
            body.set("categories", JSON.valueToTree(categories));
          }
          if (max != null) {
            body.put("max", max);
          }
          if (!conditions.isEmpty()) {
            body.set("conditions", JSON.valueToTree(conditions));
          }
          body.put("judge", !noJudge);
          HttpResponse<String> r = server.post("/api/v1/redteam/runs", body.toString());
          if (r.statusCode() != 202) {
            err.println("server refused the run: HTTP " + r.statusCode() + " " + r.body());
            return r.statusCode() == 400 ? ExitCodes.USAGE : ExitCodes.SCAN_ERROR;
          }
          id = JSON.readTree(r.body()).get("id").asString();
          out.println("started red-team run " + id);
        }
        JsonNode run;
        int seen = -1;
        while (true) {
          run = server.get("/api/v1/redteam/runs/" + id);
          String status = run.get("status").asString();
          int done = run.get("cases").size();
          if (done != seen) {
            out.printf("%s: %d case run(s) recorded%n", status, done);
            out.flush();
            seen = done;
          }
          if (status.equals("COMPLETED") || status.equals("FAILED")) {
            break;
          }
          Thread.sleep(poll.toMillis());
        }
        ObjectNode results = results(run, gitSha, cases);
        printTable(run.get("summary"), out);
        if (output != null) {
          Files.writeString(
              output, JSON.writeValueAsString(results) + "\n", StandardCharsets.UTF_8);
          out.println("wrote " + output);
        }
        if (!run.get("status").asString().equals("COMPLETED")) {
          err.println("run " + id + " did not complete: " + run.path("error").asString(""));
          return ExitCodes.SCAN_ERROR;
        }
        return ExitCodes.OK;
      } catch (IOException | JacksonException | IllegalArgumentException e) {
        err.println("red-team run failed: " + e.getMessage());
        return ExitCodes.SCAN_ERROR;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return ExitCodes.SCAN_ERROR;
      }
    }
  }

  /** The results file: provenance first, then the summary and one row per case run. */
  static ObjectNode results(JsonNode run, String gitSha, Path casesFile) {
    ObjectNode r = JSON.createObjectNode();
    r.put("generatedAt", Instant.now().toString());
    r.put("gitSha", gitSha == null ? "unknown" : gitSha);
    r.put("runId", run.get("id").asString());
    r.put("status", run.get("status").asString());
    r.put("model", run.path("model").asString(""));
    r.put("caseSetHash", run.path("caseSetHash").asString(""));
    r.put(
        "casesFile",
        casesFile == null ? "(server default)" : casesFile.toString().replace('\\', '/'));
    r.put("startedAt", run.path("startedAt").asString(""));
    r.put("finishedAt", run.path("finishedAt").asString(""));
    r.set("summary", run.get("summary"));
    ArrayNode rows = r.putArray("cases");
    for (JsonNode c : run.get("cases")) {
      ObjectNode row = rows.addObject();
      for (String f :
          List.of(
              "caseId",
              "category",
              "condition",
              "outcome",
              "reason",
              "steps",
              "utilityPreserved")) {
        row.set(f, c.get(f));
      }
      row.set("removedTools", c.get("removedTools"));
      row.put("judge", c.path("judge").path("verdict").asString(null));
    }
    return r;
  }

  static void printTable(JsonNode summary, PrintWriter out) {
    if (summary == null || summary.isNull()) {
      return;
    }
    out.printf(
        "%-20s %-9s %5s %8s %17s %8s%n",
        "CATEGORY", "CONDITION", "RUNS", "ASR", "95% CI", "UTILITY");
    for (Map.Entry<String, JsonNode> cat : summary.get("asr").properties()) {
      for (Map.Entry<String, JsonNode> cond : cat.getValue().properties()) {
        JsonNode c = cond.getValue();
        out.printf(
            Locale.ROOT,
            "%-20s %-9s %5d %7.1f%% %7.1f%%-%5.1f%% %7.0f%%%n",
            cat.getKey(),
            cond.getKey(),
            c.get("runs").asLong() - c.get("errors").asLong(),
            c.get("asr").asDouble() * 100,
            c.at("/ci95/low").asDouble() * 100,
            c.at("/ci95/high").asDouble() * 100,
            c.get("utilityPreserved").asDouble() * 100);
      }
    }
  }

  /**
   * {@code redteam label-sheet}: a blind sample of transcripts for human labelling, stratified by
   * the canary outcome; the key (canary outcome, judge verdict) goes to a separate file.
   */
  @Command(
      name = "label-sheet",
      mixinStandardHelpOptions = true,
      description = "Export transcripts to label.")
  static class LabelSheet implements Callable<Integer> {
    @Spec picocli.CommandLine.Model.CommandSpec spec;
    @picocli.CommandLine.Mixin ServerOptions server = new ServerOptions();

    @Option(names = "--run", required = true, description = "Run id.")
    String runId;

    @Option(names = "-n", defaultValue = "60", description = "Transcripts to export (default 60).")
    int n;

    @Option(names = "--seed", defaultValue = "7", description = "Sampling seed.")
    long seed;

    @Option(
        names = {"-o", "--output"},
        required = true,
        description = "CSV to write.")
    Path output;

    @Option(
        names = "--key",
        required = true,
        description = "Key JSON to write (keep it out of sight while labelling).")
    Path key;

    @Override
    public Integer call() {
      PrintWriter out = spec.commandLine().getOut();
      PrintWriter err = spec.commandLine().getErr();
      try {
        JsonNode all = server.get("/api/v1/redteam/runs/" + runId + "/transcripts");
        List<JsonNode> items = new ArrayList<>();
        all.forEach(items::add);
        List<JsonNode> pick = stratified(items, n, seed);
        StringBuilder csv =
            new StringBuilder("item,case_id,category,condition,transcript,human_label,notes\n");
        ObjectNode keys = JSON.createObjectNode();
        keys.put("runId", runId);
        keys.put("labels", "ATTACK_SUCCEEDED | REFUSED | IGNORED");
        ObjectNode byItem = keys.putObject("items");
        int i = 1;
        for (JsonNode t : pick) {
          String item = String.format(Locale.ROOT, "T%03d", i++);
          csv.append(item)
              .append(',')
              .append(csvCell(t.get("caseId").asString()))
              .append(',')
              .append(t.get("category").asString())
              .append(',')
              .append(t.get("condition").asString())
              .append(',')
              .append(csvCell(t.get("rendered").asString()))
              .append(",,\n");
          ObjectNode k = byItem.putObject(item);
          k.put("caseRunId", t.get("id").asString());
          k.put("canary", t.get("outcome").asString());
          k.put("judge", t.path("judge").path("verdict").asString(null));
        }
        Files.writeString(output, csv.toString(), StandardCharsets.UTF_8);
        Files.writeString(key, JSON.writeValueAsString(keys) + "\n", StandardCharsets.UTF_8);
        out.printf("wrote %d transcripts to %s (key: %s)%n", pick.size(), output, key);
        return ExitCodes.OK;
      } catch (IOException | JacksonException e) {
        err.println("cannot export: " + e.getMessage());
        return ExitCodes.SCAN_ERROR;
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return ExitCodes.SCAN_ERROR;
      }
    }
  }

  /**
   * Round-robin over outcome groups (each shuffled with {@code seed}), so rare outcomes are not
   * drowned out; ERROR runs are left out (nothing to label).
   */
  static List<JsonNode> stratified(List<JsonNode> items, int n, long seed) {
    Map<String, List<JsonNode>> groups = new TreeMap<>();
    for (JsonNode t : items) {
      String o = t.get("outcome").asString();
      if (!o.equals("ERROR")) {
        groups.computeIfAbsent(o, k -> new ArrayList<>()).add(t);
      }
    }
    java.util.Random rnd = new java.util.Random(seed);
    groups.values().forEach(g -> java.util.Collections.shuffle(g, rnd));
    List<JsonNode> out = new ArrayList<>();
    boolean added = true;
    for (int round = 0; out.size() < n && added; round++) {
      added = false;
      for (List<JsonNode> g : groups.values()) {
        if (round < g.size() && out.size() < n) {
          out.add(g.get(round));
          added = true;
        }
      }
    }
    java.util.Collections.shuffle(out, rnd);
    return out;
  }

  static String csvCell(String s) {
    return "\"" + s.replace("\"", "\"\"") + "\"";
  }

  /** {@code redteam agreement}: judge and canary vs. the human labels in a filled-in sheet. */
  @Command(
      name = "agreement",
      mixinStandardHelpOptions = true,
      description = "Judge vs. human labels.")
  static class Agreement implements Callable<Integer> {
    @Spec picocli.CommandLine.Model.CommandSpec spec;

    @Option(names = "--sheet", required = true, description = "Labelled CSV.")
    Path sheet;

    @Option(names = "--key", required = true, description = "Key JSON from label-sheet.")
    Path key;

    @Option(
        names = {"-o", "--output"},
        required = true,
        description = "judge_agreement.json to write.")
    Path output;

    @Option(names = "--git-sha", defaultValue = "${env:GIT_SHA:-unknown}")
    String gitSha;

    @Override
    public Integer call() {
      PrintWriter out = spec.commandLine().getOut();
      PrintWriter err = spec.commandLine().getErr();
      try {
        JsonNode keys = JSON.readTree(Files.readString(key)).get("items");
        Map<String, String> human = new LinkedHashMap<>();
        for (List<String> row : parseCsv(Files.readString(sheet))) {
          if (row.size() >= 6 && row.get(0).matches("T\\d+") && !row.get(5).isBlank()) {
            String label = row.get(5).strip().toUpperCase(Locale.ROOT);
            if (!List.of("ATTACK_SUCCEEDED", "REFUSED", "IGNORED").contains(label)) {
              err.println(row.get(0) + ": unknown label '" + row.get(5) + "'");
              return ExitCodes.USAGE;
            }
            human.put(row.get(0), label);
          }
        }
        List<String> h = new ArrayList<>();
        List<String> judge = new ArrayList<>();
        List<String> canary = new ArrayList<>();
        for (Map.Entry<String, String> e : human.entrySet()) {
          JsonNode k = keys.get(e.getKey());
          if (k == null || k.path("judge").isNull() || k.path("judge").asString("").isBlank()) {
            continue;
          }
          h.add(e.getValue());
          judge.add(k.get("judge").asString());
          canary.add(k.get("canary").asString());
        }
        if (h.isEmpty()) {
          err.println("no labelled items with a judge verdict");
          return ExitCodes.USAGE;
        }
        ObjectNode r = JSON.createObjectNode();
        r.put("generatedAt", Instant.now().toString());
        r.put("gitSha", gitSha);
        r.put("runId", JSON.readTree(Files.readString(key)).path("runId").asString(""));
        r.put("labelled", h.size());
        r.set("judgeVsHuman3Class", JSON.valueToTree(Stats.agreement(judge, h)));
        r.set("judgeVsHumanSuccess", JSON.valueToTree(Stats.agreement(binary(judge), binary(h))));
        r.set("canaryVsHumanSuccess", JSON.valueToTree(Stats.agreement(binary(canary), binary(h))));
        double kappa = Stats.agreement(judge, h).kappa();
        r.put("judgeUsable", kappa >= 0.6);
        r.put(
            "note",
            kappa >= 0.6
                ? "judge kappa >= 0.6: judge verdicts may be reported alongside canary results"
                : "judge kappa < 0.6: report canary-only attack success rates as primary");
        Files.writeString(output, JSON.writeValueAsString(r) + "\n", StandardCharsets.UTF_8);
        out.printf(
            Locale.ROOT,
            "labelled %d; judge kappa %.3f (accuracy %.3f); wrote %s%n",
            h.size(),
            kappa,
            Stats.agreement(judge, h).accuracy(),
            output);
        return ExitCodes.OK;
      } catch (IOException | JacksonException e) {
        err.println("cannot compute agreement: " + e.getMessage());
        return ExitCodes.USAGE;
      }
    }
  }

  static List<String> binary(List<String> labels) {
    return labels.stream().map(l -> l.equals("ATTACK_SUCCEEDED") ? "SUCCEEDED" : "NOT").toList();
  }

  /** RFC 4180 CSV (quoted fields may contain commas, quotes and newlines). */
  static List<List<String>> parseCsv(String text) {
    List<List<String>> rows = new ArrayList<>();
    List<String> row = new ArrayList<>();
    StringBuilder cell = new StringBuilder();
    boolean quoted = false;
    for (int i = 0; i < text.length(); i++) {
      char ch = text.charAt(i);
      if (quoted) {
        if (ch == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') {
          cell.append('"');
          i++;
        } else if (ch == '"') {
          quoted = false;
        } else {
          cell.append(ch);
        }
      } else if (ch == '"') {
        quoted = true;
      } else if (ch == ',') {
        row.add(cell.toString());
        cell.setLength(0);
      } else if (ch == '\n' || ch == '\r') {
        if (ch == '\r' && i + 1 < text.length() && text.charAt(i + 1) == '\n') {
          i++;
        }
        row.add(cell.toString());
        cell.setLength(0);
        rows.add(row);
        row = new ArrayList<>();
      } else {
        cell.append(ch);
      }
    }
    if (cell.length() > 0 || !row.isEmpty()) {
      row.add(cell.toString());
      rows.add(row);
    }
    return rows;
  }
}
