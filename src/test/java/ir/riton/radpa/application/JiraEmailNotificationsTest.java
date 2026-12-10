package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.JiraEmailNotifications.Filters;
import ir.riton.radpa.application.JiraEmailNotifications.Preferences;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import java.net.URI;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

class JiraEmailNotificationsTest {
  @Test
  void matchesAllFiltersAndSendsOnlyOneEmailForEachNewTicketAndAnalyst(@TempDir Path temp) {
    var dataSource = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("notifications.sqlite"));
    Flyway.configure().dataSource(dataSource).locations("classpath:db/sqlite").load().migrate();
    var db = new JdbcTemplate(dataSource);
    var rbac = mock(RbacService.class);
    var analyst = new RbacService.Snapshot(List.of("OPERATOR"), List.of("JIRA_READ", "TICKETS_READ"), "Analyst");
    when(rbac.snapshot("analyst-a")).thenReturn(analyst);
    when(rbac.snapshot("analyst-b")).thenReturn(analyst);
    var smtp = mock(JavaMailSender.class);
    var beans = new StaticListableBeanFactory();
    beans.addBean("smtp", smtp);
    var service = new JiraEmailNotifications(db, new ObjectMapper(), rbac,
        beans.getBeanProvider(JavaMailSender.class), "radpa@example.test", "smtp.example.test");
    assertThat(service.preferences("analyst-a").enabled()).isFalse();
    var filters = new Filters("High", "Support", "CINS", "Customer service", "Baran");
    var preferences = new Preferences(true, "analyst@example.test", "تیکت {key}", "{product}\n{url}", filters);
    service.save("analyst-a", preferences);
    service.save("analyst-b", new Preferences(true, "other@example.test", "تیکت {key}", "{url}",
        new Filters("Low", "Support", "CINS", "Customer service", "Baran")));
    var active = service.subscriptions();
    var fresh = Instant.ofEpochMilli(System.currentTimeMillis() + 100);
    service.enqueue(ticket("10000", "High", Instant.EPOCH, false), active);
    service.enqueue(ticket("10001", "Low", fresh, true), active);
    service.enqueue(ticket("10002", "Medium", fresh, false), active);
    service.enqueue(ticket("10003", "High", fresh, false), active);
    service.enqueue(ticket("10003", "High", fresh, false), active);
    service.deliver();
    service.enqueue(ticket("10003", "High", fresh, false), active);
    service.deliver();

    var sent = ArgumentCaptor.forClass(SimpleMailMessage.class);
    verify(smtp).send(sent.capture());
    assertThat(sent.getValue().getTo()).containsExactly("analyst@example.test");
    assertThat(sent.getValue().getSubject()).isEqualTo("تیکت TEST-10003");
    assertThat(sent.getValue().getText()).isEqualTo("CINS\nhttps://jira.example.test/browse/TEST-10003");

    service.enqueue(ticket("10004", "High", fresh, false), active);
    when(rbac.snapshot("analyst-a")).thenReturn(null);
    service.deliver();
    verifyNoMoreInteractions(smtp);
  }

  private static IntakeIssue ticket(String id, String priority, Instant created, boolean closed) {
    var key = "TEST-" + id;
    var url = URI.create("https://jira.example.test/browse/" + key);
    var summary = new Summary(key, "Synthetic Jira ticket", "Open", "CINS", priority,
        "Support", "Customer service", "Other، Baran", List.of(), url, closed);
    return new IntakeIssue(id, summary, "", "1", closed, List.of(), url, "service_desk", created);
  }
}
