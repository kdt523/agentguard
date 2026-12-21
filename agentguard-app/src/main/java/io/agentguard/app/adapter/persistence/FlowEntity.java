package io.agentguard.app.adapter.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** Row of {@code flows}: one ranked toxic path of a scan. */
@Entity
@Table(name = "flows")
public class FlowEntity {

  @Id private UUID id;

  @Column(name = "scan_id", nullable = false)
  private UUID scanId;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false)
  private String path;

  private BigDecimal risk;

  private String narrative;

  @Column(nullable = false)
  private int rank;

  protected FlowEntity() {}

  public FlowEntity(UUID scanId, int rank, String path, double risk, String narrative) {
    this.id = UUID.randomUUID();
    this.scanId = scanId;
    this.rank = rank;
    this.path = path;
    this.risk = BigDecimal.valueOf(risk);
    this.narrative = narrative;
  }
}
