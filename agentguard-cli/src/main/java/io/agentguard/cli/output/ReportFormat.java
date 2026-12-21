package io.agentguard.cli.output;

import io.agentguard.app.report.HtmlReportRenderer;
import io.agentguard.app.report.SarifWriter;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.scan.RuleCatalog;
import java.io.PrintWriter;
import java.io.StringWriter;
import picocli.CommandLine.Help.Ansi;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** Output formats of {@code scan}. */
public enum ReportFormat {
  TABLE,
  JSON,
  SARIF,
  HTML;

  private static final JsonMapper MAPPER =
      JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();

  /** Renders {@code r}; {@code configUri} is used as the SARIF artifact location. */
  public String render(ScanResult r, String configUri, Ansi ansi) {
    return switch (this) {
      case TABLE -> {
        StringWriter s = new StringWriter();
        TablePrinter.print(r, ansi, new PrintWriter(s));
        yield s.toString();
      }
      case JSON -> MAPPER.writeValueAsString(r) + "\n";
      case SARIF ->
          new SarifWriter(
                      RuleCatalog.all(CheckRegistry.defaults()),
                      ReportFormat.class.getPackage().getImplementationVersion())
                  .write(r, configUri)
              + "\n";
      case HTML -> new HtmlReportRenderer().render(r, "truerisk-inspired");
    };
  }
}
