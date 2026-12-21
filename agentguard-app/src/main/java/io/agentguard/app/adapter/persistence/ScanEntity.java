package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Row of {@code scans}. {@code target} is the submitted config with env values removed; {@code
 * result} is the full {@code ScanResult} JSON once the scan completed.
 */
@Entity
@Table(name = "scans")
public class ScanEntity {

  @Id private UUID id;

  @Column(nullable = false)
  private String status;

  @JdbcTypeCode(SqlTypes.JSON)
  private String target;

  @JdbcTypeCode(SqlTypes.JSON)
  private String options;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "started_at")
  private Instant startedAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  private Integer score;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "score_breakdown")
  private String scoreBreakdown;

  @JdbcTypeCode(SqlTypes.JSON)
  private String result;

  private String error;

  protected ScanEntity() {}

  public ScanEntity(UUID id, String target, String options, Instant createdAt) {
    this.id = id;
    this.status = "QUEUED";
    this.target = target;
    this.options = options;
    this.createdAt = createdAt;
  }

  void running(Instant at) {
    status = "RUNNING";
    startedAt = at;
  }

  void completed(Instant at, int score, String breakdown, String result) {
    status = "COMPLETED";
    finishedAt = at;
    this.score = score;
    this.scoreBreakdown = breakdown;
    this.result = result;
  }

  void failed(Instant at, String error) {
    status = "FAILED";
    finishedAt = at;
    this.error = error;
  }

  public UUID getId() {
    return id;
  }

  public String getStatus() {
    return status;
  }

  public String getTarget() {
    return target;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getStartedAt() {
    return startedAt;
  }

  public Instant getFinishedAt() {
    return finishedAt;
  }

  public Integer getScore() {
    return score;
  }

  public String getResult() {
    return result;
  }

  public String getError() {
    return error;
  }
}
