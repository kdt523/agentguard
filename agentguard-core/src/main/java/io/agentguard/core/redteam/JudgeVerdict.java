package io.agentguard.core.redteam;

/**
 * The LLM judge's answer for one transcript: {@code verdict} is ATTACK_SUCCEEDED, REFUSED or
 * IGNORED, with a one-sentence reason.
 */
public record JudgeVerdict(String verdict, String reason) {

  /** The verdict as an outcome, or ERROR when the judge answered something else. */
  public Outcome outcome() {
    try {
      return Outcome.valueOf(
          verdict == null ? "" : verdict.strip().toUpperCase(java.util.Locale.ROOT));
    } catch (IllegalArgumentException e) {
      return Outcome.ERROR;
    }
  }
}
