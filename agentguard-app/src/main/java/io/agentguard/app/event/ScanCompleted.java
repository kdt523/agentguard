package io.agentguard.app.event;

import java.util.UUID;

/** Published when an async scan finishes; {@code score} and {@code band} are null if it failed. */
public record ScanCompleted(UUID scanId, String status, Integer score, String band) {}
