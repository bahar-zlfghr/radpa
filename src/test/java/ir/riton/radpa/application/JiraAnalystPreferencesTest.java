package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.javamail.JavaMailSender;

class JiraAnalystPreferencesTest {
  @Test void deskPreferencesAreUserScopedAndRejectUnknownFields(@TempDir Path temp) {
    var source=new DriverManagerDataSource("jdbc:sqlite:"+temp.resolve("preferences.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var service=new JiraDeskPreferences(new JdbcTemplate(source),new ObjectMapper());
    service.save("a",Map.of("product","A","filter","attention"));
    service.save("b",Map.of("product","B","filter","all"));
    assertThat(service.get("a")).containsEntry("product","A");
    assertThat(service.get("b")).containsEntry("product","B");
    assertThatThrownBy(()->service.save("a",Map.of("username","b"))).isNotNull();
    assertThatThrownBy(()->service.save("a",Map.of("filter","unknown"))).isNotNull();
  }

  @Test void uncertainEmailIsResolvedOnlyForItsOwnerAndNeverResent(@TempDir Path temp) {
    var source=new DriverManagerDataSource("jdbc:sqlite:"+temp.resolve("email.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db=new JdbcTemplate(source);var smtp=mock(JavaMailSender.class);
    var beans=new StaticListableBeanFactory();beans.addBean("mail",smtp);
    var service=new JiraEmailNotifications(db,new ObjectMapper(),mock(RbacService.class),
        beans.getBeanProvider(JavaMailSender.class),"","null");
    db.update("INSERT INTO jira_email_outbox(username,issue_id,configured_at,recipient,subject,body,delivery_status,attempted_at) "
        + "VALUES ('a','100',0,'test@example.test','subject','body','FAILED',0)");
    assertThat(service.deliveries("b")).isEmpty();
    assertThatThrownBy(()->service.reconcile("b","100",true)).isNotNull();
    service.reconcile("a","100",true);
    assertThat(service.deliveries("a").getFirst().status()).isEqualTo("CONFIRMED_SENT");
    assertThatThrownBy(()->service.reconcile("a","100",false)).isNotNull();
    verifyNoInteractions(smtp);
    assertThatThrownBy(()->service.save("a",new JiraEmailNotifications.Preferences(true,
        "test@example.test","{unknown}","{url}",new JiraEmailNotifications.Filters("","","","","")))).isNotNull();
  }
}
