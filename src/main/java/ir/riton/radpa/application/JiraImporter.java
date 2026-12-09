package ir.riton.radpa.application;

import ir.riton.radpa.domain.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/** Parses text only. Jsoup.parse never fetches resources or executes imported markup. */
@Component
public class JiraImporter {
  private static final Pattern KEY = Pattern.compile("\\[([^\\]]+)\\]");

  public List<Knowledge> parseHtml(String html, Set<String> existingKeys, long at) {
    var records = new ArrayList<Knowledge>();
    visit(html, existingKeys, (key, title, description, comments) -> {
      var k = new Knowledge();
      k.id = Model.id();
      k.title = truncate(title, 1000);
      k.problem = truncate(description, 10000);
      k.module = "";
      k.verified = false;
      k.solution = "";
      k.sourceKey = key;
      k.source = key + " · خروجی واردشده Jira";
      k.sourceQuote = truncate(String.join("\n\n", comments.stream().limit(5).toList()), 6000);
      k.createdAt = at - records.size();
      records.add(k);
    });
    return records;
  }

  public void visitHistory(String html, Consumer<HistoryEntry> visitor) {
    visit(html, Set.of(), (key, title, description, comments) ->
        visitor.accept(new HistoryEntry(title, description, comments)));
  }

  public record HistoryEntry(String title, String description, List<String> comments) {}

  private interface Visitor {
    void accept(String key, String title, String description, List<String> comments);
  }

  private void visit(String html, Set<String> existingKeys, Visitor visitor) {
    if (html.length() > 65_000_000)
      throw new IllegalArgumentException("حجم فایل بیش از حد مجاز است.");
    var doc = Jsoup.parse(html);
    doc.select("script,style,iframe,object").remove();
    var heads = doc.select("h3.formtitle");
    if (heads.isEmpty())
      throw new IllegalArgumentException("قالب خروجی HTML کامل Jira شناخته نشد.");
    var seen = new HashSet<>(existingKeys);
    for (var h : heads) {
      var m = KEY.matcher(h.text());
      if (!m.find()) continue;
      var key = m.group(1);
      if (key.length() > 255 || !seen.add(key)) continue;
      var table = h.closest("table");
      Element el = (table == null ? h : table).nextElementSibling();
      String description = "";
      var comments = new ArrayList<String>();
      while (el != null && !el.is("hr.fullcontent") && el.selectFirst("h3.formtitle") == null) {
        var desc = el.selectFirst("#descriptionArea");
        if (desc != null) description = desc.text();
        for (var c : el.select("[id^=comment-body-]"))
          comments.add(c.text());
        el = el.nextElementSibling();
      }
      String title = KEY.matcher(h.text()).replaceFirst("").trim();
      visitor.accept(key, title.isBlank() ? key : title, description, comments);
    }
  }

  private String truncate(String s, int max) {
    return s.length() > max ? s.substring(0, max) : s;
  }
}
