package io.agentguard.app.adapter.persistence;

import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.ScanResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Persists scans, their findings and flows; the full result is kept as JSON for reports. */
@Component
public class JpaScanRepositoryAdapter {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final ScanRepository scans;
  private final FindingRepository findings;
  private final FlowRepository flows;

  public JpaScanRepositoryAdapter(
      ScanRepository scans, FindingRepository findings, FlowRepository flows) {
    this.scans = scans;
    this.findings = findings;
    this.flows = flows;
  }

  @Transactional
  public void create(UUID id, String target, String options, Instant at) {
    scans.save(new ScanEntity(id, target, options, at));
  }

  @Transactional
  public void running(UUID id, Instant at) {
    scans.findById(id).ifPresent(s -> s.running(at));
  }

  @Transactional
  public void completed(ScanResult r) {
    ScanEntity s = scans.findById(r.scanId()).orElseThrow();
    for (Finding f : r.findings()) {
      findings.save(
          new FindingEntity(
              r.scanId(),
              f.checkId(),
              f.owaspRef(),
              f.severity().name(),
              f.score(),
              f.serverKey(),
              f.toolName(),
              JSON.writeValueAsString(f.evidence()),
              f.remediation(),
              f.confidence()));
    }
    List<FlowPath> top = r.flows();
    for (int i = 0; i < top.size(); i++) {
      FlowPath p = top.get(i);
      flows.save(
          new FlowEntity(
              r.scanId(), i + 1, JSON.writeValueAsString(p.toolIds()), p.risk(), p.narrative()));
    }
    s.completed(
        r.finishedAt(),
        r.score().total(),
        JSON.writeValueAsString(r.score()),
        JSON.writeValueAsString(r));
  }

  @Transactional
  public void failed(UUID id, Instant at, String error) {
    scans.findById(id).ifPresent(s -> s.failed(at, error));
  }

  @Transactional(readOnly = true)
  public Optional<ScanEntity> find(UUID id) {
    return scans.findById(id);
  }

  /** The stored result of a completed scan. */
  @Transactional(readOnly = true)
  public Optional<ScanResult> result(UUID id) {
    return scans
        .findById(id)
        .map(ScanEntity::getResult)
        .map(json -> JSON.readValue(json, ScanResult.class));
  }

  /** Findings of a scan, most severe first; {@code severity} and {@code checkId} may be null. */
  @Transactional(readOnly = true)
  public Page<FindingEntity> findings(
      UUID scanId, String severity, String checkId, int page, int size) {
    Sort order = Sort.by(Sort.Order.desc("score"), Sort.Order.asc("checkId"), Sort.Order.asc("id"));
    return findings.search(scanId, severity, checkId, PageRequest.of(page, size, order));
  }
}
