package ir.riton.radpa.application;

import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Applies expiration and enqueues remote handover atomically with the local workflow. */
@Service
public class TicketDeadlines {
  private final TicketRepository tickets;
  private final SettingsRepository settings;
  private final JiraHandoverOutboxRepository handovers;
  private final Workflow workflow = new Workflow();

  public TicketDeadlines(
      TicketRepository tickets,
      SettingsRepository settings,
      JiraHandoverOutboxRepository handovers) {
    this.tickets = tickets;
    this.settings = settings;
    this.handovers = handovers;
  }

  private long now(Settings config) {
    return Math.addExact(System.currentTimeMillis(), config.timeOffset);
  }

  @Transactional
  public int expireDue() {
    var s = settings.lockSettings().orElse(null);
    if (s == null) return 0;
    return expireAt(now(s));
  }

  int expireAt(long at) {
    int count = 0;
    for (var t : tickets.findByPhaseAndDeadlineLessThanEqual("waiting", at)) {
      if (workflow.expire(t, at)) {
        count++;
        if (t.isJira()) handovers.enqueue(t.jiraIssueId, System.currentTimeMillis());
      }
    }
    return count;
  }
}
