package de.immomaster;

import org.springframework.boot.SpringApplication;

/**
 * Runs the app locally against a throwaway PostgreSQL container: {@code ./mvnw
 * spring-boot:test-run}.
 */
public class TestImmoMasterApplication {

  public static void main(String[] args) {
    SpringApplication.from(ImmoMasterApplication::main)
        .with(TestcontainersConfiguration.class)
        .run(args);
  }
}
