package io.agentguard.app.web;

import io.agentguard.app.report.HtmlReportRenderer;
import io.agentguard.app.report.SarifWriter;
import io.agentguard.app.service.ScanService;
import io.agentguard.app.service.ScanViews.FindingView;
import io.agentguard.app.service.ScanViews.FlowsView;
import io.agentguard.app.service.ScanViews.PageView;
import io.agentguard.app.service.ScanViews.ScanOptions;
import io.agentguard.app.service.ScanViews.ScanView;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import io.agentguard.core.scoring.RiskScorer;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/** Async scans and their results and reports. */
@RestController
@RequestMapping("/api/v1/scans")
@Validated
public class ScanController {

  public static final MediaType SARIF = MediaType.parseMediaType("application/sarif+json");
  private final ScanService scans;
  private final SarifWriter sarif;
  private final HtmlReportRenderer html;
  private final RiskScorer scorer;

  public ScanController(
      ScanService scans, SarifWriter sarif, HtmlReportRenderer html, RiskScorer scorer) {
    this.scans = scans;
    this.sarif = sarif;
    this.html = html;
    this.scorer = scorer;
  }

  /** Body of {@code POST /scans}: an MCP client config and optional options. */
  public record ScanRequest(@NotNull JsonNode config, @Valid Options options) {}

  /** Scan options; {@code topK} is how many toxic paths are reported. */
  public record Options(Boolean llmClassifier, @Min(1) @Max(100) Integer topK) {}

  @Operation(summary = "Start a scan; returns 202 with the scan's location")
  @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ScanView> start(@RequestBody @Valid ScanRequest req) {
    ScanOptions opts =
        req.options() == null
            ? ScanOptions.defaults()
            : new ScanOptions(req.options().llmClassifier(), req.options().topK());
    UUID id = scans.start(req.config(), opts);
    return ResponseEntity.accepted()
        .location(URI.create("/api/v1/scans/" + id))
        .body(scans.view(id));
  }

  @Operation(summary = "Scan status, score and finding counts")
  @GetMapping("/{id}")
  public ScanView get(@PathVariable UUID id) {
    return scans.view(id);
  }

  @Operation(summary = "Findings of a completed scan, most severe first")
  @GetMapping("/{id}/findings")
  public PageView<FindingView> findings(
      @PathVariable UUID id,
      @RequestParam(required = false) Severity severity,
      @RequestParam(required = false) @Pattern(regexp = "AG-[A-Z]{2,3}-\\d{3}") String checkId,
      @RequestParam(defaultValue = "0") @Min(0) int page,
      @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
    return scans.findings(id, severity, checkId, page, size);
  }

  @Operation(summary = "Top toxic flows, minimum cut and greedy curve")
  @GetMapping("/{id}/flows")
  public FlowsView flows(@PathVariable UUID id) {
    return scans.flows(id);
  }

  @Operation(summary = "Full scan result as JSON")
  @GetMapping(value = "/{id}/report.json", produces = MediaType.APPLICATION_JSON_VALUE)
  public ScanResult json(@PathVariable UUID id) {
    return scans.result(id);
  }

  @Operation(summary = "SARIF 2.1.0 report")
  @GetMapping(value = "/{id}/report.sarif", produces = "application/sarif+json")
  public ResponseEntity<String> sarif(@PathVariable UUID id) {
    return ResponseEntity.ok().contentType(SARIF).body(sarif.write(scans.result(id), null));
  }

  @Operation(summary = "Self-contained HTML report")
  @GetMapping(value = "/{id}/report.html", produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> html(@PathVariable UUID id) {
    return ResponseEntity.ok()
        .contentType(MediaType.TEXT_HTML)
        .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'")
        .body(html.render(scans.result(id), scorer.name()));
  }
}
