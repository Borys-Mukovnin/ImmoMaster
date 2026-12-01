package de.immomaster.common.iban;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * AES-256-GCM encryption of IBANs (spec 3.6, overview.md §5). Ciphertext format: {@code "v1:" +
 * Base64(12-byte IV ‖ ciphertext ‖ 16-byte tag)}. The version prefix allows a later key rotation
 * without guessing the format.
 *
 * <p>Because every encryption uses a random IV, encrypted IBANs cannot be searched with {@code
 * WHERE iban = ?}. Matching by IBAN (e.g. payer IBAN in a bank import) needs an additional blind
 * index column in the owning module.
 */
public final class IbanCipher {

  private static final String PREFIX = "v1:";
  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private static final int KEY_BYTES = 32;
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecretKeySpec key;
  private final SecureRandom random = new SecureRandom();

  /**
   * Creates a cipher from a raw 256-bit key.
   *
   * @param key exactly 32 bytes
   * @throws IllegalArgumentException if the key does not have 32 bytes
   */
  public IbanCipher(byte[] key) {
    Objects.requireNonNull(key, "key");
    if (key.length != KEY_BYTES) {
      throw new IllegalArgumentException(
          "IBAN encryption key must have " + KEY_BYTES + " bytes, but has " + key.length);
    }
    this.key = new SecretKeySpec(key.clone(), "AES");
  }

  /**
   * Creates a cipher from a Base64-encoded 256-bit key (as stored in the environment variable).
   *
   * @param base64Key the Base64 key, e.g. created with {@code openssl rand -base64 32}
   * @return the cipher
   * @throws IllegalArgumentException if the key is not Base64 or not 32 bytes long
   */
  public static IbanCipher fromBase64(String base64Key) {
    return new IbanCipher(Base64.getDecoder().decode(Objects.requireNonNull(base64Key).trim()));
  }

  /**
   * Encrypts a value with a fresh random IV, so equal IBANs give different ciphertexts.
   *
   * @param plaintext the IBAN, not null
   * @return the versioned ciphertext
   */
  public String encrypt(String plaintext) {
    byte[] iv = new byte[IV_BYTES];
    random.nextBytes(iv);
    try {
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] out = ByteBuffer.allocate(IV_BYTES + encrypted.length).put(iv).put(encrypted).array();
      return PREFIX + Base64.getEncoder().encodeToString(out);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("IBAN encryption failed", e);
    }
  }

  /**
   * Decrypts a value produced by {@link #encrypt(String)}.
   *
   * @param ciphertext the versioned ciphertext
   * @return the IBAN
   * @throws IllegalStateException if the format is unknown, the data was tampered with or the key
   *     is wrong
   */
  public String decrypt(String ciphertext) {
    if (!ciphertext.startsWith(PREFIX)) {
      throw new IllegalStateException("Unknown IBAN ciphertext format");
    }
    try {
      byte[] in = Base64.getDecoder().decode(ciphertext.substring(PREFIX.length()));
      if (in.length <= IV_BYTES) {
        throw new IllegalStateException("IBAN ciphertext too short");
      }
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, in, 0, IV_BYTES));
      byte[] plain = cipher.doFinal(in, IV_BYTES, in.length - IV_BYTES);
      return new String(plain, StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new IllegalStateException("IBAN decryption failed (wrong key or corrupted data)", e);
    }
  }
}
