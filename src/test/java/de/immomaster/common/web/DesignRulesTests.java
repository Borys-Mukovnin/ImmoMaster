package de.immomaster.common.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Enforces the binding design rules of docs/design on the sources. */
class DesignRulesTests {

  private static final Path TEMPLATES = Path.of("src/main/resources/templates");
  private static final Path CSS = Path.of("src/main/resources/static/css");

  /** The only full pages that do not use the shared layout. */
  private static final Set<String> STANDALONE =
      Set.of(
          "layout/main.html",
          "admin/login.html",
          "common/error.html",
          "error/403.html",
          "error/404.html",
          "error/500.html");

  @Test
  @DisplayName("Design: no <style> block and no static style attribute in UI templates")
  void noInlineStyles() {
    Pattern inline = Pattern.compile("<style[\\s>]|\\sstyle=\"");
    assertThat(templates().filter(file -> inline.matcher(withoutComments(file)).find())).isEmpty();
  }

  @Test
  @DisplayName("Design: every UI page uses the shared layout, except login and error pages")
  void pagesUseTheLayout() {
    assertThat(
            templates()
                .filter(file -> read(file).contains("<meta charset"))
                .map(file -> TEMPLATES.relativize(file).toString().replace('\\', '/'))
                .filter(name -> !STANDALONE.contains(name)))
        .isEmpty();
  }

  @Test
  @DisplayName("Design: literal colours only in tokens.css")
  void coloursOnlyInTokens() {
    Pattern colour =
        Pattern.compile("#[0-9a-fA-F]{3,8}\\b|\\b(rgb|rgba|hsl|hsla|lab|lch|oklch)\\(");
    List<String> found = new ArrayList<>();
    styleSheets()
        .filter(file -> !file.endsWith("tokens.css") && !file.endsWith("icons.css"))
        .forEach(file -> {
          Matcher matcher = colour.matcher(read(file));
          while (matcher.find()) {
            found.add(file.getFileName() + ": " + matcher.group());
          }
        });
    assertThat(found).isEmpty();
  }

  @Test
  @DisplayName("Design: Lato only in the weights 400 and 700")
  void onlyTwoWeights() {
    Pattern weight = Pattern.compile("font-weight:\\s*(?!400\\b|700\\b|var\\()[\\w]+");
    assertThat(styleSheets().filter(file -> weight.matcher(read(file)).find())).isEmpty();
  }

  @Test
  @DisplayName("Design: no stylesheet, script or font from another server")
  void nothingExternal() {
    Pattern external = Pattern.compile("(src|href)=\"(https?:)?//|url\\(\\s*[\"']?(https?:)?//");
    assertThat(
            Stream.concat(templates(), styleSheets())
                .filter(file -> external.matcher(read(file)).find()))
        .isEmpty();
  }

  @Test
  @DisplayName("Design: icons are SVG icons, never Unicode symbols")
  void noUnicodeIcons() {
    // single angle quotes, left/right arrows used as buttons, geometric shapes, dingbats, symbols
    Pattern symbol = Pattern.compile("[\\u2039\\u203A\\u2190\\u25A0-\\u27BF\\u2297\\u24D8]");
    assertThat(templates().filter(file -> symbol.matcher(withoutComments(file)).find())).isEmpty();
  }

  /** UI templates; PDF letters are print documents with their own styles. */
  private static Stream<Path> templates() {
    return files(TEMPLATES, ".html")
        .filter(file -> {
          String name = TEMPLATES.relativize(file).toString().replace('\\', '/');
          return !name.startsWith("document/") && !name.startsWith("settlement/pdf/");
        });
  }

  private static Stream<Path> styleSheets() {
    return files(CSS, ".css");
  }

  private static Stream<Path> files(Path root, String suffix) {
    try (Stream<Path> paths = Files.walk(root)) {
      return paths.filter(path -> path.toString().endsWith(suffix)).toList().stream();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static String withoutComments(Path file) {
    return read(file).replaceAll("(?s)<!--.*?-->", "");
  }

  private static String read(Path file) {
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
