package io.agentguard.cli;

import io.agentguard.core.drift.Lockfile;
import io.agentguard.core.model.ToolSnapshot;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** {@code agentguard pin}: approve the current tools of every server into a lockfile. */
@Command(
    name = "pin",
    mixinStandardHelpOptions = true,
    description = "Fetch every server's tools and write them to a lockfile (approve them).")
public class PinCommand implements Callable<Integer> {

  @ParentCommand AgentGuardCli root;
  @Spec picocli.CommandLine.Model.CommandSpec spec;

  @Option(names = "--config", required = true, description = "MCP client config (mcp.json).")
  Path config;

  @Option(
      names = {"-o", "--output"},
      defaultValue = Lockfile.DEFAULT_NAME,
      description = "Lockfile to write (default: ${DEFAULT-VALUE}).")
  Path output;

  @Override
  public Integer call() {
    PrintWriter out = spec.commandLine().getOut();
    PrintWriter err = spec.commandLine().getErr();
    ServerFetcher.Fetched f = ServerFetcher.fetch(config, root.connector(), err);
    if (f.exitCode() != ExitCodes.OK) {
      err.println("lockfile not written");
      return f.exitCode();
    }
    try {
      Files.writeString(output, Lockfile.of(f.snapshots()).write(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      err.println("cannot write " + output + ": " + e.getMessage());
      return ExitCodes.USAGE;
    }
    int tools = f.snapshots().stream().mapToInt(s -> s.tools().size()).sum();
    out.printf("Pinned %d tool(s) on %d server(s) to %s%n", tools, f.snapshots().size(), output);
    for (ToolSnapshot s : f.snapshots()) {
      out.printf("  %s: %d tool(s)%n", s.serverKey(), s.tools().size());
    }
    return ExitCodes.OK;
  }
}
