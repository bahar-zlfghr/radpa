package ir.riton.radpa.integration.jira;

import ir.riton.radpa.application.JiraImporter;
import ir.riton.radpa.domain.ExplicitFields;
import ir.riton.radpa.domain.Ticket;
import ir.riton.radpa.domain.Workflow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Searches the archive locally. The model receives only derived categories and counts. */
@Component
public class JiraHistory {
  private static final Logger log = LoggerFactory.getLogger(JiraHistory.class);
  private static final long MAX_BYTES = 65_000_000;
  private static final Set<String> GENERAL = Set.of("خطا", "مشکل", "سامانه", "آزمایشی", "ساختگی",
      "نمونه", "شود", "باشد", "امکان", "ردپا", "آزمون");
  private static final Pattern POLITE = Pattern.compile("با سلام|با احترام|سپاس|خواهشمند|لطفا");
  private static final Pattern REQUEST = Pattern.compile("لطفا|بفرمایید|در صورت امکان|خواهشمند|اعلام کنید"
      + "|بفرستید|ارسال (کنید|شود|فرمایید)|مشخص کنید|نیاز است|[؟?]");
  private final JiraImporter importer;
  private final String configuredPath;
  private Index archive;

  public JiraHistory(JiraImporter importer, @Value("${radpa.jira.history-file:}") String configuredPath) {
    this.importer = importer;
    this.configuredPath = configuredPath;
  }

  public int indexedTickets() {
    return index().cases.size();
  }

  public Optional<Context> demoContext() {
    return context(new JiraCloudClient.IntakeIssue("1", "RADPA-999", "خطا هنگام ذخیره فاکتور فروش",
        "خطا رخ می‌دهد.", "new", "To Do", false, Set.of(), "", 0));
  }

  Optional<Context> context(JiraCloudClient.IntakeIssue issue) {
    var archive = index();
    var query = terms(issue.title() + " " + issue.description());
    var ranked = archive.cases.stream().map(entry -> {
      var overlap = new HashSet<>(entry.terms);
      overlap.retainAll(query);
      double score = overlap.stream().mapToDouble(term -> 1.0 / Math.sqrt(archive.frequency.get(term))).sum();
      return new Match(entry, overlap.size(), score);
    }).filter(match -> match.overlap >= 2 && !match.entry.questions.isEmpty())
        .sorted(Comparator.comparingDouble(Match::score).reversed()).limit(5).toList();
    if (ranked.isEmpty()) return Optional.empty();

    var draft = Ticket.create(issue.title(), issue.description(), "نامشخص", false, issue.createdAt());
    ExplicitFields.extract(draft);
    var support = new EnumMap<JiraQuestions, Integer>(JiraQuestions.class);
    for (Match match : ranked) {
      match.entry.questions.stream().filter(q -> !draft.fields.containsKey(q.field))
          .forEach(q -> support.merge(q, 1, Integer::sum));
    }
    if (support.isEmpty()) return Optional.empty();
    var signals = support.entrySet().stream()
        .sorted(Map.Entry.<JiraQuestions, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
        .map(item -> new Signal(item.getKey(), item.getValue())).toList();
    String normalized = Workflow.normalize(issue.title() + " " + issue.description());
    var topics = Arrays.stream(Topic.values()).filter(topic -> topic.matches(normalized)).toList();
    long formal = ranked.stream().filter(match -> match.entry.polite).count();
    return Optional.of(new Context(topics, signals, ranked.size(), formal * 2 >= ranked.size()));
  }

  private synchronized Index index() {
    if (archive != null) return archive;
    if (configuredPath.isBlank()) return archive = Index.EMPTY;
    try {
      var path = Path.of(configuredPath);
      if (!Files.isRegularFile(path) || Files.size(path) > MAX_BYTES) return archive = Index.EMPTY;
      var cases = new ArrayList<Case>();
      var frequency = new HashMap<String, Integer>();
      importer.visitHistory(Files.readString(path), entry -> {
        var terms = terms(entry.title() + " " + entry.description());
        var questions = EnumSet.noneOf(JiraQuestions.class);
        boolean polite = false;
        for (String reply : entry.comments()) {
          String normalized = Workflow.normalize(reply);
          polite |= POLITE.matcher(normalized).find();
          for (String sentence : normalized.split("(?<=[.؛!?؟\n])")) {
            if (REQUEST.matcher(sentence).find()) {
              Arrays.stream(JiraQuestions.values()).filter(q -> q.matches(sentence)).forEach(questions::add);
            }
          }
        }
        cases.add(new Case(Set.copyOf(terms), Set.copyOf(questions), polite));
        terms.forEach(term -> frequency.merge(term, 1, Integer::sum));
      });
      archive = new Index(List.copyOf(cases), Map.copyOf(frequency));
      log.info("Indexed {} Jira history records locally.", archive.cases.size());
    } catch (IOException | IllegalArgumentException e) {
      log.warn("Jira history could not be indexed ({}).", e.getClass().getSimpleName());
      archive = Index.EMPTY;
    }
    return archive;
  }

  private static Set<String> terms(String text) {
    var result = Workflow.tokens(text);
    result.removeAll(GENERAL);
    return result;
  }

  private record Case(Set<String> terms, Set<JiraQuestions> questions, boolean polite) {}
  private record Match(Case entry, int overlap, double score) {}
  private record Index(List<Case> cases, Map<String, Integer> frequency) {
    private static final Index EMPTY = new Index(List.of(), Map.of());
  }
  public record Signal(JiraQuestions question, int examples) {}
  public record Context(List<Topic> topics, List<Signal> questions, int relatedCases, boolean formal) {}

  public enum Topic {
    INVOICE("فاکتور|صورتحساب"), DRAFT("پیش نویس"), SAVE("ذخیره|ثبت"), REPORT("گزارش|خروجی"),
    PERMISSION("دسترسی|مجوز"), PAYMENT("پرداخت|تسویه"), COMMISSION("کارمزد"), INSURANCE("بیمه"),
    DISPLAY("نمایش|چاپ"), IMPORT("بارگذاری|درون ریزی"), PERFORMANCE("کندی|تاخیر");

    private final Pattern pattern;

    Topic(String words) {
      pattern = Pattern.compile(words);
    }

    boolean matches(String text) {
      return pattern.matcher(text).find();
    }
  }
}
