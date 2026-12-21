package io.agentguard.app.adapter.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.agentguard.core.port.ChatTurn;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RateLimitedLlmPortTest {

  /** Fake time: sleeping advances the clock. */
  static final class FakeClock implements RateLimitedLlmPort.Clock {
    long now;
    final List<Duration> sleeps = new ArrayList<>();

    public long nanos() {
      return now;
    }

    public void sleep(Duration d) {
      sleeps.add(d);
      now += d.toNanos();
    }
  }

  private static RuntimeException wrapped(String msg) {
    return new IllegalStateException("call failed", new RuntimeException(msg));
  }

  @Test
  void spacesCallsEvenly_atTheConfiguredRate() {
    FakeClock clock = new FakeClock();
    FakeLlmPort fake = new FakeLlmPort();
    for (int i = 0; i < 3; i++) {
      fake.answer(new ChatTurn("ok", List.of()));
    }
    var port =
        new RateLimitedLlmPort(fake, 10, 3, Duration.ofSeconds(1), Duration.ofSeconds(8), clock);
    for (int i = 0; i < 3; i++) {
      port.chatWithTools(List.of(), List.of());
    }
    // 10 rpm = one call every 6 s: the 2nd and 3rd calls each wait 6 s.
    assertThat(clock.sleeps).containsExactly(Duration.ofSeconds(6), Duration.ofSeconds(6));
    assertThatThrownBy(
            () -> new RateLimitedLlmPort(fake, 0, 1, Duration.ZERO, Duration.ZERO, clock))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void retriesRateLimitsWithCappedExponentialBackoff() {
    FakeClock clock = new FakeClock();
    int[] calls = {0};
    var flaky =
        new FakeLlmPort() {
          @Override
          public ChatTurn chatWithTools(
              List<io.agentguard.core.port.ChatMessage> h,
              List<io.agentguard.core.port.ToolSpec> t) {
            if (++calls[0] <= 4) {
              throw wrapped(
                  calls[0] % 2 == 0 ? "503 UNAVAILABLE: high demand" : "429 RESOURCE_EXHAUSTED");
            }
            return new ChatTurn("done", List.of());
          }
        };
    var port =
        new RateLimitedLlmPort(
            flaky, 60_000, 5, Duration.ofSeconds(1), Duration.ofSeconds(5), clock);
    assertThat(port.chatWithTools(List.of(), List.of()).text()).isEqualTo("done");
    assertThat(clock.sleeps.stream().filter(d -> d.toMillis() >= 1000).toList())
        .containsExactly(
            Duration.ofSeconds(1),
            Duration.ofSeconds(2),
            Duration.ofSeconds(4),
            Duration.ofSeconds(5));
  }

  @Test
  void dailyQuotaAndOtherErrors_areNotRetried_andRetriesAreBounded() {
    FakeClock clock = new FakeClock();
    int[] calls = {0};
    String[] msg = {""};
    var failing =
        new FakeLlmPort() {
          @Override
          public <T> T structured(String s, String u, Class<T> type) {
            calls[0]++;
            throw wrapped(msg[0]);
          }
        };
    var port =
        new RateLimitedLlmPort(
            failing, 60_000, 2, Duration.ofMillis(10), Duration.ofSeconds(1), clock);
    msg[0] = "429 quota GenerateRequestsPerDayPerProjectPerModel exceeded";
    assertThatThrownBy(() -> port.structured("s", "u", String.class)).hasMessage("call failed");
    assertThat(calls[0]).isEqualTo(1);
    msg[0] = "400 bad request";
    assertThatThrownBy(() -> port.structured("s", "u", String.class))
        .isInstanceOf(IllegalStateException.class);
    assertThat(calls[0]).isEqualTo(2);
    msg[0] = "429 RESOURCE_EXHAUSTED";
    assertThatThrownBy(() -> port.structured("s", "u", String.class))
        .isInstanceOf(IllegalStateException.class);
    assertThat(calls[0]).isEqualTo(5); // 1 try + 2 retries
    assertThat(RateLimitedLlmPort.kind(new RuntimeException((String) null)))
        .isEqualTo(RateLimitedLlmPort.Kind.OTHER);
  }
}
