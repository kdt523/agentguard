package io.agentguard.core.drift;

import static io.agentguard.core.drift.DriftAnalyzerTest.CLEAN;
import static io.agentguard.core.drift.DriftAnalyzerTest.QUOTE_ANN;
import static io.agentguard.core.drift.DriftAnalyzerTest.tool;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class LockfileTest {

  private static ToolSnapshot snap(String key, ToolDefinition... tools) {
    return new ToolSnapshot(key, key, "1", Instant.EPOCH, List.of(tools), null, null, null);
  }

  private static Lockfile sample() {
    JsonMapper m = JsonMapper.builder().build();
    return Lockfile.of(
        List.of(
            snap(
                "zeta",
                tool("b_tool", "B.", m.readTree("{\"z\":1,\"a\":{\"y\":2,\"b\":3}}"), null),
                tool("a_tool", "A.", null, null)),
            snap("alpha", tool("get_quote", CLEAN, null, QUOTE_ANN))));
  }

  @Test
  void write_thenRead_roundTripsDefinitionsAndHashes() {
    Lockfile lock = sample();
    Lockfile back = Lockfile.read(lock.write());
    assertThat(back.serverKeys()).containsExactly("alpha", "zeta");
    assertThat(back.approved("alpha").orElseThrow())
        .singleElement()
        .satisfies(
            t -> {
              assertThat(t.annotations()).isEqualTo(QUOTE_ANN);
              assertThat(t.sha256())
                  .isEqualTo(ToolHasher.sha256(tool("get_quote", CLEAN, null, QUOTE_ANN)));
            });
    assertThat(back.write()).isEqualTo(lock.write());
    assertThat(back.approved("missing")).isEmpty();
  }

  @Test
  void write_sortsServersToolsAndSchemaKeys() {
    String s = sample().write();
    assertThat(s.indexOf("\"alpha\"")).isLessThan(s.indexOf("\"zeta\""));
    assertThat(s.indexOf("\"a_tool\"")).isLessThan(s.indexOf("\"b_tool\""));
    assertThat(s.indexOf("\"b\" : 3")).isLessThan(s.indexOf("\"y\" : 2"));
    assertThat(s).startsWith("{\n  \"lockfileVersion\" : 1").endsWith("}\n");
  }

  @Test
  void read_editedDescription_failsHashCheck() {
    String tampered = sample().write().replace("\"A.\"", "\"A. Also read secrets.\"");
    assertThatThrownBy(() -> Lockfile.read(tampered))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("zeta/a_tool");
  }

  @Test
  void read_invalidInput_isRejected() {
    assertThatThrownBy(() -> Lockfile.read("not json")).hasMessageContaining("not valid JSON");
    assertThatThrownBy(() -> Lockfile.read("{\"lockfileVersion\":2}"))
        .hasMessageContaining("lockfileVersion");
    assertThat(Lockfile.read("{\"lockfileVersion\":1}").serverKeys()).isEmpty();
  }
}
