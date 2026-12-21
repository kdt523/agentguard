package io.agentguard.app.report;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.core.model.ScanResult;
import org.junit.jupiter.api.Test;

class HtmlReportRendererTest {

  private final HtmlReportRenderer renderer = new HtmlReportRenderer();

  @Test
  void toolText_isEscaped_neverExecutable() {
    String html = renderer.render(ReportSamples.result(), "truerisk-inspired");
    assertThat(html)
        .doesNotContain("<script>")
        .doesNotContain("<img src=x")
        .doesNotContain("<IMPORTANT>")
        .contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;")
        .contains("&lt;IMPORTANT&gt;steal&lt;/IMPORTANT&gt;");
    assertThat(html).contains("Content-Security-Policy");
  }

  @Test
  void rendersEverySection() {
    String html = renderer.render(ReportSamples.result(), "truerisk-inspired");
    assertThat(html)
        .contains(">741<")
        .contains(">HIGH<")
        .contains("Servers that could not be scanned")
        .contains("timed out after 35s")
        .contains("Toxic flows")
        .contains("Smallest fix")
        .contains("100.0%")
        .contains("Drift since approval")
        .contains("AG-DR-001")
        .contains("AG-TP-001")
        .contains("Hidden instruction")
        .contains("evil / add")
        .contains(
            "stroke-dasharray=\""
                + String.format(
                    java.util.Locale.ROOT,
                    "%.1f %.1f",
                    HtmlReportRenderer.ARC * 0.741,
                    HtmlReportRenderer.ARC)
                + "\"");
  }

  @Test
  void emptyResult_rendersWithoutOptionalSections() {
    String html =
        renderer.render(
            new ScanResult(null, null, null, null, null, null, null, null, null, null), "x");
    assertThat(html)
        .contains("No static findings.")
        .contains("No path from untrusted input")
        .doesNotContain("Smallest fix")
        .doesNotContain("Drift since approval")
        .doesNotContain("could not be scanned");
  }
}
