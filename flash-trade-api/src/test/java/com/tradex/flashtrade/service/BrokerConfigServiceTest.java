package com.tradex.flashtrade.service;

import com.tradex.flashtrade.broker.etrade.config.EtradeProperties;
import com.tradex.flashtrade.broker.schwab.config.SchwabProperties;
import com.tradex.flashtrade.broker.tastytrade.TastytradeTokenService;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tastyworks.config.TastyworksProperties;
import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.dto.broker.BrokerConfigRequest;
import com.tradex.flashtrade.dto.broker.BrokerConfigResponse;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BrokerConfigServiceTest {

    @Test
    void databaseProductionConfigCannotDisableMockWhenDeploymentAllowsOnlyMock() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Environment environment = environmentWithProfiles();
        BrokerConfigService service = service(jdbc, environment, "MOCK");
        when(jdbc.query(anyString(), anyRowMapper(), eq("ETRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "ETRADE", "PRODUCTION", "https://example.invalid", false, null)));

        assertThat(service.getEffectiveMode("ETRADE")).isEqualTo(BrokerMode.MOCK);
        BrokerConfigResponse config = service.getBrokerConfig("ETRADE");
        assertThat(config.getMode()).isEqualTo("MOCK");
        assertThat(config.isMockEnabled()).isTrue();
        assertThat(config.getBaseUrl()).isNull();
    }

    @Test
    void developmentAndTestProfilesAlwaysUseMockEvenIfExternalApisAreEnabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("dev", "test"), "MOCK,SANDBOX,PRODUCTION");

        assertThat(service.getEffectiveMode("SCHWAB")).isEqualTo(BrokerMode.MOCK);
        assertThat(service.getEffectiveMode("TASTYTRADE")).isEqualTo(BrokerMode.MOCK);
    }

    @Test
    void productionProfileAlwaysUsesMockEvenIfExternalApisAreEnabled() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,SANDBOX,PRODUCTION");
        when(jdbc.query(anyString(), anyRowMapper(), eq("SCHWAB")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "SCHWAB", "PRODUCTION", "https://example.invalid", false, null)));

        assertThat(service.getEffectiveMode("SCHWAB")).isEqualTo(BrokerMode.MOCK);
        assertThat(service.getBrokerConfig("SCHWAB").getMode()).isEqualTo("MOCK");
    }

    @Test
    void sandboxProfileAllowsSandboxOnlyForTastytradeAndValidatesOAuthBeforeSaving() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.refreshToken(BrokerMode.SANDBOX)).thenReturn("Bearer verified-test-token");
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("sandbox"), "MOCK,SANDBOX,PRODUCTION",
                "TASTYTRADE", sandboxTastytradeProperties(), tokenService);
        when(jdbc.query(anyString(), anyRowMapper(), eq("TASTYTRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "TASTYTRADE", "SANDBOX", null, false, null)));
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("SANDBOX");
        request.setMockEnabled(false);

        assertThat(service.getEffectiveMode("SCHWAB")).isEqualTo(BrokerMode.MOCK);
        assertThat(service.getEffectiveMode("TASTYTRADE")).isEqualTo(BrokerMode.SANDBOX);
        assertThat(service.updateBrokerConfig("TASTYTRADE", request).getMode()).isEqualTo("SANDBOX");
        verify(tokenService).refreshToken(BrokerMode.SANDBOX);
    }

    @Test
    void sandboxProfileCannotEnableProduction() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TastytradeProperties properties = productionTastytradeProperties();
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("sandbox"), "MOCK,SANDBOX,PRODUCTION",
                "TASTYTRADE", properties);
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("PRODUCTION");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void sandboxModeCannotUseProductionEndpoint() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("sandbox"), "MOCK,SANDBOX",
                "TASTYTRADE", productionTastytradeProperties());
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("SANDBOX");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void sandboxModeCannotBeSelectedWithoutSandboxOAuthConfiguration() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("sandbox"), "MOCK,SANDBOX", "TASTYTRADE");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("SANDBOX");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void persistedSandboxModeFallsBackToMockWhenSandboxEndpointIsNotConfigured() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("sandbox"), "MOCK,SANDBOX", "TASTYTRADE",
                productionTastytradeProperties());
        when(jdbc.query(anyString(), anyRowMapper(), eq("TASTYTRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "TASTYTRADE", "SANDBOX", null, false, null)));

        assertThat(service.getEffectiveMode("TASTYTRADE")).isEqualTo(BrokerMode.MOCK);
    }

    @Test
    void productionProfileAllowsProductionOnlyForExplicitlyListedTastytrade() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TastytradeProperties tastytradeProperties = productionTastytradeProperties();
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        when(tokenService.refreshToken(BrokerMode.PRODUCTION)).thenReturn("Bearer verified-test-token");
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,PRODUCTION",
                "TASTYTRADE", tastytradeProperties, tokenService);
        when(jdbc.query(anyString(), anyRowMapper(), eq("TASTYTRADE")))
                .thenReturn(List.of(), List.of(new BrokerConfigResponse(
                        "TASTYTRADE", "PRODUCTION", null, false, null)));
        when(jdbc.query(anyString(), anyRowMapper(), eq("SCHWAB")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "SCHWAB", "PRODUCTION", null, false, null)));
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("PRODUCTION");
        request.setMockEnabled(false);

        assertThat(service.getEffectiveMode("TASTYTRADE")).isEqualTo(BrokerMode.MOCK);
        assertThat(service.getEffectiveMode("SCHWAB")).isEqualTo(BrokerMode.MOCK);
        assertThat(service.updateBrokerConfig("TASTYTRADE", request).getMode()).isEqualTo("PRODUCTION");
        verify(tokenService).refreshToken(BrokerMode.PRODUCTION);
    }

    @Test
    void productionModeCannotBeSelectedWhenTastytradeRejectsOAuthCredentials() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TastytradeTokenService tokenService = mock(TastytradeTokenService.class);
        BrokerApiException authenticationFailure = new BrokerApiException(
                "TASTYTRADE", 401, "OAuth authentication failed");
        when(tokenService.refreshToken(BrokerMode.PRODUCTION)).thenThrow(authenticationFailure);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,PRODUCTION",
                "TASTYTRADE", productionTastytradeProperties(), tokenService);
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("PRODUCTION");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isSameAs(authenticationFailure);
        verify(tokenService).refreshToken(BrokerMode.PRODUCTION);
        verifyNoInteractions(jdbc);
    }

    @Test
    void productionModeCannotBeSelectedWithoutTastytradeOAuthCredentials() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,PRODUCTION", "TASTYTRADE");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("PRODUCTION");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void productionModeCannotUseSandboxTastytradeEndpoint() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TastytradeProperties properties = productionTastytradeProperties();
        properties.setBaseUrl("https://api.cert.tastyworks.com");
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,PRODUCTION",
                "TASTYTRADE", properties);
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("PRODUCTION");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void persistedProductionModeFallsBackToMockWhenOAuthConfigurationIsMissing() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,PRODUCTION", "TASTYTRADE");
        when(jdbc.query(anyString(), anyRowMapper(), eq("TASTYTRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "TASTYTRADE", "PRODUCTION", null, false, null)));

        assertThat(service.getEffectiveMode("TASTYTRADE")).isEqualTo(BrokerMode.MOCK);
    }

    @Test
    void productionProfileDoesNotAllowSandboxEvenIfModesAreOverridden() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"),
                "MOCK,SANDBOX,PRODUCTION", "TASTYTRADE");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("SANDBOX");
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("TASTYTRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
    }

    @Test
    void allowedModesMustIncludeMockAsSafeFallback() {
        assertThatThrownBy(() -> service(
                mock(JdbcTemplate.class), environmentWithProfiles(), "SANDBOX"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must include MOCK");
    }

    @ParameterizedTest
    @ValueSource(strings = {"SANDBOX", "PRODUCTION"})
    void runtimeConfigCannotEnableExternalModeBeforeExternalApisAreOpened(String mode) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(jdbc, environmentWithProfiles(), "MOCK");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode(mode);
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("ETRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SANDBOX", "PRODUCTION"})
    void productionProfileRejectsExternalModesEvenWhenDeploymentAllowsThem(String mode) {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles("prod"), "MOCK,SANDBOX,PRODUCTION");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode(mode);
        request.setMockEnabled(false);

        assertThatThrownBy(() -> service.updateBrokerConfig("SCHWAB", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    @Test
    void sandboxModeIsEffectiveOnlyWhenDeploymentAllowsIt() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles(), "MOCK,SANDBOX");
        when(jdbc.query(anyString(), anyRowMapper(), eq("ETRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "ETRADE", "SANDBOX", "https://example.invalid", false, null)));

        assertThat(service.getEffectiveMode("ETRADE")).isEqualTo(BrokerMode.SANDBOX);
        assertThat(service.getBrokerConfig("ETRADE").getBaseUrl()).isNull();
    }

    @Test
    void inconsistentMockFlagFallsBackToMock() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(
                jdbc, environmentWithProfiles(), "MOCK,SANDBOX");
        when(jdbc.query(anyString(), anyRowMapper(), eq("ETRADE")))
                .thenReturn(List.of(new BrokerConfigResponse(
                        "ETRADE", "SANDBOX", "https://example.invalid", true, null)));

        assertThat(service.getEffectiveMode("ETRADE")).isEqualTo(BrokerMode.MOCK);
    }

    @Test
    void runtimeConfigCannotChangeApiBaseUrl() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BrokerConfigService service = service(jdbc, environmentWithProfiles(), "MOCK");
        BrokerConfigRequest request = new BrokerConfigRequest();
        request.setMode("MOCK");
        request.setMockEnabled(true);
        request.setBaseUrl("http://127.0.0.1:8080/metadata");

        assertThatThrownBy(() -> service.updateBrokerConfig("ETRADE", request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_STATE);
        verifyNoInteractions(jdbc);
    }

    private BrokerConfigService service(
            JdbcTemplate jdbc,
            Environment environment,
            String allowedModes) {
        return service(jdbc, environment, allowedModes, "");
    }

    private BrokerConfigService service(
            JdbcTemplate jdbc,
            Environment environment,
            String allowedModes,
            String productionBrokers) {
        return service(jdbc, environment, allowedModes, productionBrokers, new TastytradeProperties());
    }

    private BrokerConfigService service(
            JdbcTemplate jdbc,
            Environment environment,
            String allowedModes,
            String productionBrokers,
            TastytradeProperties tastytradeProperties) {
        return new BrokerConfigService(
                jdbc,
                new EtradeProperties(),
                new SchwabProperties(),
                tastytradeProperties,
                mock(TastytradeTokenService.class),
                new TastyworksProperties(),
                environment,
                allowedModes,
                productionBrokers);
    }

    private BrokerConfigService service(
            JdbcTemplate jdbc,
            Environment environment,
            String allowedModes,
            String productionBrokers,
            TastytradeProperties tastytradeProperties,
            TastytradeTokenService tokenService) {
        return new BrokerConfigService(
                jdbc,
                new EtradeProperties(),
                new SchwabProperties(),
                tastytradeProperties,
                tokenService,
                new TastyworksProperties(),
                environment,
                allowedModes,
                productionBrokers);
    }

    private TastytradeProperties productionTastytradeProperties() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setBaseUrl("https://api.tastyworks.com");
        properties.setClientSecret("test-client-secret");
        properties.setRefreshToken("test-refresh-token");
        return properties;
    }

    private TastytradeProperties sandboxTastytradeProperties() {
        TastytradeProperties properties = new TastytradeProperties();
        properties.setSandboxBaseUrl("https://api.cert.tastyworks.com");
        properties.setSandboxClientSecret("test-client-secret");
        properties.setSandboxRefreshToken("test-refresh-token");
        return properties;
    }

    private Environment environmentWithProfiles(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @SuppressWarnings("unchecked")
    private RowMapper<BrokerConfigResponse> anyRowMapper() {
        return any(RowMapper.class);
    }
}
