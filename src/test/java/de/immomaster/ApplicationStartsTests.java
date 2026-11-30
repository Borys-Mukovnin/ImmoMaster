package de.immomaster;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/** The full application context starts against a real PostgreSQL 17 and Flyway runs. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ApplicationStartsTests {

  @Test
  @DisplayName("Application context starts with PostgreSQL 17 and Flyway")
  void contextLoads() {}
}
