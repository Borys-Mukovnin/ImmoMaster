package de.immomaster.lease.internal;

import de.immomaster.lease.PartyRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import org.hibernate.envers.Audited;

/**
 * Lease party (Vertragspartei, F-10/F-12): a person on the lease, jointly liable, with a validity
 * period. The person belongs to masterdata and is referenced by ID only.
 */
@Entity
@Table(name = "lease_party")
@Audited
public class LeaseParty extends LeaseEntity {

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "lease_id", nullable = false, updatable = false)
  private Lease lease;

  @Column(name = "person_id", nullable = false)
  private Long personId;

  @Enumerated(EnumType.STRING)
  @Column(name = "party_role", nullable = false, length = 20)
  private PartyRole partyRole;

  @Column(name = "valid_from", nullable = false)
  private LocalDate validFrom;

  @Column(name = "valid_to")
  private LocalDate validTo;

  protected LeaseParty() {}

  public LeaseParty(Long personId, PartyRole partyRole, LocalDate validFrom, LocalDate validTo) {
    this.personId = personId;
    this.partyRole = partyRole;
    this.validFrom = validFrom;
    this.validTo = validTo;
  }

  void assignTo(Lease lease) {
    this.lease = lease;
  }

  /** Sets the last day as a party (F-12); the entry stays in the history. */
  void endOn(LocalDate validTo) {
    this.validTo = validTo;
  }

  /** Corrects a role that was entered wrong (F-12). For a role change there is a new entry. */
  void correctRole(PartyRole partyRole) {
    this.partyRole = partyRole;
  }

  public Lease getLease() {
    return lease;
  }

  public Long getPersonId() {
    return personId;
  }

  public PartyRole getPartyRole() {
    return partyRole;
  }

  public LocalDate getValidFrom() {
    return validFrom;
  }

  public LocalDate getValidTo() {
    return validTo;
  }
}
