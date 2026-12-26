package com.tradex.flashtrade.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.exception.BrokerApiException;

@Service
public class BrokerAccountCredentialStore {

    private final JdbcTemplate jdbcTemplate;
    private final BrokerCredentialEncryptionService encryptionService;

    public BrokerAccountCredentialStore(
            JdbcTemplate jdbcTemplate,
            BrokerCredentialEncryptionService encryptionService) {
        this.jdbcTemplate = jdbcTemplate;
        this.encryptionService = encryptionService;
    }

    public void saveAccessToken(
            Long brokerAccountId,
            String brokerName,
            String apiEnvironment,
            String credentialType,
            String accessToken,
            String operator) {
        String fingerprint = fingerprint(accessToken);
        jdbcTemplate.update(
                "INSERT INTO t_broker_account_credentials " +
                        "(broker_account_id, api_environment, credential_type, " +
                        "credential_encrypted, credential_fingerprint, validated_at, updated_by) " +
                        "VALUES (?, ?, ?, ?, ?, NOW(6), ?) " +
                        "ON DUPLICATE KEY UPDATE " +
                        "credential_encrypted = VALUES(credential_encrypted), " +
                        "credential_fingerprint = VALUES(credential_fingerprint), " +
                        "validated_at = VALUES(validated_at), " +
                        "updated_by = VALUES(updated_by), updated_at = NOW(6)",
                brokerAccountId,
                apiEnvironment,
                credentialType,
                encryptionService.encrypt(accessToken),
                fingerprint,
                operator);
    }

    public String getAccessToken(
            Long brokerAccountId,
            String apiEnvironment,
            String credentialType) {
        var rows = jdbcTemplate.query(
                "SELECT credential_encrypted FROM t_broker_account_credentials " +
                        "WHERE broker_account_id = ? AND api_environment = ? " +
                        "AND credential_type = ?",
                (rs, rowNum) -> rs.getString("credential_encrypted"),
                brokerAccountId,
                apiEnvironment,
                credentialType);
        if (rows.size() != 1) {
            throw new BrokerApiException(
                    "BROKER",
                    401,
                    "券商账户凭证未配置或映射不唯一");
        }
        return encryptionService.decrypt(rows.get(0));
    }

    public String getAccessTokenForBrokerAccount(
            String brokerCode,
            String accountNo,
            String apiEnvironment,
            String credentialType) {
        var rows = jdbcTemplate.query(
                "SELECT c.credential_encrypted " +
                        "FROM t_broker_account_credentials c " +
                        "JOIN t_broker_account a ON a.id = c.broker_account_id " +
                        "JOIN t_broker b ON b.id = a.broker_id " +
                        "WHERE b.broker_code = ? AND a.account_no = ? " +
                        "AND a.api_environment = ? " +
                        "AND c.api_environment = ? AND c.credential_type = ?",
                (rs, rowNum) -> rs.getString("credential_encrypted"),
                brokerCode,
                accountNo,
                apiEnvironment,
                apiEnvironment,
                credentialType);
        if (rows.size() != 1) {
            throw new BrokerApiException(
                    brokerCode,
                    401,
                    "券商账户凭证未配置或映射不唯一");
        }
        return encryptionService.decrypt(rows.get(0));
    }

    public int deleteCredential(
            Long brokerAccountId,
            String apiEnvironment,
            String credentialType) {
        return jdbcTemplate.update(
                "DELETE FROM t_broker_account_credentials " +
                        "WHERE broker_account_id = ? AND api_environment = ? " +
                        "AND credential_type = ?",
                brokerAccountId,
                apiEnvironment,
                credentialType);
    }

    private String fingerprint(String secret) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(secret.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 unavailable", exception);
        }
    }
}
