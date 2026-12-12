package ir.riton.radpa.domain;

import java.util.List;

public record RecurringProposal(
    String id,
    String product,
    List<Source> sources,
    RecurringProposalState state,
    String jiraKey,
    boolean internalRecorded,
    boolean linksRecorded) {
  public record Source(String id, String key) {}
}
