package de.immomaster.ledger.web;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/** CSV file responses of the ledger pages (spec 3.5): UTF-8 with BOM, so Excel shows umlauts. */
final class CsvDownload {

  private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

  private CsvDownload() {}

  static ResponseEntity<byte[]> of(String filename, String csv) {
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    body.writeBytes(UTF8_BOM);
    body.writeBytes(csv.getBytes(StandardCharsets.UTF_8));
    return ResponseEntity.ok()
        .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(filename).build().toString())
        .body(body.toByteArray());
  }
}
