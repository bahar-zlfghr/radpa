package ir.riton.radpa.application;

import ir.riton.radpa.integration.jira.AtlassianJiraReader;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public final class JiraAssistanceScheduler {
  private final JiraAutomation automation;
  private final JiraAssistancePolicies policies;
  private final JiraRecurringProposals recurring;
  private final AtlassianJiraReader jira;
  public JiraAssistanceScheduler(JiraAutomation automation,JiraAssistancePolicies policies,
      JiraRecurringProposals recurring,AtlassianJiraReader jira) {
    this.automation=automation;this.policies=policies;this.recurring=recurring;this.jira=jira;
  }
  @Scheduled(fixedDelayString="${radpa.jira.recurring-delay-ms:300000}",initialDelay=60000)
  public void scan() {
    String actor=automation.actor();
    if(actor==null || !jira.configured() || policies.get(actor).improvementMode()!=JiraAssistancePolicies.Mode.AUTOMATIC) return;
    try { recurring.scan(jira,actor); }
    catch(RuntimeException failure) {
      org.slf4j.LoggerFactory.getLogger(getClass()).warn("Recurring Jira scan did not complete; pending results remain reviewable.");
    }
  }
}
