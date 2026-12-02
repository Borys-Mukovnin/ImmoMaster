package de.immomaster.masterdata;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.iban.IbanCipher;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** F-21: persons by IBAN for the payment suggestion (#115). Each test is rolled back. */
@SpringBootTest(
    properties = "immomaster.common.iban-encryption-key=" + PersonIbanLookupIntegrationTests.KEY)
@Import(TestcontainersConfiguration.class)
@Transactional
class PersonIbanLookupIntegrationTests {

  /** Synthetic test-only key (Base64 of 32 zero bytes). */
  static final String KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

  private static final String IBAN = "DE89370400440532013000";
  private static final String OTHER_IBAN = "DE02120300000000202051";

  @Autowired PersonService persons;
  @Autowired JdbcTemplate jdbc;

  private long tenant;
  private long secondHolder;

  @BeforeEach
  void setUp() {
    tenant = insert("Ibanmieter", IBAN, false);
    secondHolder = insert("Kontoinhaberin", IBAN, false);
    insert("Anonymisiert", IBAN, true);
    insert("Anderes Konto", OTHER_IBAN, false);
    insert("Ohne Konto", null, false);
  }

  @Test
  @DisplayName("F-21: persons are found by IBAN, ignoring spaces and case; anonymized never")
  void findsByIban() {
    assertThat(persons.findByIban("de89 3704 0044 0532 0130 00"))
        .extracting(PersonSummary::id)
        .containsExactlyInAnyOrder(tenant, secondHolder);
    assertThat(persons.findByIban(OTHER_IBAN))
        .extracting(PersonSummary::displayName)
        .containsExactly("Anderes Konto");
  }

  @Test
  @DisplayName("F-21/BR-06: no match, blank or invalid IBAN gives an empty list")
  void noMatch() {
    assertThat(persons.findByIban("DE75512108001245126199")).isEmpty();
    assertThat(persons.findByIban(" ")).isEmpty();
    assertThat(persons.findByIban(null)).isEmpty();
    assertThat(persons.findByIban("DE89370400440532013001")).as("wrong check digits").isEmpty();
  }

  private long insert(String lastName, String iban, boolean anonymized) {
    String encrypted = iban == null ? null : IbanCipher.fromBase64(KEY).encrypt(iban);
    return jdbc.queryForObject(
        "INSERT INTO person (last_name, iban, anonymized_on) VALUES (?, ?, ?) RETURNING id",
        Long.class,
        lastName,
        encrypted,
        anonymized ? java.sql.Date.valueOf("2025-01-01") : null);
  }
}
