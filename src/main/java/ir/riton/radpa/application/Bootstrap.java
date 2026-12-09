package ir.riton.radpa.application;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class Bootstrap implements ApplicationRunner {
  private final RadpaService service;
  private final UserAdminService userAdminService;

  public Bootstrap(RadpaService service, UserAdminService userAdminService) {
    this.service = service;
    this.userAdminService = userAdminService;
  }

  @Override
  public void run(ApplicationArguments args) {
    userAdminService.seedDemoUsers();
    service.initialize();
    service.expireDue();
  }
}
