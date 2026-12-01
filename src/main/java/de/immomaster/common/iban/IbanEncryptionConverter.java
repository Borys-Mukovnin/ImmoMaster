package de.immomaster.common.iban;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.beans.factory.annotation.Value;

/**
 * Encrypts IBAN columns ({@code TEXT}) with AES-256-GCM. Not applied automatically: annotate the
 * attribute with {@code @Convert(converter = IbanEncryptionConverter.class)}.
 *
 * <p>Hibernate creates this converter through Spring, which injects the key from {@code
 * immomaster.common.iban-encryption-key} (env var {@code IMMOMASTER_IBAN_ENCRYPTION_KEY}, Base64 of
 * 32 bytes). Without a key the application still starts, but reading or writing an IBAN fails with
 * a clear message, so a missing key never leads to plaintext in the database.
 */
@Converter
public class IbanEncryptionConverter implements AttributeConverter<String, String> {

  private final IbanCipher cipher;

  /**
   * Creates the converter.
   *
   * @param base64Key the Base64-encoded 256-bit key; blank if not configured
   */
  public IbanEncryptionConverter(
      @Value("${immomaster.common.iban-encryption-key:}") String base64Key) {
    this.cipher =
        base64Key == null || base64Key.isBlank() ? null : IbanCipher.fromBase64(base64Key);
  }

  @Override
  public String convertToDatabaseColumn(String attribute) {
    return attribute == null ? null : requireCipher().encrypt(attribute);
  }

  @Override
  public String convertToEntityAttribute(String dbData) {
    return dbData == null ? null : requireCipher().decrypt(dbData);
  }

  private IbanCipher requireCipher() {
    if (cipher == null) {
      throw new IllegalStateException(
          "IBAN encryption key missing: set IMMOMASTER_IBAN_ENCRYPTION_KEY (Base64 of 32 bytes)");
    }
    return cipher;
  }
}
