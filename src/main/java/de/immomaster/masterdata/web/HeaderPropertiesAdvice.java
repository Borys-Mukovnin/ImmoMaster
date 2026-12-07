package de.immomaster.masterdata.web;

import de.immomaster.masterdata.PropertyService;
import de.immomaster.masterdata.PropertySummary;
import jakarta.servlet.http.HttpServletRequest;
import java.security.Principal;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/**
 * Gives every page the properties for the selector in the header (3.5, figure 7). Lives in
 * masterdata because the properties are its data; {@code common} may not depend on masterdata. The
 * shared layout shows the selector only if {@code layoutProperties} is set.
 */
@ControllerAdvice
class HeaderPropertiesAdvice {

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

  /** The active properties for a logged-in user's page, null otherwise (and for form posts). */
  @ModelAttribute("layoutProperties")
  List<HeaderProperty> layoutProperties(HttpServletRequest request, Principal principal) {
    if (principal == null || !"GET".equals(request.getMethod())) {
      return null;
    }
    return properties.findActive().stream().map(HeaderPropertiesAdvice::entry).toList();
  }

  /** The property of the page, e.g. 7 on {@code /properties/7/occupancy}, so it is preselected. */
  @ModelAttribute("layoutPropertyId")
  Long layoutPropertyId(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    Matcher matcher = PROPERTY_PATH.matcher(path);
    return matcher.matches() ? Long.valueOf(matcher.group(1)) : null;
  }

  private static HeaderProperty entry(PropertySummary property) {
    String city = property.address() == null ? null : property.address().city();
    return new HeaderProperty(
        property.id(),
        city == null || city.isBlank() ? property.name() : property.name() + ", " + city);
  }
}
