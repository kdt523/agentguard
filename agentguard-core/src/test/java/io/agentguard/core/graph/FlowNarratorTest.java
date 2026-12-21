package io.agentguard.core.graph;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FlowNarratorTest {

  @Test
  void narrate_threeDistinctTools_namesEveryRole() {
    assertThat(FlowNarrator.narrate("r/fetch_webpage", "s/read_env", "o/http_post"))
        .isEqualTo(
            "An attacker who controls content read by `fetch_webpage` (r) can instruct the agent to"
                + " call `read_env` (s) and send the result via `http_post` (o).");
  }

  @Test
  void narrate_sharedRoles_useSameToolWording() {
    assertThat(
            List.of(
                FlowNarrator.narrate("m/read_inbox", "m/read_inbox", "o/post"),
                FlowNarrator.narrate("w/fetch", "s/env", "s/env"),
                FlowNarrator.narrate("w/browser", "s/env", "w/browser"),
                FlowNarrator.narrate("x/shell", "x/shell", "x/shell")))
        .satisfiesExactly(
            a -> assertThat(a).contains("from that same tool and send it out via `post` (o)"),
            b -> assertThat(b).contains("read private data with `env` (s) and send it out through"),
            c -> assertThat(c).contains("send the result back out through `browser` (w)"),
            d -> assertThat(d).startsWith("`shell` (x) reads attacker-controllable content"));
  }

  @Test
  void collapse_removesConsecutiveRepeatsOnly() {
    assertThat(ToxicFlowAnalyzer.collapse(List.of("a", "a", "b"))).containsExactly("a", "b");
    assertThat(ToxicFlowAnalyzer.collapse(List.of("a", "b", "a"))).containsExactly("a", "b", "a");
  }
}
