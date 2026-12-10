package ir.riton.radpa.web;

import ir.riton.radpa.application.JiraClosureReviews;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jira-closure")
public final class JiraClosureController {
  private final JiraClosureReviews reviews;
  private final JiraConnectedAccount connection;

  public JiraClosureController(JiraClosureReviews reviews, JiraConnectedAccount connection) {
    this.reviews = reviews;
    this.connection = connection;
  }

  @GetMapping
  List<ir.riton.radpa.domain.JiraClosureReview.Review> list(
      HttpServletRequest request, @RequestParam(defaultValue = "0") int offset) {
    return reviews.list(username(request), offset);
  }

  @GetMapping("/pending")
  List<ir.riton.radpa.domain.JiraClosureReview.Review> pending(HttpServletRequest request) {
    return reviews.pending(username(request));
  }

  @GetMapping("/template")
  ir.riton.radpa.domain.JiraClosureReview.Template template() {
    return reviews.template();
  }

  @PutMapping("/template")
  ir.riton.radpa.domain.JiraClosureReview.Template saveTemplate(
      @RequestBody ir.riton.radpa.domain.JiraClosureReview.Template body,
      HttpServletRequest request) {
    return reviews.saveTemplate(username(request), body.version(), body.items());
  }

  @PostMapping("/{id}/claim")
  ir.riton.radpa.domain.JiraClosureReview.Review claim(
      @PathVariable String id, @RequestBody Version body, HttpServletRequest request) {
    return reviews.claim(username(request), id, body.version());
  }

  @PutMapping("/{id}/draft")
  ir.riton.radpa.domain.JiraClosureReview.Review draft(
      @PathVariable String id, @RequestBody Form body, HttpServletRequest request) {
    return reviews.draft(username(request), id, body.version(), body.answers());
  }

  @PostMapping("/{id}/submit")
  ir.riton.radpa.domain.JiraClosureReview.Review submit(
      @PathVariable String id, @RequestBody Form body, HttpServletRequest request) {
    String user = username(request);
    var review = reviews.get(user, id);
    var jira = connection.connectedReader(request);
    var live =
        jira.readForIntake(
            review.issueKey(), true); // Remote read is outside the database transaction.
    reviews.submit(user, id, body.version(), body.answers(), live);
    return reviews.publish(jira, user, id);
  }

  @PostMapping("/{id}/publish")
  ir.riton.radpa.domain.JiraClosureReview.Review publish(
      @PathVariable String id, HttpServletRequest request) {
    return reviews.publish(connection.connectedReader(request), username(request), id);
  }

  public record Version(long version) {}

  public record Form(long version, ir.riton.radpa.domain.JiraClosureReview.Answers answers) {}

  private String username(HttpServletRequest request) {
    return (String) request.getSession(false).getAttribute(SessionController.USERNAME);
  }
}
