package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.BrokerClient;
import com.tradex.flashtrade.broker.dto.BrokerPortfolio;
import com.tradex.flashtrade.exception.BrokerApiException;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.reflect.MethodSignature;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class BrokerApiIncidentAspectTest {

    @Test
    void recordsSuccessfulCallsForTheResolvedAccountEnvironment() throws Throwable {
        BrokerApiIncidentService incidentService = mock(BrokerApiIncidentService.class);
        BrokerApiIncidentAspect aspect = new BrokerApiIncidentAspect(incidentService);
        ProceedingJoinPoint joinPoint = brokerCall("getPortfolio", "TASTYTRADE", "account-1");
        BrokerPortfolio portfolio = new BrokerPortfolio();
        when(incidentService.resolveEnvironment("TASTYTRADE", "account-1"))
                .thenReturn(Optional.of("LIVE"));
        when(joinPoint.proceed()).thenReturn(portfolio);

        Object result = aspect.observeBrokerApiCall(joinPoint);

        assertThat(result).isSameAs(portfolio);
        verify(incidentService).recordSuccess("TASTYTRADE", "LIVE");
    }

    @Test
    void recordsTransientFailuresAndRethrowsTheOriginalException() throws Throwable {
        BrokerApiIncidentService incidentService = mock(BrokerApiIncidentService.class);
        BrokerApiIncidentAspect aspect = new BrokerApiIncidentAspect(incidentService);
        ProceedingJoinPoint joinPoint = brokerCall("getPortfolio", "TASTYTRADE", "account-1");
        BrokerApiException failure = new BrokerApiException("TASTYTRADE", 503, "unavailable");
        when(incidentService.resolveEnvironment("TASTYTRADE", "account-1"))
                .thenReturn(Optional.of("SANDBOX"));
        when(joinPoint.proceed()).thenThrow(failure);

        assertThatThrownBy(() -> aspect.observeBrokerApiCall(joinPoint))
                .isSameAs(failure);
        verify(incidentService).recordFailure("TASTYTRADE", "SANDBOX", failure);
    }

    @Test
    void incidentTrackingFailureDoesNotChangeBrokerCallOutcome() throws Throwable {
        BrokerApiIncidentService incidentService = mock(BrokerApiIncidentService.class);
        BrokerApiIncidentAspect aspect = new BrokerApiIncidentAspect(incidentService);
        ProceedingJoinPoint joinPoint = brokerCall("getPortfolio", "TASTYTRADE", "account-1");
        BrokerPortfolio portfolio = new BrokerPortfolio();
        when(incidentService.resolveEnvironment("TASTYTRADE", "account-1"))
                .thenReturn(Optional.of("LIVE"));
        when(joinPoint.proceed()).thenReturn(portfolio);
        doThrow(new IllegalStateException("tracking unavailable"))
                .when(incidentService).recordSuccess("TASTYTRADE", "LIVE");

        assertThat(aspect.observeBrokerApiCall(joinPoint)).isSameAs(portfolio);
    }

    @Test
    void incidentTrackingFailureDoesNotReplaceTheOriginalBrokerFailure() throws Throwable {
        BrokerApiIncidentService incidentService = mock(BrokerApiIncidentService.class);
        BrokerApiIncidentAspect aspect = new BrokerApiIncidentAspect(incidentService);
        ProceedingJoinPoint joinPoint = brokerCall("getPortfolio", "TASTYTRADE", "account-1");
        BrokerApiException brokerFailure = new BrokerApiException("TASTYTRADE", 503, "unavailable");
        when(incidentService.resolveEnvironment("TASTYTRADE", "account-1"))
                .thenReturn(Optional.of("LIVE"));
        when(joinPoint.proceed()).thenThrow(brokerFailure);
        doThrow(new IllegalStateException("tracking unavailable"))
                .when(incidentService).recordFailure("TASTYTRADE", "LIVE", brokerFailure);

        assertThatThrownBy(() -> aspect.observeBrokerApiCall(joinPoint))
                .isSameAs(brokerFailure);
    }

    private ProceedingJoinPoint brokerCall(String methodName, String brokerName, String accountNumber)
            throws NoSuchMethodException {
        BrokerClient brokerClient = mock(BrokerClient.class);
        when(brokerClient.getBrokerName()).thenReturn(brokerName);

        Method method = BrokerClient.class.getMethod(methodName, String.class);
        MethodSignature signature = mock(MethodSignature.class);
        when(signature.getMethod()).thenReturn(method);

        ProceedingJoinPoint joinPoint = mock(ProceedingJoinPoint.class);
        when(joinPoint.getSignature()).thenReturn(signature);
        when(joinPoint.getArgs()).thenReturn(new Object[]{accountNumber});
        when(joinPoint.getTarget()).thenReturn(brokerClient);
        return joinPoint;
    }
}
