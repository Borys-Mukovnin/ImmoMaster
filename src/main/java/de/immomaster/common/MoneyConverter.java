package de.immomaster.common;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.math.BigDecimal;

/**
 * Maps {@link Money} attributes to {@code NUMERIC} columns ({@code NUMERIC(14,2)} for booked
 * amounts, {@code NUMERIC(24,10)} for intermediate values). Applied automatically to every {@code
 * Money} attribute. It does not round: round explicitly with {@link Money#rounded()} before booking
 * (R-12).
 */
@Converter(autoApply = true)
public class MoneyConverter implements AttributeConverter<Money, BigDecimal> {

  @Override
  public BigDecimal convertToDatabaseColumn(Money attribute) {
    return attribute == null ? null : attribute.amount();
  }

  @Override
  public Money convertToEntityAttribute(BigDecimal dbData) {
    return dbData == null ? null : Money.of(dbData);
  }
}
