package ir.riton.radpa.domain;

public record TrainingSuggestion(
    String id,
    String issueKey,
    String ruleId,
    String body,
    String bodyHash,
    TrainingSuggestionState state,
    boolean internalRecorded,
    String sourceKey,
    String sourceQuote) {}
