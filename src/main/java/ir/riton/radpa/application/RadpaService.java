package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.io.IOException;
import java.util.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RadpaService {
  private final TicketRepository tickets;
  private final KnowledgeRepository knowledge;
  private final SettingsRepository settings;
  private final ObjectMapper mapper;
  private final ImportGuardRepository importGuard;
  private final JiraImporter importer;
  @jakarta.persistence.PersistenceContext private jakarta.persistence.EntityManager entityManager;
  private final Workflow workflow = new Workflow();

  public RadpaService(
      TicketRepository t,
      KnowledgeRepository k,
      SettingsRepository s,
      ObjectMapper m,
      ImportGuardRepository guard,
      JiraImporter importer) {
    tickets = t;
    knowledge = k;
    settings = s;
    mapper = m;
    importGuard = guard;
    this.importer = importer;
  }

  public record State(
      int version,
      List<Ticket> tickets,
      List<Knowledge> knowledge,
      Map<String, Integer> settings,
      long offset,
      long serverTime) {}

  @Transactional(readOnly = true)
  public State snapshot() {
    var s = settings.findById(1).orElseThrow();
    return new State(
        2,
        tickets.findAllByOrderByCreatedAtDesc(),
        knowledge.findAllByOrderByCreatedAtDesc(),
        Map.of("waitMinutes", s.waitMinutes),
        s.timeOffset,
        System.currentTimeMillis());
  }

  private Settings lock() {
    return settings.lockSettings().orElseThrow();
  }

  private long now(Settings s) {
    return Math.addExact(System.currentTimeMillis(), s.timeOffset);
  }

  private Ticket ticket(String id, long version) {
    var t =
        tickets
            .lockById(id)
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "تیکت پیدا نشد."));
    if (t.version != version)
      throw new ResponseStatusException(
          HttpStatus.CONFLICT, "تیکت تغییر کرده است؛ صفحه را تازه‌سازی و دوباره تلاش کنید.");
    return t;
  }

  @Transactional
  public String create(String title, String description, String module, boolean urgent) {
    var s = lock();
    var t = Ticket.create(title, description, module, urgent, now(s));
    t.audit("درخواست در محیط نمونه ثبت شد.", now(s), "human");
    workflow.analyze(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, now(s));
    tickets.save(t);
    return t.id;
  }

  @Transactional
  public void command(
      String id,
      long version,
      String command,
      String text,
      Map<String, String> fields,
      String cause,
      String solution,
      List<String> required,
      String route) {
    var s = lock();
    var t = ticket(id, version);
    long at = now(s);
    switch (command) {
      case "analyze" ->
          workflow.analyze(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
      case "start" -> workflow.start(t, at);
      case "handover" -> workflow.handover(t, at);
      case "reply" -> {
        workflow.reply(t, text, fields, at);
        workflow.analyze(t, knowledge.findAllByOrderByCreatedAtDesc(), s.waitMinutes, at);
      }
      case "resolve" -> knowledge.save(workflow.resolve(t, cause, solution, required, route, at));
      default -> throw new IllegalArgumentException("عملیات نامعتبر است.");
    }
    tickets.flush();
  }

  @Transactional
  public void configure(int minutes) {
    var s = lock();
    s.waitMinutes = minutes;
  }

  @Transactional
  public int expireDue() {
    var s = settings.lockSettings().orElse(null);
    if (s == null) return 0;
    return expireAt(now(s));
  }

  private int expireAt(long at) {
    int count = 0;
    for (var t : tickets.findByPhaseAndDeadlineLessThanEqual("waiting", at))
      if (workflow.expire(t, at)) count++;
    return count;
  }

  @Transactional
  public void advance() {
    var s = lock();
    s.timeOffset = Math.addExact(s.timeOffset, (s.waitMinutes + 1) * 60000L);
    expireAt(now(s));
  }

  @Transactional
  public void initialize() {
    if (settings.existsById(1)) return;
    settings.saveAndFlush(new Settings());
    seed();
  }

  @Transactional
  public void reset() {
    importGuard.lockImport().orElseThrow();
    lock();
    tickets.deleteAllInBatch();
    knowledge.deleteAllInBatch();
    var s = settings.findById(1).orElseThrow();
    s.waitMinutes = 30;
    s.timeOffset = 0;
    seed();
  }

  private void seed() {
    try (var in = new ClassPathResource("seed.json").getInputStream()) {
      var seed = mapper.readTree(in);
      long at = System.currentTimeMillis();
      int i = 0;
      for (var n : seed.get("tickets")) {
        var t = mapper.treeToValue(n, Ticket.class);
        t.id = Model.id();
        t.key = "DEMO-" + t.id.substring(0, 8).toUpperCase(Locale.ROOT);
        t.createdAt = at - i++;
        t.events.clear();
        t.audit("تیکت آموزشی ساختگی برای مرور سناریو آماده شد.", at, "internal");
        tickets.save(t);
      }
      for (var n : seed.get("knowledge")) {
        var k = mapper.treeToValue(n, Knowledge.class);
        k.createdAt = at - i++;
        knowledge.save(k);
      }
    } catch (IOException ex) {
      throw new IllegalStateException("Cannot load synthetic seed", ex);
    }
  }

  @Transactional
  public int importHtml(String html) {
    // Never hold RADPA_SETTINGS while parsing or persisting history.
    importGuard.lockImport().orElseThrow();
    var s = settings.findById(1).orElseThrow();
    var records = importer.parseHtml(html, new HashSet<>(knowledge.findSourceKeys()), now(s));
    int count = 0;
    for (var record : records) {
      entityManager.persist(record);
      if (++count % 100 == 0) {
        entityManager.flush();
        entityManager.clear();
      }
    }
    entityManager.flush();
    return count;
  }
}
