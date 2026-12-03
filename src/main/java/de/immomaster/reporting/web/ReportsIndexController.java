package de.immomaster.reporting.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Entry page "Berichte" with links to the reports (F-61, F-62). */
@Controller
class ReportsIndexController {

  @GetMapping("/reports")
  String index() {
    return "reporting/index";
  }
}
