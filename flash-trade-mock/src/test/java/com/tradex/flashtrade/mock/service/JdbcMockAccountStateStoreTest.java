package com.tradex.flashtrade.mock.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tradex.flashtrade.mock.dto.MockOrderRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.JdbcTest;
import org.springframework.context.annotation.Import;

@JdbcTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:mock-state;MODE=MySQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.sql.init.mode=always"
})
@Import(JdbcMockAccountStateStore.class)
class JdbcMockAccountStateStoreTest {

    @Autowired
    private MockAccountStateStore stateStore;

    @Test
    void persistsAndUpdatesStateByBrokerAndAccount() {
        stateStore.saveState("TASTYTRADE", "account-1", "{\"orders\":[]}");
        stateStore.saveState("TASTYTRADE", "account-1", "{\"orders\":[1]}");
        stateStore.saveState("SCHWAB", "account-1", "{\"orders\":[2]}");

        assertThat(stateStore.findState("TASTYTRADE", "account-1"))
                .contains("{\"orders\":[1]}");
        assertThat(stateStore.findState("SCHWAB", "account-1"))
                .contains("{\"orders\":[2]}");
        assertThat(stateStore.findState("TASTYTRADE", "account-2")).isEmpty();
    }

    @Test
    void clientCreatedOrderAndPositionSurviveMockStrategyRestart() {
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        String accountId = "restart-account";
        TastytradeMockStrategy firstInstance =
                new TastytradeMockStrategy(stateStore, objectMapper);

        var placedOrder = firstInstance.placeOrder(
                accountId, new MockOrderRequest(
                        "SPY", "SELL", "MARKET", 100, null,
                        null, "DAY", null, "client-order-1", 585.25));
        var savedPositions = firstInstance.getPositions(accountId);
        var savedTrades = firstInstance.getTrades(accountId);

        TastytradeMockStrategy restartedInstance =
                new TastytradeMockStrategy(stateStore, objectMapper);

        assertThat(restartedInstance.getOrders(accountId)).containsExactly(placedOrder);
        assertThat(restartedInstance.getPositions(accountId)).isEqualTo(savedPositions);
        assertThat(restartedInstance.getTrades(accountId)).isEqualTo(savedTrades);
        assertThat(placedOrder.averageFillPrice()).isNotNull();
    }
}
