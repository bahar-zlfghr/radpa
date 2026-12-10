package ir.riton.radpa.web;

import ir.riton.radpa.application.JiraEventInbox;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
public final class JiraWebhookController {
  private final JiraEventInbox inbox;
  public JiraWebhookController(JiraEventInbox inbox) { this.inbox = inbox; }
  @PostMapping("/webhooks/jira")
  @ResponseStatus(HttpStatus.ACCEPTED)
  Map<String, Boolean> receive(HttpServletRequest request,
      @RequestHeader(value="X-Hub-Signature", required=false) String signature) throws IOException {
    // Bound the read before JSON parsing; the endpoint intentionally uses HMAC rather than a user session.
    byte[] body = request.getInputStream().readNBytes(1_048_577);
    if (body.length > 1_048_576) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
    return Map.of("accepted", true, "newEvent", inbox.accept(body, signature));
  }
}
