package de.immomaster.settlement.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Placeholder behind the sidebar entry "Abrechnung" until the settlement wizard exists (F-40). */
@Controller
class SettlementIndexController {

  @GetMapping("/settlements")
  String index() {
    return "settlement/index";
  }
}
