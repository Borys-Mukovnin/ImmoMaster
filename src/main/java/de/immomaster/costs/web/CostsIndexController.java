package de.immomaster.costs.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Entry pages of the costs module with links to its pages (F-30 to F-37). */
@Controller
class CostsIndexController {

  @GetMapping("/costs")
  String costs() {
    return "costs/index";
  }

  @GetMapping("/costs/heating")
  String heating() {
    return "costs/heating";
  }
}
