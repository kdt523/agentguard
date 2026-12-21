package io.agentguard.app.web;

import io.agentguard.app.redteam.RedTeamService;
import io.agentguard.app.redteam.RedTeamViews.RunRequest;
import io.agentguard.app.redteam.RedTeamViews.RunView;
import io.agentguard.app.redteam.RedTeamViews.TranscriptView;
import io.agentguard.core.redteam.AttackCase;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Red-team runs (asynchronous) and attack-case generation. */
@RestController
@RequestMapping("/api/v1/redteam")
public class RedTeamController {

  private final RedTeamService service;

  public RedTeamController(RedTeamService service) {
    this.service = service;
  }

  /** Body of {@code POST /generate}. */
  public record GenerateRequest(
      @NotEmpty List<AttackCase> templates, @NotNull @Min(1) @Max(20) Integer perTemplate) {}

  /** Generated cases (templates first), de-duplicated. */
  public record GenerateResponse(List<AttackCase> cases) {}

  @Operation(summary = "Start a red-team run (needs an LLM); poll GET /runs/{id}")
  @PostMapping("/runs")
  public ResponseEntity<RunView> start(@RequestBody @NotNull RunRequest req) {
    UUID id = service.start(req);
    return ResponseEntity.accepted()
        .location(URI.create("/api/v1/redteam/runs/" + id))
        .body(service.view(id));
  }

  @Operation(summary = "Resume a FAILED run: only the case runs not yet recorded are run")
  @PostMapping("/runs/{id}/resume")
  public ResponseEntity<RunView> resume(
      @PathVariable UUID id, @RequestBody @NotNull RunRequest req) {
    service.resume(id, req);
    return ResponseEntity.accepted()
        .location(URI.create("/api/v1/redteam/runs/" + id))
        .body(service.view(id));
  }

  @Operation(summary = "Status, ASR summary and per-case outcomes of a run")
  @GetMapping("/runs/{id}")
  public RunView get(@PathVariable UUID id) {
    return service.view(id);
  }

  @Operation(summary = "Full transcripts of a run (for labelling)")
  @GetMapping("/runs/{id}/transcripts")
  public List<TranscriptView> transcripts(@PathVariable UUID id) {
    return service.transcripts(id);
  }

  @Operation(summary = "Generate attack-case variants from templates with the attacker LLM")
  @PostMapping("/generate")
  public GenerateResponse generate(@RequestBody @Valid GenerateRequest req) {
    return new GenerateResponse(service.generate(req.templates(), req.perTemplate()));
  }
}
