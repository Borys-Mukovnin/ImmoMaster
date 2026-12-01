package de.immomaster.common.error;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

import de.immomaster.common.period.SettlementPeriodLockedException;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Controller;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;

class GlobalExceptionHandlerTest {

  @Controller
  static class FailingController {

    @GetMapping("/business")
    String business() {
      throw new BusinessException("Die Belegung überschneidet sich.");
    }

    @GetMapping("/locked-period")
    String lockedPeriod() {
      throw new SettlementPeriodLockedException();
    }

    @GetMapping("/stale")
    String stale() {
      throw new ObjectOptimisticLockingFailureException("Lease", 10L);
    }

    @GetMapping("/stale-jpa")
    String staleJpa() {
      throw new OptimisticLockException("stale");
    }
  }

  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    mvc =
        MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();
  }

  @Test
  @DisplayName("shows the German message of a business rule violation with status 422")
  void businessException() throws Exception {
    mvc.perform(get("/business"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(view().name(GlobalExceptionHandler.VIEW))
        .andExpect(model().attribute("message", "Die Belegung überschneidet sich."));
  }

  @Test
  @DisplayName("F-46: a locked settlement period is reported as a business rule violation")
  void lockedPeriod() throws Exception {
    mvc.perform(get("/locked-period"))
        .andExpect(status().isUnprocessableContent())
        .andExpect(
            model()
                .attribute(
                    "message",
                    org.hamcrest.Matchers.containsString("freigegebene Abrechnung gesperrt")));
  }

  @Test
  @DisplayName("F-85: a concurrent change is rejected with a German hint and status 409")
  void optimisticLock() throws Exception {
    mvc.perform(get("/stale"))
        .andExpect(status().isConflict())
        .andExpect(view().name(GlobalExceptionHandler.VIEW))
        .andExpect(model().attribute("message", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE));
    mvc.perform(get("/stale-jpa"))
        .andExpect(status().isConflict())
        .andExpect(model().attribute("message", GlobalExceptionHandler.OPTIMISTIC_LOCK_MESSAGE));
  }
}
