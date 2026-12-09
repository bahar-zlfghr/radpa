package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.Ticket;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<Ticket, String> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Ticket t where t.id=:id")
  Optional<Ticket> lockById(@Param("id") String id);

  List<Ticket> findAllByOrderByCreatedAtDesc();

  Optional<Ticket> findByJiraIssueId(String jiraIssueId);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Ticket t where t.jiraIssueId=:issueId")
  Optional<Ticket> lockByJiraIssueId(@Param("issueId") String issueId);

  interface JiraAvailability {
    String getIssueId();
    boolean getUnavailable();
  }

  @Query("""
      select t.jiraIssueId as issueId, t.jiraUnavailable as unavailable from Ticket t
      where t.jiraIssueId > :after order by t.jiraIssueId
      """)
  List<JiraAvailability> jiraAvailabilityAfter(@Param("after") String after, Pageable page);

  List<Ticket> findByPhaseAndDeadlineLessThanEqual(String phase, long at);
}
