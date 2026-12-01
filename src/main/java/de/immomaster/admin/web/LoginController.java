package de.immomaster.admin.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Login page (F-80). Authentication itself is handled by Spring Security's form login. */
@Controller
class LoginController {

  @GetMapping("/login")
  String login() {
    return "admin/login";
  }
}
