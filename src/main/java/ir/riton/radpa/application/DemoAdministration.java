package ir.riton.radpa.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.domain.*;
import ir.riton.radpa.persistence.*;
import java.io.IOException;
import java.util.Locale;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Synthetic data administration only; live Jira is never called from this component. */
@Service
public class DemoAdministration {
  private final TicketRepository tickets;
  private final KnowledgeRepository knowledge;
  private final SettingsRepository settings;
  private final ImportGuardRepository importGuard;
  private final ObjectMapper mapper;
  private final JiraSourceCache sources;
  private final TicketDeadlines deadlines;

  public DemoAdministration(
      TicketRepository tickets,
      KnowledgeRepository knowledge,
      SettingsRepository settings,
      ImportGuardRepository importGuard,
      ObjectMapper mapper,
      JiraSourceCache sources,
      TicketDeadlines deadlines) {
    this.tickets = tickets;
    this.knowledge = knowledge;
    this.settings = settings;
    this.importGuard = importGuard;
    this.mapper = mapper;
    this.sources = sources;
    this.deadlines = deadlines;
  }

  private Settings lock() {
    return settings.lockSettings().orElseThrow();
  }

  private long now(Settings config) {
    return Math.addExact(System.currentTimeMillis(), config.timeOffset);
  }

  @Transactional
  public void advance() {
    var s = lock();
    s.timeOffset = Math.addExact(s.timeOffset, (s.waitMinutes + 1) * 60000L);
    deadlines.expireAt(now(s));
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
    sources.clear();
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
}
