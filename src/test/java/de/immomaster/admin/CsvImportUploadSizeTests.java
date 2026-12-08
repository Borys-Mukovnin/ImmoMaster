package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.security.Role;
import java.io.ByteArrayOutputStream;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * F-83, UC-13: uploads above the multipart limit (1 MB per file, 10 MB per request by default),
 * against a real servlet container: MockMvc doesn't enforce the limit, and Tomcat already fails in
 * Spring Security's CSRF filter. The CSRF field is the last part, as the browser sends the form.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class CsvImportUploadSizeTests {

  private static final String PASSWORD = "admin-password-123";
  private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

  @LocalServerPort int port;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  private HttpClient client;

  @BeforeEach
  void logIn() throws Exception {
    if (users.findByLogin("upload-admin").isEmpty()) {
      users.save(
          new AppUser(
              "upload-admin", passwordEncoder.encode(PASSWORD), "Test", Role.ADMIN, "test"));
    }
    client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    Matcher token = CSRF.matcher(get("/login").body());
    assertThat(token.find()).isTrue();
    String form =
        "username=upload-admin&password="
            + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8)
            + "&_csrf="
            + URLEncoder.encode(token.group(1), StandardCharsets.UTF_8);
    HttpResponse<String> login =
        client.send(
            HttpRequest.newBuilder(uri("/login"))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(login.headers().firstValue("Location"))
        .hasValueSatisfying(l -> assertThat(l).endsWith("/dashboard"));
  }

  @Test
  @DisplayName("F-83: a file above 1 MB leads back to the import page with a German message")
  void fileTooLarge() throws Exception {
    HttpResponse<String> response = upload(1_500_000, csrfToken());

    assertThat(response.statusCode()).isEqualTo(302);
    assertThat(response.headers().firstValue("Location"))
        .hasValueSatisfying(l -> assertThat(l).endsWith("/admin/import?tooLarge=file"));
    HttpResponse<String> page = get("/admin/import?tooLarge=file");
    assertThat(page.statusCode()).isEqualTo(200);
    assertThat(page.body())
        .contains(
            "Die Datei ist zu groß (max. 1 MB pro Datei). Es wurde nichts geprüft oder"
                + " importiert.",
            "Dateien hochladen");
  }

  @Test
  @DisplayName("F-83: an upload above 10 MB in total gets its own message, not an error page")
  void uploadTooLarge() throws Exception {
    HttpResponse<String> response = upload(11_000_000, csrfToken());

    assertThat(response.statusCode()).isEqualTo(302);
    assertThat(response.headers().firstValue("Location"))
        .hasValueSatisfying(l -> assertThat(l).endsWith("/admin/import?tooLarge=request"));
    assertThat(get("/admin/import?tooLarge=request").body())
        .contains("Die Dateien sind zusammen zu groß (max. 10 MB je Upload).");
  }

  @Test
  @DisplayName("F-83: an upload within the limit is still checked as before")
  void smallFileStillChecked() throws Exception {
    HttpResponse<String> response = upload(100, csrfToken());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).contains("Ergebnis der Prüfung");
  }

  private String csrfToken() throws Exception {
    Matcher token = CSRF.matcher(get("/admin/import").body());
    assertThat(token.find()).isTrue();
    return token.group(1);
  }

  private HttpResponse<String> upload(int size, String csrf) throws Exception {
    String boundary = "----test" + System.nanoTime();
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    StringBuilder content = new StringBuilder("personennr;anrede;vorname;nachname\n");
    while (content.length() < size) {
      content.append("X;Herr;Max;Muster\n");
    }
    body.writeBytes(
        ("--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"persons\"; filename=\"personen.csv\""
                + "\r\nContent-Type: text/csv\r\n\r\n"
                + content
                + "\r\n--"
                + boundary
                + "\r\nContent-Disposition: form-data; name=\"_csrf\"\r\n\r\n"
                + csrf
                + "\r\n--"
                + boundary
                + "--\r\n")
            .getBytes(StandardCharsets.UTF_8));
    return client.send(
        HttpRequest.newBuilder(uri("/admin/import/check"))
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .header("Accept", "text/html")
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private HttpResponse<String> get(String path) throws Exception {
    return client.send(
        HttpRequest.newBuilder(uri(path)).header("Accept", "text/html").GET().build(),
        HttpResponse.BodyHandlers.ofString());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }
}
