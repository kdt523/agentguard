package io.agentguard.app.event;

import io.agentguard.core.model.Finding;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * POSTs a short JSON alert to {@code agentguard.alerts.webhook-url} (e.g. a Slack incoming webhook:
 * the {@code text} field is what Slack shows). The payload carries server, tool, check id and
 * severity only: no evidence excerpts, no env, no config. The URL itself is treated as a secret and
 * never logged. Failures are logged and swallowed; alerting must not break a re-scan.
 */
@Component
public class DriftWebhookListener {

  private static final Logger log = LoggerFactory.getLogger(DriftWebhookListener.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final Duration TIMEOUT = Duration.ofSeconds(5);

  private final String url;
  private final HttpClient http;

  public DriftWebhookListener(@Value("${agentguard.alerts.webhook-url:}") String url) {
    this.url = url == null ? "" : url.strip();
    this.http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
  }

  @EventListener
  public void on(ToolDriftDetected event) {
    if (url.isEmpty()) {
      return;
    }
    try {
      HttpRequest req =
          HttpRequest.newBuilder(URI.create(url))
              .timeout(TIMEOUT)
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(payload(event)))
              .build();
      int status = http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
      if (status / 100 != 2) {
        log.warn("drift webhook answered HTTP {}", status);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    } catch (Exception e) {
      log.warn("drift webhook failed: {}", e.getClass().getSimpleName());
    }
  }

  static String payload(ToolDriftDetected event) {
    ObjectNode n = JSON.createObjectNode();
    n.put("event", "tool_drift_detected");
    n.put("serverKey", event.serverKey());
    n.put("detectedAt", event.detectedAt().toString());
    ArrayNode findings = n.putArray("findings");
    for (Finding f : event.findings()) {
      findings
          .addObject()
          .put("checkId", f.checkId())
          .put("severity", f.severity().name())
          .put("tool", f.toolName())
          .put("title", f.title());
    }
    n.put(
        "text",
        "AgentGuard: drift on MCP server `"
            + event.serverKey()
            + "`: "
            + event.findings().stream()
                .map(f -> f.checkId() + " " + f.severity() + " `" + f.toolName() + "`")
                .collect(Collectors.joining(", ")));
    return JSON.writeValueAsString(n);
  }
}
