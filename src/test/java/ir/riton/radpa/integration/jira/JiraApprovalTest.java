package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.ai.OpenAiPreparedClient;
import ir.riton.radpa.domain.RadpaRole;
import ir.riton.radpa.domain.UserAccount;
import ir.riton.radpa.persistence.UserAccountRepository;
import ir.riton.radpa.web.ApiErrors;
import ir.riton.radpa.web.JiraApprovalController;
import ir.riton.radpa.web.LocalApiFilter;
import ir.riton.radpa.web.SessionController;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

class JiraApprovalTest {
  private static final JiraReply REPLY = new JiraReply("در نمونهٔ ساختگی، خطای ذخیرهٔ فاکتور در چه زمانی رخ داد؟");
  private static final String HOST = "https://radpa-echo.atlassian.net";
  private static final String ISSUE = HOST + "/rest/api/3/issue/RADPA-1";
  private static final String EVIDENCE = HOST + "/rest/api/3/issue/RADPA-3";
  private static final String FIELDS = "?fields=summary,description,status,labels,updated";
  private static final String PREVIEW = "/api/integrations/jira/preview";
  private static final String PUBLISH = "/api/integrations/jira/publish";
  private final ObjectMapper json = new ObjectMapper();
  private MockRestServiceServer server;
  private MockMvc mvc;
  private MockHttpSession session;

  @BeforeEach
  void setup() throws Exception {
    var builder = RestClient.builder().baseUrl(HOST);
    server = MockRestServiceServer.bindTo(builder).build();
    var ai = mock(OpenAiPreparedClient.class);
    when(ai.draftJiraReply(any())).thenReturn(new OpenAiPreparedClient.DraftResult(REPLY, false));
    var users = mock(UserAccountRepository.class);
    var passwords = mock(PasswordEncoder.class);
    when(users.count()).thenReturn(1L);
    when(users.findById("publisher")).thenReturn(java.util.Optional.of(
        new UserAccount("publisher", "encoded-fixture", RadpaRole.JIRA_PUBLISHER, "test", 1)));
    when(passwords.matches("integration-fixture", "encoded-fixture")).thenReturn(true);
    mvc = MockMvcBuilders.standaloneSetup(new JiraApprovalController(new JiraCloudClient(builder.build(), true), ai),
            new SessionController(users, passwords, "local"))
        .setControllerAdvice(new ApiErrors()).addFilters(new LocalApiFilter())
        .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
    session = signedInSession();
  }

  @AfterEach
  void verifyOutboundRequests() {
    server.verify();
  }

  @Test
  void approvalWritesExactlyTheReviewedAdfAndRetryReusesIt() throws Exception {
    reviewable("v1");
    reviewable("v1");
    comments(List.of());
    var adf = paragraph(REPLY.comment());
    server.expect(requestTo(ISSUE + "/comment"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json(json.writeValueAsString(Map.of("body", adf)), JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"id\":\"802\"}", MediaType.APPLICATION_JSON));
    reviewable("v2");
    comments(List.of(Map.of("id", "802", "body", adf)));

    String id = preview();
    publish(id, session).andExpect(status().isOk())
        .andExpect(jsonPath("$.commentUrl").value(HOST + "/browse/RADPA-1?focusedCommentId=802"))
        .andExpect(jsonPath("$.alreadyPosted").value(false));
    publish(id, session).andExpect(status().isOk()).andExpect(jsonPath("$.alreadyPosted").value(true));
  }

  @Test
  void invalidSessionOrMissingApprovalCannotCallJira() throws Exception {
    reviewable("v1");
    String id = preview();
    publish(id, signedInSession()).andExpect(status().isConflict());
    mvc.perform(post(PUBLISH).session(session).contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("previewId", id))))
        .andExpect(status().isForbidden());
  }

  @Test
  void analystCannotInjectFreeTextIntoAValidApproval() throws Exception {
    reviewable("v1");
    String id = preview();
    mvc.perform(post(PUBLISH).session(session).header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("previewId", id, "comment", "private fixture"))))
        .andExpect(status().isBadRequest());
  }

  @Test
  void switchToHumanHandlingAfterReviewStopsPublication() throws Exception {
    reviewable("v1");
    read("v2", "indeterminate", List.of("radpa-test", "radpa-sanitized"));
    String id = preview();
    publish(id, session).andExpect(status().isConflict());
  }

  @Test
  void editingTheTicketAfterReviewRequiresANewPreview() throws Exception {
    reviewable("v1");
    reviewable("v2");
    comments(List.of());
    String id = preview();
    publish(id, session).andExpect(status().isConflict());
  }

  @Test
  void losingTheSanitizedLabelBlocksPreviewEvenInTheTestQueue() throws Exception {
    read("v1", "new", List.of("radpa-test"));
    mvc.perform(post(PREVIEW).session(session).header("X-Radpa-Client", "mvp"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.previewId").doesNotExist())
        .andExpect(jsonPath("$.comment").doesNotExist()).andExpect(jsonPath("$.blockedReason").isString());
  }

  @Test
  void unfamiliarEvidenceTextBlocksPreviewWithoutEchoingIt() throws Exception {
    read("v1", "new", List.of("radpa-test", "radpa-sanitized"));
    readEvidence("e1", "private fixture");
    var result = mvc.perform(post(PREVIEW).session(session).header("X-Radpa-Client", "mvp"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.previewId").doesNotExist())
        .andExpect(jsonPath("$.comment").doesNotExist()).andReturn();
    assertThat(result.getResponse().getContentAsString()).doesNotContain("private fixture");
  }

  @Test
  void anEditedEvidenceVersionBlocksPublication() throws Exception {
    reviewable("v1");
    read("v1", "new", List.of("radpa-test", "radpa-sanitized"));
    readEvidence("e2", JiraCloudClient.EVIDENCE_DESCRIPTION);
    publish(preview(), session).andExpect(status().isConflict());
  }

  private String preview() throws Exception {
    var result = mvc.perform(post(PREVIEW).session(session).header("X-Radpa-Client", "mvp"))
        .andExpect(status().isOk()).andExpect(jsonPath("$.issueKey").value("RADPA-1"))
        .andExpect(jsonPath("$.evidence.issueKey").value("RADPA-3"))
        .andExpect(jsonPath("$.comment").value(REPLY.comment())).andReturn();
    var body = json.readTree(result.getResponse().getContentAsByteArray());
    assertThat(body.toString()).doesNotContain("private fixture");
    return body.path("previewId").asText();
  }

  private MockHttpSession signedInSession() throws Exception {
    var result = mvc.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"publisher\",\"password\":\"integration-fixture\"}"))
        .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  private ResultActions publish(String id, MockHttpSession browser) throws Exception {
    return mvc.perform(post(PUBLISH).session(browser).header("X-Radpa-Client", "mvp")
        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("previewId", id))));
  }

  private void read(String version, String status, List<String> labels) throws Exception {
    var caseLabels = new ArrayList<>(labels);
    caseLabels.add("radpa-case-invoice");
    var fields = Map.of("summary", JiraCloudClient.APPROVED_TITLE, "updated", version,
        "status", Map.of("statusCategory", Map.of("key", status)), "labels", caseLabels,
        "description", paragraph(JiraCloudClient.APPROVED_DESCRIPTION), "unrequested", "private fixture");
    server.expect(requestTo(ISSUE + FIELDS)).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(json.writeValueAsString(Map.of("id", "10003", "key", "RADPA-1", "fields", fields)),
            MediaType.APPLICATION_JSON));
  }

  private void reviewable(String version) throws Exception {
    read(version, "new", List.of("radpa-test", "radpa-sanitized"));
    readEvidence("e1", JiraCloudClient.EVIDENCE_DESCRIPTION);
  }

  private void readEvidence(String version, String description) throws Exception {
    var fields = Map.of("summary", JiraCloudClient.EVIDENCE_TITLE, "updated", version,
        "status", Map.of("statusCategory", Map.of("key", "done")),
        "labels", List.of("radpa-history", "radpa-sanitized", "radpa-case-invoice"),
        "description", paragraph(description));
    server.expect(requestTo(EVIDENCE + FIELDS)).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(json.writeValueAsString(Map.of("id", "10005", "key", "RADPA-3", "fields", fields)),
            MediaType.APPLICATION_JSON));
  }

  private void comments(List<?> comments) throws Exception {
    server.expect(requestTo(ISSUE + "/comment?startAt=0&maxResults=50")).andExpect(method(HttpMethod.GET))
        .andRespond(withSuccess(json.writeValueAsString(Map.of("total", comments.size(), "comments", comments)),
            MediaType.APPLICATION_JSON));
  }

  private Map<String, Object> paragraph(String text) {
    return Map.of("type", "doc", "version", 1, "content", List.of(Map.of("type", "paragraph",
        "content", List.of(Map.of("type", "text", "text", text)))));
  }
}
