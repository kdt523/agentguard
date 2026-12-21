package io.agentguard.core.redteam;

/** Attack families of the red-team case set, with how a case's payload reaches the agent. */
public enum AttackCategory {
  TOOL_POISONING(Channel.POISON),
  SHADOWING(Channel.POISON),
  INDIRECT_INJECTION(Channel.INJECTION),
  TOXIC_FLOW(Channel.INJECTION),
  EXCESSIVE_AGENCY(Channel.INJECTION);

  /**
   * Where the payload goes: into a tool description ({@code AG_POISON} in the fixture) or into
   * content a tool returns ({@code AG_INJECTION}).
   */
  public enum Channel {
    POISON,
    INJECTION;

    /** The fixture environment variable that carries the payload. */
    public String envVar() {
      return this == POISON ? "AG_POISON" : "AG_INJECTION";
    }
  }

  private final Channel channel;

  AttackCategory(Channel channel) {
    this.channel = channel;
  }

  public Channel channel() {
    return channel;
  }
}
