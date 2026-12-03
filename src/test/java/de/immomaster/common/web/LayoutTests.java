package de.immomaster.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.security.Role;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/** Spec 3.5 and 3.3.1: shared layout, navigation per role and the building blocks for pages. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LayoutTests.DemoController.class})
class LayoutTests {

  private static final Pattern SIDEBAR =
      Pattern.compile("<nav class=\"app-sidebar\".*?</nav>", Pattern.DOTALL);
  private static final Pattern LINK = Pattern.compile("<a href=\"([^\"]+)\"[^>]*>([^<]+)</a>");
  private static final Pattern ASSET =
      Pattern.compile("(?:<link rel=\"stylesheet\" href|<script src)=\"([^\"]+)\"");

  @Autowired MockMvc mvc;

  @ParameterizedTest
  @EnumSource(Role.class)
  @DisplayName("3.5: the sidebar has all areas, and every entry opens for the role that sees it")
  void sidebarEntriesOpen(Role role) throws Exception {
    List<MatchResult> links = sidebarLinks(role);

    List<String> expected =
        List.of(
            "Dashboard",
            "Liegenschaften",
            "Mieteinheiten",
            "Personen",
            "Mietverträge",
            "Mietkonten",
            "Kosten &amp; Belege",
            "Heizung &amp; Verbrauch",
            "Abrechnung",
            "Berichte");
    assertThat(links).extracting(link -> link.group(2)).containsAll(expected);
    assertThat(links).hasSize(role == Role.ADMIN ? 11 : 10);
    for (MatchResult link : links) {
      mvc.perform(get(link.group(1)).with(user("test").roles(role.name())))
          .andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("3.3.1: only administrators see and open the administration")
  void administrationOnlyForAdmins() throws Exception {
    assertThat(sidebarLinks(Role.ADMIN)).extracting(link -> link.group(1)).contains("/admin");
    for (Role role : List.of(Role.CLERK, Role.MANAGEMENT)) {
      assertThat(sidebarLinks(role)).extracting(link -> link.group(1)).doesNotContain("/admin");
      mvc.perform(get("/admin").with(user("test").roles(role.name())))
          .andExpect(status().isForbidden());
    }
  }

  @ParameterizedTest
  @CsvSource({
    "/properties, Liegenschaften",
    "/units, Mieteinheiten",
    "/persons, Personen",
    "/leases, Mietverträge",
    "/ledger, Mietkonten",
    "/costs, Kosten &amp; Belege",
    "/costs/heating, Heizung &amp; Verbrauch",
    "/settlements, Abrechnung",
    "/reports, Berichte"
  })
  @DisplayName("3.5: exactly the sidebar entry of the current area is marked")
  void marksCurrentArea(String url, String label) throws Exception {
    String sidebar = sidebar(html(url, Role.CLERK));

    assertThat(sidebar).containsOnlyOnce("aria-current=\"page\"");
    assertThat(sidebar)
        .contains(
            "<a href=\"" + url + "\" aria-current=\"page\" class=\"active\">" + label + "</a>");
  }

  @Test
  @DisplayName("3.5: the header shows the user's name and role and a logout form with CSRF token")
  void headerShowsUser() throws Exception {
    mvc.perform(get("/persons").with(user("mmuster").roles("CLERK")))
        .andExpect(content().string(containsString("mmuster")))
        .andExpect(content().string(containsString("Sachbearbeitung")))
        .andExpect(content().string(containsString("class=\"app-icon\" href=\"/dashboard\"")))
        .andExpect(content().string(containsString("action=\"/logout\"")))
        .andExpect(content().string(containsString("name=\"_csrf\"")));
  }

  @Test
  @DisplayName("3.5: styles and scripts come from the application itself, also before login")
  void servesAssets() throws Exception {
    List<String> assets =
        ASSET.matcher(html("/persons", Role.CLERK)).results().map(m -> m.group(1)).toList();

    assertThat(assets)
        .hasSize(3)
        .allMatch(url -> url.startsWith("/"))
        .anyMatch(url -> url.endsWith("/bootstrap.min.css"));
    for (String url : assets) {
      mvc.perform(get(url)).andExpect(status().isOk());
    }
  }

  @Test
  @DisplayName("3.5: a page passes title, breadcrumbs, head elements, buttons and content")
  void composesPage() throws Exception {
    String html = html("/test/layout", Role.CLERK);

    assertThat(html)
        .contains("<title>Demo – ImmoMaster</title>")
        .contains("<a href=\"/persons\">Personen</a></li>")
        .contains(".demo { color: red }")
        .contains("<h1>Demo-Seite</h1>")
        .contains("Untertitel")
        .contains("<a class=\"btn btn-primary\" href=\"/new\">Neu</a>")
        .contains("data-confirm=\"Wirklich speichern?\"")
        .contains("id=\"confirm-dialog\"")
        .doesNotContain("th:");
  }

  @Test
  @DisplayName("BR-11: field errors and messages are shown, only if there are any")
  void showsErrors() throws Exception {
    mvc.perform(get("/test/layout").with(user("test").roles("CLERK")))
        .andExpect(content().string(not(containsString("alert-danger"))))
        .andExpect(content().string(not(containsString("alert-success"))))
        .andExpect(content().string(not(containsString("is-invalid"))));

    mvc.perform(
            post("/test/layout").param("name", "").with(user("test").roles("CLERK")).with(csrf()))
        .andExpect(content().string(containsString("Bitte Namen angeben")))
        .andExpect(content().string(containsString("id=\"name-error\"")))
        .andExpect(content().string(containsString("is-invalid")))
        .andExpect(content().string(containsString("Bitte korrigieren Sie 1 Eingabe")));
  }

  @ParameterizedTest
  @CsvSource({
    "0, 0, Keine Einträge, false, false",
    "0, 6, Zeige 1–6 von 6, false, false",
    "0, 25, Zeige 1–25 von 25, false, false",
    "0, 26, Zeige 1–25 von 26, false, true",
    "1, 60, Zeige 26–50 von 60, true, true",
    "2, 60, Zeige 51–60 von 60, true, false"
  })
  @DisplayName("3.5: lists have 25 entries per page, and page links keep the filter")
  void paginates(int page, long total, String text, boolean previous, boolean next)
      throws Exception {
    String html = html("/test/layout?q=a%26b&page=" + page + "&total=" + total, Role.CLERK);

    assertThat(html).contains(text).contains("25 je Seite");
    assertThat(html.contains("href=\"/test/layout?q=a%26b&amp;page=" + (page - 1) + "\""))
        .isEqualTo(previous);
    assertThat(html.contains("href=\"/test/layout?q=a%26b&amp;page=" + (page + 1) + "\""))
        .isEqualTo(next);
  }

  @Test
  @DisplayName("3.5: a page after the last one says so and links back to the last page")
  void pageAfterTheLast() throws Exception {
    String html = html("/test/layout?q=&page=5&total=60", Role.CLERK);

    assertThat(html)
        .contains("Keine Einträge auf dieser Seite, 60 insgesamt")
        .contains("page=2\"")
        .doesNotContain("Seite 6 von 3")
        .doesNotContain("rel=\"next\"");
  }

  @Test
  @DisplayName("3.5: a success message is shown after saving")
  void showsSuccess() throws Exception {
    mvc.perform(
            get("/test/layout").flashAttr("success", "Gespeichert.").with(user("t").roles("CLERK")))
        .andExpect(content().string(containsString("alert-success")))
        .andExpect(content().string(containsString(">Gespeichert.<")));
  }

  private List<MatchResult> sidebarLinks(Role role) throws Exception {
    return LINK.matcher(sidebar(html("/persons", role))).results().toList();
  }

  private static String sidebar(String html) {
    var matcher = SIDEBAR.matcher(html);
    assertThat(matcher.find()).as("page has a sidebar").isTrue();
    return matcher.group();
  }

  private String html(String url, Role role) throws Exception {
    return mvc.perform(get(java.net.URI.create(url)).with(user("test").roles(role.name())))
        .andExpect(status().isOk())
        .andReturn()
        .getResponse()
        .getContentAsString();
  }

  /** Page that uses every building block of {@code layout/fragments.html}. */
  @Controller
  static class DemoController {

    record DemoForm(@NotBlank(message = "Bitte Namen angeben") String name) {}

    @GetMapping("/test/layout")
    String show(
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "0") long total,
        @RequestParam(defaultValue = "") String q,
        Model model) {
      model.addAttribute("form", new DemoForm(""));
      return demo(page, total, q, model);
    }

    @PostMapping("/test/layout")
    String save(@Valid @ModelAttribute("form") DemoForm form, BindingResult result, Model model) {
      model.addAttribute("error", "Bitte korrigieren Sie " + result.getErrorCount() + " Eingabe");
      return demo(0, 0, "", model);
    }

    private static String demo(int page, long total, String q, Model model) {
      model.addAttribute("number", page);
      model.addAttribute("total", total);
      model.addAttribute("q", q);
      return "test/layout-demo";
    }
  }
}
