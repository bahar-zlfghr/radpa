package ir.riton.radpa.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class PageController {
  @GetMapping({"/", "/index.html"})
  String workspace() {
    return "workspace";
  }

  @GetMapping("/login.html")
  String signIn() {
    return "login";
  }
}
