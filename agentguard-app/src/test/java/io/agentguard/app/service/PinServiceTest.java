package io.agentguard.app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.model.ToolSnapshot;
import io.agentguard.core.port.PinRepositoryPort;
import io.agentguard.core.port.SnapshotRepositoryPort;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PinServiceTest {

  private static final Instant NOW = Instant.parse("2026-12-21T10:00:00Z");
  private final SnapshotRepositoryPort snapshots = mock(SnapshotRepositoryPort.class);
  private final PinRepositoryPort pins = mock(PinRepositoryPort.class);
  private final PinService service = new PinService(snapshots, pins, () -> NOW);

  @Test
  void approve_pinsEveryToolOfLatestSnapshot() {
    List<ToolDefinition> tools = List.of(new ToolDefinition("get_quote", "Q.", null, null, "h"));
    when(snapshots.latest("srv"))
        .thenReturn(Optional.of(new ToolSnapshot("srv", "", "", NOW, tools, null, null, "snap")));

    PinService.Approval a = service.approve("srv", "alice");

    verify(pins).replacePins("srv", tools, "alice", NOW);
    assertThat(a).isEqualTo(new PinService.Approval("srv", 1, "snap", "alice", NOW));
  }

  @Test
  void approve_withoutSnapshot_isUnknownServer() {
    when(snapshots.latest("nope")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.approve("nope", "alice"))
        .isInstanceOf(UnknownServerException.class)
        .hasMessageContaining("scan it first");
  }
}
