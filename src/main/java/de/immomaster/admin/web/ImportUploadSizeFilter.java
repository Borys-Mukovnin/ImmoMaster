package de.immomaster.admin.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * Leads an import upload above the multipart limit back to the import page with a German message
 * (F-83, UC-13), instead of Tomcat's 413 error page.
 *
 * <p>A filter, not an {@code @ExceptionHandler}: Tomcat already fails while Spring Security's CSRF
 * filter reads the {@code _csrf} field from the multipart body, so the request never reaches a
 * controller. Runs before the security filter chain and only for the import upload; the redirect
 * changes nothing, and the import page itself still requires ADMIN.
 */
class ImportUploadSizeFilter extends OncePerRequestFilter {

  /** The upload URL of {@link CsvImportController#check}. */
  static final String CHECK_URL = "/admin/import/check";

  /** Query parameter of the import page that names the exceeded limit. */
  static final String TOO_LARGE = "tooLarge";

  /** Value of {@link #TOO_LARGE} if one file is above {@code max-file-size}. */
  static final String FILE = "file";

  /** Value of {@link #TOO_LARGE} if the whole upload is above {@code max-request-size}. */
  static final String REQUEST = "request";

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    try {
      chain.doFilter(request, response);
    } catch (RuntimeException | ServletException | IOException e) {
      String limit = exceededLimit(e);
      if (limit == null || response.isCommitted()) {
        throw e;
      }
      response.sendRedirect(request.getContextPath() + "/admin/import?" + TOO_LARGE + "=" + limit);
    }
  }

  /**
   * Tomcat's exceptions for a file above {@code max-file-size} and an upload above {@code
   * max-request-size}. Matched by name: they are internal classes of the servlet container, so the
   * module doesn't compile against them. Too many parts ({@code FileCountLimitExceededException})
   * is not a size problem and keeps the default handling.
   */
  private static final String TOMCAT_FILE_TOO_LARGE =
      "org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException";

  private static final String TOMCAT_REQUEST_TOO_LARGE =
      "org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException";

  /** {@link #FILE} or {@link #REQUEST} if a size limit caused the failure, otherwise null. */
  static String exceededLimit(Throwable e) {
    String limit = null;
    // the whole chain: Spring's MaxUploadSizeExceededException may wrap Tomcat's precise cause
    for (Throwable cause = e; cause != null; cause = cause.getCause()) {
      String name = cause.getClass().getName();
      if (name.equals(TOMCAT_FILE_TOO_LARGE)) {
        return FILE;
      }
      if (name.equals(TOMCAT_REQUEST_TOO_LARGE)) {
        limit = REQUEST;
      } else if (limit == null
          && cause instanceof MaxUploadSizeExceededException
          && !isTooManyParts(cause)) {
        limit = REQUEST;
      }
    }
    return limit;
  }

  private static boolean isTooManyParts(Throwable e) {
    for (Throwable cause = e; cause != null; cause = cause.getCause()) {
      if (cause.getClass().getSimpleName().equals("FileCountLimitExceededException")) {
        return true;
      }
    }
    return false;
  }

  /** Registers the filter for the import upload only, ahead of Spring Security. */
  @Configuration(proxyBeanMethods = false)
  static class Registration {

    @Bean
    FilterRegistrationBean<ImportUploadSizeFilter> importUploadSizeFilter() {
      FilterRegistrationBean<ImportUploadSizeFilter> registration =
          new FilterRegistrationBean<>(new ImportUploadSizeFilter());
      registration.addUrlPatterns(CHECK_URL);
      registration.setOrder(SecurityFilterProperties.DEFAULT_FILTER_ORDER - 1);
      return registration;
    }
  }
}
