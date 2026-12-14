package io.github.defiro.engine.internal;

import io.github.defiro.spec.FieldSpecification;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * The protected fields of a request (legal requirements §3.2, §4.1 and §7.2): its NIF and its IBAN.
 * Each value is encrypted on its own before it is stored, so that it stays unreadable even inside the
 * database, and decrypted when the Engine reads it. Until UC04 gives each field a data category, the
 * answer types {@code nif} and {@code iban} are what make a field protected.
 *
 * <p>AES-256-GCM, with a random IV for every value. The request and the question are bound into each
 * value, so that it cannot be read back under another request or another question. The key comes from
 * {@code defiro.engine.protected-fields-key}, 32 bytes in base64: in production, from the environment
 * (README).
 */
@Component
class ProtectedFields {

    static final Set<String> PROTECTED_TYPES = Set.of(Answers.NIF, Answers.IBAN);

    // The version says which key and cipher a value was encrypted with, should they ever change
    private static final String ENCRYPTED = "enc:v1:";
    private static final String KEY_PROPERTY = "defiro.engine.protected-fields-key";
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKey key;
    private final SecureRandom random = new SecureRandom();

    ProtectedFields(@Value("${" + KEY_PROPERTY + ":}") String key) {
        this.key = new SecretKeySpec(decoded(key), "AES");
    }

    /** The answers as they are stored: the protected ones encrypted, the others as they are. */
    Map<String, Object> sealed(UUID procedure, List<FieldSpecification> form, Map<String, Object> answers) {
        Map<String, Object> sealed = new LinkedHashMap<>(answers);
        for (FieldSpecification field : form) {
            if (PROTECTED_TYPES.contains(field.type()) && answers.get(field.id()) instanceof String value) {
                sealed.put(field.id(), encrypted(procedure, field.id(), value));
            }
        }
        return sealed;
    }

    /**
     * The answers as they were typed. Only the protected ones are decrypted: any other may start like
     * an encrypted one, if that is what the requester typed. An answer stored before its field was
     * protected is read as it is.
     */
    Map<String, Object> opened(UUID procedure, List<FieldSpecification> form, Map<String, Object> stored) {
        Map<String, Object> opened = new LinkedHashMap<>(stored);
        for (FieldSpecification field : form) {
            if (PROTECTED_TYPES.contains(field.type())
                    && stored.get(field.id()) instanceof String text
                    && text.startsWith(ENCRYPTED)) {
                opened.put(field.id(), decrypted(procedure, field.id(), text));
            }
        }
        return opened;
    }

    /**
     * An answer as it goes to who may not see it in full (#109): a NIF keeps its last 3 digits,
     * «••• ••• 414», and an IBAN its first 4 characters and its last 5 digits, «PT50 •••• 9016 3». An
     * answer of any other type, or an empty one, is as it was.
     */
    static Object masked(String type, Object answer) {
        if (answer == null || !PROTECTED_TYPES.contains(type)) {
            return answer;
        }
        String value = answer instanceof String text ? text : "";
        if (Answers.NIF.equals(type) && value.matches("\\d{9}")) {
            return "••• ••• " + value.substring(6);
        }
        if (Answers.IBAN.equals(type) && value.matches("PT50\\d{21}")) {
            return value.substring(0, 4) + " •••• " + value.substring(20, 24) + " " + value.substring(24);
        }
        return "•••";
    }

    /** The answers without the protected ones. */
    static Map<String, Object> leftOut(List<FieldSpecification> form, Map<String, Object> answers) {
        Map<String, Object> others = new LinkedHashMap<>(answers);
        form.stream()
                .filter(field -> PROTECTED_TYPES.contains(field.type()))
                .forEach(field -> others.remove(field.id()));
        return others;
    }

    private String encrypted(UUID procedure, String field, String value) {
        byte[] iv = new byte[IV_BYTES];
        random.nextBytes(iv);
        try {
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, iv, procedure, field);
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] stored = ByteBuffer.allocate(iv.length + encrypted.length)
                    .put(iv)
                    .put(encrypted)
                    .array();
            return ENCRYPTED + Base64.getEncoder().encodeToString(stored);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("A protected answer could not be encrypted", e);
        }
    }

    // The message never has the value, nor what was stored
    private String decrypted(UUID procedure, String field, String text) {
        try {
            byte[] stored = Base64.getDecoder().decode(text.substring(ENCRYPTED.length()));
            Cipher cipher = cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(stored, IV_BYTES), procedure, field);
            return new String(cipher.doFinal(stored, IV_BYTES, stored.length - IV_BYTES), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException(
                    "The answer to «" + field + "» of procedure " + procedure + " could not be decrypted: is "
                            + KEY_PROPERTY + " the key it was stored with?",
                    e);
        }
    }

    private Cipher cipher(int mode, byte[] iv, UUID procedure, String field) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, key, new GCMParameterSpec(TAG_BITS, iv));
        cipher.updateAAD((procedure + "/" + field).getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    private static byte[] decoded(String key) {
        if (key == null || key.isBlank()) {
            throw new IllegalStateException(
                    "Set " + KEY_PROPERTY + ": 32 bytes in base64, for example from «openssl rand -base64 32»");
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(key.strip());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(KEY_PROPERTY + " is not base64", e);
        }
        if (bytes.length != KEY_BYTES) {
            throw new IllegalStateException(KEY_PROPERTY + " has " + bytes.length + " bytes; it needs 32 bytes");
        }
        return bytes;
    }
}
