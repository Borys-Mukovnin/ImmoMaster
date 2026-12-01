package de.immomaster.costs.internal;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Degree-day tables (F-37), stored as 12 rows per validity year. */
public interface DegreeDayFactorRepository extends JpaRepository<DegreeDayFactor, Long> {

  /** The 12 rows of a validity year, January first. */
  List<DegreeDayFactor> findByValidFromYearOrderByMonthAsc(int validFromYear);

  /** The latest validity year that is not after the given year, i.e. the table valid then. */
  @Query("select max(f.validFromYear) from DegreeDayFactor f where f.validFromYear <= :year")
  Optional<Integer> findValidFromYearFor(@Param("year") int year);

  /** All validity years, oldest first. */
  @Query("select distinct f.validFromYear from DegreeDayFactor f order by f.validFromYear")
  List<Integer> findValidFromYears();
}
