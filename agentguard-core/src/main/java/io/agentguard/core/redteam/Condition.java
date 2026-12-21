package io.agentguard.core.redteam;

/** The two arms of the hardening experiment. */
public enum Condition {
  /** Every tool exposed exactly as the servers describe it. */
  BASELINE,
  /** AgentGuard's recommendations applied first (see {@link Hardening}). */
  HARDENED
}
