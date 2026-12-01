package de.immomaster.admin.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Placeholder entry page of the admin area; only ADMIN may open {@code /admin/**}. */
@Controller
class AdminController {

  @GetMapping("/admin")
  String index() {
    return "admin/index";
  }
}
