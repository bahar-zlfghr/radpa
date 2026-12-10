package ir.riton.radpa.integration.jira;

import java.net.URI;
import java.util.List;

/** A read-only adapter for a Jira instance. No domain entities cross this boundary. */
public interface JiraReader {
  String provider();
  boolean configured();
  Page list(String cursor);
  default Page deskPage(String cursor) {
    return list(cursor);
  }
  DeskOptions deskOptions();
  Issue read(String key);

  record Summary(String key, String title, String status, String product, String priority,
                 String type, String project, String customers, List<String> labels, URI browseUrl, boolean closed) {
    public Summary(String key, String title, String status) {
      this(key, title, status, "", "", "", "", "", List.of(), null, false);
    }
  }
  record Page(List<Summary> issues, String nextCursor) {}
  record DeskOptions(List<String> product, List<String> customers, List<String> type,
                     List<String> project, List<String> status, List<String> priority, boolean complete) {}
  record Comment(String author, String created, String body) {}
  record Issue(Summary summary, String description, List<Comment> comments, int totalComments, boolean commentsAvailable, URI browseUrl) {}
}
