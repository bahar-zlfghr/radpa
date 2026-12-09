package ir.riton.radpa.application;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class Bootstrap implements ApplicationRunner {
  private final RadpaService service;

  public Bootstrap(RadpaService service) {
    this.service = service;
  }

  @Override
  public void run(ApplicationArguments args) {
    service.initialize();
    service.expireDue();
  }
}
