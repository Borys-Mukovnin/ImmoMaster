package de.immomaster.ledger.web;

/** Chosen lease of a payment (UC-07 steps 2–3): form fields shared by recording and assigning. */
public class PaymentChoiceForm {

  private String choice;
  private String suggested;
  private String leaseQuery;
  private String fingerprint;

  /** Lease ID, {@link PaymentProposals#OPEN}, or null. */
  public String getChoice() {
    return choice;
  }

  public void setChoice(String choice) {
    this.choice = choice;
  }

  /** The lease IDs suggested when the page was shown, null before the first proposal. */
  public String getSuggested() {
    return suggested;
  }

  public void setSuggested(String suggested) {
    this.suggested = suggested;
  }

  /** Search text: lease number or tenant name. */
  public String getLeaseQuery() {
    return leaseQuery;
  }

  public void setLeaseQuery(String leaseQuery) {
    this.leaseQuery = leaseQuery;
  }

  /** The preview the clerk saw, see {@link PaymentProposals.Proposal#fingerprint()}. */
  public String getFingerprint() {
    return fingerprint;
  }

  public void setFingerprint(String fingerprint) {
    this.fingerprint = fingerprint;
  }
}
