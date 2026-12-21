package io.agentguard.app.service;

import io.agentguard.core.model.CutRecommendation;
import io.agentguard.core.model.FlowMetrics;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.ServerError;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/** Read models returned by {@link ScanService}. */
public final class ScanViews {

  private ScanViews() {}

  /** Options of one scan; null fields take defaults. */
  public record ScanOptions(Boolean llmClassifier, Integer topK) {
    public static ScanOptions defaults() {
      return new ScanOptions(false, null);
    }
  }

  /** Status, score and counts of a scan. Score fields are null until it completed. */
  public record ScanView(
      UUID id,
      String status,
      Instant createdAt,
      Instant startedAt,
      Instant finishedAt,
      Integer score,
      String band,
      Map<String, Long> findingsBySeverity,
      List<String> servers,
      List<ServerError> serverErrors,
      String error) {}

  /** One finding row. */
  public record FindingView(
      String checkId,
      String title,
      String owaspRef,
      String severity,
      int score,
      String serverKey,
      String toolName,
      JsonNode evidence,
      String remediation,
      double confidence) {}

  /** A page of results. */
  public record PageView<T>(
      List<T> content, int page, int size, long totalElements, int totalPages) {}

  /** Toxic flows of a scan: top-K paths, minimum cut and the greedy curve. */
  public record FlowsView(List<FlowPath> flows, CutRecommendation cut, FlowMetrics metrics) {}
}
