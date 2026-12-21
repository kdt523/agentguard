package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Row of {@code tool_pins}: the approved version of one tool. */
@Entity
@Table(name = "tool_pins")
public class ToolPinEntity {

  @Id private UUID id;

  @Column(name = "server_key", nullable = false)
  private String serverKey;

  @Column(name = "tool_name", nullable = false)
  private String toolName;

  @Column(nullable = false)
  private String sha256;

  @Column(name = "approved_at", nullable = false)
  private Instant approvedAt;

  @Column(name = "approved_by")
  private String approvedBy;

  @JdbcTypeCode(SqlTypes.JSON)
  private String definition;

  protected ToolPinEntity() {}

  public ToolPinEntity(
      String serverKey,
      String toolName,
      String sha256,
      Instant approvedAt,
      String approvedBy,
      String definition) {
    this.id = UUID.randomUUID();
    this.serverKey = serverKey;
    this.toolName = toolName;
    this.sha256 = sha256;
    this.approvedAt = approvedAt;
    this.approvedBy = approvedBy;
    this.definition = definition;
  }

  public String getDefinition() {
    return definition;
  }
}
