package ir.riton.radpa.integration.jira;

import ir.riton.radpa.persistence.TicketRepository;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** All Jira write adapters recheck live status and explicit local human ownership. */
@Component
public final class JiraWriteGuard {
  private final TicketRepository tickets;
  private final Set<String> humanStatuses;

  public JiraWriteGuard(TicketRepository tickets,
      @Value("${radpa.jira.intake-human-status-ids:}") String statuses) {
    this.tickets = tickets;
    humanStatuses = Arrays.stream(statuses.split(",")).map(String::strip)
        .filter(s -> !s.isEmpty()).collect(Collectors.toUnmodifiableSet());
  }

  public void requireWritable(String issueId, String statusId, boolean closed) {
    boolean owned = tickets != null && tickets.findByJiraIssueId(issueId)
        .map(t -> t.humanStarted || "resolved".equals(t.phase)).orElse(false);
    if (closed || owned || humanStatuses.contains(statusId))
      throw new ResponseStatusException(HttpStatus.CONFLICT,
          "رسیدگی انسانی شروع شده یا تیکت بسته است؛ پیشنهاد فقط در ردپا نمایش داده می‌شود.");
  }
}
