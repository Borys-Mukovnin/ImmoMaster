package de.immomaster.admin.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.apache.tomcat.util.http.fileupload.impl.FileCountLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.FileSizeLimitExceededException;
import org.apache.tomcat.util.http.fileupload.impl.SizeLimitExceededException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/** Which failures of an import upload count as "too large" (F-83). */
class ImportUploadSizeFilterTests {

  @Test
  @DisplayName("F-83: Tomcat's file and request size limits are told apart")
  void sizeLimits() {
    assertThat(
            ImportUploadSizeFilter.exceededLimit(
                new InvalidParameterException(
                    new FileSizeLimitExceededException("too large", 2, 1), 413)))
        .isEqualTo(ImportUploadSizeFilter.FILE);
    assertThat(
            ImportUploadSizeFilter.exceededLimit(
                new MaxUploadSizeExceededException(
                    -1,
                    new IllegalStateException(new SizeLimitExceededException("too large", 2, 1)))))
        .isEqualTo(ImportUploadSizeFilter.REQUEST);
  }

  @Test
  @DisplayName("F-83: too many parts or other failures keep the default handling")
  void otherFailures() {
    assertThat(
            ImportUploadSizeFilter.exceededLimit(
                new MaxUploadSizeExceededException(
                    -1,
                    new IllegalStateException(new FileCountLimitExceededException("parts", 50)))))
        .isNull();
    assertThat(ImportUploadSizeFilter.exceededLimit(new IllegalStateException("other"))).isNull();
  }
}
