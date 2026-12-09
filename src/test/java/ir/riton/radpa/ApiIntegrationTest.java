package ir.riton.radpa;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.*;
import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import ir.riton.radpa.web.LocalApiFilter;
import ir.riton.radpa.web.SessionController;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:h2:mem:radpatest;DB_CLOSE_DELAY=-1",
      "radpa.scheduler-delay-ms=3600000",
      "radpa.auth.system-admin.password=integration-admin",
      "radpa.auth.operator.password=integration-fixture"
    })
@AutoConfigureMockMvc
class ApiIntegrationTest {
  @Autowired MockMvc guest;
  @Autowired WebApplicationContext context;
  @Autowired LocalApiFilter apiFilter;
  MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired RadpaService service;
  @Autowired TicketRepository tickets;
  @Autowired KnowledgeRepository knowledge;
  @Autowired UserAccountRepository users;
  @Autowired PasswordEncoder passwords;

  @org.springframework.test.context.bean.override.mockito.MockitoSpyBean
  ir.riton.radpa.application.JiraImporter importer;

  @BeforeEach
  void reset() throws Exception {
    service.reset();
    mvc = MockMvcBuilders.webAppContextSetup(context)
        .addFilters(apiFilter)
        .defaultRequest(get("/").session(signIn()))
        .build();
  }

  private MockHttpSession signIn() throws Exception {
    return signInAs("operator", "integration-fixture");
  }

  private MockHttpSession signInAs(String username, String password) throws Exception {
    var result = guest.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(Map.of("username", username, "password", password))))
        .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void adminCreatesUsersAndRoleChangesTakeEffectForExistingSessions() throws Exception {
    var admin = signInAs("sysadmin", "integration-admin");
    var operator = signIn();
    guest.perform(get("/api/admin/users").session(operator))
        .andExpect(status().isForbidden());

    var created = guest.perform(post("/api/admin/users").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"managed-user\",\"password\":\"long-demo-secret\",\"role\":\"OPERATOR\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("managed-user"))
        .andExpect(jsonPath("$.role").value("OPERATOR"))
        .andExpect(jsonPath("$.createdBy").value("sysadmin"))
        .andExpect(jsonPath("$.passwordHash").doesNotExist())
        .andReturn();
    assertThat(created.getResponse().getContentAsString()).doesNotContain("long-demo-secret");
    var stored = users.findById("managed-user").orElseThrow();
    assertThat(stored.passwordHash).isNotEqualTo("long-demo-secret");
    assertThat(passwords.matches("long-demo-secret", stored.passwordHash)).isTrue();

    var managedSession = signInAs("managed-user", "long-demo-secret");
    guest.perform(put("/api/admin/users/managed-user/role").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"role\":\"KNOWLEDGE_REVIEWER\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.updatedBy").value("sysadmin"));
    guest.perform(get("/api/session/status").session(managedSession))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.role").value("KNOWLEDGE_REVIEWER"));
    guest.perform(get("/api/evaluations").session(managedSession))
        .andExpect(status().isOk());

    guest.perform(put("/api/admin/users/managed-user/role").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"role\":\"OPERATOR\"}"))
        .andExpect(status().isOk());
    guest.perform(put("/api/settings").session(managedSession)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"waitMinutes\":30}"))
        .andExpect(status().isForbidden());
    guest.perform(get("/api/admin/users").session(operator))
        .andExpect(status().isForbidden());
    guest.perform(put("/api/admin/users/sysadmin/role").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"role\":\"OPERATOR\"}"))
        .andExpect(status().isConflict());
  }

  @Test
  void userAdminRejectsDuplicateNamesAndWeakPasswords() throws Exception {
    var admin = signInAs("sysadmin", "integration-admin");
    var request = "{\"username\":\"duplicate-user\",\"password\":\"long-demo-secret\",\"role\":\"OPERATOR\"}";
    guest.perform(post("/api/admin/users").session(admin).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON).content(request))
        .andExpect(status().isOk());
    guest.perform(post("/api/admin/users").session(admin).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON).content(request))
        .andExpect(status().isConflict());
    guest.perform(post("/api/admin/users").session(admin).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"weak-user\",\"password\":\"short\",\"role\":\"OPERATOR\"}"))
        .andExpect(status().isBadRequest());

    String boundaryPassword = "a".repeat(72);
    guest.perform(post("/api/admin/users").session(admin).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(Map.of("username", "boundary-user",
                "password", boundaryPassword, "role", "OPERATOR"))))
        .andExpect(status().isOk());
    signInAs("boundary-user", boundaryPassword);
    guest.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(Map.of("username", "boundary-user",
                "password", boundaryPassword + "x"))))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void requiresSessionAndInvalidatesItAtLogout() throws Exception {
    guest.perform(get("/api/session/status")).andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(true)).andExpect(jsonPath("$.signedIn").value(false));
    guest.perform(get("/api/state")).andExpect(status().isUnauthorized());
    guest.perform(post("/api/tickets").header("X-Radpa-Client", "mvp"))
        .andExpect(status().isUnauthorized());
    guest.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"operator\",\"password\":\"incorrect\"}"))
        .andExpect(status().isUnauthorized());
    var session = signIn();
    guest.perform(get("/api/session/status").session(session)).andExpect(status().isOk())
        .andExpect(jsonPath("$.signedIn").value(true));
    guest.perform(get("/api/state").session(session)).andExpect(status().isOk());
    guest.perform(put("/api/settings").session(session).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON).content("{\"waitMinutes\":30}"))
        .andExpect(status().isForbidden());
    guest.perform(get("/api/session/status").session(session))
        .andExpect(jsonPath("$.role").value("OPERATOR"));
    guest.perform(post("/api/session/logout").session(session).header("X-Radpa-Client", "mvp"))
        .andExpect(status().isOk());
    assertThat(session.isInvalid()).isTrue();
    guest.perform(get("/api/state")).andExpect(status().isUnauthorized());
  }

  @Test
  void reportsMissingPasswordBeforeLogin() throws Exception {
    var unconfigured = MockMvcBuilders.standaloneSetup(
        new SessionController(mock(UserAccountRepository.class), mock(PasswordEncoder.class), "local"))
        .addFilters(apiFilter).build();
    unconfigured.perform(get("/api/session/status")).andExpect(status().isOk())
        .andExpect(jsonPath("$.configured").value(false)).andExpect(jsonPath("$.signedIn").value(false));
    unconfigured.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"operator\",\"password\":\"integration-fixture\"}"))
        .andExpect(status().isServiceUnavailable());
  }

  Ticket sample() {
    return service.snapshot().tickets().stream()
        .filter(t -> t.module.equals("صدور") && !t.urgent)
        .findFirst()
        .orElseThrow();
  }

  JsonNode act(Ticket t, String action, Map<String, Object> extras) throws Exception {
    var data = new HashMap<String, Object>(extras);
    data.put("version", t.version);
    return mapper.readTree(
        mvc.perform(
                post("/api/tickets/" + t.id + "/" + action)
                    .header("X-Radpa-Client", "mvp")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(mapper.writeValueAsBytes(data)))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsByteArray());
  }

  @Test
  void servesBrandAndJava21Health() throws Exception {
    mvc.perform(get("/index.html"))
        .andExpect(status().isOk())
        .andExpect(
            r ->
                assertThat(
                        r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8))
                    .contains("ردپا"));
    mvc.perform(get("/api/health"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.java").value(21));
  }

  @Test
  void missingResourcesAndUnsupportedMethodsKeepCorrectStatus() throws Exception {
    mvc.perform(get("/missing-resource.svg")).andExpect(status().isNotFound());
    mvc.perform(put("/api/state").header("X-Radpa-Client", "mvp"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/knowledge/import")
                .header("X-Radpa-Client", "mvp")
                .contentType(MediaType.MULTIPART_FORM_DATA))
        .andExpect(status().isBadRequest());
  }

  @Test
  void storesWorkflowInJpaAndReadsItInNewTransaction() throws Exception {
    var t = sample();
    act(t, "analyze", Map.of());
    var persisted = tickets.findById(t.id).orElseThrow();
    assertThat(persisted.phase).isEqualTo("waiting");
    assertThat(persisted.comments).hasSize(1);
    assertThat(persisted.version).isGreaterThan(t.version);
    act(
        persisted,
        "reply",
        Map.of("fields", Map.of("username", "demo", "step", "ثبت"), "text", "پاسخ نمونه"));
    var ready = tickets.findById(t.id).orElseThrow();
    assertThat(ready.phase).isEqualTo("ready");
    assertThat(ready.queue).isEqualTo("awaiting");
    assertThat(ready.fields).containsEntry("username", "demo");
  }

  @Test
  void staleVersionReturnsConflictInsteadOfOverwriting() throws Exception {
    var t = sample();
    act(t, "start", Map.of());
    mvc.perform(
            post("/api/tickets/" + t.id + "/analyze")
                .header("X-Radpa-Client", "mvp")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":" + t.version + "}"))
        .andExpect(status().isConflict());
    assertThat(tickets.findById(t.id).orElseThrow().phase).isEqualTo("handling");
  }

  @Test
  void serverExpiryIsIndependentOfBrowserAndIdempotent() throws Exception {
    var t = sample();
    act(t, "analyze", Map.of());
    var waiting = tickets.findById(t.id).orElseThrow();
    waiting.deadline = System.currentTimeMillis() - 1000;
    tickets.saveAndFlush(waiting);
    assertThat(service.expireDue()).isEqualTo(1);
    assertThat(service.expireDue()).isZero();
    assertThat(tickets.findById(t.id).orElseThrow().phase).isEqualTo("support");
  }

  @Test
  void savesHumanKnowledgeAtomically() throws Exception {
    var t = sample();
    act(t, "start", Map.of());
    t = tickets.findById(t.id).orElseThrow();
    long count = knowledge.count();
    act(
        t,
        "resolve",
        Map.of(
            "cause",
            "مجوز نمونه وجود نداشت",
            "solution",
            "مجوز نمونه اصلاح شد",
            "requirements",
            List.of("username")));
    assertThat(knowledge.count()).isEqualTo(count + 1);
    assertThat(tickets.findById(t.id).orElseThrow().phase).isEqualTo("resolved");
  }

  @Test
  void importsRawHtmlDeduplicatesAndNeverMarksItVerified() throws Exception {
    var html =
        "<table><tr><td><h3 class='formtitle'>[TEST-1] مشکل اعلان"
            + " نمونه</h3></td></tr></table><table><tr><td id='descriptionArea'>اعلان نمونه ارسال"
            + " نمی شود.</td></tr></table><table><tr><td id='comment-body-1'>در حال بررسی"
            + " است.</td></tr></table><hr class='fullcontent'>";
    for (int i = 1; i >= 0; i--) {
      mvc.perform(
              multipart("/api/knowledge/import")
                  .file(
                      new MockMultipartFile(
                          "file",
                          "jira.html",
                          "text/html",
                          html.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                  .header("X-Radpa-Client", "mvp"))
          .andExpect(status().isOk())
          .andExpect(jsonPath("$.count").value(i));
    }
    var raw =
        knowledge.findAll().stream()
            .filter(k -> "TEST-1".equals(k.sourceKey))
            .findFirst()
            .orElseThrow();
    assertThat(raw.verified).isFalse();
    assertThat(raw.requirements).isEmpty();
    assertThat(raw.title).isEqualTo("مشکل اعلان نمونه");
    assertThat(raw.problem).contains("ارسال");
  }

  @Test
  void validatesInputsAndRequiresLocalClientHeader() throws Exception {
    mvc.perform(post("/api/tickets").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
    mvc.perform(
            post("/api/tickets")
                .header("X-Radpa-Client", "mvp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsBytes(
                        Map.of("title", " ", "description", "x", "module", "x"))))
        .andExpect(status().isBadRequest());
    mvc.perform(
            put("/api/settings")
                .session(signInAs("sysadmin", "integration-admin"))
                .header("X-Radpa-Client", "mvp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(Map.of("waitMinutes", 0))))
        .andExpect(status().isBadRequest());
  }

  @Test
  void concurrentAnalysisCannotDuplicateCompletionComment() throws Exception {
    var t = sample();
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var start = new CountDownLatch(1);
      var work =
          (Callable<Boolean>)
              () -> {
                start.await();
                try {
                  service.command(
                      t.id, t.version, "analyze", null, null, null, null, List.of(), "support");
                  return true;
                } catch (org.springframework.web.server.ResponseStatusException e) {
                  assertThat(e.getStatusCode().value()).isEqualTo(409);
                  return false;
                }
              };
      var a = pool.submit(work);
      var b = pool.submit(work);
      start.countDown();
      assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(true, false);
    }
    assertThat(tickets.findById(t.id).orElseThrow().comments).hasSize(1);
  }

  @Test
  void invalidResolutionRollsBackWithoutPartialKnowledge() throws Exception {
    var t = sample();
    long count = knowledge.count();
    mvc.perform(
            post("/api/tickets/" + t.id + "/resolve")
                .header("X-Radpa-Client", "mvp")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    mapper.writeValueAsBytes(
                        Map.of("version", t.version, "cause", "نمونه", "solution", "نمونه"))))
        .andExpect(status().isBadRequest());
    assertThat(knowledge.count()).isEqualTo(count);
    assertThat(tickets.findById(t.id).orElseThrow().phase).isEqualTo(t.phase);
  }

  @Test
  void slowHistoryParsingDoesNotBlockDeadlinesOrTicketHandling() throws Exception {
    var t = sample();
    act(t, "analyze", Map.of());
    var due = tickets.findById(t.id).orElseThrow();
    due.deadline = System.currentTimeMillis() - 1000;
    tickets.saveAndFlush(due);
    var parsing = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    org.mockito.Mockito.doAnswer(
            invocation -> {
              parsing.countDown();
              if (!release.await(20, TimeUnit.SECONDS))
                throw new AssertionError("Import test was not released");
              return invocation.callRealMethod();
            })
        .when(importer)
        .parseHtml(
            org.mockito.ArgumentMatchers.anyString(),
            org.mockito.ArgumentMatchers.anySet(),
            org.mockito.ArgumentMatchers.anyLong());
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var importing =
          pool.submit(
              () ->
                  service.importHtml(
                      "<table><tr><td><h3 class='formtitle'>[LOCK-1] نمونه"
                          + " قفل</h3></td></tr></table>"));
      try {
        assertThat(parsing.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(pool.submit(() -> service.expireDue()).get(1, TimeUnit.SECONDS)).isEqualTo(1);
        var latest = tickets.findById(t.id).orElseThrow();
        pool.submit(
                () -> {
                  service.command(
                      t.id, latest.version, "start", null, null, null, null, List.of(), "support");
                  return true;
                })
            .get(1, TimeUnit.SECONDS);
        assertThat(tickets.findById(t.id).orElseThrow().phase).isEqualTo("handling");
      } finally {
        release.countDown();
      }
      assertThat(importing.get(10, TimeUnit.SECONDS)).isEqualTo(1);
    }
  }

  @Test
  @org.junit.jupiter.api.condition.EnabledIfSystemProperty(
      named = "radpa.history-file",
      matches = ".+")
  void fullHistoryFileImportsAndIsIdempotent() throws Exception {
    var html =
        java.nio.file.Files.readString(
            java.nio.file.Path.of(System.getProperty("radpa.history-file")));
    int count = service.importHtml(html);
    assertThat(count).isGreaterThan(100);
    assertThat(service.importHtml(html)).isZero();
    assertThat(knowledge.count()).isEqualTo(count + 2);
    assertThat(knowledge.findAll().stream().filter(k -> k.sourceKey != null))
        .allMatch(k -> !k.verified && k.requirements.isEmpty());
  }
}
