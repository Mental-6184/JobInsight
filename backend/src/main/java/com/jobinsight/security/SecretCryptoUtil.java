package com.jobinsight.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/**
 * 敏感字段（如 LLM API Key）AES-256-GCM 加密落库工具
 * 密文格式：ENC:v1:<base64(iv)>:<base64(ciphertext+tag)>
 */
@Slf4j
@Component
public class SecretCryptoUtil {

    public static final String PREFIX = "ENC:v1:";
    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;

    private final SecretKeySpec keySpec;
    private final boolean independentMasterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public SecretCryptoUtil(String masterKey, String fallbackSecret) {
        this(masterKey, fallbackSecret, false);
    }

    @Autowired
    public SecretCryptoUtil(
            @Value("${jobinsight.crypto.master-key:}") String masterKey,
            @Value("${jobinsight.jwt.secret:JobInsight-Default-Fallback-Key-2026}") String fallbackSecret,
            Environment env
    ) {
        this(masterKey, fallbackSecret, isProdProfile(env));
    }

    private SecretCryptoUtil(String masterKey, String fallbackSecret, boolean strictProd) {
        boolean hasIndependent = StringUtils.hasText(masterKey) && masterKey.trim().length() >= 16;
        if (strictProd && (!StringUtils.hasText(masterKey) || masterKey.trim().length() < 32)) {
            throw new IllegalStateException("Production profile requires independent jobinsight.crypto.master-key (>= 32 chars)");
        }
        this.independentMasterKey = hasIndependent;
        if (!hasIndependent) {
            log.warn("jobinsight.crypto.master-key is not configured; falling back to derived JWT secret key (dev only).");
        }
        String source = StringUtils.hasText(masterKey) ? masterKey.trim() : fallbackSecret;
        this.keySpec = deriveKey(source);
    }

    private static boolean isProdProfile(Environment env) {
        return env != null && Arrays.stream(env.getActiveProfiles())
                .anyMatch(p -> "prod".equalsIgnoreCase(p) || "production".equalsIgnoreCase(p));
    }

    public boolean isIndependentMasterKeyConfigured() {
        return independentMasterKey;
    }

    private static SecretKeySpec deriveKey(String secret) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(secret.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(digest, "AES");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to derive AES key", e);
        }
    }

    public boolean isEncrypted(String value) {
        return StringUtils.hasText(value) && value.startsWith(PREFIX);
    }

    public String encrypt(String plaintext) {
        if (!StringUtils.hasText(plaintext)) return plaintext;
        if (isEncrypted(plaintext)) return plaintext;
        try {
            byte[] iv = new byte[IV_BYTES];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherBytes = cipher.doFinal(plaintext.trim().getBytes(StandardCharsets.UTF_8));
            return PREFIX
                    + Base64.getEncoder().encodeToString(iv)
                    + ":"
                    + Base64.getEncoder().encodeToString(cipherBytes);
        } catch (Exception e) {
            throw new IllegalStateException("AES-GCM encryption failed", e);
        }
    }

    public String decrypt(String stored) {
        if (!StringUtils.hasText(stored)) return stored;
        if (!isEncrypted(stored)) {
            // 兼容尚未迁移的历史明文值
            return stored;
        }
        try {
            String payload = stored.substring(PREFIX.length());
            String[] parts = payload.split(":", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException("Malformed ciphertext");
            }
            byte[] iv = Base64.getDecoder().decode(parts[0]);
            byte[] cipherBytes = Base64.getDecoder().decode(parts[1]);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(TAG_BITS, iv));
            byte[] plainBytes = cipher.doFinal(cipherBytes);
            return new String(plainBytes, StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("AES-GCM decryption failed", e);
        }
    }
}
