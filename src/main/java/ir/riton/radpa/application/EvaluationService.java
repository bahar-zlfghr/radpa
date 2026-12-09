package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvaluationService {
  public record Case(
      String title,
      String description,
      String module,
      boolean urgent,
      boolean allowSynthetic,
      Map<String, String> fields,
      String heldOutSourceId,
      List<String> expectedQuestions,
      String expectedPhase) {}

  private final KnowledgeRepository knowledge;
  private final EvaluationRepository reports;
  private final ObjectMapper mapper;

  public EvaluationService(KnowledgeRepository k, EvaluationRepository r, ObjectMapper m) {
    knowledge = k;
    reports = r;
    mapper = m;
  }

  @Transactional
  public EvaluationRun evaluate(String label, List<Case> cases) {
    if (label == null
        || label.isBlank()
        || label.length() > 200
        || cases == null
        || cases.isEmpty()
        || cases.size() > 50)
      throw new IllegalArgumentException("عنوان و یک تا پنجاه مورد آزمون وارد کنید.");
    var corpus = knowledge.findAllByOrderByCreatedAtDesc();
    var results = new ArrayList<Map<String, Object>>();
    int tp = 0, fp = 0, fn = 0, exact = 0, phaseCorrect = 0;
    var engine = new Workflow();
    for (var c : cases) {
      if (c == null
          || c.title == null
          || c.title.isBlank()
          || c.title.length() > 180
          || c.description == null
          || c.description.length() > 6000
          || c.module == null
          || c.module.length() > 100
          || c.expectedQuestions == null
          || c.expectedQuestions.stream().anyMatch(k -> !Model.FIELD_LABELS.containsKey(k))
          || c.expectedPhase == null
          || !Set.of("waiting", "ready", "support").contains(c.expectedPhase))
        throw new IllegalArgumentException("عنوان، متن و پاسخ مرجع هر مورد را بررسی کنید.");
      if (c.fields != null
          && (c.fields.size() > 7
              || c.fields.entrySet().stream()
                  .anyMatch(
                      e ->
                          !Model.FIELD_LABELS.containsKey(e.getKey())
                              || e.getValue() == null
                              || e.getValue().length() > 6000)))
        throw new IllegalArgumentException("اطلاعات موجود در تیکت نامعتبر است.");
      var t = Ticket.create(c.title, c.description, c.module, c.urgent, System.currentTimeMillis());
      if (c.fields != null) t.fields.putAll(c.fields);
      // Gold labels never enter Ticket or Workflow. Exclude held-out origin and its curated
      // derivatives.
      var allowed =
          corpus.stream()
              .filter(k -> c.allowSynthetic || !k.synthetic)
              .filter(
                  k ->
                      c.heldOutSourceId == null
                          || (!c.heldOutSourceId.equals(k.id)
                              && !c.heldOutSourceId.equals(k.originId)))
              .toList();
      engine.analyze(t, allowed, 30, System.currentTimeMillis());
      var predicted = new LinkedHashSet<>(t.requested);
      var expected = new LinkedHashSet<>(c.expectedQuestions);
      var correct = new LinkedHashSet<>(predicted);
      correct.retainAll(expected);
      var extra = new LinkedHashSet<>(predicted);
      extra.removeAll(expected);
      var missed = new LinkedHashSet<>(expected);
      missed.removeAll(predicted);
      tp += correct.size();
      fp += extra.size();
      fn += missed.size();
      if (predicted.equals(expected)) exact++;
      if (t.phase.equals(c.expectedPhase)) phaseCorrect++;
      var result = new LinkedHashMap<String, Object>();
      result.put("input", c);
      result.put("predictedQuestions", predicted);
      result.put("phase", t.phase);
      result.put("extra", extra);
      result.put("missed", missed);
      result.put("evidence", t.evidence);
      results.add(result);
    }
    var metrics = new LinkedHashMap<String, Object>();
    metrics.put("cases", cases.size());
    metrics.put("correctQuestions", tp);
    metrics.put("unnecessaryQuestions", fp);
    metrics.put("missedQuestions", fn);
    metrics.put("exactQuestionSets", exact);
    metrics.put("correctPhases", phaseCorrect);
    metrics.put("precision", tp + fp == 0 ? null : (double) tp / (tp + fp));
    metrics.put("recall", tp + fn == 0 ? null : (double) tp / (tp + fn));
    var r = new EvaluationRun();
    r.id = Model.id();
    r.label = label.trim();
    r.createdAt = System.currentTimeMillis();
    r.report = new LinkedHashMap<>();
    r.report.put("metrics", metrics);
    r.report.put("results", results);
    r.report.put(
        "limitation",
        "پاسخ مرجع توسط کاربر ثبت شده است. این ارزیابی، منفعت زمانی، کیفیت مدل زبانی یا استقلال"
            + " واقعی نمونه‌ها را به‌تنهایی اثبات نمی‌کند.");
    try {
      r.knowledgeFingerprint =
          HexFormat.of()
              .formatHex(
                  MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(corpus)));
    } catch (Exception ex) {
      throw new IllegalStateException("Cannot fingerprint knowledge", ex);
    }
    return reports.saveAndFlush(r);
  }

  @Transactional(readOnly = true)
  public List<EvaluationRun> list() {
    return reports.findAllByOrderByCreatedAtDesc();
  }
}
