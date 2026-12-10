package ir.riton.radpa.domain;

import java.util.*;

/** Extracts only explicitly labelled lines; unlabelled prose is never guessed. */
public final class ExplicitFields {
  private ExplicitFields() {}

  private static final Map<String, String> LABELS =
      Map.of(
          "username",
          "نام کاربری|شناسه کاربری|کاربر درگیر",
          "step",
          "مرحله بروز مشکل|مرحله رخداد",
          "occurredAt",
          "زمان رخداد|زمان خطا",
          "sample",
          "نمونه رخداد|شناسه نمونه|شناسه رکورد",
          "errorId",
          "شناسه خطا|کد خطا",
          "expected",
          "نتیجه مورد انتظار",
          "actual",
          "نتیجه مشاهده شده");
  private static final Set<String> UNKNOWN =
      Set.of("نامشخص", "نامعلوم", "ندارم", "نمی دانم", "اعلام نشده", "ارائه نشده", "?", "؟", "-");

  public static void extract(Ticket t) {
    extract(t.fields, t.analysisDescription());
  }

  public static void extract(Map<String, String> fields, String text) {
    for (var e : LABELS.entrySet()) {
      if (!fields.getOrDefault(e.getKey(), "").isBlank()) continue;
      var values = new LinkedHashSet<String>();
      for (var line : text.split("\\R")) {
        int colon = line.indexOf(':');
        int equals = line.indexOf('=');
        int separator = colon < 0 ? equals : equals < 0 ? colon : Math.min(colon, equals);
        if (separator < 0) continue;
        var label = Workflow.normalize(line.substring(0, separator)).trim();
        if (Arrays.stream(e.getValue().split("\\|"))
            .map(Workflow::normalize)
            .noneMatch(label::equals)) continue;
        var value = line.substring(separator + 1).trim();
        if (!value.isBlank()
            && value.length() <= 250
            && !value.contains("؛")
            && !value.contains(";")
            && !UNKNOWN.contains(Workflow.normalize(value))) values.add(value);
      }
      if (values.size() == 1) fields.put(e.getKey(), values.iterator().next());
    }
  }
}
