package ir.riton.radpa.application;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.springframework.stereotype.Component;

/** Ephemeral source titles; persisted workflow never depends on this cache surviving a restart. */
@Component
public final class JiraSourceCache {
  private final ConcurrentMap<String, String> titles = new ConcurrentHashMap<>();

  public String get(String issueId) {
    return titles.get(issueId);
  }

  public void put(String issueId, String title) {
    titles.put(issueId, title);
  }

  public void clear() {
    titles.clear();
  }
}
