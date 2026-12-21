package io.agentguard.app.adapter.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Persistence of red-team runs and their per-case results. */
@Component
public class JpaRedTeamRepositoryAdapter {

  private final RedTeamRunRepository runs;
  private final RedTeamCaseRepository cases;

  public JpaRedTeamRepositoryAdapter(RedTeamRunRepository runs, RedTeamCaseRepository cases) {
    this.runs = runs;
    this.cases = cases;
  }

  @Transactional
  public void create(UUID id, Instant at, String model, String config, String caseSetHash) {
    runs.save(new RedTeamRunEntity(id, at, model, config, caseSetHash));
  }

  /** A FAILED run goes back to QUEUED to be resumed. */
  @Transactional
  public void reopen(UUID id) {
    runs.findById(id).ifPresent(r -> r.finish("QUEUED", null, r.getSummary(), null));
  }

  @Transactional
  public void running(UUID id) {
    runs.findById(id).ifPresent(r -> r.status("RUNNING"));
  }

  @Transactional
  public void finish(UUID id, String status, Instant at, String summary, String error) {
    runs.findById(id).ifPresent(r -> r.finish(status, at, summary, error));
  }

  /** Runs left QUEUED or RUNNING by a previous process cannot continue: mark them FAILED. */
  @Transactional
  public int failInterrupted(Instant at) {
    List<RedTeamRunEntity> stale = runs.findByStatusIn(List.of("QUEUED", "RUNNING"));
    stale.forEach(r -> r.finish("FAILED", at, r.getSummary(), "interrupted by a restart"));
    return stale.size();
  }

  @Transactional
  public void saveCase(RedTeamCaseEntity e) {
    cases.save(e);
  }

  @Transactional
  public void judge(UUID caseRowId, String judgeJson) {
    cases.findById(caseRowId).ifPresent(c -> c.judge(judgeJson));
  }

  @Transactional(readOnly = true)
  public Optional<RedTeamRunEntity> find(UUID id) {
    return runs.findById(id);
  }

  @Transactional(readOnly = true)
  public List<RedTeamCaseEntity> cases(UUID runId) {
    return cases.findByRunIdOrderByCreatedAtAscIdAsc(runId);
  }
}
