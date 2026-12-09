package ir.riton.radpa.web;

import ir.riton.radpa.application.*;
import ir.riton.radpa.domain.*;
import java.util.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
public class QualityController {
  private final KnowledgeReviewService reviews;
  private final EvaluationService evaluations;

  public QualityController(KnowledgeReviewService r, EvaluationService e) {
    reviews = r;
    evaluations = e;
  }

  @PostMapping("/knowledge/{id}/review")
  public Knowledge approve(@PathVariable String id, @RequestBody KnowledgeReviewService.Review r,
      HttpSession session) {
    var review = new KnowledgeReviewService.Review(r.version(), r.title(), r.problem(), r.module(),
        (String) session.getAttribute(SessionController.USERNAME), r.applicability(), r.matchTerms(),
        r.requirements(), r.fieldEvidence(), r.sourceQuote(), r.solution(), r.route());
    return reviews.approve(id, review);
  }

  public record Revoke(long version) {}

  @PostMapping("/knowledge/{id}/revoke")
  public Map<String, String> revoke(@PathVariable String id, @RequestBody Revoke r) {
    reviews.revoke(id, r.version);
    return Map.of("status", "revoked");
  }

  public record Batch(String label, List<EvaluationService.Case> cases) {}

  @PostMapping("/evaluations")
  public EvaluationRun evaluate(@RequestBody Batch b) {
    return evaluations.evaluate(b.label, b.cases);
  }

  @GetMapping("/evaluations")
  public List<EvaluationRun> evaluations() {
    return evaluations.list();
  }
}
