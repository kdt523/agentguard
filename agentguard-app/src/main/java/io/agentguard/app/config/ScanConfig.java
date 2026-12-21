package io.agentguard.app.config;

import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.scan.RuleCatalog;
import io.agentguard.core.scoring.MaxSeverityScorer;
import io.agentguard.core.scoring.RiskScorer;
import io.agentguard.core.scoring.TruRiskInspiredScorer;
import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Scoring strategy and the rule catalog. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ScanProperties.class)
public class ScanConfig {

  @Bean
  RiskScorer riskScorer(ScanProperties props) {
    return switch (props.scorer()) {
      case "max-severity" -> new MaxSeverityScorer();
      case "truerisk-inspired" -> new TruRiskInspiredScorer(props.scoring());
      default ->
          throw new IllegalArgumentException(
              "agentguard.scan.scorer must be truerisk-inspired or max-severity, was "
                  + props.scorer());
    };
  }

  @Bean
  List<RuleCatalog.Rule> ruleCatalog(CheckRegistry registry) {
    return RuleCatalog.all(registry);
  }
}
