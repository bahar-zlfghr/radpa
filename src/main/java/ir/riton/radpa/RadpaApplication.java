package ir.riton.radpa;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RadpaApplication {
  public static void main(String[] args) {
    SpringApplication.run(RadpaApplication.class, args);
  }
}
