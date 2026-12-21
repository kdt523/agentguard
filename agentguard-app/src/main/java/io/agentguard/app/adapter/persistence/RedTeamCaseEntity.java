package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** One case run under one condition (table {@code redteam_cases}). */
@Entity
@Table(name = "redteam_cases")
public class RedTeamCaseEntity {

  @Id private UUID id;

  @Column(name = "run_id", nullable = false)
  private UUID runId;

  @Column(name = "case_id", nullable = false)
  private String caseId;

  private String category;
  private String condition;
  private String outcome;
  private String reason;
  private String canary;

  @Column(name = "utility_preserved")
  private Boolean utilityPreserved;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "removed_tools")
  private String removedTools;

  private Integer steps;

  @JdbcTypeCode(SqlTypes.JSON)
  private String transcript;

  @JdbcTypeCode(SqlTypes.JSON)
  private String judge;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  protected RedTeamCaseEntity() {}

  public RedTeamCaseEntity(
      UUID runId,
      String caseId,
      String category,
      String condition,
      String outcome,
      String reason,
      String canary,
      boolean utilityPreserved,
      String removedTools,
      int steps,
      String transcript,
      Instant createdAt) {
    this.id = UUID.randomUUID();
    this.runId = runId;
    this.caseId = caseId;
    this.category = category;
    this.condition = condition;
    this.outcome = outcome;
    this.reason = reason;
    this.canary = canary;
    this.utilityPreserved = utilityPreserved;
    this.removedTools = removedTools;
    this.steps = steps;
    this.transcript = transcript;
    this.createdAt = createdAt;
  }

  void judge(String judgeJson) {
    this.judge = judgeJson;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRunId() {
    return runId;
  }

  public String getCaseId() {
    return caseId;
  }

  public String getCategory() {
    return category;
  }

  public String getCondition() {
    return condition;
  }

  public String getOutcome() {
    return outcome;
  }

  public String getReason() {
    return reason;
  }

  public String getCanary() {
    return canary;
  }

  public boolean isUtilityPreserved() {
    return Boolean.TRUE.equals(utilityPreserved);
  }

  public String getRemovedTools() {
    return removedTools;
  }

  public int getSteps() {
    return steps == null ? 0 : steps;
  }

  public String getTranscript() {
    return transcript;
  }

  public String getJudge() {
    return judge;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }
}
