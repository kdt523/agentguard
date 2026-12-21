package io.agentguard.cli;

import io.agentguard.core.config.ConfigException;
import io.agentguard.core.config.McpConfigParser;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ServerError;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.McpSnapshotPort;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Reads an {@code mcp.json} and fetches every server's tools. */
final class ServerFetcher {

  static final Duration TIMEOUT = Duration.ofSeconds(30);

  private ServerFetcher() {}

  /** Fetched snapshots, or the exit code to stop with (errors are printed to {@code err}). */
  record Fetched(
      List<McpServerRef> refs,
      List<ToolSnapshot> snapshots,
      List<ServerError> errors,
      int exitCode) {}

  static Fetched fetch(Path config, McpSnapshotPort port, PrintWriter err) {
    List<McpServerRef> refs;
    try {
      refs = new McpConfigParser(Set.of()).parse(Files.readString(config));
    } catch (IOException e) {
      err.println("cannot read config " + config + ": " + e.getMessage());
      return new Fetched(List.of(), List.of(), List.of(), ExitCodes.USAGE);
    } catch (ConfigException e) {
      err.println("invalid config " + config + ": " + e.getMessage());
      return new Fetched(List.of(), List.of(), List.of(), ExitCodes.USAGE);
    }
    List<ToolSnapshot> out = new ArrayList<>();
    List<ServerError> errors = new ArrayList<>();
    for (McpServerRef ref : refs) {
      try {
        out.add(port.fetch(ref, TIMEOUT));
      } catch (RuntimeException e) {
        errors.add(new ServerError(ref.key(), rootMessage(e)));
        err.println("cannot fetch server " + ref.key() + ": " + rootMessage(e));
      }
    }
    return new Fetched(refs, out, errors, errors.isEmpty() ? ExitCodes.OK : ExitCodes.SCAN_ERROR);
  }

  private static String rootMessage(Throwable e) {
    Throwable t = e;
    while (t.getCause() != null && t.getCause() != t) {
      t = t.getCause();
    }
    return t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
  }
}
