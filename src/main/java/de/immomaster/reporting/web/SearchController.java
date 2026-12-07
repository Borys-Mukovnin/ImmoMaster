package de.immomaster.reporting.web;

import de.immomaster.reporting.internal.GlobalSearch;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Results of the global search in the header (3.5): persons, leases and units. */
@Controller
@PreAuthorize("hasAnyRole('ADMIN', 'CLERK', 'MANAGEMENT')")
class SearchController {

  /** Longer input is cut, so a pasted text can't make the queries expensive. */
  static final int MAX_QUERY_LENGTH = 100;

  private final GlobalSearch search;

  SearchController(GlobalSearch search) {
    this.search = search;
  }

  @GetMapping("/search")
  String search(@RequestParam(defaultValue = "") String q, Model model) {
    String query = q.strip();
    if (query.length() > MAX_QUERY_LENGTH) {
      query = query.substring(0, MAX_QUERY_LENGTH);
    }
    model.addAttribute("q", query);
    model.addAttribute("result", query.isEmpty() ? null : search.search(query));
    model.addAttribute("maxHits", GlobalSearch.MAX_HITS);
    return "reporting/search";
  }
}
