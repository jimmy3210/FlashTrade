package com.tradex.flashtrade.service;

import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Service
public class BrokerCredentialEncryptionService {

    private static final String PREFIX = "enc:v1:";
    private static final int KEY_LENGTH_BYTES = 32;
    private static final int NONCE_LENGTH_BYTES = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final Path keyFile;
    private volatile SecretKeySpec cachedKey;

    public BrokerCredentialEncryptionService(
            @Value("${app.security.broker-dev-account.encryption-key-file:/run/secrets/broker_dev_account_encryption_key}")
            String keyFile) {
        this.keyFile = keyFile == null || keyFile.isBlank() ? null : Path.of(keyFile.trim());
    }

    public String encrypt(String plaintext) {
        byte[] nonce = new byte[NONCE_LENGTH_BYTES];
        SECURE_RANDOM.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, loadKey(), new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            byte[] ciphertext = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            ByteBuffer payload = ByteBuffer.allocate(nonce.length + ciphertext.length);
            payload.put(nonce);
            payload.put(ciphertext);
            return PREFIX + Base64.getEncoder().encodeToString(payload.array());
        } catch (GeneralSecurityException exception) {
            throw encryptionUnavailable();
        }
    }

    String decrypt(String encryptedValue) {
        if (!isEncrypted(encryptedValue)) {
            throw encryptionUnavailable();
        }
        try {
            byte[] payload = Base64.getDecoder().decode(encryptedValue.substring(PREFIX.length()));
            if (payload.length <= NONCE_LENGTH_BYTES) {
                throw encryptionUnavailable();
            }
            ByteBuffer buffer = ByteBuffer.wrap(payload);
            byte[] nonce = new byte[NONCE_LENGTH_BYTES];
            buffer.get(nonce);
            byte[] ciphertext = new byte[buffer.remaining()];
            buffer.get(ciphertext);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, loadKey(), new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw encryptionUnavailable();
        }
    }

    boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private SecretKeySpec loadKey() {
        SecretKeySpec key = cachedKey;
        if (key != null) {
            return key;
        }
        if (keyFile == null) {
            throw encryptionUnavailable();
        }

        synchronized (this) {
            key = cachedKey;
            if (key != null) {
                return key;
            }
            try {
                byte[] decoded = Base64.getDecoder().decode(
                        Files.readString(keyFile, StandardCharsets.UTF_8).trim());
                if (decoded.length != KEY_LENGTH_BYTES) {
                    throw encryptionUnavailable();
                }
                key = new SecretKeySpec(decoded, "AES");
                cachedKey = key;
                return key;
            } catch (IOException | IllegalArgumentException | SecurityException exception) {
                throw encryptionUnavailable();
            }
        }
    }

    private BusinessException encryptionUnavailable() {
        return new BusinessException(
                ErrorCode.BROKER_UNAVAILABLE,
                "券商凭据加密密钥不可用；请检查本地 Secret 配置");
    }
}
