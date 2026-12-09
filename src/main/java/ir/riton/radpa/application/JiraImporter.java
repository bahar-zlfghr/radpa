package ir.riton.radpa.application;

import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.springframework.stereotype.Component;

/** Parses text only. Jsoup.parse never fetches resources or executes the historical markup. */
@Component
public class JiraImporter {
  private static final Pattern KEY = Pattern.compile("\\[([^\\]]+)\\]");

  public void visitHistory(String html, Consumer<HistoryEntry> visitor) {
    if (html.length() > 65_000_000)
      throw new IllegalArgumentException("حجم فایل بیش از حد مجاز است.");
    var doc = Jsoup.parse(html);
    doc.select("script,style,iframe,object").remove();
    var heads = doc.select("h3.formtitle");
    if (heads.isEmpty())
      throw new IllegalArgumentException("قالب خروجی HTML کامل Jira شناخته نشد.");
    var seen = new HashSet<String>();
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
      visitor.accept(new HistoryEntry(title.isBlank() ? key : title, description, List.copyOf(comments)));
    }
  }

  public record HistoryEntry(String title, String description, List<String> comments) {}
}
