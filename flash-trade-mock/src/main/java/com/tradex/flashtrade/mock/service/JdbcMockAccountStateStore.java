package com.tradex.flashtrade.mock.service;

import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcMockAccountStateStore implements MockAccountStateStore {

    private static final String UPDATE_STATE_SQL = """
            UPDATE mock_broker_account_states
            SET state_json = ?, updated_at = CURRENT_TIMESTAMP
            WHERE broker_name = ? AND account_id = ?
            """;

    private final JdbcTemplate jdbcTemplate;

    public JdbcMockAccountStateStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<String> findState(String brokerName, String accountId) {
        List<String> states = jdbcTemplate.query(
                """
                SELECT state_json
                FROM mock_broker_account_states
                WHERE broker_name = ? AND account_id = ?
                """,
                (resultSet, rowNumber) -> resultSet.getString("state_json"),
                brokerName,
                accountId);
        return states.stream().findFirst();
    }

    @Override
    public void saveState(String brokerName, String accountId, String stateJson) {
        if (jdbcTemplate.update(UPDATE_STATE_SQL, stateJson, brokerName, accountId) > 0) {
            return;
        }
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO mock_broker_account_states (
                        broker_name, account_id, state_json
                    ) VALUES (?, ?, ?)
                    """,
                    brokerName,
                    accountId,
                    stateJson);
        } catch (DuplicateKeyException exception) {
            jdbcTemplate.update(UPDATE_STATE_SQL, stateJson, brokerName, accountId);
        }
    }
}
