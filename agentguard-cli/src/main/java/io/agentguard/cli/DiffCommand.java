package io.agentguard.cli;

import io.agentguard.cli.output.DriftPrinter;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.drift.Lockfile;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ToolSnapshot;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Function;
import java.util.stream.Collectors;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/**
 * {@code agentguard diff}: compare every server's current tools with the lockfile. Exit 1 when any
 * drift finding exists (changed tool, added tool, weakened annotations); servers missing from the
 * lockfile count as all-new.
 */
@Command(
    name = "diff",
    mixinStandardHelpOptions = true,
    description = "Compare current tools with the lockfile; exit 1 on drift (rug pull).")
public class DiffCommand implements Callable<Integer> {

  @ParentCommand AgentGuardCli root;
  @Spec picocli.CommandLine.Model.CommandSpec spec;

  @Option(names = "--config", required = true, description = "MCP client config (mcp.json).")
  Path config;

  @Option(
      names = "--lock",
      defaultValue = Lockfile.DEFAULT_NAME,
      description = "Lockfile written by 'pin' (default: ${DEFAULT-VALUE}).")
  Path lock;

  @Override
  public Integer call() {
    PrintWriter out = spec.commandLine().getOut();
    PrintWriter err = spec.commandLine().getErr();
    Lockfile lockfile;
    try {
      lockfile = Lockfile.read(Files.readString(lock));
    } catch (IOException e) {
      err.println("cannot read lockfile " + lock + ": " + e.getMessage());
      return ExitCodes.USAGE;
    } catch (IllegalArgumentException e) {
      err.println("invalid lockfile " + lock + ": " + e.getMessage());
      return ExitCodes.USAGE;
    }
    ServerFetcher.Fetched f = ServerFetcher.fetch(config, root.connector(), err);
    if (f.exitCode() == ExitCodes.USAGE) {
      return f.exitCode();
    }
    Map<String, McpServerRef> refs =
        f.refs().stream().collect(Collectors.toMap(McpServerRef::key, Function.identity()));
    DriftAnalyzer analyzer = new DriftAnalyzer(new CheckEngine(CheckRegistry.defaults()));
    int findings = 0;
    for (ToolSnapshot s : f.snapshots()) {
      DriftAnalyzer.Result r =
          analyzer.analyze(
              refs.get(s.serverKey()), lockfile.approved(s.serverKey()).orElse(List.of()), s);
      findings += r.findings().size();
      DriftPrinter.print(r, lockfile.approved(s.serverKey()).isPresent(), out);
    }
    if (f.exitCode() != ExitCodes.OK) {
      return f.exitCode();
    }
    if (findings > 0) {
      out.printf(
          "Drift: %d finding(s). Review, then re-run 'agentguard pin' if intended.%n", findings);
      return ExitCodes.VIOLATION;
    }
    out.println("No drift: every server matches " + lock + ".");
    return ExitCodes.OK;
  }
}
