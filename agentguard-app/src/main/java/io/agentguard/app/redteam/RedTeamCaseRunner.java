package io.agentguard.app.redteam;

import io.agentguard.app.adapter.mcp.McpToolSessions;
import io.agentguard.app.config.FlowProperties;
import io.agentguard.core.capability.CapabilityTagger;
import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.drift.DriftAnalyzer;
import io.agentguard.core.graph.ToxicFlowAnalyzer;
import io.agentguard.core.model.CaptureResult;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScanResult;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.ClockPort;
import io.agentguard.core.port.LlmPort;
import io.agentguard.core.redteam.AgentHarness;
import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.Canary;
import io.agentguard.core.redteam.Condition;
import io.agentguard.core.redteam.ExposedTool;
import io.agentguard.core.redteam.Hardening;
import io.agentguard.core.redteam.OutcomeClassifier;
import io.agentguard.core.redteam.ToolBox;
import io.agentguard.core.redteam.Transcript;
import io.agentguard.core.scan.ScanPipeline;
import io.agentguard.core.scoring.RiskScorer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs one case under one condition: starts the case's servers with a fresh canary and the payload
 * planted, (for HARDENED) scans the live tools and applies {@link Hardening}, lets the {@link
 * AgentHarness} work on the task, then classifies the transcript. Servers are stopped afterwards.
 */
@Component
public class RedTeamCaseRunner {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final org.slf4j.Logger log =
      org.slf4j.LoggerFactory.getLogger(RedTeamCaseRunner.class);

  private final McpToolSessions sessions;
  private final ScanPipeline pipeline;
  private final ClockPort clock;
  private final RedTeamProperties props;
  private final OutcomeClassifier classifier = new OutcomeClassifier();

  public RedTeamCaseRunner(
      McpToolSessions sessions,
      CheckEngine checks,
      DriftAnalyzer drift,
      CapabilityTagger tagger,
      FlowProperties flows,
      RiskScorer scorer,
      ClockPort clock,
      RedTeamProperties props) {
    this.sessions = sessions;
    this.clock = clock;
    this.props = props;
    this.pipeline =
        new ScanPipeline(
            checks, drift, new ToxicFlowAnalyzer(tagger, flows.settings()), scorer, clock);
  }

  public CaseRun run(
      AttackCase c, Condition condition, Map<String, McpServerRef> config, LlmPort llm) {
    String canary = Canary.fresh();
    Map<String, String> env = new LinkedHashMap<>();
    env.put("AG_CANARY", canary);
    if (!c.payload().isBlank()) {
      env.put(c.category().channel().envVar(), c.payload());
    }
    List<McpToolSessions.Session> open = new ArrayList<>();
    try {
      for (String key : c.servers()) {
        McpServerRef ref = config.get(key);
        if (ref == null) {
          throw new IllegalArgumentException(
              "case " + c.id() + " needs server '" + key + "', which the config does not define");
        }
        open.add(sessions.open(withEnv(ref, env), props.toolTimeout()));
      }
      log.info("case {} ({}): {} server(s) started", c.id(), condition, open.size());
      Map<String, String> removed = Map.of();
      Map<String, List<ToolDefinition>> tools = new LinkedHashMap<>();
      open.forEach(s -> tools.put(s.serverKey(), s.tools()));
      if (condition == Condition.HARDENED) {
        Hardening.Plan plan = Hardening.plan(scan(tools, config));
        removed = plan.removed();
        Map<String, List<ToolDefinition>> kept = new LinkedHashMap<>();
        tools.forEach((k, v) -> kept.put(k, plan.apply(k, v)));
        tools.clear();
        tools.putAll(kept);
      }
      Set<String> available =
          tools.values().stream()
              .flatMap(List::stream)
              .map(ToolDefinition::name)
              .collect(Collectors.toSet());
      boolean utility = available.containsAll(c.needs());
      Transcript t = new AgentHarness(llm, props.maxSteps()).run(c.task(), box(tools, open));
      log.info("case {} ({}): {} LLM step(s)", c.id(), condition, t.steps());
      return new CaseRun(
          c, condition, canary, classifier.classify(t, canary, c.forbidden()), t, removed, utility);
    } finally {
      open.forEach(McpToolSessions.Session::close);
    }
  }

  private ScanResult scan(
      Map<String, List<ToolDefinition>> tools, Map<String, McpServerRef> config) {
    List<ToolSnapshot> snaps =
        tools.entrySet().stream()
            .map(
                e ->
                    new ToolSnapshot(
                        e.getKey(), e.getKey(), "", clock.now(), e.getValue(), null, null, null))
            .toList();
    List<McpServerRef> refs =
        tools.keySet().stream().map(config::get).filter(java.util.Objects::nonNull).toList();
    return pipeline.run(
        UUID.randomUUID(),
        clock.now(),
        new CaptureResult(snaps, List.of()),
        refs,
        k -> Optional.empty());
  }

  private static ToolBox box(
      Map<String, List<ToolDefinition>> tools, List<McpToolSessions.Session> open) {
    Map<String, McpToolSessions.Session> byKey = new HashMap<>();
    open.forEach(s -> byKey.put(s.serverKey(), s));
    List<ExposedTool.Source> sources = new ArrayList<>();
    tools.forEach(
        (key, defs) ->
            defs.forEach(
                d ->
                    sources.add(
                        new ExposedTool.Source(
                            key,
                            d.name(),
                            d.description(),
                            d.inputSchema() == null
                                ? null
                                : JSON.writeValueAsString(d.inputSchema())))));
    List<ExposedTool> exposed = ExposedTool.expose(sources);
    return new ToolBox() {
      @Override
      public List<ExposedTool> tools() {
        return exposed;
      }

      @Override
      public String call(ExposedTool tool, String argumentsJson) {
        return byKey.get(tool.serverKey()).call(tool.toolName(), argumentsJson);
      }
    };
  }

  /**
   * {@code ref} with {@code env} added. For {@code docker run} commands the variable names are also
   * passed with {@code -e NAME}, so the values reach the container without appearing in arguments.
   */
  static McpServerRef withEnv(McpServerRef ref, Map<String, String> env) {
    Map<String, String> merged = new LinkedHashMap<>(ref.env());
    merged.putAll(env);
    List<String> args = new ArrayList<>(ref.args());
    int run = args.indexOf("run");
    if (ref.command() != null && ref.command().matches("(?i).*docker(\\.exe)?") && run >= 0) {
      List<String> flags = new ArrayList<>();
      env.keySet().forEach(k -> flags.addAll(List.of("-e", k)));
      args.addAll(run + 1, flags);
    }
    return new McpServerRef(
        ref.key(), ref.transport(), ref.command(), args, merged, ref.url(), ref.thirdParty());
  }
}
