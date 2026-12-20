package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.dto.portfolio.PositionPushMessage;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class PositionPushServiceTest {

    @Test
    void pushesOnlyTheFreshBrokerPositionSnapshot() {
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        UserRepository userRepository = mock(UserRepository.class);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);

        User user = new User();
        user.setId(7L);
        user.setUserId("trader");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        BrokerAccountDto boundAccount = new BrokerAccountDto();
        boundAccount.setAccountNo("account-1");
        boundAccount.setBrokerCode("TASTYTRADE");
        boundAccount.setCurrentBindingUserId(7L);
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(7L, "account-1"))
                .thenReturn(Optional.of(boundAccount));

        BrokerPosition brokerPosition = BrokerPosition.builder()
                .symbol("aapl")
                .quantity(new BigDecimal("2.5"))
                .averageCost(new BigDecimal("100"))
                .build();
        BrokerPortfolio portfolio = BrokerPortfolio.builder()
                .accountId("account-1")
                .brokerName("TASTYTRADE")
                .positions(List.of(brokerPosition))
                .build();

        PositionPushService service = new PositionPushService(
                messagingTemplate,
                userRepository,
                brokerAccountService);

        service.pushFreshPositions(7L, "account-1", portfolio);

        var positionCaptor =
                org.mockito.ArgumentCaptor.forClass(PositionPushMessage.class);
        verify(messagingTemplate).convertAndSendToUser(
                eq("trader"), eq("/queue/positions"), positionCaptor.capture());
        verifyNoMoreInteractions(messagingTemplate);

        PositionResponse pushedPosition = positionCaptor.getValue().getData().getFirst();
        assertThat(pushedPosition.getSymbol()).isEqualTo("AAPL");
        assertThat(pushedPosition.getQuantity()).isEqualByComparingTo("2.5");
        assertThat(positionCaptor.getValue().getType()).isEqualTo("POSITION_UPDATE");
        assertThat(pushedPosition.getAverageCost()).isEqualByComparingTo("100");
    }

    @Test
    void rejectsSnapshotForAnUnboundAccountWithoutPushing() {
        SimpMessagingTemplate messagingTemplate = mock(SimpMessagingTemplate.class);
        UserRepository userRepository = mock(UserRepository.class);
        BrokerAccountService brokerAccountService = mock(BrokerAccountService.class);

        User user = new User();
        user.setId(7L);
        user.setUserId("trader");
        when(userRepository.findById(7L)).thenReturn(Optional.of(user));
        when(brokerAccountService.findActiveBoundTastytradeAccountForSync(7L, "account-2"))
                .thenReturn(Optional.empty());

        PositionPushService service = new PositionPushService(
                messagingTemplate, userRepository, brokerAccountService);

        assertThatThrownBy(() -> service.pushFreshPositions(
                7L,
                "account-2",
                BrokerPortfolio.builder()
                        .accountId("account-2")
                        .positions(List.of())
                        .build()))
                .isInstanceOf(BusinessException.class);
        verifyNoMoreInteractions(messagingTemplate);
    }
}
