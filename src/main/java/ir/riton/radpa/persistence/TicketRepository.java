package ir.riton.radpa.persistence;

import ir.riton.radpa.domain.Ticket;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TicketRepository extends JpaRepository<Ticket, String> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select t from Ticket t where t.id=:id")
  Optional<Ticket> lockById(@Param("id") String id);

  List<Ticket> findAllByOrderByCreatedAtDesc();

  Optional<Ticket> findByKey(String key);

  Optional<Ticket> findByJiraIssueId(String jiraIssueId);

  List<Ticket> findByPhaseAndDeadlineLessThanEqual(String phase, long deadline);
}
