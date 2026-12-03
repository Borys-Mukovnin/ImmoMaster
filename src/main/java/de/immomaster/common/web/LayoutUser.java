package de.immomaster.common.web;

import de.immomaster.common.security.NamedPrincipal;
import de.immomaster.common.security.Role;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;

/**
 * The logged-in user as shown in the page header (spec 3.5, figures 7 to 9).
 *
 * @param name display name, or the login if there is none
 * @param initials one or two capital letters for the avatar
 * @param roleLabel German role name, empty without a known role
 */
public record LayoutUser(String name, String initials, String roleLabel) {

  static LayoutUser of(Authentication authentication) {
    String name =
        authentication.getPrincipal() instanceof NamedPrincipal principal
            ? principal.displayName()
            : authentication.getName();
    return new LayoutUser(name, initials(name), roleLabel(authentication));
  }

  private static String initials(String name) {
    String[] words = name.strip().split("\\s+");
    String first = firstLetter(words[0]);
    String last = words.length > 1 ? firstLetter(words[words.length - 1]) : "";
    return (first + last).toUpperCase(Locale.GERMAN);
  }

  private static String firstLetter(String word) {
    return word.isEmpty() ? "" : word.substring(0, word.offsetByCodePoints(0, 1));
  }

  private static String roleLabel(Authentication authentication) {
    var authorities =
        authentication.getAuthorities().stream()
            .map(GrantedAuthority::getAuthority)
            .collect(Collectors.toSet());
    return Arrays.stream(Role.values())
        .filter(role -> authorities.contains(role.authority()))
        .map(Role::label)
        .findFirst()
        .orElse("");
  }
}
