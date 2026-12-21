package io.agentguard.app.service;

import io.agentguard.app.adapter.persistence.DriftEventEntity;
import io.agentguard.app.adapter.persistence.DriftEventRepository;
import io.agentguard.app.adapter.persistence.JpaSnapshotRepositoryAdapter;
import io.agentguard.app.event.ToolDriftDetected;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.drift.ToolDiff;
import io.agentguard.core.drift.ToolHasher;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.port.PinRepositoryPort;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Use case: re-capture every pinned server, diff against its pins, store new drift events and
 * publish {@link ToolDriftDetected}. An event is stored once per (server, tool, check, new
 * version): repeated scans of an unchanged drifted tool do not re-alert.
 */
@Service
public class DriftService {

  private static final Logger log = LoggerFactory.getLogger(DriftService.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final SnapshotService snapshots;
  private final JpaSnapshotRepositoryAdapter servers;
  private final PinRepositoryPort pins;
  private final DriftAnalyzer analyzer;
  private final DriftEventRepository events;
  private final ApplicationEventPublisher publisher;
  private final ClockPort clock;
  private final Function<String, String> env;

  @Autowired
  public DriftService(
      SnapshotService snapshots,
      JpaSnapshotRepositoryAdapter servers,
      PinRepositoryPort pins,
      DriftAnalyzer analyzer,
      DriftEventRepository events,
      ApplicationEventPublisher publisher,
      ClockPort clock) {
    this(snapshots, servers, pins, analyzer, events, publisher, clock, System::getenv);
  }

  DriftService(
      SnapshotService snapshots,
      JpaSnapshotRepositoryAdapter servers,
      PinRepositoryPort pins,
      DriftAnalyzer analyzer,
      DriftEventRepository events,
      ApplicationEventPublisher publisher,
      ClockPort clock,
      Function<String, String> env) {
    this.snapshots = snapshots;
    this.servers = servers;
    this.pins = pins;
    this.analyzer = analyzer;
    this.events = events;
    this.publisher = publisher;
    this.clock = clock;
    this.env = env;
  }

  /** Result of re-scanning one server. */
  public record Outcome(String serverKey, DriftAnalyzer.Result result, List<Finding> newFindings) {}

  /** Re-scans every pinned server; servers that cannot be fetched are logged and skipped. */
  public List<Outcome> rescanAll() {
    List<McpServerRef> refs = new ArrayList<>();
    for (String key : pins.pinnedServers()) {
      servers
          .serverRef(key, env)
          .ifPresentOrElse(
              refs::add, () -> log.warn("pinned server {} is not registered; skipped", key));
    }
    CaptureResult capture = snapshots.capture(refs);
    capture.errors().forEach(e -> log.warn("re-scan of {} failed: {}", e.serverKey(), e.message()));
    Map<String, McpServerRef> byKey =
        refs.stream().collect(java.util.stream.Collectors.toMap(McpServerRef::key, r -> r));
    List<Outcome> out = new ArrayList<>();
    for (ToolSnapshot s : capture.snapshots()) {
      out.add(rescan(byKey.get(s.serverKey()), s));
    }
    return out;
  }

  private Outcome rescan(McpServerRef ref, ToolSnapshot current) {
    List<ToolDefinition> approved = pins.approvedTools(current.serverKey());
    DriftAnalyzer.Result result = analyzer.analyze(ref, approved, current);
    Instant now = clock.now();
    List<Finding> fresh = new ArrayList<>();
    for (Finding f : result.findings()) {
      if (store(result, f, now)) {
        fresh.add(f);
      }
    }
    if (!fresh.isEmpty()) {
      log.warn("drift on server {}: {} new finding(s)", current.serverKey(), fresh.size());
      publisher.publishEvent(new ToolDriftDetected(current.serverKey(), fresh, now));
    }
    return new Outcome(current.serverKey(), result, fresh);
  }

  /** Stores the event unless the same drift (same new version) was already recorded. */
  private boolean store(DriftAnalyzer.Result result, Finding f, Instant now) {
    Optional<ToolDiff> diff =
        result.report().changed().stream()
            .filter(d -> d.toolName().equals(f.toolName()))
            .findFirst();
    Optional<ToolDefinition> added =
        result.report().added().stream().filter(t -> t.name().equals(f.toolName())).findFirst();
    String oldSha = diff.map(ToolDiff::oldSha256).orElse(null);
    String newSha =
        diff.map(ToolDiff::newSha256).orElseGet(() -> added.map(ToolHasher::sha256).orElse(null));
    boolean seen =
        events
            .findFirstByServerKeyAndToolNameAndCheckIdOrderByDetectedAtDesc(
                f.serverKey(), f.toolName(), f.checkId())
            .filter(e -> java.util.Objects.equals(e.getNewSha(), newSha))
            .isPresent();
    if (seen) {
      return false;
    }
    ObjectNode body = JSON.createObjectNode();
    body.set("finding", JSON.valueToTree(f));
    diff.ifPresent(d -> body.set("toolDiff", JSON.valueToTree(d)));
    added.ifPresent(t -> body.set("addedTool", JSON.valueToTree(t)));
    events.save(
        new DriftEventEntity(
            f.serverKey(),
            f.toolName(),
            f.checkId(),
            f.severity().name(),
            oldSha,
            newSha,
            JSON.writeValueAsString(body),
            now));
    return true;
  }

  /**
   * Drift events of a server, newest first.
   *
   * @throws UnknownServerException when the server was never registered or pinned
   */
  @Transactional(readOnly = true)
  public List<DriftEventView> events(String serverKey) {
    if (!servers.isKnown(serverKey) && !pins.pinnedServers().contains(serverKey)) {
      throw new UnknownServerException("unknown server '" + serverKey + "'");
    }
    return events.findByServerKeyOrderByDetectedAtDescToolNameAsc(serverKey).stream()
        .map(
            e ->
                new DriftEventView(
                    e.getId(),
                    e.getServerKey(),
                    e.getToolName(),
                    e.getCheckId(),
                    e.getSeverity(),
                    e.getOldSha(),
                    e.getNewSha(),
                    e.getDetectedAt(),
                    e.getDiff() == null ? null : JSON.readTree(e.getDiff())))
        .toList();
  }
}
