package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Row of {@code findings}, queryable by scan, severity and check id. */
@Entity
@Table(name = "findings")
public class FindingEntity {

  @Id private UUID id;

  @Column(name = "scan_id", nullable = false)
  private UUID scanId;

  @Column(name = "check_id", nullable = false)
  private String checkId;

  @Column(name = "owasp_ref")
  private String owaspRef;

  @Column(nullable = false)
  private String severity;

  @Column(nullable = false)
  private int score;

  @Column(name = "server_key")
  private String serverKey;

  @Column(name = "tool_name")
  private String toolName;

  @JdbcTypeCode(SqlTypes.JSON)
  private String evidence;

  private String remediation;

  @Column(precision = 4, scale = 3)
  private BigDecimal confidence;

  protected FindingEntity() {}

  public FindingEntity(
      UUID scanId,
      String checkId,
      String owaspRef,
      String severity,
      int score,
      String serverKey,
      String toolName,
      String evidence,
      String remediation,
      double confidence) {
    this.id = UUID.randomUUID();
    this.scanId = scanId;
    this.checkId = checkId;
    this.owaspRef = owaspRef;
    this.severity = severity;
    this.score = score;
    this.serverKey = serverKey;
    this.toolName = toolName;
    this.evidence = evidence;
    this.remediation = remediation;
    this.confidence = BigDecimal.valueOf(confidence).setScale(3, RoundingMode.HALF_UP);
  }

  public String getEvidence() {
    return evidence;
  }

  public String getCheckId() {
    return checkId;
  }

  public String getOwaspRef() {
    return owaspRef;
  }

  public String getSeverity() {
    return severity;
  }

  public int getScore() {
    return score;
  }

  public String getServerKey() {
    return serverKey;
  }

  public String getToolName() {
    return toolName;
  }

  public String getRemediation() {
    return remediation;
  }

  public BigDecimal getConfidence() {
    return confidence;
  }
}
