package io.agentguard.cli;

import picocli.CommandLine.ArgGroup;
import picocli.CommandLine.Option;

/**
 * Where a scan runs: {@code --local} (default; in-process, no database) or {@code --server URL}
 * (the AgentGuard REST API; needs an API key for POST, from {@code --api-key} or env {@code
 * AG_API_KEY}).
 */
public class ScanSource {

  @ArgGroup(exclusive = true)
  Mode mode = new Mode();

  @Option(
      names = "--api-key",
      defaultValue = "${env:AG_API_KEY}",
      description = "API key for --server (default: env AG_API_KEY).")
  String apiKey;

  /** Mutually exclusive mode flags. */
  static class Mode {
    @Option(names = "--local", description = "Scan in-process (default).")
    boolean local;

    @Option(
        names = "--server",
        paramLabel = "URL",
        description = "Scan through an AgentGuard server.")
    String server;
  }

  boolean remote() {
    return mode != null && mode.server != null && !mode.server.isBlank();
  }

  String server() {
    return mode.server;
  }
}
