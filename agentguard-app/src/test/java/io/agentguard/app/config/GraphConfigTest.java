package io.agentguard.app.config;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class GraphConfigTest {

  private final ApplicationContextRunner runner =
      new ApplicationContextRunner().withUserConfiguration(GraphConfig.class);

  @Test
  void beans_areCreatedWithDefaults() {
    runner.run(
        ctx -> {
          assertThat(ctx).hasSingleBean(ToxicFlowAnalyzer.class);
          FlowProperties p = ctx.getBean(FlowProperties.class);
          assertThat(p.settings().topK()).isEqualTo(20);
          assertThat(p.settings().maxPaths()).isEqualTo(10_000);
        });
  }

  @Test
  void capabilityOverrides_bindWithBracketKeys_andReachTheTagger() {
    runner
        .withPropertyValues(
            "agentguard.flow.capability-overrides[srv/tool]=PRIVATE_DATA,EXTERNAL_SINK",
            "agentguard.flow.essential-tools=srv/other",
            "agentguard.flow.top-k=5")
        .run(
            ctx -> {
              var tagged =
                  ctx.getBean(CapabilityTagger.class)
                      .tag("srv", new ToolDefinition("tool", "", null, null, null));
              assertThat(tagged.capabilities())
                  .containsExactlyInAnyOrder(Capability.PRIVATE_DATA, Capability.EXTERNAL_SINK);
              FlowProperties p = ctx.getBean(FlowProperties.class);
              assertThat(p.settings().essentialTools()).containsExactly("srv/other");
              assertThat(p.settings().topK()).isEqualTo(5);
            });
  }
}
