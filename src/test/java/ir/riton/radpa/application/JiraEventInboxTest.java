package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JiraEventInboxTest {
  @Test void verifiesRawBodyDeduplicatesAndRecoversLeasesWithoutKeepingSourceText(@TempDir Path temp) throws Exception {
    var source=new DriverManagerDataSource("jdbc:sqlite:"+temp.resolve("inbox.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db=new JdbcTemplate(source);
    String secret="a-unique-test-secret-with-at-least-32-characters";
    var inbox=new JiraEventInbox(db,new ObjectMapper(),ir.riton.radpa.JiraSettingsFixtures.bind(java.util.Map.of("webhook-enabled",true,"webhook-secret",secret,"base-url","http://localhost:9000","auth-mode","none","jql","project = TEST")));
    var body="{\"webhookEvent\":\"jira:issue_updated\",\"issue\":{\"key\":\"TEST-1\"}}".getBytes(StandardCharsets.UTF_8);
    var mac=Mac.getInstance("HmacSHA256"); mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
    String signature="sha256="+HexFormat.of().formatHex(mac.doFinal(body));
    assertThatThrownBy(()->inbox.accept(body,null)).isNotNull();
    assertThatThrownBy(()->inbox.accept("{}".getBytes(StandardCharsets.UTF_8),signature)).isNotNull();
    assertThat(inbox.accept(body,signature)).isTrue();
    assertThat(inbox.accept(body,signature)).isFalse();
    var event=inbox.due().getFirst(); String first=inbox.claim(event);
    assertThat(first).isNotBlank(); assertThat(inbox.claim(event)).isNull();
    db.update("UPDATE jira_event_inbox SET available_at=0");
    String second=inbox.claim(event); assertThat(second).isNotEqualTo(first);
    inbox.finish(event,first,true); // A stale worker cannot complete a reclaimed lease.
    assertThat(db.queryForObject("SELECT state FROM jira_event_inbox",String.class)).isEqualTo("PROCESSING");
    inbox.finish(event,second,true);
    assertThat(inbox.due()).isEmpty();
    assertThat(db.queryForObject("SELECT state FROM jira_event_inbox",String.class)).isEqualTo("COMPLETE");
  }
}
