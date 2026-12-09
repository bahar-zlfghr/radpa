package ir.riton.radpa.integration.jira;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import ir.riton.radpa.application.JiraImporter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JiraHistoryTest {
  @TempDir Path temp;

  @Test
  void derivesSignalsFromHistoricalRepliesWithoutExportingIssueText() throws Exception {
    Path file = temp.resolve("history.html");
    Files.writeString(file, """
        <table><tr><td><h3 class="formtitle">[PRIVATE-77] خطای ذخیره فاکتور فروش</h3></td></tr></table>
        <div id="descriptionArea">ذخیره فاکتور فروش با خطا همراه است. private@example.org</div>
        <div id="comment-body-1">لطفا مراحل بازتولید را اعلام کنید.</div>
        <div id="comment-body-2">یادداشت اول</div><div id="comment-body-3">یادداشت دوم</div>
        <div id="comment-body-4">یادداشت سوم</div><div id="comment-body-5">یادداشت چهارم</div>
        <div id="comment-body-6">لطفا زمان رخداد را اعلام کنید.</div>
        <hr class="fullcontent">
        """);
    var history = new JiraHistory(new JiraImporter(), file.toString());
    assertThat(history.indexedTickets()).isEqualTo(1);
    var match = history.demoContext().orElseThrow();
    assertThat(match.questions()).extracting(JiraHistory.Signal::question)
        .contains(JiraQuestions.STEP, JiraQuestions.OCCURRED_AT);
    assertThat(new ObjectMapper().writeValueAsString(match)).contains("INVOICE")
        .doesNotContain("private@example.org", "PRIVATE-77", "لطفا مراحل");
    assertThat(history.context(new JiraCloudClient.IntakeIssue("2", "RADPA-2", "بارگذاری",
        "خطا رخ می‌دهد.", "new", "To Do", false, Set.of(), "", 0))).isEmpty();
  }

  @Test
  void blocksIdentifierAndCredentialRequests() {
    assertThatThrownBy(() -> new JiraReply("لطفاً رمز عبور نمونه را برای بررسی اعلام می‌کنید؟"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new JiraReply("در مورد فاکتور ۱۲۳ لطفاً چه چیزی مشاهده کردید؟"))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
