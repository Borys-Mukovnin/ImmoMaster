package de.immomaster.common.iban;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IbanEncryptionTest {

  // Test-only keys, generated for this test.
  private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
  private static final String OTHER_KEY =
      Base64.getEncoder().encodeToString("0123456789abcdef0123456789abcdef".getBytes());
  private static final String IBAN = "DE89370400440532013000";

  @Test
  @DisplayName("encrypts with AES-256-GCM and decrypts back")
  void roundTrip() {
    IbanCipher cipher = IbanCipher.fromBase64(KEY);
    String encrypted = cipher.encrypt(IBAN);
    assertThat(encrypted).startsWith("v1:").doesNotContain(IBAN);
    assertThat(cipher.decrypt(encrypted)).isEqualTo(IBAN);
  }

  @Test
  @DisplayName("uses a fresh IV, so equal IBANs give different ciphertexts")
  void randomIv() {
    IbanCipher cipher = IbanCipher.fromBase64(KEY);
    assertThat(cipher.encrypt(IBAN)).isNotEqualTo(cipher.encrypt(IBAN));
  }

  @Test
  @DisplayName("rejects keys that are not 256 bits")
  void rejectsWrongKeyLength() {
    assertThatThrownBy(() -> new IbanCipher(new byte[16]))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(() -> IbanCipher.fromBase64("not base64!"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("fails on wrong key, tampered data and unknown format")
  void detectsTampering() {
    IbanCipher cipher = IbanCipher.fromBase64(KEY);
    String encrypted = cipher.encrypt(IBAN);
    assertThatThrownBy(() -> IbanCipher.fromBase64(OTHER_KEY).decrypt(encrypted))
        .isInstanceOf(IllegalStateException.class);

    byte[] raw = Base64.getDecoder().decode(encrypted.substring(3));
    raw[raw.length - 1] ^= 1;
    String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);
    assertThatThrownBy(() -> cipher.decrypt(tampered)).isInstanceOf(IllegalStateException.class);

    assertThatThrownBy(() -> cipher.decrypt(IBAN)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> cipher.decrypt("v1:AAAA")).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> cipher.decrypt("v1:%%%")).isInstanceOf(IllegalStateException.class);
  }

  @Test
  @DisplayName("JPA converter encrypts on write, decrypts on read and passes null through")
  void converter() {
    IbanEncryptionConverter converter = new IbanEncryptionConverter(KEY);
    String column = converter.convertToDatabaseColumn(IBAN);
    assertThat(column).startsWith("v1:");
    assertThat(converter.convertToEntityAttribute(column)).isEqualTo(IBAN);
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
    assertThat(converter.convertToEntityAttribute(null)).isNull();
  }

  @Test
  @DisplayName("converter without key never writes plaintext")
  void converterWithoutKey() {
    IbanEncryptionConverter converter = new IbanEncryptionConverter("");
    assertThatThrownBy(() -> converter.convertToDatabaseColumn(IBAN))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("IMMOMASTER_IBAN_ENCRYPTION_KEY");
    assertThatThrownBy(() -> new IbanEncryptionConverter(null).convertToEntityAttribute("v1:x"))
        .isInstanceOf(IllegalStateException.class);
    assertThat(converter.convertToDatabaseColumn(null)).isNull();
  }
}
