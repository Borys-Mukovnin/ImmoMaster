package de.immomaster.admin;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.admin.internal.AppUser;
import de.immomaster.admin.internal.AppUserRepository;
import de.immomaster.common.security.Role;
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
 * B-6: German error pages, checked against a real servlet container (MockMvc does not dispatch to
 * error pages). Logs in through the real login form, including the CSRF token.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ErrorPagesTests {

  private static final String PASSWORD = "clerk-password-123";
  private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]+)\"");

  @LocalServerPort int port;
  @Autowired AppUserRepository users;
  @Autowired PasswordEncoder passwordEncoder;

  private HttpClient client;

  @BeforeEach
  void logInAsClerk() throws Exception {
    if (users.findByLogin("pages-clerk").isEmpty()) {
      users.save(
          new AppUser("pages-clerk", passwordEncoder.encode(PASSWORD), "Test", Role.CLERK, "test"));
    }
    client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
    Matcher token = CSRF.matcher(get("/login").body());
    assertThat(token.find()).isTrue();
    HttpResponse<String> login = logIn(token.group(1));
    assertThat(login.headers().firstValue("Location"))
        .hasValueSatisfying(l -> assertThat(l).endsWith("/dashboard"));
  }

  private HttpResponse<String> logIn(String csrfToken) throws Exception {
    String form =
        "username=pages-clerk&password="
            + URLEncoder.encode(PASSWORD, StandardCharsets.UTF_8)
            + "&_csrf="
            + URLEncoder.encode(csrfToken, StandardCharsets.UTF_8);
    return client.send(
        HttpRequest.newBuilder(uri("/login"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(HttpRequest.BodyPublishers.ofString(form))
            .build(),
        HttpResponse.BodyHandlers.ofString());
  }

  @Test
  @DisplayName("3.5: a browser with many preferred languages gets the page, not a 500")
  void manyLanguagesAreAccepted() throws Exception {
    HttpResponse<String> response =
        client.send(
            HttpRequest.newBuilder(uri("/login"))
                .header(
                    "Accept-Language",
                    "de-DE,de;q=0.9,fr-FR;q=0.8,fr;q=0.7,it-IT;q=0.6,it;q=0.5,es-ES;q=0.4,es;q=0.3,"
                        + "en-US;q=0.2,nl-NL;q=0.1,nl;q=0.1,pt;q=0.1")
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertThat(response.statusCode()).isEqualTo(200);
  }

  @Test
  @DisplayName("3.3.1: forbidden page shows the German 403 page")
  void showsGerman403Page() throws Exception {
    HttpResponse<String> response = get("/admin");
    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(response.body()).contains("Zugriff verweigert");
  }

  @Test
  @DisplayName("B-6: unknown page shows the German 404 page")
  void showsGerman404Page() throws Exception {
    HttpResponse<String> response = get("/does-not-exist");
    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.body()).contains("Seite nicht gefunden");
  }

  @Test
  @DisplayName("3.5: the application address leads a logged-in user to the dashboard")
  void rootLeadsToDashboard() throws Exception {
    HttpResponse<String> response = get("/");
    assertThat(response.statusCode()).isEqualTo(302);
    assertThat(response.headers().firstValue("Location"))
        .hasValueSatisfying(l -> assertThat(l).endsWith("/dashboard"));
  }

  @Test
  @DisplayName("F-80: opening the address and logging in ends on the dashboard, not on a 404")
  void loginFromRootEndsOnDashboard() throws Exception {
    client =
        HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    Matcher token = CSRF.matcher(get("/").body());
    assertThat(token.find()).isTrue();
    HttpResponse<String> response = logIn(token.group(1));
    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.uri().getPath()).isEqualTo("/dashboard");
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
