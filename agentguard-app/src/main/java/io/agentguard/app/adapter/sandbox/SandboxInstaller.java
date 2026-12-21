package io.agentguard.app.adapter.sandbox;

import io.agentguard.app.adapter.sandbox.SandboxCommandBuilder.DockerInvocation;
import io.agentguard.app.config.AgentGuardProperties;
import io.agentguard.core.model.McpServerRef;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Fills a third-party server's package cache before its first network-less run: the {@link
 * SandboxCommandBuilder#install install} container (network on, no user env, stdin closed so the
 * server exits after its packages are downloaded) runs once per server command per process. Its
 * exit code is not judged: a server that cannot start offline afterwards fails its run, which is
 * reported as that server's error.
 */
@Component
public class SandboxInstaller {

  private static final Logger log = LoggerFactory.getLogger(SandboxInstaller.class);

  /** Starts a process; a seam for tests. */
  public interface Launcher {
    Process start(List<String> command) throws IOException;
  }

  private final SandboxCommandBuilder builder;
  private final SandboxReaper reaper;
  private final AgentGuardProperties props;
  private final Launcher launcher;
  private final Set<String> installed = ConcurrentHashMap.newKeySet();
  private final Map<String, Object> locks = new ConcurrentHashMap<>();

  @org.springframework.beans.factory.annotation.Autowired
  public SandboxInstaller(
      SandboxCommandBuilder builder, SandboxReaper reaper, AgentGuardProperties props) {
    this(
        builder,
        reaper,
        props,
        cmd ->
            new ProcessBuilder(cmd)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start());
  }

  SandboxInstaller(
      SandboxCommandBuilder builder,
      SandboxReaper reaper,
      AgentGuardProperties props,
      Launcher launcher) {
    this.builder = builder;
    this.reaper = reaper;
    this.props = props;
    this.launcher = launcher;
  }

  /** Identity of what gets installed: the cache volume plus the exact command line. */
  static String key(McpServerRef ref) {
    return SandboxCommandBuilder.cacheVolume(ref)
        + "|"
        + ref.command()
        + "|"
        + String.join(" ", ref.args());
  }

  /** Runs the install container for {@code ref} unless this process already did. */
  public void ensureInstalled(McpServerRef ref) {
    String key = key(ref);
    if (installed.contains(key)) {
      return;
    }
    synchronized (locks.computeIfAbsent(key, k -> new Object())) {
      if (installed.contains(key)) {
        return;
      }
      DockerInvocation inv = builder.install(ref);
      List<String> cmd = new ArrayList<>();
      cmd.add(inv.command());
      cmd.addAll(inv.args());
      long t0 = System.nanoTime();
      try {
        Process p = launcher.start(cmd);
        p.getOutputStream().close(); // stdin closed: the server exits once it has started
        if (!p.waitFor(props.sandbox().installTimeout().toMillis(), TimeUnit.MILLISECONDS)) {
          p.destroyForcibly();
          reaper.kill(inv.containerName());
          log.warn("sandbox install for {} timed out", ref.key());
        } else {
          log.info(
              "sandbox install for {} finished in {} ms (exit {})",
              ref.key(),
              TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0),
              p.exitValue());
        }
        installed.add(key);
      } catch (IOException e) {
        log.warn("sandbox install for {} could not start: {}", ref.key(), e.getMessage());
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        reaper.kill(inv.containerName());
      }
    }
  }
}
