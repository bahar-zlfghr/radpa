package ir.riton.radpa.web;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import ir.riton.radpa.application.PermissionCatalog;
import ir.riton.radpa.application.RbacService;
import jakarta.servlet.FilterChain;
import java.util.*;
import java.util.stream.Stream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.*;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

@SpringBootTest(
    properties = {
      "spring.datasource.url=jdbc:sqlite::memory:",
      "radpa.scheduler-delay-ms=3600000",
      "radpa.jira.intake-enabled=false"
    })
class ApiPermissionCoverageTest {
  @Autowired
  @Qualifier("requestMappingHandlerMapping")
  RequestMappingHandlerMapping routes;

  record Endpoint(String path, String method) {}

  @TestFactory
  Stream<DynamicTest> everyRegisteredApiRouteHasAnExplicitAndEnforcedPolicy() {
    var endpoints = new ArrayList<Endpoint>();
    routes
        .getHandlerMethods()
        .forEach(
            (mapping, handler) -> {
              for (String template : mapping.getPatternValues()) {
                if (!template.startsWith("/api/")) continue;
                assertThat(mapping.getMethodsCondition().getMethods())
                    .as(template + " must declare methods")
                    .isNotEmpty();
                for (String path : expand(template))
                  mapping
                      .getMethodsCondition()
                      .getMethods()
                      .forEach(method -> endpoints.add(new Endpoint(path, method.name())));
              }
            });
    assertThat(endpoints).contains(new Endpoint("/api/jira-closure/pending", "GET"));
    return endpoints.stream()
        .map(
            endpoint ->
                DynamicTest.dynamicTest(
                    endpoint.method() + " " + endpoint.path(), () -> verifyPolicy(endpoint)));
  }

  private List<String> expand(String template) {
    int start = template.indexOf('{');
    if (start < 0) return List.of(template);
    int end = template.indexOf('}', start);
    String[] variable = template.substring(start + 1, end).split(":", 2);
    var choices = variable.length == 1 ? List.of("fixture") : List.of(variable[1].split("\\|"));
    var result = new ArrayList<String>();
    for (String choice : choices)
      result.addAll(expand(template.substring(0, start) + choice + template.substring(end + 1)));
    return result;
  }

  private void verifyPolicy(Endpoint endpoint) throws Exception {
    if (PermissionCatalog.publicEndpoint(endpoint.path(), endpoint.method())) {
      assertThat(run(endpoint, null, null)).isEqualTo(204);
      return;
    }
    String needed = PermissionCatalog.required(endpoint.path(), endpoint.method());
    assertThat(needed).as("Unmapped endpoint: " + endpoint).isIn(PermissionCatalog.LABELS.keySet());
    assertThat(run(endpoint, null, null)).isEqualTo(401);
    assertThat(run(endpoint, "analyst", List.of())).isEqualTo(403);
    var allowed = new HashSet<String>();
    allowed.add(needed);
    if (PermissionCatalog.needsJiraAccess(endpoint.path())) allowed.add("JIRA_READ");
    assertThat(run(endpoint, "analyst", List.copyOf(allowed))).isEqualTo(204);
    if (PermissionCatalog.needsJiraAccess(endpoint.path()) && !needed.equals("JIRA_READ"))
      assertThat(run(endpoint, "analyst", List.of(needed))).isEqualTo(403);
  }

  private int run(Endpoint endpoint, String user, List<String> permissions) throws Exception {
    var rbac = mock(RbacService.class);
    var request = new MockHttpServletRequest(endpoint.method(), endpoint.path());
    request.addHeader("X-Radpa-Client", "mvp");
    if (user != null) {
      request.getSession().setAttribute(SessionController.SIGNED_IN, true);
      request.getSession().setAttribute(SessionController.USERNAME, user);
      when(rbac.snapshot(user))
          .thenReturn(new RbacService.Snapshot(List.of("CUSTOM"), permissions, "Analyst"));
    }
    var response = new MockHttpServletResponse();
    FilterChain chain =
        (req, res) -> ((jakarta.servlet.http.HttpServletResponse) res).setStatus(204);
    new LocalApiFilter(rbac).doFilter(request, response, chain);
    return response.getStatus();
  }

  @Test
  void newUnmappedRoutesAndUnsupportedPublicMethodsFailClosed() throws Exception {
    assertThat(
            run(
                new Endpoint("/api/future-unmapped", "GET"),
                "analyst",
                List.copyOf(PermissionCatalog.LABELS.keySet())))
        .isEqualTo(403);
    assertThat(
            run(
                new Endpoint("/api/version", "POST"),
                "analyst",
                List.copyOf(PermissionCatalog.LABELS.keySet())))
        .isEqualTo(403);
  }
}
