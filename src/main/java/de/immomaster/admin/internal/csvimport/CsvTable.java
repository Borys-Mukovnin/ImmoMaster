package de.immomaster.admin.internal.csvimport;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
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
 * semicolon, header row. Rows are numbered like the lines in an editor: the header is row 1 (T-27),
 * empty lines count but are skipped, and a row starts on the line of its first value (a quoted
 * value may span lines). A trailing semicolon on every line (common in Excel exports) is ignored.
 */
final class CsvTable {

  private static final String BOM = "﻿";

  private static final CSVFormat FORMAT =
      CSVFormat.DEFAULT.builder().setDelimiter(';').setIgnoreEmptyLines(false).get();

  /** One data row. */
  record Row(int number, List<String> values) {}

  private record Line(int number, CSVRecord record) {}

  private final CsvFile file;
  private final Map<String, Integer> columns;
  private final List<Row> rows;
  private final Set<String> missingReported = new HashSet<>();

  private CsvTable(CsvFile file, Map<String, Integer> columns, List<Row> rows) {
    this.file = file;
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
    if (text.startsWith(BOM)) {
      text = text.substring(1);
    }
    List<Line> lines = new ArrayList<>();
    try (CSVParser parser = CSVParser.parse(text, FORMAT)) {
      Iterator<CSVRecord> records = parser.iterator();
      while (true) {
        // the lines read so far end the previous record, so this one starts on the next line
        int start = (int) parser.getCurrentLineNumber() + 1;
        if (!records.hasNext()) {
          break;
        }
        lines.add(new Line(start, records.next()));
      }
    } catch (IOException | UncheckedIOException | IllegalStateException e) {
      int row = lines.isEmpty() ? 1 : lines.getLast().number() + 1;
      errors.add(
          new ImportError(
              file.fileName(),
              row,
              null,
              "Die Datei ist ab dieser Zeile nicht lesbar (fehlerhafte Anführungszeichen?)."));
      return null;
    }
    if (lines.isEmpty() || blank(lines.getFirst().record().toList())) {
      errors.add(
          new ImportError(file.fileName(), 1, null, "Die Kopfzeile mit den Spaltennamen fehlt."));
      return null;
    }

    List<String> header = lines.getFirst().record().toList();
    int width = header.size();
    while (width > 1 && header.get(width - 1).isBlank()) {
      width--;
    }
    Map<String, Integer> columns = new HashMap<>();
    for (int i = 0; i < width; i++) {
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
    for (Line line : lines.subList(1, lines.size())) {
      List<String> values = line.record().toList();
      if (blank(values)) {
        continue;
      }
      if (values.size() > width && blank(values.subList(width, values.size()))) {
        values = values.subList(0, width);
      }
      if (values.size() != width) {
        errors.add(
            new ImportError(
                file.fileName(),
                line.number(),
                null,
                "Die Zeile hat "
                    + values.size()
                    + " statt "
                    + width
                    + " Werte (Semikolon zu viel oder zu wenig?)."));
        continue;
      }
      rows.add(new Row(line.number(), values));
    }
    return new CsvTable(file, columns, rows);
  }

  List<Row> rows() {
    return rows;
  }

  /** Whether the header has the column. */
  boolean has(String column) {
    return columns.containsKey(column);
  }

  /**
   * Reports once per file that an optional column is missing although a row needs it, e.g. {@code
   * wohnflaeche_qm} for an apartment.
   */
  void reportMissingColumn(String column, int row, List<ImportError> errors) {
    if (missingReported.add(column)) {
      errors.add(
          new ImportError(
              file.fileName(),
              1,
              column,
              "Die Spalte fehlt, wird aber gebraucht (zuerst in Zeile " + row + ")."));
    }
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

  private static boolean blank(List<String> values) {
    return values.stream().allMatch(String::isBlank);
  }
}
