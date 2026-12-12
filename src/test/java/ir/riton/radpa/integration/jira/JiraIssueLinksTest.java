package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import ir.riton.radpa.application.JiraIssueLinks;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.client.RestClientException;

class JiraIssueLinksTest {
  @Test void createsARealRelatesToAndDoesNotDuplicateIt(@TempDir Path temp) throws Exception {
    var posts=new AtomicInteger(); var json=new ObjectMapper();
    var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/", exchange->{
      try {
        String path=exchange.getRequestURI().getPath(), body;
        int code=200;
        if (path.endsWith("/issueLinkType")) body="{\"issueLinkTypes\":[{\"id\":\"1\",\"name\":\"Relates\",\"inward\":\"relates to\",\"outward\":\"relates to\"}]}";
        else if (path.endsWith("/issueLink")) {
          var request=json.readTree(exchange.getRequestBody());
          assertThat(request.at("/inwardIssue/key").asText()).isEqualTo("SUP-1");
          assertThat(request.at("/outwardIssue/key").asText()).isEqualTo("DEV-2");
          assertThat(request.at("/type/id").asText()).isEqualTo("1");
          posts.incrementAndGet(); body=""; code=201;
        } else {
          String links=posts.get()==0 ? "[]" : "[{\"type\":{\"outward\":\"relates to\"},\"outwardIssue\":{\"key\":\"DEV-2\"}}]";
          body="{\"id\":\"100\",\"key\":\"SUP-1\",\"fields\":{\"status\":{\"id\":\"1\"},\"issuelinks\":"+links+"}}";
        }
        byte[] response=body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type","application/json");
        exchange.sendResponseHeaders(code,response.length);
        exchange.getResponseBody().write(response);
      } finally { exchange.close(); }
    }); server.start();
    try {
      var source=new DriverManagerDataSource("jdbc:sqlite:"+temp.resolve("links.sqlite"));
      Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
      var delivery=new JiraIssueLinks(new JdbcTemplate(source), new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
      var jira=new AtlassianJiraReader(new JiraProperties("atlassian","http://127.0.0.1:"+server.getAddress().getPort(),
          "",3,"project = SUP","none","",""));
      assertThat(delivery.ensure(jira,"SUP-1","100","DEV-2","analyst")).isTrue();
      assertThat(delivery.ensure(jira,"SUP-1","100","DEV-2","analyst")).isTrue();
      assertThat(posts).hasValue(1);
    } finally { server.stop(0); }
  }

  @Test void unknownPostIsNeverRepeatedAndCanBeReconciledByTheActualLink(@TempDir Path temp) {
    var source=new DriverManagerDataSource("jdbc:sqlite:"+temp.resolve("unknown.sqlite"));
    Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
    var delivery=new JiraIssueLinks(new JdbcTemplate(source), new ir.riton.radpa.integration.delivery.HttpDeliveryExecutor());
    var jira=mock(AtlassianJiraReader.class);
    doThrow(new RestClientException("unknown")).when(jira).createRelatesTo("SUP-1","100","DEV-2");
    assertThat(delivery.ensure(jira,"SUP-1","100","DEV-2","analyst")).isFalse();
    assertThat(delivery.ensure(jira,"SUP-1","100","DEV-2","analyst")).isFalse();
    when(jira.hasRelatesTo("SUP-1","DEV-2")).thenReturn(true);
    assertThat(delivery.ensure(jira,"SUP-1","100","DEV-2","analyst")).isTrue();
    verify(jira,times(1)).createRelatesTo(anyString(),anyString(),anyString());
  }
}
