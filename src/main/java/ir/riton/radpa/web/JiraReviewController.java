package ir.riton.radpa.web;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import ir.riton.radpa.application.JiraTicketReview;
import ir.riton.radpa.application.RadpaService;
import ir.riton.radpa.integration.jira.JiraReviewAuthorization;
import ir.riton.radpa.integration.jira.JiraReviewAuthorization.Grant;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@RestController
public final class JiraReviewController {
  private static final String PENDING = JiraReviewController.class.getName() + ".pending";
  private static final String ACCESS = JiraReviewController.class.getName() + ".access";
  private final SecureRandom random = new SecureRandom();
  private final JiraReviewAuthorization authorization;
  private final JiraTicketReview review;
  private final RadpaService tickets;

  public JiraReviewController(JiraReviewAuthorization authorization, JiraTicketReview review, RadpaService tickets) {
    this.authorization = authorization;
    this.review = review;
    this.tickets = tickets;
  }

  @GetMapping("/api/jira-review/session")
  Map<String, Boolean> session(HttpServletRequest request) {
    return Map.of("configured", configured(), "connected", grant(request.getSession(false)) != null);
  }

  @GetMapping("/jira-review/connect")
  ResponseEntity<Void> connect(@RequestParam String ticket, HttpServletRequest request) {
    var session = request.getSession(false);
    if (!signedIn(session)) return redirect("/login.html");
    if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraReview("unavailable"));
    if (!ticket.matches("[A-Z][A-Z0-9_]*-[0-9]+") || ticket.length() > 80)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, jiraReview("sourceMismatch"));
    byte[] bytes = new byte[32];
    random.nextBytes(bytes);
    var state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    session.setAttribute(PENDING, new Pending(state, ticket, Instant.now().plusSeconds(600)));
    return redirect(authorization.authorize(state).toASCIIString());
  }

  @GetMapping("/jira-review/callback")
  ResponseEntity<Void> callback(@RequestParam(required = false) String state,
      @RequestParam(required = false) String code, HttpServletRequest request) {
    var session = request.getSession(false);
    if (!signedIn(session)) return redirect("/login.html");
    Pending pending;
    synchronized (session) {
      if (!(session.getAttribute(PENDING) instanceof Pending stored) || !stored.state().equals(state))
        return redirect("/?jira-review=failed#inbox");
      pending = stored;
      session.removeAttribute(PENDING);
    }
    if (pending.expiresAt().isAfter(Instant.now()) && code != null && !code.isBlank() && configured()) {
      try {
        session.setAttribute(ACCESS, authorization.exchange(code));
        return redirect("/?jira-review=connected#inbox/" + pending.ticket());
      } catch (ResponseStatusException failure) {
        // The workspace presents the localized connection error.
      }
    }
    return redirect("/?jira-review=failed#inbox/" + pending.ticket());
  }

  @PostMapping("/api/tickets/{id}/jira-review")
  Result review(@PathVariable String id, @Valid @RequestBody ReviewCommand command, HttpServletRequest request) {
    var session = request.getSession(false);
    if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraReview("unavailable"));
    var grant = grant(session);
    if (grant == null) throw connectRequired();
    var jira = authorization.reader(grant);
    var reference = tickets.jiraReference(id);
    JiraTicketReview.Analysis analysis;
    try {
      analysis = review.analyze(jira, reference);
    } catch (ResponseStatusException failure) {
      if (failure.getCause() instanceof RestClientResponseException upstream
          && upstream.getStatusCode().value() == 401) {
        session.removeAttribute(ACCESS);
        throw connectRequired();
      }
      throw failure;
    }
    tickets.command(id, command.version(), "analyze", null, null, null, null,
        List.of(), "support", analysis.source());
    boolean published = review.publish(jira, analysis);
    return new Result(tickets.snapshot(), analysis.summary(), analysis.followUp(), analysis.similar(), published);
  }

  private boolean configured() {
    return authorization.configured() && review.configured();
  }

  private static Grant grant(HttpSession session) {
    if (!signedIn(session) || !(session.getAttribute(ACCESS) instanceof Grant grant) || !grant.active()) return null;
    return grant;
  }

  private static boolean signedIn(HttpSession session) {
    return session != null && Boolean.TRUE.equals(session.getAttribute(SessionController.SIGNED_IN));
  }

  private static ResponseStatusException connectRequired() {
    return new ResponseStatusException(HttpStatus.PRECONDITION_REQUIRED, jiraReview("connectRequired"));
  }

  private static ResponseEntity<Void> redirect(String address) {
    return ResponseEntity.status(HttpStatus.SEE_OTHER).location(URI.create(address))
        .header("Cache-Control", "no-store").header("Referrer-Policy", "no-referrer").build();
  }

  private record Pending(String state, String ticket, Instant expiresAt) {}
  public record ReviewCommand(@NotNull @PositiveOrZero Long version) {}
  public record Result(RadpaService.State state, String summary, String followUp,
                       List<JiraTicketReview.Match> similar, boolean published) {}
}
