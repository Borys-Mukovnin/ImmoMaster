package de.immomaster.lease.internal;

import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Generates lease numbers {@code V-<year of start>-<NNN>} (F-10,
 * docs/decisions/2026-12-03-lease-number-format.md): the next number after the highest one of the
 * year, at least three digits. Numbers in another format (e.g. imported, F-83) are ignored.
 */
@Component
class LeaseNumbers {

  /** First key of the advisory lock: "lease number per year" (second key: the year). */
  private static final int LOCK_NAMESPACE = 10_001;

  private static final Pattern GENERATED = Pattern.compile("^V-([0-9]{4})-[0-9]{1,9}$");

  private final EntityManager em;

  LeaseNumbers(EntityManager em) {
    this.em = em;
  }

  /**
   * Returns the next free number for a lease starting on the day. Concurrent callers of the same
   * year wait for each other until their transaction ends, so two leases never get the same number.
   *
   * @param startDate the lease start
   * @return e.g. {@code V-2025-014}
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public String next(LocalDate startDate) {
    int year = startDate.getYear();
    lockYear(year);
    String prefix = "V-" + year + "-";
    Number highest =
        (Number)
            em.createNativeQuery(
                    "SELECT COALESCE(MAX(CAST(substring(lease_number FROM :digits) AS INTEGER)), 0)"
                        + " FROM lease WHERE lease_number ~ :pattern")
                .setParameter("digits", "^" + prefix + "([0-9]{1,9})$")
                .setParameter("pattern", "^" + prefix + "[0-9]{1,9}$")
                .getSingleResult();
    return prefix + String.format("%03d", highest.intValue() + 1);
  }

  /**
   * Takes the same lock as {@link #next} before a given number in the generated format is checked
   * and stored (F-83 import), so a lease created at the same time can't get that number. Other
   * formats need no lock: they are never generated.
   *
   * @param leaseNumber the given number
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void reserve(String leaseNumber) {
    Matcher generated = GENERATED.matcher(leaseNumber);
    if (generated.matches()) {
      lockYear(Integer.parseInt(generated.group(1)));
    }
  }

  private void lockYear(int year) {
    em.createNativeQuery("SELECT 1 FROM pg_advisory_xact_lock(:namespace, :year)")
        .setParameter("namespace", LOCK_NAMESPACE)
        .setParameter("year", year)
        .getSingleResult();
  }
}
