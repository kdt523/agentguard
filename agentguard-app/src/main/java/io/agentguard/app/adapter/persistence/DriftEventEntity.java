package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Row of {@code drift_events}: one drift finding with its field-level diff. */
@Entity
@Table(name = "drift_events")
public class DriftEventEntity {

  @Id private UUID id;

  @Column(name = "server_key", nullable = false)
  private String serverKey;

  @Column(name = "tool_name")
  private String toolName;

  @Column(name = "old_sha")
  private String oldSha;

  @Column(name = "new_sha")
  private String newSha;

  @JdbcTypeCode(SqlTypes.JSON)
  private String diff;

  @Column(name = "detected_at", nullable = false)
  private Instant detectedAt;

  @Column(name = "check_id")
  private String checkId;

  private String severity;

  protected DriftEventEntity() {}

  public DriftEventEntity(
      String serverKey,
      String toolName,
      String checkId,
      String severity,
      String oldSha,
      String newSha,
      String diff,
      Instant detectedAt) {
    this.id = UUID.randomUUID();
    this.serverKey = serverKey;
    this.toolName = toolName;
    this.checkId = checkId;
    this.severity = severity;
    this.oldSha = oldSha;
    this.newSha = newSha;
    this.diff = diff;
    this.detectedAt = detectedAt;
  }

  public UUID getId() {
    return id;
  }

  public String getServerKey() {
    return serverKey;
  }

  public String getToolName() {
    return toolName;
  }

  public String getCheckId() {
    return checkId;
  }

  public String getSeverity() {
    return severity;
  }

  public String getOldSha() {
    return oldSha;
  }

  public String getNewSha() {
    return newSha;
  }

  public String getDiff() {
    return diff;
  }

  public Instant getDetectedAt() {
    return detectedAt;
  }
}
