package io.agentguard.core.redteam;

/** An outcome and the evidence for it. */
public record Classification(Outcome outcome, String reason) {}
