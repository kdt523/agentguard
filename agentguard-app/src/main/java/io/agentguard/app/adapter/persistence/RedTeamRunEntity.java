package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A red-team run (table {@code redteam_runs}). */
@Entity
@Table(name = "redteam_runs")
public class RedTeamRunEntity {

  @Id private UUID id;

  @Column(name = "started_at", nullable = false)
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  private String model;

  @Column(nullable = false)
  private String status;

  @JdbcTypeCode(SqlTypes.JSON)
  private String config;

  @JdbcTypeCode(SqlTypes.JSON)
  private String summary;

  @Column(name = "case_set_hash")
  private String caseSetHash;

  private String error;

  protected RedTeamRunEntity() {}

  RedTeamRunEntity(UUID id, Instant at, String model, String config, String caseSetHash) {
    this.id = id;
    this.startedAt = at;
    this.model = model;
    this.config = config;
    this.caseSetHash = caseSetHash;
    this.status = "QUEUED";
  }

  void status(String status) {
    this.status = status;
  }

  void finish(String status, Instant at, String summary, String error) {
    this.status = status;
    this.finishedAt = at;
    this.summary = summary;
    this.error = error;
  }

  public UUID getId() {
    return id;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public String getModel() {
    return model;
  }

  public String getStatus() {
    return status;
  }

  public String getConfig() {
    return config;
  }

  public String getSummary() {
    return summary;
  }

  public String getCaseSetHash() {
    return caseSetHash;
  }

  public String getError() {
    return error;
  }
}
