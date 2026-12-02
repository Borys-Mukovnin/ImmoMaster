package de.immomaster.reporting.internal;

import de.immomaster.reporting.ArrearsEntry;
import de.immomaster.reporting.ArrearsService;
import de.immomaster.reporting.ArrearsUnavailableException;
import de.immomaster.reporting.internal.ArrearsEvaluator.EvaluatedArrears;
import de.immomaster.reporting.internal.ArrearsEvaluator.LedgerNotReadyException;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** F-61: the public arrears API; the work is done by {@link ArrearsEvaluator}. */
@Service
class ArrearsServiceImpl implements ArrearsService {

  private final ArrearsEvaluator evaluator;

  ArrearsServiceImpl(ArrearsEvaluator evaluator) {
    this.evaluator = evaluator;
  }

  @Override
  @Transactional(readOnly = true)
  public List<ArrearsEntry> arrears(Long propertyId, LocalDate referenceDate) {
    try {
      return evaluator.evaluate(propertyId, referenceDate).stream()
          .map(EvaluatedArrears::entry)
          .toList();
    } catch (LedgerNotReadyException e) {
      // TODO #15: remove together with the ledger stub.
      throw new ArrearsUnavailableException(e);
    }
  }
}
