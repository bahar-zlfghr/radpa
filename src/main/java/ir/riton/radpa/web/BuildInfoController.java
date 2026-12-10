package ir.riton.radpa.web;

import java.time.Instant;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/version")
public class BuildInfoController {
  private final ObjectProvider<BuildProperties> buildProperties;

  public BuildInfoController(ObjectProvider<BuildProperties> buildProperties) {
    this.buildProperties = buildProperties;
  }

  @GetMapping
  public VersionInfo version() {
    var build = buildProperties.getIfAvailable();
    if (build == null) return new VersionInfo("dev", "unknown", null);
    String revision = build.get("revision");
    return new VersionInfo(build.getVersion(), revision == null || revision.isBlank()
        ? "unknown" : revision, build.getTime());
  }

  public record VersionInfo(String version, String revision, Instant builtAt) {}
}
