package io.agentguard.cli;

import io.agentguard.cli.output.ReportFormat;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import picocli.CommandLine.Command;
import picocli.CommandLine.Help.Ansi;
import picocli.CommandLine.Mixin;
import picocli.CommandLine.Option;
import picocli.CommandLine.ParentCommand;
import picocli.CommandLine.Spec;

/** {@code agentguard scan}: scan every server in an MCP config and report. */
@Command(
    name = "scan",
    mixinStandardHelpOptions = true,
    description = "Scan the MCP servers in a config and print or write a report.")
public class ScanCommand implements Callable<Integer> {

  @ParentCommand AgentGuardCli root;
  @Spec picocli.CommandLine.Model.CommandSpec spec;
  @Mixin ScanSource source;

  @Option(names = "--config", required = true, description = "MCP client config (mcp.json).")
  Path config;

  @Option(
      names = "--format",
      defaultValue = "table",
      description = "table, json, sarif or html (default: ${DEFAULT-VALUE}).")
  String format;

  @Option(
      names = {"-o", "--output"},
      description = "Write the report to this file.")
  Path output;

  @Option(names = "--no-color", description = "Plain text output.")
  boolean noColor;

  @Override
  public Integer call() {
    PrintWriter out = spec.commandLine().getOut();
    PrintWriter err = spec.commandLine().getErr();
    ReportFormat fmt;
    try {
      fmt = ReportFormat.valueOf(format.strip().toUpperCase(java.util.Locale.ROOT));
    } catch (IllegalArgumentException e) {
      err.println("unknown --format " + format + " (table, json, sarif, html)");
      return ExitCodes.USAGE;
    }
    ScanRunner.Outcome o = ScanRunner.run(config, source, null, root::connector, err);
    if (o.result() == null) {
      return o.exitCode();
    }
    Ansi ansi = noColor || output != null ? Ansi.OFF : Ansi.AUTO;
    String report = fmt.render(o.result(), configUri(config), ansi);
    if (output == null) {
      out.print(report);
      out.flush();
    } else {
      try {
        Files.writeString(output, report, StandardCharsets.UTF_8);
      } catch (IOException e) {
        err.println("cannot write " + output + ": " + e.getMessage());
        return ExitCodes.USAGE;
      }
      out.printf(
          "Wrote %s report to %s (score %d, %s)%n",
          fmt.name().toLowerCase(java.util.Locale.ROOT),
          output,
          o.result().score().total(),
          o.result().score().band());
    }
    return o.exitCode();
  }

  /** The config path as SARIF expects it: relative when possible, forward slashes. */
  static String configUri(Path config) {
    Path p = config.normalize();
    if (p.isAbsolute()) {
      try {
        p = Path.of("").toAbsolutePath().relativize(p);
      } catch (IllegalArgumentException e) {
        return p.toUri().toString();
      }
    }
    return p.toString().replace('\\', '/');
  }
}
