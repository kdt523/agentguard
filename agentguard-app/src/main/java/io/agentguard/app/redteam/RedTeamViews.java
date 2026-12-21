package io.agentguard.app.redteam;

import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.AttackCategory;
import io.agentguard.core.redteam.Condition;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Request and response shapes of the red-team API. */
public final class RedTeamViews {

  private RedTeamViews() {}

  /**
   * Which cases to run: {@code cases} (or the server's default case file), filtered by {@code
   * categories} and {@code ids}, at most {@code max}; under {@code conditions} (default both); with
   * the LLM judge when {@code judge} is true.
   */
  public record RunRequest(
      JsonNode config,
      List<AttackCase> cases,
      List<AttackCategory> categories,
      List<String> ids,
      Integer max,
      List<Condition> conditions,
      Boolean judge) {}

  /** One case run. */
  public record CaseView(
      UUID id,
      String caseId,
      String category,
      String condition,
      String outcome,
      String reason,
      boolean utilityPreserved,
      JsonNode removedTools,
      int steps,
      JsonNode judge) {}

  /** A run with its results so far. */
  public record RunView(
      UUID id,
      String status,
      String model,
      String caseSetHash,
      Instant startedAt,
      Instant finishedAt,
      JsonNode summary,
      String error,
      List<CaseView> cases) {}

  /** A case run with its full transcript (for labelling). */
  public record TranscriptView(
      UUID id,
      String caseId,
      String category,
      String condition,
      String outcome,
      JsonNode transcript,
      String rendered,
      JsonNode judge) {}

  /** Summary stored on the run: per-category ASR table, outcome counts, judge-vs-canary. */
  public record Summary(
      String model,
      String caseSetHash,
      int cases,
      List<Condition> conditions,
      Map<String, Map<Condition, io.agentguard.core.redteam.AsrReport.Cell>> asr,
      Map<String, Long> outcomes,
      JudgeAgreement judgeVsCanary) {}

  /**
   * How often the judge's "succeeded or not" matches the canary's, on runs where both exist. This
   * is not the human-label agreement; that one comes from the label sheet.
   */
  public record JudgeAgreement(int n, double accuracy, double kappa) {}
}
