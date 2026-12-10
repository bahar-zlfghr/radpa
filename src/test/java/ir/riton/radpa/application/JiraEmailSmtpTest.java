package ir.riton.radpa.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.JiraEmailNotifications.Filters;
import ir.riton.radpa.application.JiraEmailNotifications.Preferences;
import ir.riton.radpa.integration.jira.JiraIntakeReader.IntakeIssue;
import ir.riton.radpa.integration.jira.JiraReader.Summary;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

class JiraEmailSmtpTest {
  @Test
  void sendsToTheAnalystThroughSmtpAndDoesNotReconnectAfterAnotherIntake(@TempDir Path temp) throws Exception {
    try (var listener = new ServerSocket(0, 10, InetAddress.getLoopbackAddress());
        var executor = Executors.newSingleThreadExecutor()) {
      listener.setSoTimeout(5000);
      var received = executor.submit(() -> {
        try (var socket = listener.accept()) {
          return receive(socket);
        }
      });

      var sender = new JavaMailSenderImpl();
      sender.setHost(listener.getInetAddress().getHostAddress());
      sender.setPort(listener.getLocalPort());
      sender.setDefaultEncoding("UTF-8");
      sender.getJavaMailProperties().setProperty("mail.smtp.connectiontimeout", "2000");
      sender.getJavaMailProperties().setProperty("mail.smtp.timeout", "2000");
      var beans = new StaticListableBeanFactory();
      beans.addBean("smtp", sender);
      var source = new DriverManagerDataSource("jdbc:sqlite:" + temp.resolve("smtp.sqlite"));
      Flyway.configure().dataSource(source).locations("classpath:db/sqlite").load().migrate();
      var db = new JdbcTemplate(source);
      var rbac = mock(RbacService.class);
      when(rbac.snapshot("analyst")).thenReturn(new RbacService.Snapshot(
          List.of("OPERATOR"), List.of("JIRA_READ", "TICKETS_READ"), "Analyst"));

      var notifications = new JiraEmailNotifications(db, new ObjectMapper(), rbac,
          beans.getBeanProvider(JavaMailSender.class), "radpa@example.test", sender.getHost());
      notifications.save("analyst", new Preferences(true, "analyst@example.test",
          "تیکت آزمایشی {key}", "{url}", new Filters("", "", "", "", "")));
      var url = URI.create("https://jira.example.test/browse/TEST-101");
      var issue = new IntakeIssue("101", new Summary("TEST-101", "Synthetic", "Open"), "",
          "1", false, List.of(), url, "software", Instant.now().plusSeconds(1));
      notifications.enqueue(issue, notifications.subscriptions());
      notifications.deliver();

      var receipt = await(received);
      assertThat(receipt.recipients()).containsExactly("analyst@example.test");
      assertThat(receipt.message().getSubject()).isEqualTo("تیکت آزمایشی TEST-101");
      assertThat(receipt.message().getContent().toString().strip()).isEqualTo(url.toString());

      var reopened = new JiraEmailNotifications(db, new ObjectMapper(), rbac,
          beans.getBeanProvider(JavaMailSender.class), "radpa@example.test", sender.getHost());
      var secondConnection = executor.submit(() -> {
        listener.setSoTimeout(500);
        try (var socket = listener.accept()) {
          receive(socket);
          return true;
        } catch (java.net.SocketTimeoutException none) {
          return false;
        }
      });
      reopened.enqueue(issue, reopened.subscriptions());
      reopened.deliver();
      assertThat(await(secondConnection)).isFalse();
      assertThat(db.queryForList("SELECT delivery_status FROM jira_email_outbox", String.class))
          .containsExactly("SENT");
    }
  }

  private static Receipt receive(Socket socket) throws Exception {
    socket.setSoTimeout(2000);
    var in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.US_ASCII));
    var out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.US_ASCII));
    var recipients = new ArrayList<String>();
    var data = new StringBuilder();
    reply(out, "220 test.example SMTP ready");
    String line;
    while ((line = in.readLine()) != null) {
      if (line.startsWith("RCPT TO:<")) {
        recipients.add(line.substring("RCPT TO:<".length(), line.indexOf('>')));
      } else if (line.equals("DATA")) {
        reply(out, "354 Send message");
        while ((line = in.readLine()) != null && !line.equals(".")) data.append(line).append("\r\n");
      } else if (line.equals("QUIT")) {
        reply(out, "221 Bye");
        break;
      }
      reply(out, "250 OK");
    }
    return new Receipt(recipients, new MimeMessage(Session.getInstance(new Properties()),
        new ByteArrayInputStream(data.toString().getBytes(StandardCharsets.US_ASCII))));
  }

  private static void reply(BufferedWriter writer, String line) throws java.io.IOException {
    writer.write(line + "\r\n");
    writer.flush();
  }

  private static <T> T await(java.util.concurrent.Future<T> future) throws Exception {
    try {
      return future.get(8, TimeUnit.SECONDS);
    } catch (ExecutionException failure) {
      throw new AssertionError("SMTP test server failed", failure.getCause());
    }
  }

  private record Receipt(List<String> recipients, MimeMessage message) {}
}
