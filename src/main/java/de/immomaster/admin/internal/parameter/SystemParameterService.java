package de.immomaster.admin.internal.parameter;

import de.immomaster.common.audit.AuditEvent;
import de.immomaster.common.error.BusinessException;
import de.immomaster.ledger.ChargeType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Maintenance of the system parameters (F-84, UC-14) by the administrator. Keys are fixed. Every
 * value is checked against the rule of its key, so a saved value can always be read by the using
 * module. {@link SystemParametersAdapter} reads the table on every call, so a change applies at
 * once (NF-14).
 */
@Service
@Transactional(readOnly = true)
@PreAuthorize("hasRole('ADMIN')")
public class SystemParameterService {

  /** Action of the audit entries. */
  public static final String AUDIT_ACTION = "SYSTEM_PARAMETER_CHANGED";

  private final SystemParameterRepository parameters;
  private final ApplicationEventPublisher events;

  SystemParameterService(SystemParameterRepository parameters, ApplicationEventPublisher events) {
    this.parameters = parameters;
    this.events = events;
  }

  /**
   * Returns all parameters ordered by key.
   *
   * @return the parameters
   */
  public List<ParameterView> findAll() {
    return parameters.findAllByOrderByKeyAsc().stream().map(SystemParameterService::view).toList();
  }

  /**
   * Returns one parameter.
   *
   * @param key the parameter key
   * @return the parameter, or empty if it does not exist
   */
  public Optional<ParameterView> findByKey(String key) {
    return parameters.findByKey(key).map(SystemParameterService::view);
  }

  /**
   * Returns the rent components of the allocation order (E-03) for the form.
   *
   * @return German names by the component name used in the stored value
   */
  public Map<String, String> allocationComponents() {
    Map<String, String> components = new LinkedHashMap<>();
    for (Map.Entry<ChargeType, String> entry : AllocationOrderRule.COMPONENTS.entrySet()) {
      components.put(entry.getKey().name(), entry.getValue());
    }
    return components;
  }

  /**
   * Changes the value of a parameter and writes an audit entry with the old and new value (F-81).
   * Saving the current value again changes nothing.
   *
   * @param key the parameter key
   * @param value the new value in the stored format (dot as decimal separator)
   * @param expectedVersion the version the administrator started from (F-85)
   * @throws BusinessException with a German message if the parameter does not exist or the value is
   *     not allowed
   * @throws OptimisticLockingFailureException if the parameter was changed in the meantime
   */
  @Transactional
  public void update(String key, String value, long expectedVersion) {
    SystemParameter parameter =
        parameters
            .findByKey(key)
            .orElseThrow(() -> new BusinessException("Der Systemparameter wurde nicht gefunden."));
    String newValue =
        ParameterRules.find(key)
            .orElseThrow(
                () -> new BusinessException("Dieser Systemparameter kann nicht geändert werden."))
            .normalize(value);
    if (parameter.getVersion() != expectedVersion) {
      throw new OptimisticLockingFailureException("parameter " + key + " was changed meanwhile");
    }
    String oldValue = parameter.getValue();
    if (newValue.equals(oldValue)) {
      return;
    }
    String actor = SecurityContextHolder.getContext().getAuthentication().getName();
    parameter.changeValue(newValue, Instant.now(), actor);
    parameters.flush();
    events.publishEvent(
        AuditEvent.of(AUDIT_ACTION, "SystemParameter", key, actor)
            .withDetails(Map.of("from", oldValue, "to", newValue)));
  }

  private static ParameterView view(SystemParameter parameter) {
    Optional<ParameterRule> rule = ParameterRules.find(parameter.getKey());
    return new ParameterView(
        parameter.getKey(),
        parameter.getDescription(),
        parameter.getValue(),
        rule.map(r -> display(r, parameter.getValue())).orElse(parameter.getValue()),
        rule.map(ParameterRule::type).orElse(ParameterType.READ_ONLY),
        rule.map(ParameterRule::hint).orElse(""),
        parameter.getVersion());
  }

  /** A value that was broken outside this service is shown as it is, so it can be corrected. */
  private static String display(ParameterRule rule, String value) {
    try {
      return rule.display(rule.normalize(value));
    } catch (BusinessException e) {
      return value;
    }
  }
}
