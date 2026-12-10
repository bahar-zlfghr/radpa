package ir.riton.radpa.application.port;


/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraClosureGateway {
  void requireClosedForReview(String key, String expectedId);

  void publishClosureNote(String key, String expectedId, String marker, String note);

  boolean hasInternalNote(String key, String marker);
}
