package de.immomaster.admin.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.SizeException;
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

  /** {@link #FILE} or {@link #REQUEST} if a size limit caused the failure, otherwise null. */
  private static String exceededLimit(Throwable e) {
    String limit = null;
    // the whole chain: Spring's MaxUploadSizeExceededException may wrap Tomcat's precise cause
    for (Throwable cause = e; cause != null; cause = cause.getCause()) {
      if (cause instanceof FileSizeLimitExceededException) {
        return FILE;
      }
      if (cause instanceof SizeException || cause instanceof MaxUploadSizeExceededException) {
        limit = REQUEST;
      }
    }
    return limit;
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
