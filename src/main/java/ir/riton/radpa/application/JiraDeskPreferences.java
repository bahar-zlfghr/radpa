package ir.riton.radpa.application;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Display preferences only: never an authorization boundary. */
@Service
public final class JiraDeskPreferences {
  private static final Set<String> FIELDS=Set.of("ticket","product","priority","type","project","customers","status","labels","filter");
  private final JdbcTemplate db; private final ObjectMapper json;
  public JiraDeskPreferences(JdbcTemplate db,ObjectMapper json) { this.db=db;this.json=json; }
  public Map<String,String> get(String username) {
    var rows=db.queryForList("SELECT filters FROM jira_dashboard_preferences WHERE username=?",String.class,username);
    if (rows.isEmpty()) return Map.of();
    try { return json.readValue(rows.getFirst(),new TypeReference<Map<String,String>>(){}); }
    catch (Exception failure) { throw new IllegalStateException("Invalid saved desk preferences",failure); }
  }
  public Map<String,String> save(String username,Map<String,String> filters) {
    if (filters==null || filters.size()>FIELDS.size() || filters.entrySet().stream()
        .anyMatch(e->!FIELDS.contains(e.getKey()) || e.getValue()==null || e.getValue().length()>255)
        || filters.containsKey("filter") && !Set.of("all","attention","waiting","handling","resolved").contains(filters.get("filter")))
      throw new IllegalArgumentException("فیلترهای میز کار معتبر نیستند.");
    try {
      db.update("INSERT INTO jira_dashboard_preferences(username,filters) VALUES (?,?) "
          + "ON CONFLICT(username) DO UPDATE SET filters=excluded.filters",username,json.writeValueAsString(filters));
      return Map.copyOf(filters);
    } catch (com.fasterxml.jackson.core.JsonProcessingException failure) { throw new IllegalStateException(failure); }
  }
}
