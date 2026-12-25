package com.tradex.flashtrade.service;

import com.tradex.flashtrade.exception.BrokerApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BrokerAccountCredentialStoreTest {

    @Mock
    private JdbcTemplate jdbcTemplate;

    @Mock
    private BrokerCredentialEncryptionService encryptionService;

    @Test
    void loadsCredentialOnlyForTheRequestedBrokerAccountAndEnvironment() {
        BrokerAccountCredentialStore store =
                new BrokerAccountCredentialStore(jdbcTemplate, encryptionService);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<String>>any(),
                eq("TRADIER"),
                eq("tradier-account"),
                eq("SANDBOX"),
                eq("SANDBOX"),
                eq("ACCESS_TOKEN")))
                .thenReturn(List.of("encrypted-value"));
        when(encryptionService.decrypt("encrypted-value")).thenReturn("account-token");

        assertThat(store.getAccessTokenForBrokerAccount(
                "TRADIER", "tradier-account", "SANDBOX", "ACCESS_TOKEN"))
                .isEqualTo("account-token");

        verify(jdbcTemplate).query(
                ArgumentMatchers.contains("JOIN t_broker_account a"),
                ArgumentMatchers.<RowMapper<String>>any(),
                eq("TRADIER"),
                eq("tradier-account"),
                eq("SANDBOX"),
                eq("SANDBOX"),
                eq("ACCESS_TOKEN"));
    }

    @Test
    void missingAccountCredentialFailsClosed() {
        BrokerAccountCredentialStore store =
                new BrokerAccountCredentialStore(jdbcTemplate, encryptionService);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<String>>any(),
                eq("TRADIER"),
                eq("tradier-account"),
                eq("SANDBOX"),
                eq("SANDBOX"),
                eq("ACCESS_TOKEN")))
                .thenReturn(List.of());

        assertThatThrownBy(() -> store.getAccessTokenForBrokerAccount(
                "TRADIER", "tradier-account", "SANDBOX", "ACCESS_TOKEN"))
                .isInstanceOf(BrokerApiException.class);
    }
}
