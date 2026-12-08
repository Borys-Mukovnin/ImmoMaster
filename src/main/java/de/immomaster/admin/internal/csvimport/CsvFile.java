package de.immomaster.admin.internal.csvimport;

import java.util.List;

/** The master data files of S-04 (spec 5.1) with their columns. */
enum CsvFile {
  PROPERTIES(
      "liegenschaften.csv",
      List.of("liegenschaft_kuerzel", "bezeichnung", "strasse", "plz", "ort"),
      List.of(
          "liegenschaft_kuerzel",
          "bezeichnung",
          "strasse",
          "plz",
          "ort",
          "iban_mietkonto",
          "bic",
          "unterzeichner",
          "brennstoff",
          "anteil_verbrauch_heizung")),
  RENTAL_UNITS(
      "einheiten.csv",
      List.of("liegenschaft_kuerzel", "einheit_kuerzel", "typ", "lage"),
      List.of(
          "liegenschaft_kuerzel",
          "einheit_kuerzel",
          "typ",
          "lage",
          "wohnflaeche_qm",
          "vermietbar_ab")),
  PERSONS(
      "personen.csv",
      List.of("personennr", "anrede", "vorname", "nachname"),
      List.of(
          "personennr",
          "anrede",
          "vorname",
          "nachname",
          "geburtsdatum",
          "telefon",
          "mobil",
          "email",
          "strasse",
          "plz",
          "ort",
          "iban",
          "bic",
          "lastschrift")),
  LEASES(
      "vertraege.csv",
      List.of("vertragsnr", "vertragsart", "beginn", "parteien", "einheiten"),
      List.of(
          "vertragsnr",
          "vertragsart",
          "beginn",
          "ende",
          "kuendigungsfrist_monate",
          "parteien",
          "einheiten",
          // not in spec 5.1: names the property of ambiguous unit codes (decision 2026-12-04)
          "liegenschaft_kuerzel")),
  CONDITIONS(
      "konditionen.csv",
      List.of("vertragsnr", "gueltig_ab", "personen_haushalt", "kaltmiete"),
      List.of(
          "vertragsnr",
          "gueltig_ab",
          "personen_haushalt",
          "kaltmiete",
          "zusatzmiete",
          "vz_betriebskosten",
          "vz_heizkosten",
          "vz_hausstrom_wasser"));

  private final String fileName;
  private final List<String> requiredColumns;
  private final List<String> columns;

  CsvFile(String fileName, List<String> requiredColumns, List<String> columns) {
    this.fileName = fileName;
    this.requiredColumns = requiredColumns;
    this.columns = columns;
  }

  String fileName() {
    return fileName;
  }

  /** Columns the header must contain: the required ones, bold in spec 5.1 (PDF p. 52). */
  List<String> requiredColumns() {
    return requiredColumns;
  }

  /** All known columns, in the order of spec 5.1. */
  List<String> columns() {
    return columns;
  }
}
