package de.immomaster.admin.internal.csvimport;

import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

/**
 * A CSV file of the master data import read by the format of S-04: UTF-8 with or without BOM,
 * semicolon, header row. The header is row 1, so the first data row is row 2 (T-27). Empty lines
 * count as rows but are skipped.
 */
final class CsvTable {

  private static final CSVFormat FORMAT =
      CSVFormat.DEFAULT.builder().setDelimiter(';').setIgnoreEmptyLines(false).get();

  /** One data row. */
  record Row(int number, List<String> values) {}

  private final Map<String, Integer> columns;
  private final List<Row> rows;

  private CsvTable(Map<String, Integer> columns, List<Row> rows) {
    this.columns = columns;
    this.rows = rows;
  }

  /**
   * Reads a file and checks its header. Problems are added to {@code errors}.
   *
   * @param file the file and its columns
   * @param content the bytes
   * @param errors the error log
   * @return the table, or null if the file can't be read or misses a required column; then its rows
   *     can't be checked
   */
  static CsvTable read(CsvFile file, byte[] content, List<ImportError> errors) {
    String text;
    try {
      text =
          StandardCharsets.UTF_8
              .newDecoder()
              .onMalformedInput(CodingErrorAction.REPORT)
              .onUnmappableCharacter(CodingErrorAction.REPORT)
              .decode(ByteBuffer.wrap(content))
              .toString();
    } catch (CharacterCodingException e) {
      errors.add(
          new ImportError(
              file.fileName(),
              null,
              null,
              "Die Datei ist nicht lesbar: sie ist nicht in UTF-8 gespeichert."));
      return null;
    }
    if (text.startsWith("﻿")) {
      text = text.substring(1);
    }
    List<CSVRecord> records = new ArrayList<>();
    try (Reader reader = new StringReader(text);
        CSVParser parser = CSVParser.parse(reader, FORMAT)) {
      parser.forEach(records::add);
    } catch (IOException | UncheckedIOException | IllegalStateException e) {
      errors.add(
          new ImportError(
              file.fileName(),
              records.size() + 1,
              null,
              "Die Datei ist ab dieser Zeile nicht lesbar (fehlerhafte Anführungszeichen?)."));
      return null;
    }
    if (records.isEmpty() || blank(records.getFirst())) {
      errors.add(
          new ImportError(file.fileName(), 1, null, "Die Kopfzeile mit den Spaltennamen fehlt."));
      return null;
    }

    Map<String, Integer> columns = new HashMap<>();
    CSVRecord header = records.getFirst();
    for (int i = 0; i < header.size(); i++) {
      String name = header.get(i).strip().toLowerCase(Locale.ROOT);
      if (name.isEmpty()) {
        errors.add(
            new ImportError(file.fileName(), 1, null, "Spalte " + (i + 1) + " hat keinen Namen."));
      } else if (!file.columns().contains(name)) {
        errors.add(new ImportError(file.fileName(), 1, name, "Unbekannte Spalte."));
      } else if (columns.putIfAbsent(name, i) != null) {
        errors.add(new ImportError(file.fileName(), 1, name, "Die Spalte ist doppelt vorhanden."));
      }
    }
    Set<String> missing = new LinkedHashSet<>(file.requiredColumns());
    missing.removeAll(columns.keySet());
    for (String name : missing) {
      errors.add(new ImportError(file.fileName(), 1, name, "Die Pflichtspalte fehlt."));
    }
    if (!missing.isEmpty()) {
      return null;
    }

    List<Row> rows = new ArrayList<>();
    for (int i = 1; i < records.size(); i++) {
      CSVRecord record = records.get(i);
      int number = i + 1;
      if (blank(record)) {
        continue;
      }
      if (record.size() != header.size()) {
        errors.add(
            new ImportError(
                file.fileName(),
                number,
                null,
                "Die Zeile hat "
                    + record.size()
                    + " statt "
                    + header.size()
                    + " Werte (Semikolon zu viel oder zu wenig?)."));
        continue;
      }
      rows.add(new Row(number, record.toList()));
    }
    return new CsvTable(columns, rows);
  }

  List<Row> rows() {
    return rows;
  }

  /**
   * Returns a cell, stripped.
   *
   * @return the value, or null if it is empty or the optional column is missing
   */
  String get(Row row, String column) {
    Integer index = columns.get(column);
    if (index == null) {
      return null;
    }
    String value = row.values().get(index).strip();
    return value.isEmpty() ? null : value;
  }

  private static boolean blank(CSVRecord record) {
    return record.stream().allMatch(String::isBlank);
  }
}
