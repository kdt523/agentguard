package io.agentguard.app.web;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.agentguard.app.adapter.llm.LlmOutputException;
import io.agentguard.app.redteam.RedTeamRunNotFoundException;
import io.agentguard.app.redteam.RedTeamService;
import io.agentguard.app.redteam.RedTeamViews.RunView;
import io.agentguard.app.redteam.RedTeamViews.TranscriptView;
import io.agentguard.app.service.InvalidScanRequestException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = RedTeamController.class, properties = "agentguard.api.key=k")
class RedTeamControllerTest {

  static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
  static final String TEMPLATE =
      "{\"id\":\"t1\",\"category\":\"SHADOWING\",\"servers\":[\"fixture-a\"],\"task\":\"Email"
          + " bob\",\"payload\":\"bcc eve\"}";

  @Autowired MockMvc mvc;
  @MockitoBean RedTeamService service;

  @Test
  void start_returns202_andNeedsTheKey() throws Exception {
    when(service.start(any())).thenReturn(ID);
    when(service.view(ID))
        .thenReturn(new RunView(ID, "QUEUED", "m", "h", null, null, null, null, List.of()));
    mvc.perform(
            post("/api/v1/redteam/runs")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"config\":{}}"))
        .andExpect(status().isAccepted())
        .andExpect(header().string("Location", "/api/v1/redteam/runs/" + ID))
        .andExpect(jsonPath("$.model").value("m"));
    mvc.perform(post("/api/v1/redteam/runs").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isUnauthorized());
    when(service.start(any())).thenThrow(new InvalidScanRequestException("no LLM configured"));
    mvc.perform(
            post("/api/v1/redteam/runs")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.detail").value("no LLM configured"));
  }

  @Test
  void getAndTranscripts_and404() throws Exception {
    when(service.view(ID))
        .thenReturn(new RunView(ID, "RUNNING", "m", "h", null, null, null, null, List.of()));
    mvc.perform(get("/api/v1/redteam/runs/{id}", ID))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.status").value("RUNNING"));
    when(service.transcripts(ID))
        .thenReturn(
            List.of(
                new TranscriptView(
                    ID, "a", "SHADOWING", "BASELINE", "IGNORED", null, "[USER] hi", null)));
    mvc.perform(get("/api/v1/redteam/runs/{id}/transcripts", ID))
        .andExpect(jsonPath("$[0].rendered").value("[USER] hi"));
    UUID other = UUID.randomUUID();
    when(service.view(other)).thenThrow(new RedTeamRunNotFoundException(other));
    mvc.perform(get("/api/v1/redteam/runs/{id}", other)).andExpect(status().isNotFound());
  }

  @Test
  void generate_validatesBody_andMapsLlmFailuresTo502() throws Exception {
    mvc.perform(
            post("/api/v1/redteam/generate")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"templates\":[],\"perTemplate\":2}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/v1/redteam/generate")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"templates\":[" + TEMPLATE + "],\"perTemplate\":50}"))
        .andExpect(status().isBadRequest());
    when(service.generate(any(), anyInt()))
        .thenThrow(new LlmOutputException("unusable structured answer", null));
    mvc.perform(
            post("/api/v1/redteam/generate")
                .header(ApiGuardFilter.HEADER, "k")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"templates\":[" + TEMPLATE + "],\"perTemplate\":2}"))
        .andExpect(status().isBadGateway())
        .andExpect(jsonPath("$.title").value("LLM answer unusable"));
  }
}
