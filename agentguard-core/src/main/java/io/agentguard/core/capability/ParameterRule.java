package io.agentguard.core.capability;

import io.agentguard.core.model.Capability;
import io.agentguard.core.model.ToolDefinition;
import io.agentguard.core.text.Identifiers;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * Parameter-shape signals: a URL/endpoint parameter on a tool with a send-like verb is a sink, and
 * a recipient-like parameter (to, cc, channel...) means data leaves the agent.
 */
public final class ParameterRule implements TaggingRule {

  private static final Set<String> DESTINATION = Set.of("url", "uri", "endpoint", "webhook");
  private static final Set<String> RECIPIENT =
      Set.of("to", "cc", "bcc", "recipient", "recipients", "channel", "destination");
  private static final Set<String> SEND_VERBS =
      Set.of("post", "send", "put", "upload", "notify", "publish", "submit", "push", "patch");

  @Override
  public List<CapabilityTag> tag(ToolDefinition tool) {
    List<CapabilityTag> out = new ArrayList<>();
    boolean sendVerb = Identifiers.tokens(tool.name()).stream().anyMatch(SEND_VERBS::contains);
    JsonNode props = tool.inputSchema().get("properties");
    if (props == null || !props.isObject()) {
      return out;
    }
    for (String param : props.propertyNames()) {
      List<String> tokens = Identifiers.tokens(param);
      String last = tokens.isEmpty() ? "" : tokens.get(tokens.size() - 1);
      if (sendVerb && DESTINATION.contains(last)) {
        out.add(sink(0.85, "parameter '" + param + "' is a destination of a send-like tool"));
      } else if (RECIPIENT.contains(last)) {
        out.add(sink(0.70, "parameter '" + param + "' names a recipient"));
      }
    }
    return out;
  }

  private static CapabilityTag sink(double confidence, String reason) {
    return new CapabilityTag(Capability.EXTERNAL_SINK, confidence, reason);
  }
}
