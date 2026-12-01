package de.immomaster.common.security;

/**
 * User roles (E-13, spec 3.3.1). Permissions per role are listed in docs/architecture/modules.md
 * ("Roles &amp; permissions") and enforced server-side.
 */
public enum Role {
  /** Administrator: everything, including users, parameters, import, deletion run and reopening. */
  ADMIN("Administrator"),
  /** Sachbearbeitung: edits master data, leases, ledger, costs and settlements. */
  CLERK("Sachbearbeitung"),
  /** Geschäftsführung: read-only access and reports. */
  MANAGEMENT("Geschäftsführung");

  private final String label;

  Role(String label) {
    this.label = label;
  }

  /**
   * Returns the German display name for the UI.
   *
   * @return label such as "Sachbearbeitung"
   */
  public String label() {
    return label;
  }

  /**
   * Returns the Spring Security authority for this role, e.g. {@code ROLE_ADMIN}, so that {@code
   * hasRole('ADMIN')} matches.
   *
   * @return the granted authority name
   */
  public String authority() {
    return "ROLE_" + name();
  }
}
