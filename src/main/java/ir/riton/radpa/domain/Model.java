package ir.riton.radpa.domain;

import java.util.*;

public final class Model {
  private Model() {}

  public static final Map<String, String> FIELD_LABELS;

  static {
    var fields = new LinkedHashMap<String, String>();
    fields.put("username", "شناسه کاربری");
    fields.put("step", "مرحله بروز مشکل");
    fields.put("occurredAt", "زمان رخداد");
    fields.put("expected", "نتیجه مورد انتظار");
    fields.put("actual", "نتیجه مشاهده‌شده");
    fields.put("sample", "نمونه رخداد (شناسه رکورد یا سند)");
    fields.put("errorId", "شناسه خطا");
    FIELD_LABELS = Collections.unmodifiableMap(fields);
  }

  public record Comment(
      String id, String author, String kind, String text, long at, List<String> evidenceIds) {}

  public record Event(String id, String text, long at, String kind) {}

  public record Evidence(
      String id,
      String title,
      String source,
      String quote,
      String solution,
      boolean verified,
      double score) {}

  public record Suggestion(String text, List<Evidence> evidence, long at) {}

  public static String id() {
    return UUID.randomUUID().toString();
  }
}
