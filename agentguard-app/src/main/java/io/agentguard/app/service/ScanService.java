package io.agentguard.app.service;

import io.agentguard.app.adapter.persistence.FindingEntity;
import io.agentguard.app.adapter.persistence.JpaScanRepositoryAdapter;
import io.agentguard.app.adapter.persistence.ScanEntity;
import io.agentguard.app.config.FlowProperties;
import io.agentguard.app.config.ScanProperties;
import io.agentguard.app.event.ScanCompleted;
import io.agentguard.app.service.ScanViews.FindingView;
import io.agentguard.app.service.ScanViews.FlowsView;
import io.agentguard.app.service.ScanViews.PageView;
import io.agentguard.app.service.ScanViews.ScanOptions;
import io.agentguard.app.service.ScanViews.ScanView;
import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.config.ConfigException;
import io.agentguard.core.config.McpConfigParser;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.graph.FlowSettings;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.port.PinRepositoryPort;
import io.agentguard.core.scan.RuleCatalog;
import io.agentguard.core.scan.ScanPipeline;
import io.agentguard.core.scoring.RiskScorer;
import io.agentguard.core.text.Redactor;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Use case: async scans. {@link #start} validates the config, stores the scan as QUEUED (with env
 * values and secret-looking args removed) and returns at once; a virtual thread then runs capture →
 * checks → drift → flows → score, at most {@code agentguard.scan.max-concurrent} at a time, and
 * stores COMPLETED or FAILED. Env values live only in memory for the duration of the scan.
 */
@Service
public class ScanService {

  private static final Logger log = LoggerFactory.getLogger(ScanService.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final int MAX_ERROR = 500;
  static final int MAX_TOP_K = 100;

  private final McpConfigParser parser;
  private final SnapshotService snapshots;
  private final JpaScanRepositoryAdapter scans;
  private final PinRepositoryPort pins;
  private final CheckEngine checks;
  private final DriftAnalyzer drift;
  private final CapabilityTagger tagger;
  private final FlowProperties flowProps;
  private final RiskScorer scorer;
  private final ClockPort clock;
  private final ApplicationEventPublisher publisher;
  private final ScanProperties props;
  private final Map<String, String> titles;
  private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
  private final Semaphore slots;

  public ScanService(
      McpConfigParser parser,
      SnapshotService snapshots,
      JpaScanRepositoryAdapter scans,
      PinRepositoryPort pins,
      CheckEngine checks,
      DriftAnalyzer drift,
      CapabilityTagger tagger,
      FlowProperties flowProps,
      RiskScorer scorer,
      ClockPort clock,
      ApplicationEventPublisher publisher,
      ScanProperties props,
      List<RuleCatalog.Rule> rules) {
    this.parser = parser;
    this.snapshots = snapshots;
    this.scans = scans;
    this.pins = pins;
    this.checks = checks;
    this.drift = drift;
    this.tagger = tagger;
    this.flowProps = flowProps;
    this.scorer = scorer;
    this.clock = clock;
    this.publisher = publisher;
    this.props = props;
    this.titles =
        rules.stream().collect(Collectors.toMap(RuleCatalog.Rule::id, RuleCatalog.Rule::title));
    this.slots = new Semaphore(props.maxConcurrent());
  }

  /**
   * Validates and queues a scan of the servers in {@code config} (an {@code mcpServers} object).
   *
   * @throws InvalidScanRequestException when the config is invalid or too large
   */
  public UUID start(JsonNode config, ScanOptions options) {
    ScanOptions opts = options == null ? ScanOptions.defaults() : options;
    if (opts.topK() != null && (opts.topK() < 1 || opts.topK() > MAX_TOP_K)) {
      throw new InvalidScanRequestException("options.topK must be between 1 and " + MAX_TOP_K);
    }
    List<McpServerRef> refs;
    try {
      refs = parser.parse(config);
    } catch (ConfigException e) {
      throw new InvalidScanRequestException(e.getMessage());
    }
    if (refs.isEmpty()) {
      throw new InvalidScanRequestException("config.mcpServers is empty");
    }
    if (refs.size() > props.maxServers()) {
      throw new InvalidScanRequestException(
          "at most " + props.maxServers() + " servers per scan, got " + refs.size());
    }
    UUID id = UUID.randomUUID();
    scans.create(id, sanitizedTarget(refs), JSON.writeValueAsString(opts), clock.now());
    executor.submit(() -> run(id, refs, opts));
    return id;
  }

  private void run(UUID id, List<McpServerRef> refs, ScanOptions opts) {
    try {
      slots.acquire();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      fail(id, e);
      return;
    }
    try {
      var started = clock.now();
      scans.running(id, started);
      CaptureResult capture = snapshots.capture(refs);
      ScanResult result = pipeline(opts).run(id, started, capture, refs, this::approved);
      scans.completed(result);
      log.info(
          "scan {} completed: score {} ({})", id, result.score().total(), result.score().band());
      publisher.publishEvent(
          new ScanCompleted(id, "COMPLETED", result.score().total(), result.score().band()));
    } catch (RuntimeException e) {
      fail(id, e);
    } finally {
      slots.release();
    }
  }

  private void fail(UUID id, Exception e) {
    log.error("scan {} failed", id, e);
    String msg =
        e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
    msg = Redactor.redact(msg);
    scans.failed(id, clock.now(), msg.length() > MAX_ERROR ? msg.substring(0, MAX_ERROR) : msg);
    publisher.publishEvent(new ScanCompleted(id, "FAILED", null, null));
  }

  private ScanPipeline pipeline(ScanOptions opts) {
    FlowSettings base = flowProps.settings();
    FlowSettings settings =
        new FlowSettings(
            base.maxPaths(),
            opts.topK() == null ? base.topK() : opts.topK(),
            base.greedyBudget(),
            base.essentialTools());
    return new ScanPipeline(checks, drift, new ToxicFlowAnalyzer(tagger, settings), scorer, clock);
  }

  private Optional<List<ToolDefinition>> approved(String serverKey) {
    List<ToolDefinition> tools = pins.approvedTools(serverKey);
    return tools.isEmpty() ? Optional.empty() : Optional.of(tools);
  }

  /** The submitted servers without env values; args that look like secrets are masked. */
  static String sanitizedTarget(List<McpServerRef> refs) {
    ObjectNode root = JSON.createObjectNode();
    ObjectNode servers = root.putObject("mcpServers");
    for (McpServerRef r : refs) {
      ObjectNode s = servers.putObject(r.key());
      s.put("transport", r.transport().name());
      r.commandOpt().ifPresent(c -> s.put("command", c));
      ArrayNode args = s.putArray("args");
      r.args().forEach(a -> args.add(Redactor.redact(a)));
      r.urlOpt().ifPresent(u -> s.put("url", u.toString()));
      ArrayNode envKeys = s.putArray("envKeys");
      r.env().keySet().stream().sorted().forEach(envKeys::add);
      s.put("thirdParty", r.thirdParty());
    }
    return JSON.writeValueAsString(root);
  }

  /** Status and summary of a scan. */
  public ScanView view(UUID id) {
    ScanEntity s = scans.find(id).orElseThrow(() -> new ScanNotFoundException(id));
    List<String> servers = new ArrayList<>();
    JSON.readTree(s.getTarget()).path("mcpServers").propertyNames().forEach(servers::add);
    Optional<ScanResult> r = scans.result(id);
    Map<String, Long> counts = new LinkedHashMap<>();
    r.ifPresent(
        res -> {
          Map<Severity, Long> bySev = new EnumMap<>(Severity.class);
          for (Severity sev : Severity.values()) {
            bySev.put(sev, res.count(sev));
          }
          bySev.forEach((k, v) -> counts.put(k.name(), v));
        });
    return new ScanView(
        s.getId(),
        s.getStatus(),
        s.getCreatedAt(),
        s.getStartedAt(),
        s.getFinishedAt(),
        s.getScore(),
        r.map(res -> res.score().band()).orElse(null),
        counts,
        servers,
        r.map(ScanResult::errors).orElse(List.of()),
        s.getError());
  }

  /** Findings of a scan, most severe first. */
  public PageView<FindingView> findings(
      UUID id, Severity severity, String checkId, int page, int size) {
    requireCompleted(id);
    var p = scans.findings(id, severity == null ? null : severity.name(), checkId, page, size);
    return new PageView<>(
        p.getContent().stream().map(this::view).toList(),
        p.getNumber(),
        p.getSize(),
        p.getTotalElements(),
        p.getTotalPages());
  }

  private FindingView view(FindingEntity f) {
    return new FindingView(
        f.getCheckId(),
        titles.getOrDefault(f.getCheckId(), ""),
        f.getOwaspRef(),
        f.getSeverity(),
        f.getScore(),
        f.getServerKey(),
        f.getToolName(),
        f.getEvidence() == null ? null : JSON.readTree(f.getEvidence()),
        f.getRemediation(),
        f.getConfidence() == null ? 0 : f.getConfidence().doubleValue());
  }

  /** Top flows, cut and greedy curve of a completed scan. */
  public FlowsView flows(UUID id) {
    ScanResult r = result(id);
    return new FlowsView(r.flows(), r.cut(), r.flowMetrics());
  }

  /** The full result of a completed scan. */
  public ScanResult result(UUID id) {
    requireCompleted(id);
    return scans.result(id).orElseThrow(() -> new ScanNotFoundException(id));
  }

  private void requireCompleted(UUID id) {
    ScanEntity s = scans.find(id).orElseThrow(() -> new ScanNotFoundException(id));
    if (!"COMPLETED".equals(s.getStatus())) {
      throw new ScanNotReadyException("scan " + id + " is " + s.getStatus());
    }
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }
}
