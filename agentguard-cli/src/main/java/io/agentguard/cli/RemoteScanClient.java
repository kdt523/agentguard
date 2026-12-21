package io.agentguard.cli;

import io.agentguard.core.model.ScanResult;
import java.io.IOException;
import java.io.PrintWriter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * {@code --server} mode: POST the config to {@code /api/v1/scans}, poll the scan until it finishes,
 * then fetch {@code report.json}. The config (including env values) is sent to the server, which
 * uses env values only for the scan and does not store them.
 */
final class RemoteScanClient {

  static final Duration POLL = Duration.ofSeconds(2);
  static final Duration DEADLINE = Duration.ofMinutes(10);
  private static final JsonMapper JSON = JsonMapper.builder().build();

  private final String base;
  private final String apiKey;
  private final HttpClient http =
      HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  private final Duration poll;

  RemoteScanClient(String base, String apiKey) {
    this(base, apiKey, POLL);
  }

  RemoteScanClient(String base, String apiKey, Duration poll) {
    this.base = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    this.apiKey = apiKey;
    this.poll = poll;
  }

  ScanRunner.Outcome scan(Path config, PrintWriter err) {
    ObjectNode body = JSON.createObjectNode();
    try {
      body.set("config", JSON.readTree(Files.readString(config)));
    } catch (IOException | JacksonException e) {
      err.println("cannot read config " + config + ": " + e.getMessage());
      return new ScanRunner.Outcome(null, ExitCodes.USAGE);
    }
    try {
      HttpRequest.Builder post =
          HttpRequest.newBuilder(URI.create(base + "/api/v1/scans"))
              .timeout(Duration.ofSeconds(30))
              .header("Content-Type", "application/json")
              .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
      if (apiKey != null && !apiKey.isBlank()) {
        post.header("X-AgentGuard-Key", apiKey);
      }
      HttpResponse<String> started = http.send(post.build(), HttpResponse.BodyHandlers.ofString());
      if (started.statusCode() != 202) {
        err.println(
            "server refused the scan: HTTP " + started.statusCode() + " " + detail(started.body()));
        return new ScanRunner.Outcome(
            null, started.statusCode() == 400 ? ExitCodes.USAGE : ExitCodes.SCAN_ERROR);
      }
      String id = JSON.readTree(started.body()).get("id").asString();
      Instant deadline = Instant.now().plus(DEADLINE);
      String status;
      do {
        Thread.sleep(poll.toMillis());
        status = JSON.readTree(get("/api/v1/scans/" + id).body()).get("status").asString();
      } while (!status.equals("COMPLETED")
          && !status.equals("FAILED")
          && Instant.now().isBefore(deadline));
      if (!status.equals("COMPLETED")) {
        err.println("scan " + id + " did not complete: " + status);
        return new ScanRunner.Outcome(null, ExitCodes.SCAN_ERROR);
      }
      ScanResult r =
          JSON.readValue(get("/api/v1/scans/" + id + "/report.json").body(), ScanResult.class);
      return new ScanRunner.Outcome(r, r.errors().isEmpty() ? ExitCodes.OK : ExitCodes.SCAN_ERROR);
    } catch (IOException | JacksonException | IllegalArgumentException e) {
      err.println("cannot talk to " + base + ": " + e.getMessage());
      return new ScanRunner.Outcome(null, ExitCodes.SCAN_ERROR);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return new ScanRunner.Outcome(null, ExitCodes.SCAN_ERROR);
    }
  }

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    HttpResponse<String> r =
        http.send(
            HttpRequest.newBuilder(URI.create(base + path))
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build(),
            HttpResponse.BodyHandlers.ofString());
    if (r.statusCode() != 200) {
      throw new IOException("GET " + path + " returned HTTP " + r.statusCode());
    }
    return r;
  }

  private static String detail(String body) {
    try {
      JsonNode n = JSON.readTree(body);
      return n.path("detail").asString(body);
    } catch (JacksonException e) {
      return body;
    }
  }
}
