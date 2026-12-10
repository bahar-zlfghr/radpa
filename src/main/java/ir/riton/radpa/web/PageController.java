package ir.riton.radpa.web;

import ir.riton.radpa.i18n.ScenarioMessages;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
class PageController {
  @GetMapping({"/", "/index.html"})
  String workspace(Model model) {
    model.addAttribute("workspaceMessages", ScenarioMessages.workspace());
    return "workspace";
  }

  @GetMapping("/login.html")
  String signIn() {
    return "login";
  }
}
