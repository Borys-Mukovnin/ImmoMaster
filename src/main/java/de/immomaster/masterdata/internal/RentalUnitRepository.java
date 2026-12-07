package de.immomaster.masterdata.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface RentalUnitRepository extends JpaRepository<RentalUnit, Long> {

  List<RentalUnit> findByIdInOrderByPropertyIdAscCodeAsc(Collection<Long> ids);

  List<RentalUnit> findByPropertyIdOrderByCodeAsc(Long propertyId);

  // lower() on both sides, like the unique index uq_rental_unit_property_code
  @Query(
      "select u from RentalUnit u where u.propertyId = :propertyId and lower(u.code) = lower(:code)")
  Optional<RentalUnit> findByCode(long propertyId, String code);

  /** Units of all properties whose code matches a LIKE pattern, ignoring case. */
  @Query(
      "select u from RentalUnit u where lower(u.code) like lower(:pattern) escape '\\'"
          + " order by lower(u.code), u.propertyId, u.id")
  List<RentalUnit> searchByCode(String pattern, Limit limit);

  /** Sum of the living areas, {@code null} if no unit has one. */
  @Query("select sum(u.livingArea) from RentalUnit u where u.propertyId = :propertyId")
  BigDecimal sumLivingArea(long propertyId);

  /** Same for the units rentable on the date, like {@code RentalUnitSummary.isRentableOn}. */
  @Query(
      """
      select sum(u.livingArea) from RentalUnit u
      where u.propertyId = :propertyId
        and (u.rentableFrom is null or u.rentableFrom <= :date)
        and (u.rentableUntil is null or u.rentableUntil >= :date)
      """)
  BigDecimal sumLivingAreaRentableOn(long propertyId, LocalDate date);

  /**
   * Number of units and sum of the living areas per property; properties without units are missing.
   */
  @Query(
      """
      select new de.immomaster.masterdata.internal.UnitStatistics(
        u.propertyId, count(u), sum(u.livingArea))
      from RentalUnit u group by u.propertyId
      """)
  List<UnitStatistics> statisticsByProperty();
}
