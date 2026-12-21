package io.agentguard.app.scheduler;

import io.agentguard.app.service.DriftService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Re-scans pinned servers on {@code agentguard.drift.cron} (default every 6 hours; {@code -}
 * disables it).
 */
@Component
public class DriftScheduler {

  private static final Logger log = LoggerFactory.getLogger(DriftScheduler.class);
  private final DriftService drift;

  public DriftScheduler(DriftService drift) {
    this.drift = drift;
  }

  @Scheduled(cron = "${agentguard.drift.cron:0 0 */6 * * *}")
  public void rescan() {
    try {
      int servers = drift.rescanAll().size();
      log.info("drift re-scan finished: {} server(s) checked", servers);
    } catch (RuntimeException e) {
      log.error("drift re-scan failed", e);
    }
  }
}
