package ir.riton.radpa.application;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class DeadlineScheduler {
  private final RadpaService service;

  public DeadlineScheduler(RadpaService s) {
    service = s;
  }

  @Scheduled(
      fixedDelayString = "${radpa.scheduler-delay-ms:5000}",
      initialDelayString = "${radpa.scheduler-delay-ms:5000}")
  public void tick() {
    service.expireDue();
  }
}
