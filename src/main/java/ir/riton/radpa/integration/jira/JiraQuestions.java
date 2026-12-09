package ir.riton.radpa.integration.jira;

import java.util.regex.Pattern;

/** Non-identifying categories recognized in historical requests. */
public enum JiraQuestions {
  OCCURRED_AT("occurredAt", "ساعت|زمان (وقوع|رخداد|خطا)|چه زمانی"),
  SAMPLE("sample", "نمونه|مصداق|مثال"),
  STEP("step", "مرحله|مراحل|بازتولید|باز تولید|مسیر|نحوه|چگونگی|چه زمانی"),
  ERROR_ID("errorId", "کد خطا|شناسه خطا"),
  EXPECTED("expected", "مورد انتظار|چه.*انتظار|باید.*نمایش"),
  ACTUAL("actual", "پیام خطا|متن خطا|نتیجه|خروجی|چه خطایی|مشاهده می");

  private static final String PREFIX = "پیگیری آزمایشی ردپا · ";
  final String field;
  private final Pattern pattern;

  JiraQuestions(String field, String pattern) {
    this.field = field;
    this.pattern = Pattern.compile(pattern);
  }

  boolean matches(String sentence) {
    return pattern.matcher(sentence).find();
  }

  static String comment(String generatedText) {
    return PREFIX + generatedText;
  }

  static boolean isAutomationComment(String text) {
    return text.startsWith(PREFIX);
  }
}
