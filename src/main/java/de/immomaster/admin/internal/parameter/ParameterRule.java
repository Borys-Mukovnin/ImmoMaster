package de.immomaster.admin.internal.parameter;

import de.immomaster.common.error.BusinessException;

/** Validation and display of one system parameter (F-84). */
interface ParameterRule {

  /** How the value is edited. */
  ParameterType type();

  /** The allowed values as German text for the form. */
  String hint();

  /**
   * Checks a value and returns it in the stored format of {@link
   * de.immomaster.common.parameter.SystemParameters}, so the reading modules can always parse it.
   *
   * @param value the value with a dot as decimal separator
   * @return the normalized value
   * @throws BusinessException with a German message if the value is not allowed
   */
  String normalize(String value);

  /**
   * Returns a normalized value as German text.
   *
   * @param value a value returned by {@link #normalize(String)}
   * @return e.g. "12 Monate"
   */
  String display(String value);
}
