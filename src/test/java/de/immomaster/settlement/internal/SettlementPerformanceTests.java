package de.immomaster.settlement.internal;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import de.immomaster.common.DateRange;
import de.immomaster.masterdata.PropertyData;
import de.immomaster.masterdata.PropertyService;
import de.immomaster.settlement.SettlementCalculationService;
import de.immomaster.settlement.SettlementLetterService;
import de.immomaster.settlement.SettlementReleaseService;
import de.immomaster.settlement.SettlementRunResult;
import de.immomaster.settlement.SettlementStatus;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * T-30 (NF-22, NF-23, NF-24): calculation and letters of a property with 50 parties, through the
 * real services and the database: masterdata, leases, cost data, fuel, CO2, WVZ values and the
 * ledger's prepayments come from {@code settlement/performance-50-parties.sql}, nothing is mocked.
 *
 * <p>Not {@code @Transactional}: every measured call runs in its own transaction and commits, so
 * the times include the commit with the Envers audit rows (F-81), like a real request. The data is
 * committed into the PostgreSQL container of this test class's own context (the storage property
 * gives it one), and every test builds its own property under its own prefix. Every limit is
 * measured after a warm-up run of the same operation, so class loading, template parsing and font
 * loading are not counted. The measured times are logged for the test protocol (spec 7.2).
 */
@SpringBootTest(
    properties =
        "immomaster.common.iban-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import(TestcontainersConfiguration.class)
@WithMockUser(username = "sb1", roles = "CLERK")
class SettlementPerformanceTests {

  private static final Logger LOG = LoggerFactory.getLogger(SettlementPerformanceTests.class);

  private static final int PARTIES = 50;
  private static final Duration CALCULATION_LIMIT = Duration.ofSeconds(5); // NF-22
  private static final Duration LETTER_LIMIT = Duration.ofSeconds(3); // NF-23
  private static final Duration BATCH_LIMIT = Duration.ofSeconds(60); // NF-24

  /**
   * Samples per limit. Every sample must be within it, which is at least as strict as the spec's
   * "95 % of requests" (3.6); median and max are logged for the test protocol.
   */
  private static final int SAMPLES = 5;

  private static final String FIXTURE = "settlement/performance-50-parties.sql";
  private static final String TOKEN = "{{PREFIX}}";
  private static final String PREFIX_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

  @TempDir static Path volume;

  @DynamicPropertySource
  static void storage(DynamicPropertyRegistry registry) {
    registry.add("immomaster.document.storage-root", () -> volume.toString());
  }

  @Autowired PropertyService properties;
  @Autowired SettlementCalculationService calculation;
  @Autowired SettlementReleaseService release;
  @Autowired SettlementLetterService letters;
  @Autowired SettlementPeriodRepository periods;
  @Autowired PartySettlementRepository partySettlements;
  @Autowired JdbcTemplate jdbc;
  @Autowired DataSource dataSource;

  private long propertyId;

  /**
   * A committed property with 50 parties under a random prefix of three characters (e.g. "K7Q"),
   * which replaces the {{PREFIX}} token of the script. Random rather than counted, so it does not
   * depend on the order or the parallel execution of the test methods.
   */
  @BeforeEach
  void property() throws IOException, SQLException {
    String prefix = freePrefix();
    propertyId =
        properties.create(
            new PropertyData(
                prefix + "-PERF",
                "Leistungstesthaus " + prefix,
                "Teststraße",
                "30",
                "42651",
                "Solingen",
                "Muster Immobilien GmbH",
                "Hausverwaltung Muster, Musterweg 1, 42651 Solingen",
                "Sabine Muster",
                "DE02120300000000202051",
                "GENODEF1S08",
                "Testbank",
                "Zentralheizung",
                "Heizöl",
                BigDecimal.valueOf(70),
                null));
    String script =
        new ClassPathResource(FIXTURE)
            .getContentAsString(StandardCharsets.UTF_8)
            .replace(TOKEN, prefix);
    // one transaction: a failing statement leaves nothing half-written in the shared context
    try (Connection connection = dataSource.getConnection()) {
      boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      try {
        ScriptUtils.executeSqlScript(
            connection, new ByteArrayResource(script.getBytes(StandardCharsets.UTF_8), FIXTURE));
        connection.commit();
      } catch (RuntimeException | SQLException e) {
        connection.rollback();
        throw e;
      } finally {
        connection.setAutoCommit(autoCommit);
      }
    }
  }

  /** A random prefix whose property code is not taken yet in this context's database. */
  private String freePrefix() {
    ThreadLocalRandom random = ThreadLocalRandom.current();
    while (true) {
      StringBuilder prefix = new StringBuilder(3);
      for (int i = 0; i < 3; i++) {
        prefix.append(PREFIX_CHARS.charAt(random.nextInt(PREFIX_CHARS.length())));
      }
      if (properties.findByCode(prefix + "-PERF").isEmpty()) {
        return prefix.toString();
      }
    }
  }

  @Test
  @DisplayName(
      "T-30, NF-22: calculation run of a property with 50 parties (inputs from the database,"
          + " engine, stored and committed results) takes at most 5 s")
  void calculationOf50Parties() {
    long periodId = open();
    assertResult(calculate(periodId)); // warm-up

    List<Duration> runs = new ArrayList<>();
    for (int i = 0; i < SAMPLES; i++) {
      // a repeated run first discards the previous results, like a recalculation by the user
      runs.add(time(() -> calculate(periodId), this::assertResult));
    }

    log("NF-22", "recalculation run", PARTIES + " parties, checked", runs, CALCULATION_LIMIT);
    assertThat(runs).allSatisfy(run -> assertThat(run).isLessThanOrEqualTo(CALCULATION_LIMIT));
  }

  @Test
  @DisplayName("T-30, NF-23: one settlement letter (PDF, stored in the volume) takes at most 3 s")
  void singleLetter() {
    long periodId = calculatedAndReleased();
    List<Long> leases = leases(periodId);
    assertThat(letters.createLetter(periodId, leases.getFirst())).isTrue(); // warm-up

    List<Duration> runs = new ArrayList<>();
    for (Long lease : leases.subList(1, 1 + SAMPLES)) {
      runs.add(
          time(
              () -> letters.createLetter(periodId, lease),
              created -> assertThat(created).isTrue()));
    }

    log("NF-23", "one settlement letter", "1 PDF per sample", runs, LETTER_LIMIT);
    assertThat(runs).allSatisfy(run -> assertThat(run).isLessThanOrEqualTo(LETTER_LIMIT));
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId))
        .filteredOn(p -> p.getPdfPath() != null)
        .hasSize(1 + SAMPLES);
  }

  @Test
  @DisplayName(
      "T-30, NF-24: batch run of all 50 letters of a property, stored in the PDF volume, takes at"
          + " most 60 s")
  void batchOf50Letters() throws IOException {
    long periodId = calculatedAndReleased();
    assertThat(letters.createLetters(periodId)).isEqualTo(PARTIES); // warm-up
    // a new release needs new letters (F-46); the warm-up letters stay in the volume. Test shortcut
    // only: the raw UPDATE skips @Version and Envers, which reopen + release would not measure.
    jdbc.update(
        "UPDATE settlement_period SET release_number = release_number + 1 WHERE id = ?", periodId);
    long before = pdfFiles();

    Duration batch =
        time(
            () -> letters.createLetters(periodId),
            created -> assertThat(created).isEqualTo(PARTIES));

    long created = pdfFiles() - before;
    // one sample: a batch run is long and has 50 letters inside it
    log("NF-24", "batch run", created + " PDFs stored", List.of(batch), BATCH_LIMIT);
    assertThat(batch).isLessThanOrEqualTo(BATCH_LIMIT);
    assertThat(created).isEqualTo(PARTIES);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId))
        .hasSize(PARTIES)
        .allSatisfy(p -> assertThat(p.getPdfPath()).isNotBlank());
  }

  private long open() {
    return periods
        .saveAndFlush(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025)))
        .getId();
  }

  /** One calculation run in its own transaction, committed when the service returns. */
  private SettlementRunResult calculate(long periodId) {
    long version = periods.findById(periodId).orElseThrow().getVersion();
    return calculation.calculate(periodId, version);
  }

  private long calculatedAndReleased() {
    long periodId = open();
    assertResult(calculate(periodId));
    release.release(periodId, periods.findById(periodId).orElseThrow().getVersion());
    return periodId;
  }

  /** The run settled all 50 parties without allocation problems and met the control totals. */
  private void assertResult(SettlementRunResult result) {
    assertThat(result.problems()).isEmpty();
    assertThat(result.partyCount()).isEqualTo(PARTIES);
    assertThat(result.period().status()).isEqualTo(SettlementStatus.CALCULATED);
    assertThat(result.period().controlTotalsPassed()).isTrue();
  }

  private List<Long> leases(long periodId) {
    return partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId).stream()
        .map(PartySettlement::getLeaseId)
        .toList();
  }

  private long pdfFiles() throws IOException {
    try (Stream<Path> files = Files.walk(volume)) {
      return files.filter(f -> f.toString().endsWith(".pdf")).count();
    }
  }

  private static <T> Duration time(Supplier<T> action, Consumer<T> check) {
    long start = System.nanoTime();
    T result = action.get();
    Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
    check.accept(result);
    return elapsed;
  }

  private static Duration median(List<Duration> runs) {
    List<Duration> sorted = runs.stream().sorted().toList();
    return sorted.get(sorted.size() / 2);
  }

  /** One line per limit for the test protocol (spec 7.2): what, volume, median, max, samples. */
  private static void log(
      String id, String what, String volume, List<Duration> runs, Duration limit) {
    LOG.info(
        "T-30 {}: {} ({}): median {} ms, max {} ms, samples {} ms (limit {} ms, after warm-up)",
        id,
        what,
        volume,
        median(runs).toMillis(),
        runs.stream().max(Duration::compareTo).orElseThrow().toMillis(),
        runs.stream().map(Duration::toMillis).toList(),
        limit.toMillis());
  }
}
