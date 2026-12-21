package io.agentguard.app.metrics;

import io.agentguard.app.event.ToolDriftDetected;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Counts drift findings per server: Prometheus {@code agentguard_drift_events_total{server}}. */
@Component
public class DriftMetricsListener {

  public static final String METRIC = "agentguard.drift.events";
  private final MeterRegistry registry;

  public DriftMetricsListener(MeterRegistry registry) {
    this.registry = registry;
  }

  @EventListener
  public void on(ToolDriftDetected event) {
    Counter.builder(METRIC)
        .description("Drift findings detected on pinned MCP servers")
        .tag("server", event.serverKey())
        .register(registry)
        .increment(event.findings().size());
  }
}
