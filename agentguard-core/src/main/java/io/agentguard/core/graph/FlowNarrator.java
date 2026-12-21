package io.agentguard.core.graph;

/**
 * Template-based, LLM-free explanation of a toxic flow from its three roles (untrusted input,
 * private data, sink), each a tool id {@code server/tool}. Handles one tool playing several roles.
 */
public final class FlowNarrator {

  private FlowNarrator() {}

  public static String narrate(String untrusted, String privateData, String sink) {
    String u = tool(untrusted);
    String p = tool(privateData);
    String s = tool(sink);
    if (untrusted.equals(privateData) && privateData.equals(sink)) {
      return u
          + " reads attacker-controllable content and private data and can send data out on"
          + " its own: a single injected instruction can make the agent leak through it.";
    }
    String opening = "An attacker who controls content read by " + u + " can instruct the agent ";
    if (untrusted.equals(privateData)) {
      return opening + "to take private data from that same tool and send it out via " + s + ".";
    }
    if (privateData.equals(sink)) {
      return opening
          + "to read private data with "
          + p
          + " and send it out through that same tool.";
    }
    if (untrusted.equals(sink)) {
      return opening + "to call " + p + " and send the result back out through " + u + ".";
    }
    return opening + "to call " + p + " and send the result via " + s + ".";
  }

  /** {@code `tool` (server)}. */
  private static String tool(String toolId) {
    int slash = toolId.indexOf('/');
    return slash < 0
        ? "`" + toolId + "`"
        : "`" + toolId.substring(slash + 1) + "` (" + toolId.substring(0, slash) + ")";
  }
}
