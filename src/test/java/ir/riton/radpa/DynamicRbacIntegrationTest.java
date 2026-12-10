package ir.riton.radpa;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.RbacService;
import ir.riton.radpa.web.OidcRoleSuccessHandler;
import ir.riton.radpa.web.SessionController;
import java.util.Map;
import java.util.List;
import java.net.URL;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:sqlite::memory:",
    "radpa.scheduler-delay-ms=3600000",
    "radpa.jira.intake-enabled=false",
    "radpa.auth.system-admin.password=integration-admin",
    "radpa.auth.operator.password=integration-fixture"
})
@AutoConfigureMockMvc
class DynamicRbacIntegrationTest {
  @Autowired MockMvc mvc;
  @Autowired ObjectMapper mapper;
  @Autowired OidcRoleSuccessHandler oidcHandler;
  @Autowired RbacService rbac;

  private MockHttpSession login(String username, String password) throws Exception {
    var result = mvc.perform(post("/api/session/login")
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(Map.of("username", username, "password", password))))
        .andExpect(status().isOk()).andReturn();
    return (MockHttpSession) result.getRequest().getSession(false);
  }

  @Test
  void jiraFeatureRoutesKeepReadWriteAndKnowledgeReviewPermissionsIndependent() throws Exception {
    var admin=login("sysadmin","integration-admin");
    rbac.createRole("JIRA_FEATURE_VIEW","مشاهدهٔ جیرا",java.util.Set.of("JIRA_READ"),"sysadmin");
    mvc.perform(post("/api/admin/users").session(admin).header("X-Radpa-Client","mvp")
        .contentType(MediaType.APPLICATION_JSON).content("{\"username\":\"jira-feature-view\",\"password\":\"viewer-integration\",\"roles\":[\"JIRA_FEATURE_VIEW\"]}"))
        .andExpect(status().isOk());
    var viewer=login("jira-feature-view","viewer-integration");
    mvc.perform(get("/api/jira-assistance/settings").session(viewer)).andExpect(status().isOk());
    mvc.perform(get("/api/jira-closure").session(viewer)).andExpect(status().isOk());
    mvc.perform(get("/api/jira-closure/pending").param("offset","0").session(viewer))
        .andExpect(status().isOk()).andExpect(content().json("[]"));
    mvc.perform(get("/api/jira-closure/pending").param("offset","100").session(viewer))
        .andExpect(status().isOk());
    mvc.perform(get("/api/jira-closure/pending")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/jira-closure/unknown").session(viewer)).andExpect(status().isForbidden());
    mvc.perform(post("/api/jira-closure/pending").session(viewer).header("X-Radpa-Client","mvp"))
        .andExpect(status().isForbidden());
    mvc.perform(put("/api/jira-assistance/settings").session(viewer).header("X-Radpa-Client","mvp")
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    mvc.perform(post("/api/jira-assistance/training-rules").session(viewer).header("X-Radpa-Client","mvp")
        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    mvc.perform(get("/api/jira-email/deliveries").session(viewer)).andExpect(status().isForbidden());
    rbac.updateRole("JIRA_FEATURE_VIEW","مشاهدهٔ جیرا",java.util.Set.of(),"sysadmin");
    mvc.perform(get("/api/jira-closure/pending").param("offset","0").session(viewer))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/jira-closure")).andExpect(status().isUnauthorized());
    mvc.perform(put("/api/jira-desk/preferences").session(viewer).contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void rolePermissionEditsTakeEffectInExistingSessionAndUnknownRoutesStayClosed() throws Exception {
    var admin = login("sysadmin", "integration-admin");
    mvc.perform(post("/api/admin/users").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"rbac-subject\",\"password\":\"integration-secret\",\"role\":\"OPERATOR\"}"))
        .andExpect(status().isOk());
    var operator = login("rbac-subject", "integration-secret");

    mvc.perform(post("/api/admin/roles").session(operator)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"DEMO_ANALYST\",\"name\":\"Demo analyst\",\"permissions\":[\"TICKETS_READ\"]}"))
        .andExpect(status().isForbidden());

    mvc.perform(post("/api/admin/roles").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"DEMO_ANALYST\",\"name\":\"Demo analyst\",\"permissions\":[\"TICKETS_READ\"]}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.id").value("DEMO_ANALYST"));

    mvc.perform(put("/api/admin/users/rbac-subject/roles").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"roles\":[\"DEMO_ANALYST\"]}"))
        .andExpect(status().isOk());

    mvc.perform(get("/api/session/status").session(operator))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.roles[0]").value("DEMO_ANALYST"))
        .andExpect(jsonPath("$.permissions[0]").value("TICKETS_READ"));
    mvc.perform(get("/api/state").session(operator)).andExpect(status().isOk());
    mvc.perform(get("/api/evaluations").session(operator)).andExpect(status().isForbidden());
    mvc.perform(get("/api/unknown-new-action").session(operator)).andExpect(status().isForbidden());

    mvc.perform(put("/api/admin/roles/DEMO_ANALYST").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Demo analyst\",\"permissions\":[\"TICKETS_READ\",\"EVALUATIONS_MANAGE\"]}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/evaluations").session(operator)).andExpect(status().isOk());

    mvc.perform(put("/api/admin/roles/DEMO_ANALYST").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Demo analyst\",\"permissions\":[\"EVALUATIONS_MANAGE\"]}"))
        .andExpect(status().isOk());
    mvc.perform(get("/api/state").session(operator)).andExpect(status().isForbidden());
  }

  @Test
  void jiraDeskEndpointsPreserveOperatorReadAndRequireJiraPermissionForOtherRoles() throws Exception {
    var admin = login("sysadmin", "integration-admin");
    var operator = login("operator", "integration-fixture");
    mvc.perform(get("/api/session/status").session(operator))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.permissions").value(org.hamcrest.Matchers.hasItem("JIRA_READ")));
    // Jira intake is disabled in this test context: 404 proves authorization passed the filter.
    mvc.perform(get("/api/integrations/jira/desk").session(operator))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/integrations/jira/desk/options").session(operator))
        .andExpect(status().isNotFound());
    mvc.perform(get("/api/jira-review/session").session(operator)).andExpect(status().isOk());

    mvc.perform(post("/api/admin/roles").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"id\":\"TICKET_READER\",\"name\":\"Ticket reader\",\"permissions\":[\"TICKETS_READ\"]}"))
        .andExpect(status().isOk());
    mvc.perform(post("/api/admin/users").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"username\":\"ticket-reader\",\"password\":\"integration-secret\",\"roles\":[\"TICKET_READER\"]}"))
        .andExpect(status().isOk());
    var ticketReader = login("ticket-reader", "integration-secret");
    mvc.perform(get("/api/integrations/jira/desk").session(ticketReader))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/integrations/jira/desk/options").session(ticketReader))
        .andExpect(status().isForbidden());

    for (String onlyPermission : List.of("JIRA_READ", "TICKETS_WRITE")) {
      mvc.perform(put("/api/admin/roles/TICKET_READER").session(admin)
              .header("X-Radpa-Client", "mvp").contentType(MediaType.APPLICATION_JSON)
              .content(mapper.writeValueAsBytes(Map.of("name", "Ticket reader",
                  "permissions", List.of("TICKETS_READ", onlyPermission)))))
          .andExpect(status().isOk());
      mvc.perform(get("/api/jira-review/session").session(ticketReader)).andExpect(status().isForbidden());
      mvc.perform(post("/api/tickets/example/jira-review").session(ticketReader)
              .header("X-Radpa-Client", "mvp").contentType(MediaType.APPLICATION_JSON)
              .content("{\"version\":0}"))
          .andExpect(status().isForbidden());
    }
  }

  @Test
  void soleAdministratorCannotRemoveTheirOwnAdministration() throws Exception {
    var admin = login("sysadmin", "integration-admin");
    mvc.perform(put("/api/admin/users/sysadmin/roles").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"roles\":[\"OPERATOR\"]}"))
        .andExpect(status().isConflict());
    mvc.perform(put("/api/admin/roles/SYSTEM_ADMIN").session(admin)
            .header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Manager\",\"permissions\":[\"TICKETS_READ\"]}"))
        .andExpect(status().isConflict());
    mvc.perform(get("/api/admin/roles").session(admin)).andExpect(status().isOk());
  }

  @Test
  void oidcProvisioningUsesStableIdentityAndUnionOfMappedGroups() throws Exception {
    var oidcUser = mock(OidcUser.class);
    when(oidcUser.getClaims()).thenReturn(Map.of("groups", List.of("radpa-operator", "radpa-knowledge-reviewer")));
    when(oidcUser.getClaimAsString("preferred_username")).thenReturn("first.name@example.test");
    when(oidcUser.getSubject()).thenReturn("stable-subject-1");
    when(oidcUser.getIssuer()).thenReturn(new URL("https://idp.example.test"));
    var authentication = mock(Authentication.class);
    when(authentication.getPrincipal()).thenReturn(oidcUser);
    var request = new MockHttpServletRequest();
    var response = new MockHttpServletResponse();

    oidcHandler.onAuthenticationSuccess(request, response, authentication);

    assertThat(response.getStatus()).isEqualTo(302);
    var session = request.getSession(false);
    String id = (String) session.getAttribute(SessionController.class.getName() + ".USERNAME");
    assertThat(id).startsWith("oidc_").isNotEqualTo("first.name@example.test");
    assertThat(rbac.snapshot(id).roles()).containsExactlyInAnyOrder("OPERATOR", "KNOWLEDGE_REVIEWER");
    assertThat(rbac.snapshot(id).permissions()).contains("EVALUATIONS_MANAGE", "TICKETS_READ");
    mvc.perform(post("/api/session/login").header("X-Radpa-Client", "mvp")
            .contentType(MediaType.APPLICATION_JSON)
            .content(mapper.writeValueAsBytes(Map.of("username", id, "password", "integration-secret"))))
        .andExpect(status().isUnauthorized());
  }
}
