package de.immomaster.ledger.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Placeholder behind the sidebar entry "Mietkonten" until the account list exists (F-23). */
@Controller
class LedgerIndexController {

  @GetMapping("/ledger")
  String index() {
    return "ledger/index";
  }
}
