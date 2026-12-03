package de.immomaster.costs.web;

import static org.hamcrest.Matchers.matchesRegex;

import java.util.regex.Pattern;
import org.hamcrest.Matcher;

/** HTML matchers shared by the costs page tests. */
final class PageMatchers {

  private PageMatchers() {}

  /**
   * Matches a page whose POST form with the given action carries the CSRF token. A plain "contains
   * _csrf" check is not enough: the logout form of the shared layout always has a token.
   */
  static Matcher<String> postFormWithCsrf(String action) {
    return matchesRegex(
        Pattern.compile(
            "(?s).*<form method=\"post\"[^>]*action=\""
                + Pattern.quote(action)
                + "\"(?:(?!</form>).)*name=\"_csrf\".*"));
  }
}
