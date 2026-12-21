package io.agentguard.app.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import io.agentguard.app.event.ToolDriftDetected;
import io.agentguard.core.model.Finding;
import io.agentguard.core.model.Severity;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class DriftMetricsListenerTest {

  @Test
  void counts_findingsPerServer() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    DriftMetricsListener l = new DriftMetricsListener(registry);
    Finding f = new Finding("AG-DR-001", "", "", Severity.HIGH, 80, "a", "t", null, "", 1);
    l.on(new ToolDriftDetected("a", List.of(f, f), Instant.EPOCH));
    l.on(new ToolDriftDetected("a", List.of(f), Instant.EPOCH));
    l.on(new ToolDriftDetected("b", List.of(f), Instant.EPOCH));
    assertThat(registry.get(DriftMetricsListener.METRIC).tag("server", "a").counter().count())
        .isEqualTo(3.0);
    assertThat(registry.get(DriftMetricsListener.METRIC).tag("server", "b").counter().count())
        .isEqualTo(1.0);
  }
}
