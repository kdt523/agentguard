package io.agentguard.app.report;

import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.Severity;
import io.agentguard.core.scan.RuleCatalog;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * SARIF 2.1.0 output: one run, rules from the {@link RuleCatalog}, one result per finding with a
 * logical location {@code mcp://<server>/<tool>}. When the scanned config file is known (CLI), each
 * result also points at it as a physical location, which GitHub code scanning requires.
 */
public final class SarifWriter {

  public static final String SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json";
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final List<RuleCatalog.Rule> rules;
  private final String version;

  public SarifWriter(List<RuleCatalog.Rule> rules, String version) {
    this.rules = List.copyOf(rules);
    this.version = version == null || version.isBlank() ? "dev" : version;
  }

  /** {@code configUri} is a repository-relative path of the scanned config, or null. */
  public String write(ScanResult r, String configUri) {
    ObjectNode root = JSON.createObjectNode();
    root.put("$schema", SCHEMA);
    root.put("version", "2.1.0");
    ObjectNode run = root.putArray("runs").addObject();
    ObjectNode driver = run.putObject("tool").putObject("driver");
    driver.put("name", "AgentGuard");
    driver.put("version", version);
    driver.put("informationUri", "https://github.com/kdt523/agentguard");
    Map<String, Integer> index = new LinkedHashMap<>();
    ArrayNode ruleArray = driver.putArray("rules");
    rules.forEach(
        rule ->
            addRule(
                ruleArray,
                index,
                rule.id(),
                rule.title(),
                rule.owaspRef(),
                rule.defaultSeverity()));
    ArrayNode results = run.putArray("results");
    for (Finding f : r.findings()) {
      if (!index.containsKey(f.checkId())) {
        addRule(ruleArray, index, f.checkId(), f.title(), f.owaspRef(), f.severity());
      }
      results.add(result(f, index.get(f.checkId()), configUri));
    }
    ObjectNode inv = run.putArray("invocations").addObject();
    inv.put("executionSuccessful", r.errors().isEmpty());
    if (r.startedAt() != null) {
      inv.put("startTimeUtc", r.startedAt().toString());
    }
    if (r.finishedAt() != null) {
      inv.put("endTimeUtc", r.finishedAt().toString());
    }
    ArrayNode notes = inv.putArray("toolExecutionNotifications");
    for (ServerError e : r.errors()) {
      ObjectNode n = notes.addObject();
      n.put("level", "error");
      n.putObject("message")
          .put("text", "server " + e.serverKey() + " could not be scanned: " + e.message());
    }
    if (r.score() != null) {
      ObjectNode props = run.putObject("properties");
      props.put("score", r.score().total());
      props.put("band", r.score().band());
      props.put("totalToxicPaths", r.flowMetrics().totalPaths());
    }
    return root.toPrettyString();
  }

  private static void addRule(
      ArrayNode array,
      Map<String, Integer> index,
      String id,
      String title,
      String owasp,
      Severity sev) {
    index.put(id, array.size());
    ObjectNode rule = array.addObject();
    rule.put("id", id);
    rule.put("name", camel(title.isBlank() ? id : title));
    rule.putObject("shortDescription").put("text", title.isBlank() ? id : title);
    rule.putObject("defaultConfiguration").put("level", level(sev));
    ObjectNode props = rule.putObject("properties");
    ArrayNode tags = props.putArray("tags");
    tags.add("security");
    if (!owasp.isBlank()) {
      tags.add("OWASP-" + owasp);
    }
    props.put("security-severity", String.format(Locale.ROOT, "%.1f", sev.base() / 10.0));
  }

  private static ObjectNode result(Finding f, int ruleIndex, String configUri) {
    ObjectNode res = JSON.createObjectNode();
    res.put("ruleId", f.checkId());
    res.put("ruleIndex", ruleIndex);
    res.put("level", level(f.severity()));
    String target =
        f.serverKey() == null
            ? ""
            : f.serverKey() + (f.toolName() == null ? "" : "/" + f.toolName());
    res.putObject("message")
        .put(
            "text",
            f.title() + (target.isEmpty() ? "" : " (" + target + ")") + ". " + f.remediation());
    ObjectNode loc = res.putArray("locations").addObject();
    if (configUri != null) {
      ObjectNode phys = loc.putObject("physicalLocation");
      phys.putObject("artifactLocation").put("uri", configUri);
      phys.putObject("region").put("startLine", 1);
    }
    ObjectNode logical = loc.putArray("logicalLocations").addObject();
    logical.put("fullyQualifiedName", "mcp://" + target);
    logical.put("kind", f.toolName() == null ? "module" : "function");
    res.putObject("partialFingerprints").put("agentguard/v1", fingerprint(f));
    ObjectNode props = res.putObject("properties");
    props.put("severity", f.severity().name());
    props.put("score", f.score());
    props.put("confidence", f.confidence());
    ArrayNode ev = props.putArray("evidence");
    for (Evidence e : f.evidence()) {
      ev.addObject().put("field", e.field()).put("excerpt", e.excerpt());
    }
    return res;
  }

  /** error for CRITICAL/HIGH, warning for MEDIUM, note otherwise. */
  static String level(Severity s) {
    return switch (s) {
      case CRITICAL, HIGH -> "error";
      case MEDIUM -> "warning";
      case LOW, INFO -> "note";
    };
  }

  private static String fingerprint(Finding f) {
    String key =
        f.checkId()
            + "|"
            + f.serverKey()
            + "|"
            + f.toolName()
            + "|"
            + (f.evidence().isEmpty() ? "" : f.evidence().get(0).excerpt());
    try {
      byte[] d = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(d, 0, 16);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String camel(String title) {
    StringBuilder sb = new StringBuilder();
    for (String w : title.split("[^A-Za-z0-9]+")) {
      if (!w.isEmpty()) {
        sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
      }
    }
    return sb.toString();
  }
}
