package de.immomaster.masterdata.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * Placeholder pages behind the sidebar entries of master data. Each one is replaced by the real
 * list (F-01, F-02, F-04) under the same URL.
 */
@Controller
class MasterDataIndexController {

  @GetMapping("/properties")
  String properties(Model model) {
    return placeholder(model, "properties", "Liegenschaften");
  }

  @GetMapping("/units")
  String units(Model model) {
    return placeholder(model, "units", "Mieteinheiten");
  }

  @GetMapping("/persons")
  String persons(Model model) {
    return placeholder(model, "persons", "Personen");
  }

  private static String placeholder(Model model, String area, String heading) {
    model.addAttribute("area", area);
    model.addAttribute("areaHeading", heading);
    return "masterdata/index";
  }
}
