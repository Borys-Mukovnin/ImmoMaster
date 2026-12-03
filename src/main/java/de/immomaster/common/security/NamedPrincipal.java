package de.immomaster.common.security;

/**
 * Logged-in user with a display name for the page header (spec 3.5). Implemented by the principal
 * that admin creates at login, so pages can show the name without access to admin.
 */
public interface NamedPrincipal {

  /**
   * Returns the name shown in the user interface.
   *
   * @return the person's name, or the login if no name is recorded
   */
  String displayName();
}
