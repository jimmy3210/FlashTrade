package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Set;

@Aspect
@Component
public class BrokerApiIncidentAspect {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrokerApiIncidentAspect.class);
    private static final Set<String> OBSERVED_METHODS = Set.of(
            "getPortfolio",
            "getOrders",
            "getOrdersSince",
            "getTrades",
            "getTradesSince",
            "getWatchlist",
            "getWatchlists",
            "upsertWatchlist",
            "getBatchMarketData",
            "getAccountSummary",
            "getTradingStatus",
            "getBalanceSnapshots",
            "getOrderValidityWindow",
            "placeOrder",
            "previewOrder",
            "replaceOrder",
            "placeComplexOrder",
            "cancelComplexOrder",
            "cancelOrder",
            "getOrderStatus");

    private final BrokerApiIncidentService incidentService;

    public BrokerApiIncidentAspect(BrokerApiIncidentService incidentService) {
        this.incidentService = incidentService;
    }

    @Around("target(com.tradex.flashtrade.broker.BrokerClient)")
    public Object observeBrokerApiCall(ProceedingJoinPoint joinPoint) throws Throwable {
        Method method = ((MethodSignature) joinPoint.getSignature()).getMethod();
        Object[] arguments = joinPoint.getArgs();
        if (!OBSERVED_METHODS.contains(method.getName())
                || arguments.length == 0
                || !(arguments[0] instanceof String accountNumber)
                || accountNumber.isBlank()) {
            return joinPoint.proceed();
        }

        BrokerClient brokerClient = (BrokerClient) joinPoint.getTarget();
        String brokerName = brokerClient.getBrokerName();
        var environment = incidentService.resolveEnvironment(brokerName, accountNumber);
        if (environment.isEmpty()) {
            return joinPoint.proceed();
        }

        try {
            Object result = joinPoint.proceed();
            try {
                incidentService.recordSuccess(brokerName, environment.get());
            } catch (RuntimeException trackingFailure) {
                LOGGER.error(
                        "Unable to record broker API success broker={} environment={} errorType={}",
                        brokerName,
                        environment.get(),
                        trackingFailure.getClass().getSimpleName());
            }
            return result;
        } catch (Throwable failure) {
            try {
                incidentService.recordFailure(brokerName, environment.get(), failure);
            } catch (RuntimeException trackingFailure) {
                LOGGER.error(
                        "Unable to record broker API failure broker={} environment={} errorType={}",
                        brokerName,
                        environment.get(),
                        trackingFailure.getClass().getSimpleName());
            }
            throw failure;
        }
    }
}
