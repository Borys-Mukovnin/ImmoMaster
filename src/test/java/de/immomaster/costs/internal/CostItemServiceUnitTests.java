package de.immomaster.costs.internal;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import de.immomaster.common.error.BusinessException;
import de.immomaster.common.period.SettlementLock;
import de.immomaster.masterdata.PropertyService;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

/** Cost item rules that need database errors that are hard to produce in an integration test. */
class CostItemServiceUnitTests {

  @Test
  @SuppressWarnings("unchecked")
  @DisplayName(
      "F-31: an item still used by a calculated settlement is not deleted (German message)")
  void deleteReferencedItem() {
    CostItemRepository costItems = mock(CostItemRepository.class);
    InvoiceRepository invoices = mock(InvoiceRepository.class);
    CostDataChangedPublisher changes = mock(CostDataChangedPublisher.class);
    ObjectProvider<SettlementLock> lock = mock(ObjectProvider.class);
    when(lock.getIfAvailable(any())).thenReturn(SettlementLock.none());
    CostItem item =
        new CostItem(
            1,
            2025,
            new CostType(2, "Wasserversorgung", true, false),
            mock(AllocationKey.class),
            "W");
    when(costItems.findById(7L)).thenReturn(Optional.of(item));
    when(invoices.existsByCostItemId(7L)).thenReturn(false);
    doThrow(new DataIntegrityViolationException("fk_settlement_line_cost_item"))
        .when(costItems)
        .flush();
    CostItemServiceImpl service =
        new CostItemServiceImpl(
            costItems,
            mock(CostTypeRepository.class),
            mock(AllocationKeyRepository.class),
            invoices,
            mock(PropertyService.class),
            changes,
            lock);

    assertThatThrownBy(() -> service.delete(7L, item.getVersion()))
        .isInstanceOf(BusinessException.class)
        .hasMessageContaining("berechneten Abrechnung");
    verifyNoInteractions(changes);
  }
}
