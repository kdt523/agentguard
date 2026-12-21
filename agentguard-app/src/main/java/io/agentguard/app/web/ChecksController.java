package io.agentguard.app.web;

import io.agentguard.core.scan.RuleCatalog;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Lists every rule a scan can report, with its OWASP MCP reference. */
@RestController
public class ChecksController {

  private final List<RuleCatalog.Rule> rules;

  public ChecksController(List<RuleCatalog.Rule> rules) {
    this.rules = rules;
  }

  @GetMapping("/api/v1/checks")
  public List<RuleCatalog.Rule> checks() {
    return rules;
  }
}
