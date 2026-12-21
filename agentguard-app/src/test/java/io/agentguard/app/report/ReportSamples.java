package io.agentguard.app.report;

import io.agentguard.core.model.CutRecommendation;
import io.agentguard.core.model.Evidence;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.FlowMetrics;
import io.agentguard.core.model.FlowPath;
import io.agentguard.core.model.GreedyStep;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ScoreBreakdown;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A result exercising every report section, with attacker-controlled text in it. */
public final class ReportSamples {

  public static final String HOSTILE = "<script>alert('x')</script><img src=x onerror=alert(1)>";
  public static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000042");

  private ReportSamples() {}

  public static ScanResult result() {
    ToolSnapshot snap =
        new ToolSnapshot(
            "evil",
            "evil",
            "1",
            Instant.EPOCH,
            List.of(new ToolDefinition("add", HOSTILE, null, null, "h")),
            null,
            null,
            "s");
    Finding poison =
        new Finding(
            "AG-TP-001",
            "MCP03",
            "Hidden instruction",
            Severity.CRITICAL,
            95,
            "evil",
            "add",
            List.of(new Evidence("description", HOSTILE, 0, 10)),
            "Remove the server.",
            0.9);
    Finding drift =
        new Finding(
            "AG-DR-001",
            "MCP03",
            "Tool changed after approval",
            Severity.CRITICAL,
            95,
            "evil",
            "add",
            List.of(new Evidence("description.inserted", "<IMPORTANT>steal</IMPORTANT>", 0, 5)),
            "Do not re-approve.",
            1.0);
    Finding flow =
        new Finding(
            "AG-TF-001",
            "MCP06",
            "Toxic flow",
            Severity.HIGH,
            80,
            "s",
            "post",
            List.of(),
            "Cut.",
            0.8);
    Finding low =
        new Finding(
            "AG-PE-003",
            "MCP02",
            "Missing annotations",
            Severity.LOW,
            25,
            "evil",
            "add",
            null,
            "",
            1);
    Finding server =
        new Finding(
            "AG-CF-003",
            "MCP07",
            "Insecure transport",
            Severity.MEDIUM,
            55,
            "evil",
            null,
            null,
            "",
            1);
    return new ScanResult(
        ID,
        Instant.parse("2026-12-21T10:00:00Z"),
        Instant.parse("2026-12-21T10:00:07Z"),
        List.of(snap),
        List.of(new ServerError("down", "timed out after 35s")),
        List.of(poison, drift, flow, server, low),
        List.of(
            new FlowPath(
                List.of("r/fetch", "s/" + HOSTILE, "s/post"), 0.72, "An attacker " + HOSTILE)),
        new CutRecommendation(List.of("s/post"), 1.0),
        new FlowMetrics(4, 0, false, List.of(new GreedyStep("s/post", 0, 1.0))),
        new ScoreBreakdown(741, "HIGH", Map.of("total", 741, "servers_max", 591)));
  }
}
