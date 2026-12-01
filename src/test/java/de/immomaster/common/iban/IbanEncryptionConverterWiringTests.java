package de.immomaster.common.iban;

import static org.assertj.core.api.Assertions.assertThat;

import de.immomaster.TestcontainersConfiguration;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.resource.beans.spi.ManagedBeanRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * Proves that Hibernate obtains {@link IbanEncryptionConverter} through Spring with the key from
 * {@code immomaster.common.iban-encryption-key} injected, the same path used for
 * {@code @Convert(converter = IbanEncryptionConverter.class)} attributes.
 */
@SpringBootTest(
    properties =
        // Synthetic test-only key (Base64 of 32 zero bytes).
        "immomaster.common.iban-encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import(TestcontainersConfiguration.class)
class IbanEncryptionConverterWiringTests {

  @Autowired EntityManagerFactory emf;

  @Test
  @DisplayName("Hibernate creates the IBAN converter via Spring with the configured key")
  void hibernateCreatesConverterWithKey() {
    ManagedBeanRegistry registry =
        emf.unwrap(SessionFactoryImplementor.class)
            .getServiceRegistry()
            .requireService(ManagedBeanRegistry.class);
    IbanEncryptionConverter converter =
        registry.getBean(IbanEncryptionConverter.class).getBeanInstance();

    String column = converter.convertToDatabaseColumn("DE89370400440532013000");
    assertThat(column).startsWith("v1:");
    assertThat(converter.convertToEntityAttribute(column)).isEqualTo("DE89370400440532013000");
  }
}
