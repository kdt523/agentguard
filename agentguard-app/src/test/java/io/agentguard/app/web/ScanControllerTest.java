package io.agentguard.app.web;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.agentguard.app.report.HtmlReportRenderer;
import io.agentguard.app.report.ReportSamples;
import io.agentguard.app.report.SarifWriter;
import io.agentguard.app.service.InvalidScanRequestException;
import io.agentguard.app.service.ScanNotFoundException;
import io.agentguard.app.service.ScanNotReadyException;
import io.agentguard.app.service.ScanService;
import io.agentguard.app.service.ScanViews.FindingView;
import io.agentguard.app.service.ScanViews.FlowsView;
import io.agentguard.app.service.ScanViews.PageView;
import io.agentguard.app.service.ScanViews.ScanOptions;
import io.agentguard.app.service.ScanViews.ScanView;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.model.Severity;
import io.agentguard.core.scan.RuleCatalog;
import io.agentguard.core.scoring.RiskScorer;
import io.agentguard.core.scoring.TruRiskInspiredScorer;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@WebMvcTest(
    controllers = {ScanController.class, ChecksController.class},
    properties = "agentguard.api.key=test-key")
@Import(ScanControllerTest.Beans.class)
class ScanControllerTest {

  static final UUID ID = ReportSamples.ID;
  static final String CONFIG =
      "{\"config\":{\"mcpServers\":{\"a\":{\"command\":\"python\"}}},\"options\":{\"topK\":5}}";

  @TestConfiguration
  static class Beans {
    @Bean
    List<RuleCatalog.Rule> rules() {
      return RuleCatalog.all(CheckRegistry.defaults());
    }

    @Bean
    SarifWriter sarif(List<RuleCatalog.Rule> rules) {
      return new SarifWriter(rules, "test");
    }

    @Bean
    HtmlReportRenderer html() {
      return new HtmlReportRenderer();
    }

    @Bean
    RiskScorer scorer() {
      return new TruRiskInspiredScorer();
    }
  }

  @Autowired MockMvc mvc;
  @MockitoBean ScanService scans;

  private static ScanView view(String status) {
    return new ScanView(
        ID, status, Instant.EPOCH, null, null, null, null, Map.of(), List.of("a"), List.of(), null);
  }

  private static MockHttpServletRequestBuilder postScan(String body) {
    return post("/api/v1/scans")
        .header(ApiGuardFilter.HEADER, "test-key")
        .contentType(MediaType.APPLICATION_JSON)
        .content(body);
  }

  @Test
  void start_returns202WithLocation() throws Exception {
    when(scans.start(any(), eq(new ScanOptions(null, 5)))).thenReturn(ID);
    when(scans.view(ID)).thenReturn(view("QUEUED"));
    mvc.perform(postScan(CONFIG))
        .andExpect(status().isAccepted())
        .andExpect(header().string("Location", "/api/v1/scans/" + ID))
        .andExpect(jsonPath("$.status").value("QUEUED"))
        .andExpect(jsonPath("$.servers[0]").value("a"));
  }

  @Test
  void start_withoutOrWithWrongKey_is401() throws Exception {
    mvc.perform(post("/api/v1/scans").contentType(MediaType.APPLICATION_JSON).content(CONFIG))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith("application/problem+json"));
    mvc.perform(
            post("/api/v1/scans")
                .header(ApiGuardFilter.HEADER, "nope")
                .contentType(MediaType.APPLICATION_JSON)
                .content(CONFIG))
        .andExpect(status().isUnauthorized());
    verifyNoInteractions(scans);
  }

  @Test
  void start_invalidBodies_are400Problems() throws Exception {
    mvc.perform(postScan("{}")).andExpect(status().isBadRequest());
    mvc.perform(postScan("{\"config\":{},\"options\":{\"topK\":0}}"))
        .andExpect(status().isBadRequest());
    mvc.perform(postScan("not json")).andExpect(status().isBadRequest());
    when(scans.start(any(), any()))
        .thenThrow(new InvalidScanRequestException("config must contain an object 'mcpServers'"));
    mvc.perform(postScan("{\"config\":{}}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.title").value("Invalid scan request"))
        .andExpect(jsonPath("$.detail").value("config must contain an object 'mcpServers'"));
  }

  @Test
  void start_bodyOver1MB_is413() throws Exception {
    String big = "{\"config\":{\"x\":\"" + "a".repeat(1024 * 1024) + "\"}}";
    mvc.perform(postScan(big)).andExpect(status().isContentTooLarge());
    verifyNoInteractions(scans);
  }

  @Test
  void get_statusUnknownAndBadId() throws Exception {
    when(scans.view(ID)).thenReturn(view("RUNNING"));
    mvc.perform(get("/api/v1/scans/{id}", ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RUNNING"));
    UUID other = UUID.randomUUID();
    when(scans.view(other)).thenThrow(new ScanNotFoundException(other));
    mvc.perform(get("/api/v1/scans/{id}", other)).andExpect(status().isNotFound());
    mvc.perform(get("/api/v1/scans/not-a-uuid")).andExpect(status().isBadRequest());
  }

  @Test
  void findings_paginatedAndFiltered() throws Exception {
    FindingView f =
        new FindingView(
            "AG-TP-001", "Hidden instruction", "MCP03", "CRITICAL", 95, "a", "t", null, "fix", 0.9);
    when(scans.findings(ID, Severity.CRITICAL, "AG-TP-001", 1, 10))
        .thenReturn(new PageView<>(List.of(f), 1, 10, 11, 2));
    mvc.perform(
            get(
                "/api/v1/scans/{id}/findings?severity=CRITICAL&checkId=AG-TP-001&page=1&size=10",
                ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.content[0].checkId").value("AG-TP-001"))
        .andExpect(jsonPath("$.totalElements").value(11))
        .andExpect(jsonPath("$.totalPages").value(2));
    when(scans.findings(ID, null, null, 0, 50)).thenReturn(new PageView<>(List.of(), 0, 50, 0, 0));
    mvc.perform(get("/api/v1/scans/{id}/findings", ID)).andExpect(status().isOk());
    verify(scans).findings(eq(ID), isNull(), isNull(), eq(0), eq(50));
  }

  @Test
  void findings_invalidParams_are400() throws Exception {
    for (String q :
        List.of("size=500", "size=0", "page=-1", "severity=BOGUS", "checkId=DROP%20TABLE")) {
      mvc.perform(get("/api/v1/scans/{id}/findings?" + q, ID)).andExpect(status().isBadRequest());
    }
  }

  @Test
  void flowsAndReports_ofCompletedScan() throws Exception {
    var r = ReportSamples.result();
    when(scans.flows(ID)).thenReturn(new FlowsView(r.flows(), r.cut(), r.flowMetrics()));
    when(scans.result(ID)).thenReturn(r);
    mvc.perform(get("/api/v1/scans/{id}/flows", ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.cut.toolIds[0]").value("s/post"))
        .andExpect(jsonPath("$.metrics.totalPaths").value(4))
        .andExpect(jsonPath("$.metrics.greedy[0].fractionRemoved").value(1.0));
    mvc.perform(get("/api/v1/scans/{id}/report.sarif", ID))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith("application/sarif+json"))
        .andExpect(jsonPath("$.version").value("2.1.0"));
    mvc.perform(get("/api/v1/scans/{id}/report.html", ID))
        .andExpect(status().isOk())
        .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
        .andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")))
        .andExpect(content().string(containsString("&lt;script&gt;")));
    mvc.perform(get("/api/v1/scans/{id}/report.json", ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.score.total").value(741));
  }

  @Test
  void reports_ofUnfinishedScan_are409() throws Exception {
    when(scans.result(ID)).thenThrow(new ScanNotReadyException("scan is RUNNING"));
    mvc.perform(get("/api/v1/scans/{id}/report.sarif", ID))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.title").value("Scan not completed"));
  }

  @Test
  void checks_listsRulesWithOwaspRefs() throws Exception {
    mvc.perform(get("/api/v1/checks"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.id == 'AG-TF-001')].owaspRef").value("MCP06"))
        .andExpect(jsonPath("$[?(@.id == 'AG-DR-001')].scope").value("DRIFT"));
  }
}
