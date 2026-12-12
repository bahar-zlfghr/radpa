package ir.riton.radpa.domain;

import java.util.List;

public record TrainingRule(
    String id,
    String product,
    List<String> terms,
    String sourceKey,
    String sourceQuote,
    String guidance,
    String approvedBy,
    long approvedAt,
    boolean active) {}
