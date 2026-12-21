package io.agentguard.core.scoring;

import io.agentguard.core.check.CheckEngine;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.McpServerRef;
import io.agentguard.core.model.ScoreBreakdown;
import io.agentguard.core.model.Severity;
import io.agentguard.core.model.Transport;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Default scorer, inspired by the published shape of Qualys TruRisk (the real weights are
 * proprietary; this is not Qualys's formula).
 *
 * <pre>
 * per server  S = min(1000, criticality × Σ_sev w_sev × max(score_sev) × count_sev^0.01 × remote)
 *             w = CRITICAL 1.0, HIGH 0.6, MEDIUM 0.3, LOW 0.1 (INFO 0)
 *             criticality 1..5 (default 3; +1 for third-party servers, max 5); remote = 1.2 for
 *             servers reached over the network, else 1.0
 * overall     max S over servers + min(200, 50 × CRITICAL toxic flows), capped at 1000
 * </pre>
 *
 * Uses the per-severity <b>maximum</b> score where TruRisk uses the average: with an average,
 * finding one more (lower-scored) issue can lower the score (CRITICAL {95} gives 3·95 = 285, adding
 * a CRITICAL 80 gives 3·87.5·2^0.01 = 264). With the maximum, more findings never lower the score.
 * Toxic flows (AG-TF-*) only count in the flow component; engine failures (AG-ENG-*) never count.
 */
public final class TruRiskInspiredScorer implements RiskScorer {

  static final Map<Severity, Double> WEIGHTS =
      new EnumMap<>(
          Map.of(
              Severity.CRITICAL, 1.0, Severity.HIGH, 0.6, Severity.MEDIUM, 0.3, Severity.LOW, 0.1));
  static final double REMOTE_FACTOR = 1.2;
  static final int FLOW_POINTS = 50;
  static final int FLOW_CAP = 200;
  private static final String FLOW_PREFIX = "AG-TF-";

  private final ScoringSettings settings;

  public TruRiskInspiredScorer(ScoringSettings settings) {
    this.settings = settings;
  }

  public TruRiskInspiredScorer() {
    this(ScoringSettings.defaults());
  }

  @Override
  public String name() {
    return "truerisk-inspired";
  }

  @Override
  public ScoreBreakdown score(List<Finding> findings, Map<String, McpServerRef> servers) {
    Map<String, List<Finding>> byServer = new TreeMap<>();
    int criticalFlows = 0;
    for (Finding f : findings) {
      if (f.checkId().startsWith(FLOW_PREFIX)) {
        criticalFlows += f.severity() == Severity.CRITICAL ? 1 : 0;
      } else if (!f.checkId().equals(CheckEngine.ENGINE_FAILURE_ID)) {
        byServer
            .computeIfAbsent(
                f.serverKey() == null ? "(global)" : f.serverKey(), k -> new ArrayList<>())
            .add(f);
      }
    }
    Map<String, Integer> c = new TreeMap<>();
    double max = 0;
    for (Map.Entry<String, List<Finding>> e : byServer.entrySet()) {
      max = Math.max(max, server(e.getKey(), e.getValue(), servers.get(e.getKey()), c));
    }
    int flow = Math.min(FLOW_CAP, FLOW_POINTS * criticalFlows);
    int serversMax = (int) Math.round(max);
    int total = Math.min(1000, serversMax + flow);
    c.put("servers_max", serversMax);
    c.put("critical_toxic_flows", criticalFlows);
    c.put("toxic_flow_component", flow);
    c.put("total", total);
    return new ScoreBreakdown(total, RiskScorer.band(total), c);
  }

  private double server(
      String key, List<Finding> findings, McpServerRef ref, Map<String, Integer> c) {
    int crit = criticality(key, ref);
    double sum = 0;
    for (Map.Entry<Severity, Double> w : WEIGHTS.entrySet()) {
      List<Finding> sev = findings.stream().filter(f -> f.severity() == w.getKey()).toList();
      if (sev.isEmpty()) {
        continue;
      }
      int top = sev.stream().mapToInt(Finding::score).max().orElse(0);
      double term = w.getValue() * top * Math.pow(sev.size(), 0.01);
      sum += term;
      c.put(
          "server/" + key + "/" + w.getKey().name().toLowerCase(java.util.Locale.ROOT),
          (int) Math.round(term));
    }
    boolean remote = ref != null && ref.transport() != Transport.STDIO;
    double s = Math.min(1000, crit * sum * (remote ? REMOTE_FACTOR : 1.0));
    c.put("server/" + key + "/criticality", crit);
    c.put("server/" + key + "/remote", remote ? 1 : 0);
    c.put("server/" + key, (int) Math.round(s));
    return s;
  }

  private int criticality(String key, McpServerRef ref) {
    int base = settings.criticality().getOrDefault(key, settings.defaultCriticality());
    boolean thirdParty = ref == null || ref.thirdParty();
    return ScoringSettings.clamp(base + (thirdParty ? 1 : 0));
  }
}
