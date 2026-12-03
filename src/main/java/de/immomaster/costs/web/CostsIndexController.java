package de.immomaster.costs.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Entry page "Heizung &amp; Verbrauch" with links to its pages (F-33 to F-37). The entry page
 * "Kosten &amp; Belege" is the cost item list of {@link CostItemController}.
 */
@Controller
class CostsIndexController {

  @GetMapping("/costs/heating")
  String heating() {
    return "costs/heating";
  }
}
