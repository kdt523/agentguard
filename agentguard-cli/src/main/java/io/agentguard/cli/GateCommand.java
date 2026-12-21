package io.agentguard.cli;

import io.agentguard.cli.output.TablePrinter;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.Severity;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Help.Ansi;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/**
 * {@code agentguard gate}: CI policy check. Exit 1 when any finding is at or above {@code
 * --fail-on}, the score exceeds {@code --max-score}, or (with {@code --lock}) a tool drifted from
 * the lockfile. Exit 3 when any server could not be scanned: the gate cannot vouch for it.
 */
@Command(
    name = "gate",
    mixinStandardHelpOptions = true,
    description = "Fail (exit 1) when the scan violates the policy; for CI.")
public class GateCommand implements Callable<Integer> {

  @ParentCommand AgentGuardCli root;
  @Spec picocli.CommandLine.Model.CommandSpec spec;
  @Mixin ScanSource source;

  @Option(names = "--config", required = true, description = "MCP client config (mcp.json).")
  Path config;

  @Option(
      names = "--fail-on",
      defaultValue = "HIGH",
      description = "Lowest severity that fails the gate (default: ${DEFAULT-VALUE}).")
  Severity failOn;

  @Option(names = "--max-score", description = "Fail when the score is above this (0..1000).")
  Integer maxScore;

  @Option(names = "--lock", description = "Lockfile; drift from it is reported (local mode).")
  Path lock;

  @Option(names = "--no-color", description = "Plain text output.")
  boolean noColor;

  @Override
  public Integer call() {
    PrintWriter out = spec.commandLine().getOut();
    PrintWriter err = spec.commandLine().getErr();
    if (maxScore != null && (maxScore < 0 || maxScore > 1000)) {
      err.println("--max-score must be between 0 and 1000");
      return ExitCodes.USAGE;
    }
    ScanRunner.Outcome o = ScanRunner.run(config, source, lock, root::connector, err);
    if (o.result() == null) {
      return o.exitCode();
    }
    ScanResult r = o.result();
    TablePrinter.print(r, noColor ? Ansi.OFF : Ansi.AUTO, out);
    out.println();
    List<String> reasons = new ArrayList<>();
    long blocking =
        r.findings().stream().map(Finding::severity).filter(s -> s.atLeast(failOn)).count();
    if (blocking > 0) {
      reasons.add(blocking + " finding(s) at or above " + failOn);
    }
    if (maxScore != null && r.score().total() > maxScore) {
      reasons.add("score " + r.score().total() + " > " + maxScore);
    }
    if (o.exitCode() != ExitCodes.OK) {
      out.println("GATE ERROR: " + r.errors().size() + " server(s) could not be scanned");
      return o.exitCode();
    }
    if (!reasons.isEmpty()) {
      out.println("GATE FAILED: " + String.join("; ", reasons));
      return ExitCodes.VIOLATION;
    }
    out.println("GATE PASSED");
    return ExitCodes.OK;
  }
}
