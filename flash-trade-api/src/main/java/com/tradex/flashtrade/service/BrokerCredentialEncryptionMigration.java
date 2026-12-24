package com.tradex.flashtrade.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class BrokerCredentialEncryptionMigration implements ApplicationRunner {

    private static final Logger log =
            LoggerFactory.getLogger(BrokerCredentialEncryptionMigration.class);

    private final JdbcTemplate jdbc;
    private final BrokerCredentialEncryptionService encryptionService;

    public BrokerCredentialEncryptionMigration(
            JdbcTemplate jdbc,
            BrokerCredentialEncryptionService encryptionService) {
        this.jdbc = jdbc;
        this.encryptionService = encryptionService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        List<LegacyCredential> rows = jdbc.query(
                "SELECT id, app_key, app_secret FROM t_broker_dev_account",
                (resultSet, rowNumber) -> new LegacyCredential(
                        resultSet.getLong("id"),
                        resultSet.getString("app_key"),
                        resultSet.getString("app_secret")));

        int migrated = 0;
        for (LegacyCredential row : rows) {
            String appKey = encryptIfLegacy(row.appKey());
            String appSecret = encryptIfLegacy(row.appSecret());
            if (!appKey.equals(row.appKey()) || !appSecret.equals(row.appSecret())) {
                jdbc.update(
                        "UPDATE t_broker_dev_account SET app_key = ?, app_secret = ? WHERE id = ?",
                        appKey, appSecret, row.id());
                migrated++;
            }
        }
        if (migrated > 0) {
            log.info("Encrypted credentials for {} existing broker developer account(s)", migrated);
        }
    }

    private String encryptIfLegacy(String value) {
        if (value == null) {
            throw new IllegalStateException("Broker developer account credential is null");
        }
        if (value.isBlank() || encryptionService.isEncrypted(value)) {
            return value;
        }
        return encryptionService.encrypt(value);
    }

    private record LegacyCredential(Long id, String appKey, String appSecret) {
    }
}
