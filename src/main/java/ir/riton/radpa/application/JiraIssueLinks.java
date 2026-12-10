package ir.riton.radpa.application;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientResponseException;

/** Claims before POST. An ambiguous creation is reconciled by reading the actual link, never reposted. */
@Service
public final class JiraIssueLinks {
  private final JdbcTemplate db;
  public JiraIssueLinks(JdbcTemplate db) { this.db=db; }
  public boolean ensure(AtlassianJiraReader jira,String source,String sourceId,String target,String actor) {
    if (jira.hasRelatesTo(source,target)) {
      db.update("UPDATE jira_link_delivery SET state='COMPLETE',updated_at=? WHERE source_id=? AND target_key=?",
          System.currentTimeMillis(),sourceId,target);
      return true;
    }
    int claimed=db.update("""
        INSERT INTO jira_link_delivery(source_id,target_key,state,requested_by,updated_at)
        VALUES (?,?,'POSTING',?,?) ON CONFLICT(source_id,target_key) DO UPDATE
        SET state='POSTING',requested_by=excluded.requested_by,updated_at=excluded.updated_at
        WHERE jira_link_delivery.state='REJECTED'
        """,sourceId,target,actor,System.currentTimeMillis());
    if (claimed==0) return false;
    try {
      jira.createRelatesTo(source,sourceId,target);
      db.update("UPDATE jira_link_delivery SET state='COMPLETE' WHERE source_id=? AND target_key=?",sourceId,target);
      return true;
    } catch (org.springframework.web.server.ResponseStatusException notPosted) {
      db.update("UPDATE jira_link_delivery SET state='REJECTED' WHERE source_id=? AND target_key=?",sourceId,target);
      return false;
    } catch (RestClientResponseException failure) {
      if (failure.getStatusCode().is4xxClientError() && failure.getStatusCode().value()!=408)
        db.update("UPDATE jira_link_delivery SET state='REJECTED' WHERE source_id=? AND target_key=?",sourceId,target);
      return false;
    } catch (RuntimeException failure) { return false; }
  }
}
