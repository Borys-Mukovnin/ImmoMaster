package de.immomaster.masterdata.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Gives every page the properties for the selector in the header (3.5, figure 7). Lives in
 * masterdata because the properties are its data; {@code common} may not depend on masterdata. The
 * shared layout shows the selector only if {@code layoutProperties} is set.
 */
@ControllerAdvice(basePackages = "de.immomaster")
class HeaderPropertiesAdvice {

  private static final Logger log = LoggerFactory.getLogger(HeaderPropertiesAdvice.class);
  private static final Pattern PROPERTY_PATH = Pattern.compile("^/properties/(\\d{1,18})(/.*)?$");

  /**
   * An entry of the selector.
   *
   * @param id the property
   * @param label name and city, as in figure 7
   */
  record HeaderProperty(long id, String label) {}

  private final PropertyService properties;

  HeaderPropertiesAdvice(PropertyService properties) {
    this.properties = properties;
  }

  /**
   * The active properties, plus the property of the page if it is inactive, so the selector still
   * shows it. Null without a login and for the error page, which must not fail again because of the
   * header.
   */
  @ModelAttribute("layoutProperties")
  List<HeaderProperty> layoutProperties(HttpServletRequest request, Principal principal) {
    if (principal == null || request.getDispatcherType() == DispatcherType.ERROR) {
      return null;
    }
    try {
      List<PropertySummary> active = properties.findActive();
      List<HeaderProperty> entries = new ArrayList<>(active.stream().map(this::entry).toList());
      Long current = propertyOf(request);
      if (current != null && active.stream().noneMatch(p -> p.id().equals(current))) {
        properties.findById(current).ifPresent(p -> entries.add(entry(p)));
      }
      return entries;
    } catch (DataAccessException e) {
      // The page itself reports the problem; the header just leaves the selector out.
      log.warn("Header properties not available: {}", e.getMessage());
      return null;
    }
  }

  /** The property of the page, e.g. 7 on {@code /properties/7/occupancy}, so it is preselected. */
  @ModelAttribute("layoutPropertyId")
  Long layoutPropertyId(HttpServletRequest request) {
    return propertyOf(request);
  }

  private static Long propertyOf(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    Matcher matcher = PROPERTY_PATH.matcher(path);
    return matcher.matches() ? Long.valueOf(matcher.group(1)) : null;
  }

  private HeaderProperty entry(PropertySummary property) {
    String city = property.address() == null ? null : property.address().city();
    return new HeaderProperty(
        property.id(),
        city == null || city.isBlank() ? property.name() : property.name() + ", " + city);
  }
}
