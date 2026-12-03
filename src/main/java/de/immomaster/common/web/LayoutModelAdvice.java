package de.immomaster.common.web;

import java.security.Principal;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Gives every page the data the shared layout needs, so controllers don't have to. */
@ControllerAdvice
class LayoutModelAdvice {

  /** The logged-in user for the header, or null if nobody is logged in. */
  @ModelAttribute("layoutUser")
  LayoutUser layoutUser(Principal principal) {
    return principal instanceof Authentication authentication
        ? LayoutUser.of(authentication)
        : null;
  }
}
