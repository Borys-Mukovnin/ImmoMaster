package de.immomaster.lease.web;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/** Placeholder behind the sidebar entry "Mietverträge" until the lease list exists. */
@Controller
class LeaseIndexController {

  @GetMapping("/leases")
  String index() {
    return "lease/index";
  }
}
