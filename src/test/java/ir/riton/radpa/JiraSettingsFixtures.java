package ir.riton.radpa;

import ir.riton.radpa.configuration.JiraProcessingProperties;
import java.util.*;
import org.springframework.boot.context.properties.bind.*;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

public final class JiraSettingsFixtures {
  public static JiraProcessingProperties bind(Map<String, Object> settings) {
    var values = new HashMap<String, Object>();
    settings.forEach((key, value) -> values.put("radpa.jira." + key, value));
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("radpa.jira", Bindable.of(JiraProcessingProperties.class));
  }
}
