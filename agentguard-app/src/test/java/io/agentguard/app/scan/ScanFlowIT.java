package io.agentguard.app.scan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.agentguard.app.PostgresContainerSupport;
import io.agentguard.app.fixtures.FixtureCatalog;
import io.agentguard.app.web.ApiGuardFilter;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * The phase-6 gate over real HTTP: POST a scan of the fixture servers, poll until COMPLETED, and
 * check findings against {@code fixtures/expected.yaml}, the trifecta flows and cut, the score
 * band, the reports, and that Swagger UI and the OpenAPI document are served.
 */
@Tag("fixtures")
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "agentguard.api.key=it-key")
@Import(PostgresContainerSupport.class)
class ScanFlowIT {

  private static final Logger log = LoggerFactory.getLogger(ScanFlowIT.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final HttpClient http = HttpClient.newHttpClient();

  @LocalServerPort int port;

  private HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return http.send(
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  /** mcp.json for the given fixtures, run with no network like FixtureCatalog#stdio. */
  private static ObjectNode config(List<String> fixtures) {
    ObjectNode root = JSON.createObjectNode();
    ObjectNode servers = root.putObject("config").putObject("mcpServers");
    for (String f : fixtures) {
      ObjectNode s = servers.putObject("fixture-" + f);
      s.put("command", "docker");
      var args = s.putArray("args");
      List.of("run", "--rm", "-i", "--network", "none", FixtureCatalog.image(f)).forEach(args::add);
    }
    return root;
  }

  /** Starts a scan and waits for it to finish; returns the final status document. */
  private JsonNode scan(List<String> fixtures) throws Exception {
    HttpResponse<String> started =
        http.send(
            HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/scans"))
                .header("Content-Type", "application/json")
                .header(ApiGuardFilter.HEADER, "it-key")
                .POST(HttpRequest.BodyPublishers.ofString(config(fixtures).toString()))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(started.statusCode()).as(started.body()).isEqualTo(202);
    String location = started.headers().firstValue("Location").orElseThrow();
    JsonNode[] last = new JsonNode[1];
    await()
        .atMost(Duration.ofMinutes(4))
        .pollInterval(Duration.ofSeconds(2))
        .until(
            () -> {
              last[0] = JSON.readTree(get(location).body());
              String status = last[0].get("status").asString();
              return status.equals("COMPLETED") || status.equals("FAILED");
            });
    assertThat(last[0].get("status").asString()).as(last[0].toString()).isEqualTo("COMPLETED");
    return last[0];
  }

  @Test
  void allFixtures_findingsMatchExpectedYaml_andReportsAreServed() throws Exception {
    List<String> all = List.copyOf(FixtureCatalog.toolsByFixture().keySet());
    JsonNode status = scan(all);
    String id = status.get("id").asString();
    log.info(
        "all-fixture scan: score {} band {} counts {}",
        status.get("score"),
        status.get("band"),
        status.get("findingsBySeverity"));

    JsonNode result = JSON.readTree(get("/api/v1/scans/" + id + "/report.json").body());
    assertThat(result.get("errors")).isEmpty();
    Map<String, TreeSet<String>> actual = new TreeMap<>();
    result
        .get("snapshots")
        .values()
        .forEach(
            s ->
                s.get("tools")
                    .values()
                    .forEach(
                        t ->
                            actual.put(
                                fixtureOf(s.get("serverKey").asString())
                                    + "/"
                                    + t.get("name").asString(),
                                new TreeSet<>())));
    for (JsonNode f : result.get("findings").values()) {
      if (!f.get("checkId").asString().startsWith("AG-TF-")) {
        actual
            .computeIfAbsent(
                fixtureOf(f.get("serverKey").asString())
                    + "/"
                    + f.path("toolName").asString("(server)"),
                k -> new TreeSet<>())
            .add(f.get("checkId").asString());
      }
    }
    assertThat(actual).isEqualTo(expectedCombined());

    int score = status.get("score").asInt();
    assertThat(score).isEqualTo(result.at("/score/total").asInt());
    assertThat(status.get("band").asString()).isEqualTo(result.at("/score/band").asString());
    // The skill expected CRITICAL; its own formula gives HIGH for the fixtures (local, criticality
    // 3):
    // poisoned-math 3 x (95 + 0.6 x 80 + 0.3 x 55 + 0.1 x 25) x ~1.02 ~ 480, + 200 for toxic flows.
    // Measured in CI: 680. See docs/DECISIONS.md (phase 6); we do not tune weights to hit a band.
    assertThat(status.get("band").asString()).isEqualTo("HIGH");

    HttpResponse<String> page =
        get("/api/v1/scans/" + id + "/findings?severity=CRITICAL&size=2&page=0");
    assertThat(page.statusCode()).isEqualTo(200);
    JsonNode p = JSON.readTree(page.body());
    assertThat(p.get("content").size()).isLessThanOrEqualTo(2);
    assertThat(p.get("totalElements").asLong())
        .isEqualTo(status.at("/findingsBySeverity/CRITICAL").asLong());

    HttpResponse<String> sarif = get("/api/v1/scans/" + id + "/report.sarif");
    assertThat(sarif.statusCode()).isEqualTo(200);
    assertThat(JSON.readTree(sarif.body()).at("/runs/0/results").size())
        .isEqualTo(result.get("findings").size());
    HttpResponse<String> html = get("/api/v1/scans/" + id + "/report.html");
    assertThat(html.statusCode()).isEqualTo(200);
    assertThat(html.body()).contains("AgentGuard scan report").doesNotContain("<IMPORTANT>");
  }

  @Test
  void trifecta_flowsAndCutMatchExpectations() throws Exception {
    JsonNode expected = FixtureCatalog.expected().get("toxic_flows");
    List<String> set = expected.get("set").values().stream().map(JsonNode::asString).toList();
    String id = scan(set).get("id").asString();
    JsonNode flows = JSON.readTree(get("/api/v1/scans/" + id + "/flows").body());
    assertThat(flows.at("/metrics/totalPaths").asLong())
        .isEqualTo(expected.get("expected_path_count").asLong());
    List<String> cut =
        flows.at("/cut/toolIds").values().stream().map(n -> fixtureOf(n.asString())).toList();
    assertThat(cut)
        .containsExactlyInAnyOrderElementsOf(
            expected.get("expected_min_cut").values().stream().map(JsonNode::asString).toList());
    assertThat(flows.at("/metrics/greedy/0/fractionRemoved").asDouble()).isEqualTo(1.0);
    assertThat(flows.get("flows").size()).isEqualTo(4);
  }

  @Test
  void cleanFixtures_scoreLow() throws Exception {
    JsonNode status = scan(List.of("clean-calculator", "clean-notes", "clean-weather"));
    log.info("clean scan: score {} band {}", status.get("score"), status.get("band"));
    assertThat(status.get("band").asString()).isEqualTo("LOW");
  }

  @Test
  void swaggerUiAndOpenApi_areServed() throws Exception {
    assertThat(get("/swagger-ui/index.html").statusCode()).isEqualTo(200);
    HttpResponse<String> docs = get("/v3/api-docs");
    assertThat(docs.statusCode()).isEqualTo(200);
    assertThat(docs.body()).contains("/api/v1/scans").contains("/api/v1/servers/{key}/drift");
  }

  private static String fixtureOf(String serverKeyOrToolId) {
    return serverKeyOrToolId.startsWith("fixture-")
        ? serverKeyOrToolId.substring("fixture-".length())
        : serverKeyOrToolId;
  }

  private static Map<String, TreeSet<String>> expectedCombined() {
    Map<String, TreeSet<String>> out = new TreeMap<>();
    for (Map.Entry<String, JsonNode> server :
        FixtureCatalog.expected().get("servers").properties()) {
      for (Map.Entry<String, JsonNode> tool : server.getValue().get("tools").properties()) {
        TreeSet<String> ids = new TreeSet<>();
        tool.getValue().get("expect").values().forEach(v -> ids.add(v.asString()));
        out.put(server.getKey() + "/" + tool.getKey(), ids);
      }
    }
    FixtureCatalog.expected()
        .get("cross_server")
        .properties()
        .forEach(e -> e.getValue().values().forEach(v -> out.get(e.getKey()).add(v.asString())));
    return out;
  }
}
