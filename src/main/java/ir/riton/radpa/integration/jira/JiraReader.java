package ir.riton.radpa.integration.jira;

import java.net.URI;
import java.util.List;

/** A read-only adapter for a Jira instance. No domain entities cross this boundary. */
public interface JiraReader {
  String provider();
  boolean configured();
  Page list(String cursor);
  Issue read(String key);

  record Summary(String key, String title, String status) {}
  record Page(List<Summary> issues, String nextCursor) {}
  record Comment(String author, String created, String body) {}
  record Issue(Summary summary, String description, List<Comment> comments, int totalComments, boolean commentsAvailable, URI browseUrl) {}
}
