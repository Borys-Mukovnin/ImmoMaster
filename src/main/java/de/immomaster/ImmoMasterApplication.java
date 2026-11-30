package de.immomaster;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.modulith.Modulithic;

/**
 * ImmoMaster: property management web application, built as a modular monolith.
 *
 * <p>Each direct sub-package is an application module (see docs/architecture/overview.md). {@code
 * common} is the shared kernel that every module may use.
 */
@Modulithic(systemName = "ImmoMaster", sharedModules = "common")
@SpringBootApplication
public class ImmoMasterApplication {

  public static void main(String[] args) {
    SpringApplication.run(ImmoMasterApplication.class, args);
  }
}
