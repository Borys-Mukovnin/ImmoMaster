package de.immomaster.admin.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * The application address itself leads to the dashboard (spec 3.5). Without this, a user who opens
 * it and logs in is sent back to {@code /} by Spring Security and sees a 404 page.
 */
@Controller
class HomeController {

  @GetMapping("/")
  String home() {
    return "redirect:/dashboard";
  }
}
