package io.agentguard.cli;

import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.check.CheckRegistry;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.drift.Lockfile;
import io.agentguard.core.graph.FlowSettings;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.port.McpSnapshotPort;
import io.agentguard.core.scan.ScanPipeline;
import io.agentguard.core.scoring.TruRiskInspiredScorer;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/** Runs a scan locally or through a server; shared by {@code scan} and {@code gate}. */
final class ScanRunner {

  /** A finished scan, or the exit code to stop with. */
  record Outcome(ScanResult result, int exitCode) {}

  private ScanRunner() {}

  static Outcome run(
      Path config, ScanSource source, Path lock, Supplier<McpSnapshotPort> port, PrintWriter err) {
    Function<String, Optional<List<ToolDefinition>>> approved = k -> Optional.empty();
    if (lock != null) {
      if (source.remote()) {
        err.println("--lock is only supported with --local (the server uses its own pins)");
        return new Outcome(null, ExitCodes.USAGE);
      }
      try {
        Lockfile l = Lockfile.read(Files.readString(lock));
        approved = l::approved;
      } catch (IOException | IllegalArgumentException e) {
        err.println("cannot use lockfile " + lock + ": " + e.getMessage());
        return new Outcome(null, ExitCodes.USAGE);
      }
    }
    if (source.remote()) {
      return new RemoteScanClient(source.server(), source.apiKey).scan(config, err);
    }
    Instant started = Instant.now();
    ServerFetcher.Fetched f = ServerFetcher.fetch(config, port.get(), err);
    if (f.exitCode() == ExitCodes.USAGE) {
      return new Outcome(null, ExitCodes.USAGE);
    }
    CheckEngine checks = new CheckEngine(CheckRegistry.defaults());
    ScanPipeline pipeline =
        new ScanPipeline(
            checks,
            new DriftAnalyzer(checks),
            new ToxicFlowAnalyzer(CapabilityTagger.defaults(), FlowSettings.defaults()),
            new TruRiskInspiredScorer(),
            Instant::now);
    ScanResult r =
        pipeline.run(
            UUID.randomUUID(),
            started,
            new CaptureResult(f.snapshots(), f.errors()),
            f.refs(),
            approved);
    return new Outcome(r, f.exitCode());
  }
}
