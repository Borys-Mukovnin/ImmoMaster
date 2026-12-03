package de.immomaster.lease;

/**
 * The input field a rejected lease import refers to (F-83), so the CSV import can name file, row
 * and column. The CSV column of each field is given in spec 5.1 ({@code vertraege.csv}, {@code
 * konditionen.csv}).
 */
public enum LeaseImportField {
  /** {@code vertraege.csv: vertragsnr}. */
  LEASE_NUMBER,
  /** {@code vertraege.csv: vertragsart}. */
  LEASE_TYPE,
  /** {@code vertraege.csv: beginn}. */
  START_DATE,
  /** {@code vertraege.csv: ende}. */
  END_DATE,
  /** {@code vertraege.csv: kuendigungsfrist_monate}. */
  NOTICE_PERIOD,
  /** {@code vertraege.csv: parteien}. */
  PARTIES,
  /** {@code vertraege.csv: einheiten}. */
  LEASE_UNITS,
  /** {@code konditionen.csv: gueltig_ab}. */
  VALID_FROM,
  /** {@code konditionen.csv: personen_haushalt}. */
  HOUSEHOLD_SIZE,
  /** {@code konditionen.csv: kaltmiete}. */
  BASE_RENT,
  /** {@code konditionen.csv: zusatzmiete}. */
  ADDITIONAL_RENT,
  /** {@code konditionen.csv: vz_betriebskosten, vz_heizkosten, vz_hausstrom_wasser}. */
  PREPAYMENTS
}
