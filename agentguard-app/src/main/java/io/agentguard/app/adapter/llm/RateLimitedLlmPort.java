package io.agentguard.app.adapter.llm;

import io.agentguard.core.port.ChatMessage;
import io.agentguard.core.port.ChatTurn;
import io.agentguard.core.port.LlmPort;
import io.agentguard.core.port.ToolSpec;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Decorator for free-tier limits: a token bucket allows at most {@code rpm} calls per minute (burst
 * 1, so calls are spaced evenly), and rate-limit or overload errors (HTTP 429/503) are retried with
 * exponential backoff (base x 2^attempt, capped). A spent daily quota is not retried: waiting
 * minutes would not help, so the error surfaces at once.
 */
public final class RateLimitedLlmPort implements LlmPort {

  private static final Logger log = LoggerFactory.getLogger(RateLimitedLlmPort.class);

  /** Sleeping and time, replaceable in tests. */
  public interface Clock {
    long nanos();

    void sleep(Duration d) throws InterruptedException;

    Clock SYSTEM =
        new Clock() {
          public long nanos() {
            return System.nanoTime();
          }

          public void sleep(Duration d) throws InterruptedException {
            Thread.sleep(d);
          }
        };
  }

  private final LlmPort delegate;
  private final long intervalNanos;
  private final int maxRetries;
  private final Duration baseBackoff;
  private final Duration maxBackoff;
  private final Clock clock;
  private long nextFree = Long.MIN_VALUE;

  public RateLimitedLlmPort(
      LlmPort delegate,
      int rpm,
      int maxRetries,
      Duration baseBackoff,
      Duration maxBackoff,
      Clock clock) {
    if (rpm < 1) {
      throw new IllegalArgumentException("rpm must be >= 1");
    }
    this.delegate = delegate;
    this.intervalNanos = Duration.ofMinutes(1).toNanos() / rpm;
    this.maxRetries = maxRetries;
    this.baseBackoff = baseBackoff;
    this.maxBackoff = maxBackoff;
    this.clock = clock;
  }

  @Override
  public <T> T structured(String system, String user, Class<T> type) {
    return withLimits(() -> delegate.structured(system, user, type));
  }

  @Override
  public ChatTurn chatWithTools(List<ChatMessage> history, List<ToolSpec> tools) {
    return withLimits(() -> delegate.chatWithTools(history, tools));
  }

  private <T> T withLimits(Supplier<T> call) {
    for (int attempt = 0; ; attempt++) {
      acquire();
      try {
        return call.get();
      } catch (RuntimeException e) {
        Kind kind = kind(e);
        if (kind != Kind.RETRYABLE || attempt >= maxRetries) {
          throw e;
        }
        long ms = Math.min(maxBackoff.toMillis(), baseBackoff.toMillis() << Math.min(attempt, 20));
        log.warn("LLM call throttled ({}); retry {} in {} ms", summary(e), attempt + 1, ms);
        sleep(Duration.ofMillis(ms));
      }
    }
  }

  /** Waits for the next slot of the bucket. */
  private synchronized void acquire() {
    long now = clock.nanos();
    if (nextFree != Long.MIN_VALUE && now < nextFree) {
      sleep(Duration.ofNanos(nextFree - now));
      now = nextFree;
    }
    nextFree = now + intervalNanos;
  }

  private void sleep(Duration d) {
    try {
      clock.sleep(d);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("interrupted while rate limiting", e);
    }
  }

  enum Kind {
    RETRYABLE,
    DAILY_QUOTA,
    OTHER
  }

  /** Classifies by the messages of the exception chain (providers wrap their HTTP errors). */
  static Kind kind(Throwable e) {
    String all = chain(e).toLowerCase(Locale.ROOT);
    if (all.contains("perday") || all.contains("per day") || all.contains("requests_per_day")) {
      return Kind.DAILY_QUOTA;
    }
    if (all.contains("429")
        || all.contains("resource_exhausted")
        || all.contains("rate limit")
        || all.contains("503")
        || all.contains("unavailable")
        || all.contains("overloaded")
        || all.contains("high demand")) {
      return Kind.RETRYABLE;
    }
    return Kind.OTHER;
  }

  private static String chain(Throwable e) {
    StringBuilder sb = new StringBuilder();
    for (Throwable t = e; t != null && sb.length() < 10_000; t = t.getCause()) {
      sb.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append('\n');
      if (t.getCause() == t) {
        break;
      }
    }
    return sb.toString();
  }

  private static String summary(Throwable e) {
    String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    return m.length() > 160 ? m.substring(0, 160) + "…" : m;
  }
}
