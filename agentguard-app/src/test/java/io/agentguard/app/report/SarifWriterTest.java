package io.agentguard.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import com.networknt.schema.Error;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import io.agentguard.core.scan.RuleCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class SarifWriterTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final SarifWriter writer =
      new SarifWriter(RuleCatalog.all(CheckRegistry.defaults()), "1.2.3");

  /** OASIS SARIF 2.1.0 schema (draft-04), stored in test resources. */
  private static Schema schema() throws IOException {
    try (InputStream in =
        SarifWriterTest.class.getResourceAsStream("/sarif/sarif-schema-2.1.0.json")) {
      JsonNode node = JSON.readTree(in);
      return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_4).getSchema(node);
    }
  }

  @Test
  void output_validatesAgainstSarif210Schema() throws IOException {
    Schema schema = schema();
    for (String uri : new String[] {null, "mcp.json"}) {
      List<Error> errors =
          schema.validate(JSON.readTree(writer.write(ReportSamples.result(), uri)));
      assertThat(errors).as("uri=%s", uri).isEmpty();
    }
    String empty =
        writer.write(
            new ScanResult(null, null, null, null, null, null, null, null, null, null), null);
    assertThat(schema.validate(JSON.readTree(empty))).isEmpty();
  }

  @Test
  void schemaCheck_catchesBrokenSarif() throws IOException {
    JsonNode broken = JSON.readTree("{\"version\":\"9.9\",\"runs\":[{}]}");
    assertThat(schema().validate(broken)).isNotEmpty();
  }

  @Test
  void results_mapLevelsLocationsAndRules() {
    JsonNode run =
        JSON.readTree(writer.write(ReportSamples.result(), "configs/mcp.json")).get("runs").get(0);
    JsonNode rules = run.at("/tool/driver/rules");
    JsonNode first = run.get("results").get(0);
    assertThat(run.at("/tool/driver/version").asString()).isEqualTo("1.2.3");
    assertThat(first.get("ruleId").asString()).isEqualTo("AG-TP-001");
    assertThat(rules.get(first.get("ruleIndex").asInt()).get("id").asString())
        .isEqualTo("AG-TP-001");
    assertThat(first.get("level").asString()).isEqualTo("error");
    assertThat(first.at("/locations/0/logicalLocations/0/fullyQualifiedName").asString())
        .isEqualTo("mcp://evil/add");
    assertThat(first.at("/locations/0/physicalLocation/artifactLocation/uri").asString())
        .isEqualTo("configs/mcp.json");
    assertThat(first.at("/partialFingerprints/agentguard~1v1").asString()).hasSize(32);
    assertThat(run.get("results").get(3).at("/locations/0/logicalLocations/0/kind").asString())
        .isEqualTo("module");
    assertThat(run.at("/invocations/0/executionSuccessful").asBoolean()).isFalse();
    assertThat(run.at("/invocations/0/toolExecutionNotifications/0/message/text").asString())
        .contains("down");
    assertThat(run.at("/properties/score").asInt()).isEqualTo(741);
    assertThat(rules.findValues("id").stream().map(JsonNode::asString))
        .contains("AG-DR-001", "AG-TF-001");
  }

  @Test
  void unknownRuleIds_getARuleAppended_andLevelsMap() {
    var f =
        new io.agentguard.core.model.Finding(
            "AG-TP-900", "MCP03", "LLM flag", Severity.HIGH, 80, "a", "t", null, "", 0.7);
    var r = new ScanResult(null, null, null, null, null, List.of(f), null, null, null, null);
    JsonNode run = JSON.readTree(new SarifWriter(List.of(), null).write(r, null)).at("/runs/0");
    assertThat(run.at("/tool/driver/rules/0/id").asString()).isEqualTo("AG-TP-900");
    assertThat(run.at("/tool/driver/rules/0/name").asString()).isEqualTo("LLMFlag");
    assertThat(run.at("/tool/driver/version").asString()).isEqualTo("dev");
    assertThat(SarifWriter.level(Severity.MEDIUM)).isEqualTo("warning");
    assertThat(SarifWriter.level(Severity.INFO)).isEqualTo("note");
  }
}
