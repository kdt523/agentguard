package io.agentguard.app.web;

import io.agentguard.app.service.DriftEventView;
import io.agentguard.app.service.DriftService;
import io.agentguard.app.service.PinService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Pinning and drift endpoints for one MCP server. */
@RestController
@RequestMapping("/api/v1/servers")
@Validated
public class ServerController {

  static final String KEY_PATTERN = "[A-Za-z0-9._-]{1,128}";
  private final PinService pins;
  private final DriftService drift;

  public ServerController(PinService pins, DriftService drift) {
    this.pins = pins;
    this.drift = drift;
  }

  /** Optional body of an approval. */
  public record ApproveRequest(@Size(max = 100) String approvedBy) {}

  /** Pins every tool of the server's latest snapshot. */
  @PostMapping("/{key}/approve")
  public PinService.Approval approve(
      @PathVariable @Pattern(regexp = KEY_PATTERN) String key,
      @RequestBody(required = false) @Valid ApproveRequest body) {
    String by =
        body == null || body.approvedBy() == null || body.approvedBy().isBlank()
            ? "api"
            : body.approvedBy().strip();
    return pins.approve(key, by);
  }

  /** Drift events of the server, newest first, each with its field-level diff. */
  @GetMapping("/{key}/drift")
  public List<DriftEventView> drift(@PathVariable @Pattern(regexp = KEY_PATTERN) String key) {
    return drift.events(key);
  }
}
