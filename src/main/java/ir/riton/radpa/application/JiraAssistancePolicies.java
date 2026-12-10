package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public final class JiraAssistancePolicies {
  public enum Mode { MANUAL, AUTOMATIC }
  public record Policy(Mode improvementMode,Mode trainingMode,String improvementProject,String improvementType,
      int minimumOccurrences,int windowDays,double similarity,String trainingTemplate,boolean trainingPublic) {}
  private final JdbcTemplate db; private final ObjectMapper json;
  public JiraAssistancePolicies(JdbcTemplate db,ObjectMapper json) { this.db=db;this.json=json; }
  public Policy get(String username) {
    var rows=db.queryForList("SELECT policy FROM jira_assistance_policies WHERE username=?",String.class,username);
    if (rows.isEmpty()) return new Policy(Mode.MANUAL,Mode.MANUAL,"","Improvement",3,90,.65,
        "با سلام و احترام\n{guidance}\nلطفاً برای پیگیری آموزش، تیکت IT Help ثبت کنید.\nبا سپاس",false);
    try { return json.readValue(rows.getFirst(),Policy.class); }
    catch(Exception failure) { throw new IllegalStateException("Invalid analyst assistance policy",failure); }
  }
  public Policy save(String username,Policy p) {
    if (p==null || p.improvementMode()==null || p.trainingMode()==null || p.improvementProject()==null
        || !p.improvementProject().matches("(?:[A-Z][A-Z0-9_]{0,62})?") || p.improvementType()==null
        || p.improvementType().isBlank() || p.improvementType().length()>80 || p.minimumOccurrences()<2
        || p.minimumOccurrences()>100 || p.windowDays()<1 || p.windowDays()>365
        || !Double.isFinite(p.similarity()) || p.similarity()<.5 || p.similarity()>1
        || p.trainingTemplate()==null || p.trainingTemplate().isBlank() || p.trainingTemplate().length()>3000
        || !p.trainingTemplate().contains("{guidance}")) throw new IllegalArgumentException("تنظیمات پیشنهادها معتبر نیست.");
    if (p.improvementMode()==Mode.AUTOMATIC && p.improvementProject().isBlank())
      throw new IllegalArgumentException("برای ساخت خودکار، پروژهٔ مقصد را تعیین کنید.");
    try {
      db.update("INSERT INTO jira_assistance_policies(username,policy) VALUES (?,?) "
          + "ON CONFLICT(username) DO UPDATE SET policy=excluded.policy",username,json.writeValueAsString(p));
      return p;
    } catch(com.fasterxml.jackson.core.JsonProcessingException failure) { throw new IllegalStateException(failure); }
  }
  public List<String> users() { return db.queryForList("SELECT username FROM jira_assistance_policies",String.class); }
}
