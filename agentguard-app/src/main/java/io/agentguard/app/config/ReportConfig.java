package io.agentguard.app.config;

import io.agentguard.app.report.HtmlReportRenderer;
import io.agentguard.app.report.SarifWriter;
import io.agentguard.core.scan.RuleCatalog;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** SARIF and HTML report writers. */
@Configuration(proxyBeanMethods = false)
public class ReportConfig {

  @Bean
  SarifWriter sarifWriter(List<RuleCatalog.Rule> rules) {
    return new SarifWriter(rules, SarifWriter.class.getPackage().getImplementationVersion());
  }

  @Bean
  HtmlReportRenderer htmlReportRenderer() {
    return new HtmlReportRenderer();
  }
}
