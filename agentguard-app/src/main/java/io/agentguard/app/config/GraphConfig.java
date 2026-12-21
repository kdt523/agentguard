package io.agentguard.app.config;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the capability tagger (with manual overrides) and the toxic-flow analyzer. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FlowProperties.class)
public class GraphConfig {

  @Bean
  CapabilityTagger capabilityTagger(FlowProperties props) {
    return CapabilityTagger.defaults().withOverrides(props.capabilityOverrides());
  }

  @Bean
  ToxicFlowAnalyzer toxicFlowAnalyzer(CapabilityTagger tagger, FlowProperties props) {
    return new ToxicFlowAnalyzer(tagger, props.settings());
  }
}
