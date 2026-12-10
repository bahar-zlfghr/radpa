package ir.riton.radpa.web;

import static ir.riton.radpa.i18n.ScenarioMessages.jiraReview;

import ir.riton.radpa.application.JiraTicketReview;
import ir.riton.radpa.application.JiraCustomerMessages;
import ir.riton.radpa.application.JiraCustomerMessages.Draft;
import ir.riton.radpa.application.JiraCustomerMessages.Message;
import ir.riton.radpa.application.JiraCustomerMessages.Preferences;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

@RestController
public final class JiraReviewController {
  private static final String PENDING = JiraReviewController.class.getName() + ".pending";
  private static final String ACCESS = JiraReviewController.class.getName() + ".access";
  private static final String DRAFT = JiraReviewController.class.getName() + ".draft.";
  private final SecureRandom random = new SecureRandom();
  private final JiraReviewAuthorization authorization;
  private final JiraTicketReview review;
  private final RadpaService tickets;
  private final JiraCustomerMessages messages;
  private final ir.riton.radpa.application.JiraMessageCoordinator coordinator;

  public JiraReviewController(JiraReviewAuthorization authorization, JiraTicketReview review, RadpaService tickets,
      JiraCustomerMessages messages) {
    this.authorization = authorization;
    this.review = review;
    this.tickets = tickets;
    this.messages = messages;
    coordinator = new ir.riton.radpa.application.JiraMessageCoordinator(tickets, messages);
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
    if (!review.configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraReview("modelFailed"));
    JiraTicketReview.Analysis analysis;
    try {
      analysis = review.analyze(jira, reference);
    } catch (ResponseStatusException failure) {
      throw checkAuthorization(session, failure);
    }
    if (analysis.supportLinks())
      return new Result(tickets.snapshot(), analysis.summary(), "", analysis.similar(), false, null, true);
    tickets.command(id, command.version(), "analyze", null, null, null, null,
        List.of(), "support", analysis.source());
    analysis = tickets.groundedCustomerReview(id, analysis);
    boolean published = review.publish(jira, analysis, username(session));
    var outcome = coordinator.advance(jira, username(session), id, analysis);
    session.setAttribute(DRAFT + id, outcome.draft());
    var customerMessage = outcome.message();
    return new Result(tickets.snapshot(), analysis.summary(), analysis.followUp(), analysis.similar(),
        published, customerMessage, false);
  }

  @PostMapping("/api/jira-review/features/{key}")
  FeatureResult reviewFeature(@PathVariable String key, HttpServletRequest request) {
    var session = request.getSession(false);
    var jira = authorization.reader(requireGrant(session));
    try {
      var analysis = review.analyzeCompletedFeature(jira, key);
      return new FeatureResult(analysis.summary(), analysis.similar(), true);
    } catch (ResponseStatusException failure) {
      throw checkAuthorization(session, failure);
    }
  }

  private static ResponseStatusException checkAuthorization(HttpSession session, ResponseStatusException failure) {
    if (failure.getCause() instanceof RestClientResponseException upstream
        && upstream.getStatusCode().value() == 401) {
      session.removeAttribute(ACCESS);
      return connectRequired();
    }
    return failure;
  }

  @GetMapping("/api/jira-review/message-settings")
  Preferences messageSettings(HttpServletRequest request) {
    return messages.preferences(username(request.getSession(false)));
  }

  @PutMapping("/api/jira-review/message-settings")
  Preferences saveMessageSettings(@RequestBody Preferences preferences, HttpServletRequest request) {
    return messages.savePreferences(username(request.getSession(false)), preferences);
  }

  @GetMapping("/api/tickets/{id}/jira-review/customer-message")
  MessageResult customerMessage(@PathVariable String id, HttpServletRequest request) {
    var session = request.getSession(false);
    var reference = tickets.jiraReference(id);
    var jira = authorization.reader(requireGrant(session));
    jira.customerMessageIssue(reference.key(), reference.issueId());
    return new MessageResult(messages.current(reference.issueId(), draft(session, id)));
  }

  @PostMapping("/api/tickets/{id}/jira-review/customer-message")
  MessageResult sendMessage(@PathVariable String id, @RequestBody MessageCommand command,
      HttpServletRequest request) {
    var session = request.getSession(false);
    var jira = authorization.reader(requireGrant(session));
    var reference = tickets.jiraReference(id);
    Message result;
    if (command.retryTransition()) {
      result = messages.retryTransition(jira, reference);
    } else {
      var draft = draft(session, id);
      if (draft == null || !draft.token().equals(command.token()) || !reference.issueId().equals(draft.key().issueId()))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, jiraReview("staleDraft"));
      jira.customerMessageIssue(reference.key(), reference.issueId());
      result = messages.send(jira, reference.key(), draft, false, command.body());
    }
    coordinator.synchronize(reference.issueId());
    if (result != null && result.status() == JiraCustomerMessages.Status.COMPLETE
        && result.kind() == JiraCustomerMessages.Kind.ACKNOWLEDGEMENT) {
      var source = jira.reviewIssue(reference.key()).issue();
      var analysis = tickets.groundedCustomerReview(id,
          new JiraTicketReview.Analysis(source, "", "", List.of(), ""));
      var next = coordinator.advance(jira, username(session), id, analysis);
      session.setAttribute(DRAFT + id, next.draft());
      result = next.message();
    }
    return new MessageResult(result);
  }

  @PostMapping("/api/tickets/{id}/jira-review/customer-message/reconcile")
  MessageResult reconcile(@PathVariable String id, @RequestBody ReconcileCommand command,
      HttpServletRequest request) {
    var session = request.getSession(false);
    return new MessageResult(messages.reconcile(authorization.reader(requireGrant(session)),
        tickets.jiraReference(id), username(session), command.commentId(), command.abandon()));
  }

  public record ReconcileCommand(String commentId, boolean abandon) {}

  private static Draft draft(HttpSession session, String id) {
    return (Draft) session.getAttribute(DRAFT + id);
  }

  private static String username(HttpSession session) {
    return (String) session.getAttribute(SessionController.USERNAME);
  }

  public ir.riton.radpa.integration.jira.AtlassianJiraReader connectedReader(HttpServletRequest request) {
    return authorization.reader(requireGrant(request.getSession(false)));
  }

  private Grant requireGrant(HttpSession session) {
    if (!configured()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, jiraReview("unavailable"));
    var grant = grant(session);
    if (grant == null) throw connectRequired();
    return grant;
  }

  private boolean configured() {
    return authorization.configured();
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
  public record MessageCommand(String token, String body, boolean retryTransition) {}
  public record MessageResult(Message message) {}
  public record FeatureResult(String summary, List<JiraTicketReview.Match> similar, boolean supportLinks) {}
  public record Result(RadpaService.State state, String summary, String followUp,
                       List<JiraTicketReview.Match> similar, boolean published, Message customerMessage,
                       boolean supportLinks) {}
}
