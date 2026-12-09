package ir.riton.radpa.integration.jira;

import ir.riton.radpa.domain.Workflow;
import java.util.Objects;
import java.util.regex.Pattern;

/** A short Persian clarification that can be stored or sent to a synthetic Jira issue. */
public record JiraReply(String text) {
  private static final Pattern CHARACTERS =
      Pattern.compile("[\\p{IsArabic}\\u064b-\\u065f \\u200c\\u200d.،؛؟!«»()\\-]+");
  private static final Pattern RESTRICTED =
      Pattern.compile("[\\p{N}\\p{Cc}\\p{Cf}]|رمز|توکن|اعتبارنامه|کاربری|مشتری|ایمیل|پیوست|تصویر|گذرواژه"
          + "|تلفن|موبایل|شماره ملی|شناسه|نشانی|شماره حساب|شماره کارت|کد ملی|لاگ|پیوند|نشست");

  public JiraReply {
    text = Objects.requireNonNull(text).strip();
    if (text.length() < 15 || text.length() > 320 || !text.endsWith("؟")
        || !CHARACTERS.matcher(text).matches() || RESTRICTED.matcher(Workflow.normalize(text)).find()) {
      throw new IllegalArgumentException("Invalid generated Jira clarification.");
    }
  }

  public String comment() {
    return JiraQuestions.comment(text);
  }
}
