package io.agentguard.app.config;

import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.drift.DriftAnalyzer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Drift analysis bean and scheduling for periodic re-scans. */
@Configuration(proxyBeanMethods = false)
@EnableScheduling
public class DriftConfig {

  @Bean
  DriftAnalyzer driftAnalyzer(CheckEngine checks) {
    return new DriftAnalyzer(checks);
  }
}
