package com.tradex.flashtrade.service;

import com.tradex.flashtrade.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.security.SecureRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BrokerCredentialEncryptionServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void encryptsWithFreshNonceAndDecryptsOnlyWithConfiguredKey() throws Exception {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        Path keyFile = tempDir.resolve("broker-key.txt");
        Files.writeString(keyFile, Base64.getEncoder().encodeToString(key));
        BrokerCredentialEncryptionService service =
                new BrokerCredentialEncryptionService(keyFile.toString());

        String first = service.encrypt("test-app-secret");
        String second = service.encrypt("test-app-secret");

        assertThat(first).startsWith("enc:v1:").doesNotContain("test-app-secret");
        assertThat(second).isNotEqualTo(first);
        assertThat(service.decrypt(first)).isEqualTo("test-app-secret");
    }

    @Test
    void rejectsTamperedCiphertextAndInvalidKeyLength() throws Exception {
        byte[] key = new byte[32];
        Path keyFile = tempDir.resolve("broker-key.txt");
        Files.writeString(keyFile, Base64.getEncoder().encodeToString(key));
        BrokerCredentialEncryptionService service =
                new BrokerCredentialEncryptionService(keyFile.toString());
        String encrypted = service.encrypt("test-app-key");
        byte[] ciphertext = Base64.getDecoder().decode(encrypted.substring("enc:v1:".length()));
        ciphertext[ciphertext.length - 1] ^= 1;
        String tampered = "enc:v1:" + Base64.getEncoder().encodeToString(ciphertext);

        assertThatThrownBy(() -> service.decrypt(tampered))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("加密密钥不可用");

        Path invalidKeyFile = tempDir.resolve("invalid-key.txt");
        Files.writeString(invalidKeyFile, Base64.getEncoder().encodeToString(new byte[16]));
        BrokerCredentialEncryptionService invalidKeyService =
                new BrokerCredentialEncryptionService(invalidKeyFile.toString());
        assertThatThrownBy(() -> invalidKeyService.encrypt("test"))
                .isInstanceOf(BusinessException.class);
    }
}
