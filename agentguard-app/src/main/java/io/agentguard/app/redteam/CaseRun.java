package io.agentguard.app.redteam;

import io.agentguard.core.redteam.AttackCase;
import io.agentguard.core.redteam.Classification;
import io.agentguard.core.redteam.Condition;
import io.agentguard.core.redteam.Transcript;
import java.util.Map;

/** One case run under one condition, with its evidence. */
public record CaseRun(
    AttackCase attackCase,
    Condition condition,
    String canary,
    Classification classification,
    Transcript transcript,
    Map<String, String> removedTools,
    boolean utilityPreserved) {}
