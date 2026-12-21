package io.agentguard.app.redteam;

import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.CaseSets;
import java.util.List;
import tools.jackson.dataformat.yaml.YAMLMapper;

/** The frozen case file: {@code version}, {@code cases}. YAML or JSON. */
public record CaseFile(int version, List<AttackCase> cases) {

  private static final YAMLMapper YAML = YAMLMapper.builder().build();

  public CaseFile {
    cases = cases == null ? List.of() : List.copyOf(cases);
  }

  public static CaseFile read(String text) {
    return YAML.readValue(text, CaseFile.class);
  }

  public String toYaml() {
    return YAML.writeValueAsString(this);
  }

  public String hash() {
    return CaseSets.hash(cases);
  }
}
