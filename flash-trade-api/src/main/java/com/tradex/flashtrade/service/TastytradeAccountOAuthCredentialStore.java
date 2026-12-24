package com.tradex.flashtrade.service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.HexFormat;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;

@Service
public class TastytradeAccountOAuthCredentialStore {

    private static final String ACCOUNT_CREDENTIAL_SQL =
            "SELECT c.id, c.client_secret_encrypted, c.refresh_token_encrypted, c.updated_at " +
                    "FROM t_tastytrade_account_oauth_credentials c " +
                    "JOIN t_broker_account a ON a.id = c.broker_account_id " +
                    "JOIN t_broker b ON b.id = a.broker_id " +
                    "WHERE b.broker_code = 'TASTYTRADE' AND a.account_no = ? " +
                    "AND c.api_environment = a.api_environment AND a.api_environment = ?";

    private final JdbcTemplate jdbc;
    private final BrokerCredentialEncryptionService encryptionService;

    public TastytradeAccountOAuthCredentialStore(
            JdbcTemplate jdbc,
            BrokerCredentialEncryptionService encryptionService) {
        this.jdbc = jdbc;
        this.encryptionService = encryptionService;
    }

    public AccountCredentials getCredentials(String accountNumber, BrokerMode mode) {
        List<EncryptedCredentials> rows = jdbc.query(
                ACCOUNT_CREDENTIAL_SQL,
                this::mapCredentials,
                accountNumber,
                toApiEnvironment(mode));
        if (rows.size() != 1) {
            throw new BrokerApiException(
                    "TASTYTRADE",
                    401,
                    "Tastytrade " + mode.name() + " OAuth 凭证未配置或账户映射不唯一");
        }
        EncryptedCredentials row = rows.get(0);
        return new AccountCredentials(
                row.id(),
                encryptionService.decrypt(row.clientSecret()),
                encryptionService.decrypt(row.refreshToken()),
                row.updatedAt());
    }

    public boolean hasCredentials(String accountNumber, BrokerMode mode) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(1) FROM t_tastytrade_account_oauth_credentials c " +
                        "JOIN t_broker_account a ON a.id = c.broker_account_id " +
                        "JOIN t_broker b ON b.id = a.broker_id " +
                        "WHERE b.broker_code = 'TASTYTRADE' AND a.account_no = ? AND c.api_environment = ?",
                Integer.class,
                accountNumber,
                toApiEnvironment(mode));
        return count != null && count == 1;
    }

    public int deleteCredentials(Long brokerAccountId) {
        return jdbc.update(
                "DELETE FROM t_tastytrade_account_oauth_credentials WHERE broker_account_id = ?",
                brokerAccountId);
    }

    public void assertEncryptionAvailable() {
        encryptionService.encrypt("encryption-preflight");
    }

    public void saveValidatedCredentials(
            Long brokerAccountId,
            BrokerMode mode,
            String clientSecret,
            String refreshToken,
            String operatorUsername) {
        jdbc.update(
                "INSERT INTO t_tastytrade_account_oauth_credentials " +
                        "(broker_account_id, api_environment, client_secret_encrypted, refresh_token_encrypted, " +
                        "validated_at, updated_by) VALUES (?, ?, ?, ?, NOW(6), ?) " +
                        "ON DUPLICATE KEY UPDATE client_secret_encrypted = VALUES(client_secret_encrypted), " +
                        "refresh_token_encrypted = VALUES(refresh_token_encrypted), " +
                        "validated_at = VALUES(validated_at), updated_by = VALUES(updated_by), " +
                        "updated_at = NOW(6)",
                brokerAccountId,
                toApiEnvironment(mode),
                encryptionService.encrypt(clientSecret),
                encryptionService.encrypt(refreshToken),
                operatorUsername);
    }

    public boolean updateRefreshTokenIfCurrent(
            String accountNumber,
            BrokerMode mode,
            String currentClientSecret,
            String currentRefreshToken,
            String refreshedRefreshToken) {
        List<EncryptedCredentials> rows = jdbc.query(
                ACCOUNT_CREDENTIAL_SQL,
                this::mapCredentials,
                accountNumber,
                toApiEnvironment(mode));
        if (rows.size() != 1) {
            return false;
        }
        EncryptedCredentials current = rows.get(0);
        if (!currentClientSecret.equals(encryptionService.decrypt(current.clientSecret()))
                || !currentRefreshToken.equals(encryptionService.decrypt(current.refreshToken()))) {
            return false;
        }
        return jdbc.update(
                "UPDATE t_tastytrade_account_oauth_credentials c " +
                        "JOIN t_broker_account a ON a.id = c.broker_account_id " +
                        "JOIN t_broker b ON b.id = a.broker_id " +
                        "SET c.refresh_token_encrypted = ?, c.updated_at = NOW(6) " +
                        "WHERE b.broker_code = 'TASTYTRADE' AND a.account_no = ? " +
                        "AND c.api_environment = a.api_environment AND c.api_environment = ? " +
                        "AND c.id = ? AND c.client_secret_encrypted = ? AND c.refresh_token_encrypted = ?",
                encryptionService.encrypt(refreshedRefreshToken),
                accountNumber,
                toApiEnvironment(mode),
                current.id(),
                current.clientSecret(),
                current.refreshToken()) == 1;
    }

    public String credentialFingerprint(String accountNumber, BrokerMode mode) {
        AccountCredentials credentials = getCredentials(accountNumber, mode);
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((credentials.clientSecret() + '\0' + credentials.refreshToken())
                            .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private EncryptedCredentials mapCredentials(ResultSet resultSet, int rowNumber) throws SQLException {
        Timestamp updatedAt = resultSet.getTimestamp("updated_at");
        return new EncryptedCredentials(
                resultSet.getLong("id"),
                resultSet.getString("client_secret_encrypted"),
                resultSet.getString("refresh_token_encrypted"),
                updatedAt == null ? null : updatedAt.toLocalDateTime());
    }

    private String toApiEnvironment(BrokerMode mode) {
        if (mode == BrokerMode.SANDBOX) {
            return "SANDBOX";
        }
        if (mode == BrokerMode.PRODUCTION) {
            return "LIVE";
        }
        throw new IllegalArgumentException("MOCK does not have OAuth credentials");
    }

    private record EncryptedCredentials(
            Long id,
            String clientSecret,
            String refreshToken,
            LocalDateTime updatedAt) {
    }

    public record AccountCredentials(
            Long id,
            String clientSecret,
            String refreshToken,
            LocalDateTime updatedAt) {
    }
}
