package io.agentguard.app.service;

import java.time.Instant;
import java.util.UUID;
import tools.jackson.databind.JsonNode;

/**
 * A stored drift event. {@code diff} is the field-level {@code ToolDiff} for AG-DR-001/003 or the
 * new tool definition for AG-DR-002, plus the finding under {@code finding}.
 */
public record DriftEventView(
    UUID id,
    String serverKey,
    String toolName,
    String checkId,
    String severity,
    String oldSha256,
    String newSha256,
    Instant detectedAt,
    JsonNode diff) {}
