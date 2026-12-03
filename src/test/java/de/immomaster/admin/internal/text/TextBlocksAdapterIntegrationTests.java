package de.immomaster.admin.internal.text;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.text.TextBlocks;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** F-84: the {@link TextBlocks} port reads admin's {@code text_block} table. Rolled back. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@Transactional
class TextBlocksAdapterIntegrationTests {

  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\p{L}+}");

  @Autowired TextBlocks blocks;
  @Autowired JdbcTemplate jdbc;

  @Test
  @DisplayName("E-19: the subject of the settlement letter has the decided wording")
  void subject() {
    assertThat(blocks.get("settlement.letter.subject"))
        .isEqualTo("Betriebskostenabrechnung {Jahr} – {Objektanschrift}, {Einheit}");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "settlement.letter.subject",
        "settlement.letter.intro",
        "settlement.letter.result-credit",
        "settlement.letter.result-amount-due",
        "settlement.letter.result-balanced",
        "settlement.letter.closing"
      })
  @DisplayName("F-45/F-84: every letter text exists and its description names its placeholders")
  void seededBlocks(String key) {
    String content = blocks.get(key);
    String description =
        jdbc.queryForObject(
            "SELECT description FROM text_block WHERE block_key = ?", String.class, key);

    assertThat(content).isNotBlank();
    assertThat(PLACEHOLDER.matcher(content).results().map(MatchResult::group))
        .allSatisfy(placeholder -> assertThat(description).contains(placeholder));
  }

  @Test
  @DisplayName("T-13/T-14: the result texts name amount and, for an amount due, the bank account")
  void resultTexts() {
    assertThat(blocks.get("settlement.letter.result-credit")).contains("Guthaben {Betrag}");
    assertThat(blocks.get("settlement.letter.result-amount-due"))
        .contains("Nachzahlung {Betrag}", "{IBAN}", "{BIC}");
  }

  @Test
  @DisplayName("F-84: an unknown key is empty")
  void unknownKeyIsEmpty() {
    assertThat(blocks.find("settlement.no-such-text")).isEmpty();
  }

  @Test
  @DisplayName("F-84: a changed text is read at once, without a restart")
  void changedTextTakesEffectAtOnce() {
    jdbc.update(
        "UPDATE text_block SET content = 'Neu' WHERE block_key = 'settlement.letter.intro'");

    assertThat(blocks.get("settlement.letter.intro")).isEqualTo("Neu");
  }
}
