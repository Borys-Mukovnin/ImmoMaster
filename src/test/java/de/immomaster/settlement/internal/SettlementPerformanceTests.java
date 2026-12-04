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
import jakarta.persistence.EntityManager;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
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
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

/**
 * T-30 (NF-22, NF-23, NF-24): calculation and letters of a property with 50 parties, through the
 * real services and the database: masterdata, leases, cost data, fuel, CO2, WVZ values and the
 * ledger's prepayments come from {@code settlement/performance-50-parties.sql}, nothing is mocked.
 * Every limit is measured after a warm-up run of the same operation, so class loading, template
 * parsing and font loading are not counted. The measured times are logged for the test protocol
 * (spec 7.2). Rolled back.
 */
@SpringBootTest(
    properties =
        "immomaster.common.iban-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import(TestcontainersConfiguration.class)
@Transactional
@WithMockUser(username = "sb1", roles = "CLERK")
class SettlementPerformanceTests {

  private static final Logger LOG = LoggerFactory.getLogger(SettlementPerformanceTests.class);

  private static final int PARTIES = 50;
  private static final Duration CALCULATION_LIMIT = Duration.ofSeconds(5); // NF-22
  private static final Duration LETTER_LIMIT = Duration.ofSeconds(3); // NF-23
  private static final Duration BATCH_LIMIT = Duration.ofSeconds(60); // NF-24
  private static final int SAMPLES = 3;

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
  @Autowired EntityManager em;

  private long propertyId;

  @BeforeEach
  void property() {
    propertyId =
        properties.create(
            new PropertyData(
                "T30-PERF",
                "Leistungstesthaus",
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
    em.flush();
    // the script runs on the connection of the test transaction, so it is rolled back as well
    ScriptUtils.executeSqlScript(
        DataSourceUtils.getConnection(dataSource),
        new ClassPathResource("settlement/performance-50-parties.sql"));
  }

  @Test
  @DisplayName(
      "T-30, NF-22: calculation run of a property with 50 parties (inputs from the database,"
          + " engine, stored results) takes at most 5 s")
  void calculationOf50Parties() {
    SettlementPeriod period = open();
    SettlementRunResult warmUp = calculate(period.getId());
    assertResult(warmUp);

    List<Duration> runs = new ArrayList<>();
    for (int i = 0; i < SAMPLES; i++) {
      // a repeated run first discards the previous results, like a recalculation by the user
      runs.add(time(() -> calculate(period.getId()), this::assertResult));
    }

    log("NF-22", "calculation run, 50 parties", runs, CALCULATION_LIMIT);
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

    log("NF-23", "one settlement letter", runs, LETTER_LIMIT);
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
    // a new release needs new letters (F-46); the warm-up letters stay in the volume
    em.flush();
    jdbc.update(
        "UPDATE settlement_period SET release_number = release_number + 1 WHERE id = ?", periodId);
    em.clear();
    long before = pdfFiles();

    Duration batch =
        time(() -> letters.createLetters(periodId), created -> assertThat(created).isEqualTo(50));

    log("NF-24", "batch run, 50 letters", List.of(batch), BATCH_LIMIT);
    assertThat(batch).isLessThanOrEqualTo(BATCH_LIMIT);
    assertThat(pdfFiles() - before).isEqualTo(PARTIES);
    assertThat(partySettlements.findBySettlementPeriodIdOrderByLeaseIdAsc(periodId))
        .hasSize(PARTIES)
        .allSatisfy(p -> assertThat(p.getPdfPath()).isNotBlank());
  }

  private SettlementPeriod open() {
    return periods.saveAndFlush(new SettlementPeriod(propertyId, 2025, DateRange.ofYear(2025)));
  }

  private SettlementRunResult calculate(long periodId) {
    SettlementPeriod period = periods.findById(periodId).orElseThrow();
    SettlementRunResult result = calculation.calculate(periodId, period.getVersion());
    em.flush();
    em.clear();
    return result;
  }

  private long calculatedAndReleased() {
    SettlementPeriod period = open();
    assertResult(calculate(period.getId()));
    SettlementPeriod calculated = periods.findById(period.getId()).orElseThrow();
    release.release(calculated.getId(), calculated.getVersion());
    em.flush();
    em.clear();
    return calculated.getId();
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

  private static <T> Duration time(Supplier<T> action, java.util.function.Consumer<T> check) {
    long start = System.nanoTime();
    T result = action.get();
    Duration elapsed = Duration.ofNanos(System.nanoTime() - start);
    check.accept(result);
    return elapsed;
  }

  private static void log(String id, String what, List<Duration> runs, Duration limit) {
    LOG.info(
        "T-30 {}: {} took {} ms (limit {} ms, after warm-up)",
        id,
        what,
        runs.stream().map(Duration::toMillis).toList(),
        limit.toMillis());
  }
}
