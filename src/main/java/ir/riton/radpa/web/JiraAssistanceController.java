package ir.riton.radpa.web;

import ir.riton.radpa.application.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/jira-assistance")
public final class JiraAssistanceController {
  private final JiraAssistancePolicies policies; private final JiraRecurringProposals recurring;
  private final JiraReviewController connection;
  public JiraAssistanceController(JiraAssistancePolicies policies,JiraRecurringProposals recurring,JiraReviewController connection) {
    this.policies=policies;this.recurring=recurring;this.connection=connection;
  }
  @GetMapping("/settings") JiraAssistancePolicies.Policy get(HttpServletRequest request){return policies.get(username(request));}
  @PutMapping("/settings") JiraAssistancePolicies.Policy save(@RequestBody JiraAssistancePolicies.Policy policy,HttpServletRequest request){
    return policies.save(username(request),policy);
  }
  @GetMapping("/recurring") List<JiraRecurringProposals.Proposal> list(HttpServletRequest request){return recurring.list(username(request));}
  @PostMapping("/recurring/scan") List<JiraRecurringProposals.Proposal> scan(HttpServletRequest request){
    return recurring.scan(connection.connectedReader(request),username(request));
  }
  @PostMapping("/recurring/{id}/approve") JiraRecurringProposals.Proposal approve(@PathVariable String id,HttpServletRequest request){
    return recurring.approve(connection.connectedReader(request),username(request),id);
  }
  @PostMapping("/recurring/{id}/dismiss") void dismiss(@PathVariable String id,HttpServletRequest request){recurring.dismiss(username(request),id);}
  private String username(HttpServletRequest request){return (String)request.getSession(false).getAttribute(SessionController.USERNAME);}
}
