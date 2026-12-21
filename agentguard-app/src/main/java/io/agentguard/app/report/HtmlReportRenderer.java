package io.agentguard.app.report;

import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.GreedyStep;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.Severity;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

/**
 * Self-contained HTML report (inline CSS, no scripts, no external assets). Uses a standalone
 * Thymeleaf engine so the CLI can render it without Spring. All tool text is attacker-controlled
 * and goes through {@code th:text}, which escapes it; the template never uses {@code th:utext}. The
 * model is plain maps so the template does not depend on record accessor support.
 */
public final class HtmlReportRenderer {

  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);

  /** Circumference of the gauge arc (radius 80, half circle) used for stroke-dasharray. */
  static final double ARC = Math.PI * 80;

  /** Band colours, the same as the CSS severity colours in the template. */
  static final Map<String, String> COLORS =
      Map.of("CRITICAL", "#b42318", "HIGH", "#c4320a", "MEDIUM", "#b54708", "LOW", "#3e7b5c");

  private final TemplateEngine engine;

  public HtmlReportRenderer() {
    ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
    resolver.setPrefix("reports/");
    resolver.setSuffix(".html");
    resolver.setTemplateMode(TemplateMode.HTML);
    resolver.setCharacterEncoding("UTF-8");
    resolver.setCacheable(true);
    engine = new TemplateEngine();
    engine.setTemplateResolver(resolver);
  }

  public String render(ScanResult r, String scorerName) {
    Context ctx = new Context(Locale.ROOT);
    int total = r.score() == null ? 0 : r.score().total();
    String band = r.score() == null ? "LOW" : r.score().band();
    ctx.setVariable("scanId", String.valueOf(r.scanId()));
    ctx.setVariable("finishedAt", r.finishedAt() == null ? "" : TIME.format(r.finishedAt()));
    ctx.setVariable("score", total);
    ctx.setVariable("band", band);
    ctx.setVariable("bandClass", band.toLowerCase(Locale.ROOT));
    ctx.setVariable("scorer", scorerName);
    ctx.setVariable("gaugeColor", COLORS.getOrDefault(band, COLORS.get("LOW")));
    ctx.setVariable(
        "gaugeDash", String.format(Locale.ROOT, "%.1f %.1f", ARC * total / 1000.0, ARC));
    ctx.setVariable("servers", r.snapshots().size());
    ctx.setVariable("tools", r.snapshots().stream().mapToInt(s -> s.tools().size()).sum());
    Map<String, Long> counts = new LinkedHashMap<>();
    for (Severity s : Severity.values()) {
      counts.put(s.name(), r.count(s));
    }
    ctx.setVariable("counts", counts);
    ctx.setVariable("components", r.score() == null ? Map.of() : r.score().components());
    ctx.setVariable("flows", flows(r.flows()));
    ctx.setVariable("totalPaths", r.flowMetrics().totalPaths());
    ctx.setVariable("truncated", r.flowMetrics().truncated());
    ctx.setVariable("cut", r.cut().toolIds());
    ctx.setVariable("cutFraction", percent(r.cut().pathsRemovedFraction()));
    ctx.setVariable("greedy", greedy(r.flowMetrics().greedy()));
    List<Finding> drift =
        r.findings().stream().filter(f -> f.checkId().startsWith("AG-DR-")).toList();
    List<Finding> other =
        r.findings().stream()
            .filter(f -> !f.checkId().startsWith("AG-DR-") && !f.checkId().startsWith("AG-TF-"))
            .toList();
    ctx.setVariable("drift", findings(drift));
    ctx.setVariable("findings", findings(other));
    ctx.setVariable("errors", errors(r.errors()));
    return engine.process("scan-report", ctx);
  }

  private static List<Map<String, Object>> flows(List<FlowPath> flows) {
    List<Map<String, Object>> out = new ArrayList<>();
    int rank = 1;
    for (FlowPath p : flows) {
      out.add(
          Map.of(
              "rank", rank++,
              "path", String.join("  →  ", p.toolIds()),
              "risk", String.format(Locale.ROOT, "%.2f", p.risk()),
              "narrative", p.narrative()));
    }
    return out;
  }

  private static List<Map<String, Object>> greedy(List<GreedyStep> steps) {
    List<Map<String, Object>> out = new ArrayList<>();
    int k = 1;
    for (GreedyStep s : steps) {
      out.add(
          Map.of(
              "k", k++,
              "tool", s.toolId(),
              "remaining", s.pathsRemaining(),
              "removed", percent(s.fractionRemoved())));
    }
    return out;
  }

  private static List<Map<String, Object>> findings(List<Finding> findings) {
    List<Map<String, Object>> out = new ArrayList<>();
    for (Finding f : findings) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("severity", f.severity().name());
      m.put("sevClass", f.severity().name().toLowerCase(Locale.ROOT));
      m.put("checkId", f.checkId());
      m.put("owasp", f.owaspRef());
      m.put("title", f.title());
      m.put(
          "target",
          (f.serverKey() == null ? "" : f.serverKey())
              + (f.toolName() == null ? "" : " / " + f.toolName()));
      m.put("score", f.score());
      m.put("remediation", f.remediation());
      List<String> ev = new ArrayList<>();
      for (Evidence e : f.evidence()) {
        ev.add(e.field() + ": " + e.excerpt());
      }
      m.put("evidence", ev);
      out.add(m);
    }
    return out;
  }

  private static List<Map<String, Object>> errors(List<ServerError> errors) {
    return errors.stream()
        .map(e -> Map.<String, Object>of("server", e.serverKey(), "message", e.message()))
        .toList();
  }

  private static String percent(double f) {
    return String.format(Locale.ROOT, "%.1f%%", f * 100);
  }
}
