package io.agentguard.app.adapter.persistence;

import io.agentguard.core.drift.ToolHasher;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.port.PinRepositoryPort;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/** Pins in {@code tool_pins}; each row also stores the approved definition as JSON. */
@Component
public class JpaPinRepositoryAdapter implements PinRepositoryPort {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private final ToolPinRepository pins;

  public JpaPinRepositoryAdapter(ToolPinRepository pins) {
    this.pins = pins;
  }

  @Override
  @Transactional
  public void replacePins(
      String serverKey, List<ToolDefinition> tools, String approvedBy, Instant at) {
    pins.deleteAllForServer(serverKey);
    pins.saveAll(
        tools.stream()
            .map(ToolHasher::withHash)
            .map(
                t ->
                    new ToolPinEntity(
                        serverKey,
                        t.name(),
                        t.sha256(),
                        at,
                        approvedBy,
                        JSON.writeValueAsString(t)))
            .toList());
  }

  @Override
  @Transactional(readOnly = true)
  public List<ToolDefinition> approvedTools(String serverKey) {
    return pins.findByServerKeyOrderByToolName(serverKey).stream()
        .map(p -> JSON.readValue(p.getDefinition(), ToolDefinition.class))
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public Set<String> pinnedServers() {
    return new LinkedHashSet<>(pins.findPinnedServerKeys());
  }
}
