package ir.riton.radpa.application.port;


/** Jira capabilities required by this use case; implemented by the HTTP adapter. */
public interface JiraLinkGateway {
  boolean hasRelatesTo(String source, String target);

  void createRelatesTo(String source, String sourceId, String target);
}
