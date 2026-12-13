package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.port.JiraImprovementGateway.RecurringSource;
import ir.riton.radpa.domain.RecurringProposalState;
import ir.riton.radpa.integration.jira.*;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClientException;

class JiraRecurringProposalsTest {
  static List<RecurringSource> sources() {
    return List.of(
        new RecurringSource("1", "SUP-1", "ذخیره پرونده خسارت تایید شکست", "A", "Customer", "SUP"),
        new RecurringSource("2", "SUP-2", "ذخیره پرونده خسارت تایید شکست", "A", "Customer", "SUP"),
        new RecurringSource("3", "SUP-3", "ذخیره پرونده خسارت تایید شکست", "A", "Customer", "SUP"),
        new RecurringSource("4", "SUP-4", "ذخیره پرونده خسارت تایید شکست", "B", "Customer", "SUP"),
        new RecurringSource("5", "SUP-5", "ذخیره پرونده خسارت تایید شکست", "A", "Other", "SUP"));
  }

  @Test
  void groupsByProductCustomerAndProjectAndRequiresApproval(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("recurring.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db = new JdbcTemplate(source);
    var policies = new JiraAssistancePolicies(db, new ObjectMapper());
    var old = policies.get("a");
    var policy =
        new JiraAssistancePolicies.Policy(
            old.improvementMode(),
            old.trainingMode(),
            "DEV",
            "Improvement",
            3,
            90,
            .65,
            old.trainingTemplate(),
            false);
    policies.save("a", policy);
    policies.save("b", policy);
    var links = mock(JiraIssueLinks.class);
    when(links.ensure(any(), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
    var service =
        new JiraRecurringProposals(
            new ir.riton.radpa.persistence.RecurringProposalRepository(db, new ObjectMapper()),
            policies,
            links,
            new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
    var jira = mock(AtlassianJiraReader.class);
    when(jira.recurringSources(90)).thenReturn(sources());
    var a = service.scan(jira, "a");
    assertThat(a).hasSize(1);
    assertThat(a.getFirst().sources()).hasSize(3);
    var explanation = service.explain(jira, "a", a.getFirst().id());
    assertThat(explanation.sources()).hasSize(3);
    assertThat(explanation.minimumSimilarity()).isEqualTo(1);
    assertThat(explanation.commonWords()).contains("پرونده");
    assertThat(explanation.eligible()).isTrue();
    assertThatThrownBy(() -> service.explain(jira, "unrelated", a.getFirst().id()))
        .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    when(jira.recurringSources(90)).thenReturn(sources().subList(0, 2));
    var stale = service.explain(jira, "a", a.getFirst().id());
    assertThat(stale.sources()).hasSize(2);
    assertThat(stale.unavailableSources()).isEqualTo(1);
    assertThat(stale.eligible()).isFalse();
    when(jira.recurringSources(90)).thenReturn(sources());

    verify(jira, never())
        .createImprovement(anyString(), anyString(), anyString(), anyList(), anyString());
    when(jira.createImprovement(anyString(), anyString(), anyString(), anyList(), anyString()))
        .thenReturn("DEV-10");
    var summary = new Summary("DEV-10", "Improvement", "Open");
    when(jira.readForIntake("DEV-10"))
        .thenReturn(
            new IntakeIssue(
                "10",
                summary,
                "",
                "1",
                false,
                List.of(),
                URI.create("https://jira.example.test/browse/DEV-10"),
                "software"));
    assertThat(service.approve(jira, "a", a.getFirst().id()).jiraKey()).isEqualTo("DEV-10");
    // The old anchor leaves the window before another analyst scans; overlap must retain the shared
    // identity.
    when(jira.recurringSources(90))
        .thenReturn(
            List.of(
                sources().get(1),
                sources().get(2),
                new RecurringSource(
                    "6", "SUP-6", "ذخیره پرونده خسارت تایید شکست", "A", "Customer", "SUP")));
    var b = service.scan(jira, "b");
    assertThat(b.getFirst().id()).isEqualTo(a.getFirst().id());
    assertThat(b.getFirst().sources()).noneMatch(ref -> ref.key().equals("SUP-1"));
    service.approve(jira, "b", b.getFirst().id());
    verify(jira, times(1))
        .createImprovement(anyString(), anyString(), anyString(), anyList(), anyString());
    assertThat(service.list("a").getFirst().linksRecorded()).isTrue();
    assertThat(JiraRecurringProposals.groups(sources(), .65)).hasSize(3);
  }

  @Test
  void unknownCreationDoesNotRetryAndAutomaticModeIsExplicit(@TempDir Path temp) {
    var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("auto.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var db = new JdbcTemplate(source);
    var policies = new JiraAssistancePolicies(db, new ObjectMapper());
    var p = policies.get("a");
    policies.save(
        "a",
        new JiraAssistancePolicies.Policy(
            JiraAssistancePolicies.Mode.AUTOMATIC,
            p.trainingMode(),
            "DEV",
            "Improvement",
            3,
            90,
            .65,
            p.trainingTemplate(),
            false));
    var jira = mock(AtlassianJiraReader.class);
    when(jira.recurringSources(90)).thenReturn(sources());
    when(jira.createImprovement(anyString(), anyString(), anyString(), anyList(), anyString()))
        .thenThrow(new RestClientException("unknown"));
    var service =
        new JiraRecurringProposals(
            new ir.riton.radpa.persistence.RecurringProposalRepository(db, new ObjectMapper()),
            policies,
            mock(JiraIssueLinks.class),
            new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
    service.scan(jira, "a");
    service.scan(jira, "a");
    verify(jira, times(1))
        .createImprovement(anyString(), anyString(), anyString(), anyList(), anyString());
    assertThat(service.list("a").getFirst().state()).isEqualTo(RecurringProposalState.CREATING);
  }
}
