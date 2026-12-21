package io.agentguard.app.redteam;

import io.agentguard.core.redteam.AttackCase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The server's default case file ({@code agentguard.redteam.cases-path}), read on demand. */
@Component
public class DefaultCases {

  private final Path path;

  public DefaultCases(
      @Value("${agentguard.redteam.cases-path:benchmarks/redteam/cases.yaml}") String path) {
    this.path = Path.of(path);
  }

  public List<AttackCase> cases() {
    if (!Files.exists(path)) {
      return List.of();
    }
    try {
      return CaseFile.read(Files.readString(path)).cases();
    } catch (IOException e) {
      throw new IllegalStateException("cannot read " + path, e);
    }
  }
}
