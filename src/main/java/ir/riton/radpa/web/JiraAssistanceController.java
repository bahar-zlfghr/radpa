package ir.riton.radpa.web;

import ir.riton.radpa.application.*;
import ir.riton.radpa.domain.RecurringProposal;
import ir.riton.radpa.domain.TrainingRule;
import ir.riton.radpa.domain.TrainingSuggestion;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jira-assistance")
public final class JiraAssistanceController {
  private final JiraAssistancePolicies policies;
  private final JiraRecurringProposals recurring;
  private final JiraConnectedAccount connection;
  private final JiraTrainingRules rules;
  private final JiraTrainingSuggestions training;

  public JiraAssistanceController(
      JiraAssistancePolicies policies,
      JiraRecurringProposals recurring,
      JiraConnectedAccount connection,
      JiraTrainingRules rules,
      JiraTrainingSuggestions training) {
    this.rules = rules;
    this.training = training;
    this.policies = policies;
    this.recurring = recurring;
    this.connection = connection;
  }

  @GetMapping("/settings")
  JiraAssistancePolicies.Policy get(HttpServletRequest request) {
    return policies.get(username(request));
  }

  @PutMapping("/settings")
  JiraAssistancePolicies.Policy save(
      @RequestBody JiraAssistancePolicies.Policy policy, HttpServletRequest request) {
    return policies.save(username(request), policy);
  }

  @GetMapping("/recurring")
  List<RecurringProposal> list(HttpServletRequest request) {
    return recurring.list(username(request));
  }

  @GetMapping("/recurring/{id}/evidence")
  JiraRecurringProposals.Explanation explain(@PathVariable String id, HttpServletRequest request) {
    return recurring.explain(connection.connectedReader(request), username(request), id);
  }

  @GetMapping("/training-evidence/{key}")
  JiraTrainingRules.Evidence evidence(@PathVariable String key, HttpServletRequest request) {
    return rules.evidence(connection.connectedReader(request), key);
  }

  @PostMapping("/recurring/scan")
  List<RecurringProposal> scan(HttpServletRequest request) {
    return recurring.scan(connection.connectedReader(request), username(request));
  }

  @PostMapping("/recurring/{id}/approve")
  RecurringProposal approve(@PathVariable String id, HttpServletRequest request) {
    return recurring.approve(connection.connectedReader(request), username(request), id);
  }

  @PostMapping("/recurring/{id}/dismiss")
  void dismiss(@PathVariable String id, HttpServletRequest request) {
    recurring.dismiss(username(request), id);
  }

  @GetMapping("/training")
  List<TrainingSuggestion> training(HttpServletRequest request) {
    return training.list(username(request));
  }

  @PostMapping("/training/evaluate")
  List<TrainingSuggestion> evaluate(@RequestBody TrainingKey key, HttpServletRequest request) {
    return training.evaluate(
        connection.connectedReader(request), username(request), key.issueKey());
  }

  @PostMapping("/training/{id}/approve")
  TrainingSuggestion approveTraining(
      @PathVariable String id, @RequestBody TrainingApproval body, HttpServletRequest request) {
    return training.approve(
        connection.connectedReader(request), username(request), id, body.bodyHash());
  }

  @PostMapping("/training/{id}/dismiss")
  void dismissTraining(@PathVariable String id, HttpServletRequest request) {
    training.dismiss(username(request), id);
  }

  @PostMapping("/training/{id}/reconcile")
  TrainingSuggestion reconcileTraining(
      @PathVariable String id, @RequestBody TrainingComment body, HttpServletRequest request) {
    return training.reconcile(
        connection.connectedReader(request), username(request), id, body.commentId());
  }

  @GetMapping("/training-rules")
  List<TrainingRule> rules(HttpServletRequest request) {
    return rules.visible(connection.connectedReader(request));
  }

  @PostMapping("/training-rules")
  TrainingRule approveRule(@RequestBody JiraTrainingRules.Input input, HttpServletRequest request) {
    return rules.approve(connection.connectedReader(request), username(request), input);
  }

  @PostMapping("/training-rules/{id}/revoke")
  void revokeRule(@PathVariable String id) {
    rules.revoke(id);
  }

  public record TrainingKey(String issueKey) {}

  public record TrainingApproval(String bodyHash) {}

  public record TrainingComment(String commentId) {}

  private String username(HttpServletRequest request) {
    return (String) request.getSession(false).getAttribute(SessionController.USERNAME);
  }
}
