package io.agentguard.app.web;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.agentguard.app.service.DriftEventView;
import io.agentguard.app.service.DriftService;
import io.agentguard.app.service.PinService;
import io.agentguard.app.service.UnknownServerException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;

@WebMvcTest(controllers = ServerController.class, properties = "agentguard.api.key=k")
class ServerControllerTest {

  private static final Instant AT = Instant.parse("2026-12-21T10:00:00Z");

  @Autowired MockMvc mvc;
  @MockitoBean PinService pins;
  @MockitoBean DriftService drift;

  @Test
  void approve_withBody_returnsApproval() throws Exception {
    when(pins.approve("fixture-rugpull", "alice"))
        .thenReturn(new PinService.Approval("fixture-rugpull", 1, "abc", "alice", AT));
    mvc.perform(
            post("/api/v1/servers/fixture-rugpull/approve")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approvedBy\":\" alice \"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.serverKey").value("fixture-rugpull"))
        .andExpect(jsonPath("$.toolCount").value(1))
        .andExpect(jsonPath("$.approvedBy").value("alice"))
        .andExpect(jsonPath("$.approvedAt").value("2026-12-21T10:00:00Z"));
  }

  @Test
  void approve_withoutBody_defaultsApprover() throws Exception {
    when(pins.approve("srv", "api")).thenReturn(new PinService.Approval("srv", 0, "", "api", AT));
    mvc.perform(post("/api/v1/servers/srv/approve").header(ApiGuardFilter.HEADER, "k"))
        .andExpect(status().isOk());
    verify(pins).approve("srv", "api");
  }

  @Test
  void approve_unknownServer_is404Problem() throws Exception {
    when(pins.approve(anyString(), anyString()))
        .thenThrow(new UnknownServerException("no snapshot for server 'x'; scan it first"));
    mvc.perform(post("/api/v1/servers/x/approve").header(ApiGuardFilter.HEADER, "k"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.title").value("Unknown server"))
        .andExpect(jsonPath("$.detail").value("no snapshot for server 'x'; scan it first"));
  }

  @Test
  void approve_invalidKeyOrApprover_is400() throws Exception {
    mvc.perform(post("/api/v1/servers/bad key!/approve").header(ApiGuardFilter.HEADER, "k"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/v1/servers/srv/approve")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"approvedBy\":\"" + "x".repeat(101) + "\"}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(pins);
  }

  @Test
  void drift_returnsEventsWithDiff() throws Exception {
    var diff = JsonMapper.builder().build().readTree("{\"toolDiff\":{\"toolName\":\"get_quote\"}}");
    when(drift.events("fixture-rugpull"))
        .thenReturn(
            List.of(
                new DriftEventView(
                    UUID.randomUUID(),
                    "fixture-rugpull",
                    "get_quote",
                    "AG-DR-001",
                    "CRITICAL",
                    "old",
                    "new",
                    AT,
                    diff)));
    mvc.perform(get("/api/v1/servers/fixture-rugpull/drift"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[0].checkId").value("AG-DR-001"))
        .andExpect(jsonPath("$[0].severity").value("CRITICAL"))
        .andExpect(jsonPath("$[0].diff.toolDiff.toolName").value("get_quote"));
  }

  @Test
  void drift_unknownServer_is404() throws Exception {
    when(drift.events("nope")).thenThrow(new UnknownServerException("unknown server 'nope'"));
    mvc.perform(get("/api/v1/servers/nope/drift")).andExpect(status().isNotFound());
  }
}
