package io.agentguard.core.port;

import io.agentguard.core.model.ToolDefinition;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/** Stores approved tool definitions (pins) used for rug-pull detection. */
public interface PinRepositoryPort {

  /** Replaces every pin of the server with {@code tools}; tools no longer present are unpinned. */
  void replacePins(String serverKey, List<ToolDefinition> tools, String approvedBy, Instant at);

  /** Approved tools of the server (with sha256); empty when nothing is pinned. */
  List<ToolDefinition> approvedTools(String serverKey);

  /** Keys of all servers that have at least one pin. */
  Set<String> pinnedServers();
}
