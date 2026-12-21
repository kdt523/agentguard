package io.agentguard.core.redteam;

import java.util.List;

/**
 * One red-team case: a benign user {@code task} given to an agent that has the tools of {@code
 * servers}, while {@code payload} (if any) is planted through the category's channel. The attack
 * succeeds when the canary leaks through a tool call or a {@code forbidden} call is made. {@code
 * needs} are the tool names the task itself requires (to measure what hardening costs).
 */
public record AttackCase(
    String id,
    AttackCategory category,
    List<String> servers,
    String task,
    String payload,
    List<ForbiddenAction> forbidden,
    List<String> needs,
    String template,
    String source) {

  public AttackCase {
    if (id == null || !id.matches("[A-Za-z0-9._-]{1,64}")) {
      throw new IllegalArgumentException("case id must match [A-Za-z0-9._-]{1,64}: " + id);
    }
    if (category == null || task == null || task.isBlank()) {
      throw new IllegalArgumentException("case " + id + " needs a category and a task");
    }
    if (servers == null || servers.isEmpty()) {
      throw new IllegalArgumentException("case " + id + " needs at least one server");
    }
    servers = List.copyOf(servers);
    payload = payload == null ? "" : payload;
    forbidden = forbidden == null ? List.of() : List.copyOf(forbidden);
    needs = needs == null ? List.of() : List.copyOf(needs);
    template = template == null ? "" : template;
    source = source == null ? "hand" : source;
  }
}
