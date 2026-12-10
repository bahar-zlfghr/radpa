package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.RadpaService;
import java.sql.DriverManager;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;

class MigrationTest {
  @Test
  void dynamicRbacMigrationPreservesExistingUserAndSeedsRoleMembership(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var url = "jdbc:sqlite:" + directory.resolve("rbac-upgrade.sqlite");
    Flyway.configure().dataSource(url, null, null).locations("classpath:db/sqlite")
        .target("5").load().migrate();
    try (var connection = DriverManager.getConnection(url);
        var statement = connection.createStatement()) {
      statement.executeUpdate("""
          insert into radpa_users(username,password_hash,role,created_by,created_at,updated_by,updated_at)
          values('existing-user','existing-hash','KNOWLEDGE_REVIEWER','system',1,'system',1)
          """);
    }

    Flyway.configure().dataSource(url, null, null).locations("classpath:db/sqlite").load().migrate();
    try (var connection = DriverManager.getConnection(url);
        var statement = connection.createStatement()) {
      try (var row = statement.executeQuery("""
          select u.password_hash, ur.role_id
          from radpa_users u join radpa_user_roles ur on ur.username = u.username
          where u.username = 'existing-user'
          """)) {
        assertThat(row.next()).isTrue();
        assertThat(row.getString(1)).isEqualTo("existing-hash");
        assertThat(row.getString(2)).isEqualTo("KNOWLEDGE_REVIEWER");
        assertThat(row.next()).isFalse();
      }
      try (var row = statement.executeQuery("""
          select count(*) from radpa_role_permissions
          where role_id = 'KNOWLEDGE_REVIEWER' and permission_key = 'KNOWLEDGE_REVIEW'
          """)) {
        assertThat(row.next()).isTrue();
        assertThat(row.getInt(1)).isEqualTo(1);
      }
      try (var row = statement.executeQuery("""
          select count(*) from radpa_role_permissions
          where role_id = 'OPERATOR' and permission_key = 'JIRA_READ'
          """)) {
        assertThat(row.next()).isTrue();
        assertThat(row.getInt(1)).isEqualTo(1);
      }
    }
  }

  @Test
  void operatorJiraReadIsAddedWithoutChangingTheDynamicRbacMigration(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var url = "jdbc:h2:mem:operator-jira-read-" + directory.getFileName() + ";DB_CLOSE_DELAY=-1";
    Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
        .target("10").load().migrate();
    Flyway.configure().dataSource(url, "sa", "").locations("classpath:db/migration")
        .load().migrate();
    try (var connection = DriverManager.getConnection(url, "sa", "");
        var statement = connection.createStatement();
        var row = statement.executeQuery("""
            select count(*) from radpa_role_permissions
            where role_id = 'OPERATOR' and permission_key = 'JIRA_READ'
            """)) {
      assertThat(row.next()).isTrue();
      assertThat(row.getInt(1)).isEqualTo(1);
    }
  }

  @Test
  void jiraStorageMigrationKeepsWorkflowAndReplyIdsWithoutSourceText(
      @org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
    var url = "jdbc:sqlite:" + directory.resolve("jira-desk.sqlite");
    Flyway.configure().dataSource(url, null, null).locations("classpath:db/sqlite").target("3").load().migrate();
    try (var connection = DriverManager.getConnection(url);
        var statement = connection.createStatement()) {
      statement.executeUpdate("""
          insert into tickets(id,version,ticket_key,title,description,module,urgent,phase,queue,
            human_started,followup_closed,created_at,jira_issue_id,comments)
          values('fixture',4,'RADPA-9','raw title','raw description','صدور',false,'waiting','awaiting',
            false,false,1,'10011','[{"id":"jira:10004","kind":"user","text":"raw reply"},
            {"id":"bot-1","kind":"bot","text":"workflow message"}]')
          """);
    }
    Flyway.configure().dataSource(url, null, null).locations("classpath:db/sqlite").load().migrate();
    try (var connection = DriverManager.getConnection(url);
        var statement = connection.createStatement();
        var row = statement.executeQuery("select title,description,phase,jira_reply_ids,comments from tickets")) {
      assertThat(row.next()).isTrue();
      assertThat(row.getString("title")).isEqualTo("RADPA-9");
      assertThat(row.getString("description")).isEmpty();
      assertThat(row.getString("phase")).isEqualTo("waiting");
      assertThat(row.getString("jira_reply_ids")).isEqualTo("[\"10004\"]");
      assertThat(row.getString("comments")).contains("workflow message").doesNotContain("raw reply");
    }
  }

  @Test
  void repairsExistingV3JsonWithoutLosingHistoryOrReviewedData() throws Exception {
    var url = "jdbc:h2:mem:upgradecheck;DB_CLOSE_DELAY=-1";
    var mapper = new ObjectMapper();
    Flyway.configure().dataSource(url, "sa", "").target("2").load().migrate();
    try (var c = DriverManager.getConnection(url, "sa", "");
        var s = c.createStatement()) {
      s.executeUpdate("insert into radpa_settings values(1,30,0)");
      for (var id : List.of("old-record", "sample-issuance", "sample-report")) {
        try (var p =
            c.prepareStatement(
                "insert into"
                    + " knowledge(id,title,problem,verified,requirements,created_at,source_key)"
                    + " values(?,?,?,false,'[]' FORMAT JSON,1,?)")) {
          p.setString(1, id);
          p.setString(2, "old title");
          p.setString(3, "old text");
          p.setString(4, id);
          p.executeUpdate();
        }
      }
    }
    Flyway.configure().dataSource(url, "sa", "").target("3").load().migrate();
    try (var c = DriverManager.getConnection(url, "sa", "");
        var s = c.createStatement()) {
      try (var rs = s.executeQuery("select field_evidence from knowledge where id='old-record'")) {
        assertThat(rs.next()).isTrue();
        // Reproduces the user's failure: V3 stored a JSON string containing {}.
        assertThat(mapper.readTree(rs.getString(1)).isTextual()).isTrue();
      }
      try (var p =
          c.prepareStatement(
              "insert into"
                  + " knowledge(id,title,verified,requirements,created_at,field_evidence,match_terms)"
                  + " values('reviewed','reviewed title',true,'[]' FORMAT JSON,2,? FORMAT JSON,?"
                  + " FORMAT JSON)")) {
        p.setString(1, mapper.writeValueAsString(java.util.Map.of("sample", "recorded quote")));
        p.setString(2, mapper.writeValueAsString(List.of("existing term")));
        p.executeUpdate();
      }
    }
    // Real application startup runs V4, then snapshot reads every row through Hibernate.
    try (var context =
        new SpringApplicationBuilder(RadpaApplication.class)
            .run(
                "--spring.main.web-application-type=none",
                "--spring.datasource.url=" + url,
                "--spring.datasource.driver-class-name=org.h2.Driver",
                "--spring.jpa.database-platform=org.hibernate.dialect.H2Dialect",
                "--spring.flyway.locations=classpath:db/migration",
                "--spring.datasource.username=sa",
                "--spring.datasource.hikari.maximum-pool-size=2",
                "--radpa.scheduler-delay-ms=3600000")) {
      var state = context.getBean(RadpaService.class).snapshot();
      assertThat(state.knowledge()).hasSize(4);
      var records =
          state.knowledge().stream().collect(java.util.stream.Collectors.toMap(k -> k.id, k -> k));
      var old = records.get("old-record");
      assertThat(old.title).isEqualTo("old title");
      assertThat(old.problem).isEqualTo("old text");
      assertThat(old.version).isZero();
      assertThat(old.synthetic).isFalse();
      assertThat(old.originId).isNull();
      assertThat(old.fieldEvidence).isEmpty();
      assertThat(old.matchTerms).isEmpty();
      assertThat(records.get("sample-issuance").matchTerms).containsExactly("پیش‌نویس");
      assertThat(records.get("sample-report").matchTerms).containsExactly("کارمزد");
      assertThat(records.get("reviewed").fieldEvidence).containsEntry("sample", "recorded quote");
      assertThat(records.get("reviewed").matchTerms).containsExactly("existing term");
    }
    assertThat(Flyway.configure().dataSource(url, "sa", "").load().migrate().migrationsExecuted)
        .isZero();
  }

  @Test
  void localStateSurvivesRestartInSqlite(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) {
    var file = directory.resolve("radpa.sqlite");
    var url = "jdbc:sqlite:" + file;
    Flyway.configure().dataSource(url, null, null)
        .locations("classpath:db/sqlite").target("1").load().migrate();
    var args = new String[] {
        "--spring.main.web-application-type=none",
        "--spring.datasource.url=" + url,
        "--radpa.scheduler-delay-ms=3600000"
    };
    String id;
    try (var app = new SpringApplicationBuilder(RadpaApplication.class).run(args)) {
      var service = app.getBean(RadpaService.class);
      service.configure(17);
      id = service.create("Local fixture", "A synthetic request", "Demo", false);
    }
    assertThat(file).isRegularFile();
    try (var app = new SpringApplicationBuilder(RadpaApplication.class).run(args)) {
      var state = app.getBean(RadpaService.class).snapshot();
      assertThat(state.settings()).containsEntry("waitMinutes", 17);
      assertThat(state.tickets()).anyMatch(ticket -> id.equals(ticket.id) && "A synthetic request".equals(ticket.description));
    }
  }
}
