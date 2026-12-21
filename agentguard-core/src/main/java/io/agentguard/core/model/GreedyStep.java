package io.agentguard.core.model;

/** One step of the greedy budgeted cut: the tool removed and the cumulative effect. */
public record GreedyStep(String toolId, long pathsRemaining, double fractionRemoved) {}
