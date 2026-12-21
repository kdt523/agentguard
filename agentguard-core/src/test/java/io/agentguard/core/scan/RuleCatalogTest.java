package io.agentguard.core.scan;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.check.CheckRegistry;
import org.junit.jupiter.api.Test;

class RuleCatalogTest {

  @Test
  void all_includesChecksDriftFlowAndEngineRules_sortedById() {
    var rules = RuleCatalog.all(CheckRegistry.defaults());
    assertThat(rules)
        .extracting(RuleCatalog.Rule::id)
        .contains(
            "AG-TP-001",
            "AG-CF-003",
            "AG-DR-001",
            "AG-DR-002",
            "AG-DR-003",
            "AG-TF-001",
            "AG-ENG-000")
        .isSorted()
        .doesNotHaveDuplicates();
    assertThat(rules)
        .filteredOn(r -> r.id().equals("AG-TF-001"))
        .singleElement()
        .satisfies(r -> assertThat(r.owaspRef()).isEqualTo("MCP06"));
    assertThat(rules).allSatisfy(r -> assertThat(r.title()).isNotBlank());
  }
}
