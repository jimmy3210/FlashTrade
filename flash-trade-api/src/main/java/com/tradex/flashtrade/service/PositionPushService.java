package com.tradex.flashtrade.service;

import com.tradex.flashtrade.dto.portfolio.PositionPushMessage;
import com.tradex.flashtrade.dto.portfolio.PositionResponse;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.broker.dto.BrokerPosition;
import com.tradex.flashtrade.dto.admin.BrokerAccountDto;
import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import com.tradex.flashtrade.repository.UserRepository;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class PositionPushService {

    private static final String POSITION_QUEUE        = "/queue/positions";
    private final SimpMessagingTemplate messagingTemplate;
    private final UserRepository userRepository;
    private final BrokerAccountService brokerAccountService;
    private final PositionAggregatorService positionAggregatorService;

    public PositionPushService(SimpMessagingTemplate messagingTemplate,
                               UserRepository userRepository,
                               BrokerAccountService brokerAccountService,
                               PositionAggregatorService positionAggregatorService) {
        this.messagingTemplate = messagingTemplate;
        this.userRepository = userRepository;
        this.brokerAccountService = brokerAccountService;
        this.positionAggregatorService = positionAggregatorService;
    }

    public void pushFreshPositions(
            Long userId, String accountId, BrokerPortfolio portfolio) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.RESOURCE_NOT_FOUND, "用户不存在"));
        BrokerAccountDto boundAccount = brokerAccountService
                .findActiveBoundTastytradeAccountForSync(userId, accountId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.ACCESS_DENIED, "用户无权访问该券商账户"));
        if (!userId.equals(boundAccount.getCurrentBindingUserId())
                || !accountId.equals(boundAccount.getAccountNo())
                || !"TASTYTRADE".equalsIgnoreCase(boundAccount.getBrokerCode())
                || portfolio == null
                || portfolio.getPositions() == null
                || !"TASTYTRADE".equalsIgnoreCase(portfolio.getBrokerName())
                || (portfolio.getAccountId() != null
                        && !accountId.equals(portfolio.getAccountId()))) {
            throw new IllegalArgumentException("Fresh position snapshot does not match the bound account");
        }

        Set<String> symbols = new HashSet<>();
        List<PositionResponse> positions = portfolio.getPositions().stream()
                .map(position -> toPositionResponse(position, accountId, portfolio.getBrokerName()))
                .filter(position -> position.getQuantity().signum() != 0)
                .peek(position -> requireUniqueSymbol(symbols, position.getSymbol()))
                .toList();
        positions = positionAggregatorService.deductOpenPlatformFees(userId, accountId, positions);

        messagingTemplate.convertAndSendToUser(
                user.getUserId(), POSITION_QUEUE,
                new PositionPushMessage(boundAccount.getId(), positions));
    }

    private PositionResponse toPositionResponse(
            BrokerPosition position, String accountId, String brokerName) {
        if (position == null || position.getSymbol() == null || position.getSymbol().isBlank()
                || position.getQuantity() == null) {
            throw new IllegalArgumentException("Fresh position snapshot was incomplete");
        }
        return PositionResponse.builder()
                .accountId(accountId)
                .symbol(position.getSymbol().trim().toUpperCase(Locale.ROOT))
                .quantity(position.getQuantity())
                .averageCost(position.getAverageCost() == null
                        ? BigDecimal.ZERO : position.getAverageCost())
                .currentPrice(position.getCurrentPrice())
                .marketValue(position.getMarketValue())
                .unrealizedPnl(position.getUnrealizedPnl())
                .brokerName(brokerName)
                .updatedAt(LocalDateTime.now())
                .build();
    }

    private void requireUniqueSymbol(Set<String> symbols, String symbol) {
        if (!symbols.add(symbol)) {
            throw new IllegalArgumentException(
                    "Fresh position snapshot contains duplicate symbols");
        }
    }

}
