package com.tradex.flashtrade.service;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.binancestocks.config.BinanceStocksProperties;
import com.tradex.flashtrade.broker.etrade.config.EtradeProperties;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.broker.tradier.config.TradierProperties;
import com.tradex.flashtrade.dto.broker.BrokerConfigResponse;
import com.tradex.flashtrade.dto.broker.BrokerMasterUrlRequest;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

@Service
public class BrokerConfigService {

    private static final Set<String> SUPPORTED_BROKERS =
            Set.of("BINANCE_STOCKS", "ETRADE", "SCHWAB",
                    "TASTYTRADE", "TASTYWORKS", "TRADIER");

    private final TastytradeProperties tastytradeProperties;
    private final TradierProperties tradierProperties;
    private final EtradeProperties etradeProperties;
    private final BinanceStocksProperties binanceStocksProperties;
    private final JdbcTemplate jdbcTemplate;

    public BrokerConfigService(TastytradeProperties tastytradeProperties) {
        this.tastytradeProperties = tastytradeProperties;
        this.tradierProperties = null;
        this.etradeProperties = null;
        this.binanceStocksProperties = null;
        this.jdbcTemplate = null;
    }

    public BrokerConfigService(
            TastytradeProperties tastytradeProperties,
            TradierProperties tradierProperties) {
        this.tastytradeProperties = tastytradeProperties;
        this.tradierProperties = tradierProperties;
        this.etradeProperties = null;
        this.binanceStocksProperties = null;
        this.jdbcTemplate = null;
    }

    public BrokerConfigService(
            TastytradeProperties tastytradeProperties,
            TradierProperties tradierProperties,
            JdbcTemplate jdbcTemplate) {
        this.tastytradeProperties = tastytradeProperties;
        this.tradierProperties = tradierProperties;
        this.etradeProperties = null;
        this.binanceStocksProperties = null;
        this.jdbcTemplate = jdbcTemplate;
    }

    public BrokerConfigService(
            TastytradeProperties tastytradeProperties,
            TradierProperties tradierProperties,
            EtradeProperties etradeProperties,
            JdbcTemplate jdbcTemplate) {
        this.tastytradeProperties = tastytradeProperties;
        this.tradierProperties = tradierProperties;
        this.etradeProperties = etradeProperties;
        this.binanceStocksProperties = null;
        this.jdbcTemplate = jdbcTemplate;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public BrokerConfigService(
            TastytradeProperties tastytradeProperties,
            TradierProperties tradierProperties,
            EtradeProperties etradeProperties,
            BinanceStocksProperties binanceStocksProperties,
            JdbcTemplate jdbcTemplate) {
        this.tastytradeProperties = tastytradeProperties;
        this.tradierProperties = tradierProperties;
        this.etradeProperties = etradeProperties;
        this.binanceStocksProperties = binanceStocksProperties;
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<BrokerConfigResponse> listBrokerConfigs() {
        return SUPPORTED_BROKERS.stream()
                .sorted()
                .map(this::getBrokerConfig)
                .collect(Collectors.toList());
    }

    public BrokerConfigResponse getBrokerConfig(String brokerName) {
        String normalized = normalizeBrokerName(brokerName);
        validateBrokerName(normalized);
        BrokerConfigResponse response = new BrokerConfigResponse(normalized, BrokerMode.MOCK.name(),
                null, true, null);
        response.setAvailableAccountEnvironments(availableAccountEnvironments(normalized));
        return response;
    }

    public BrokerMode getEffectiveMode(String brokerName) {
        validateBrokerName(normalizeBrokerName(brokerName));
        return BrokerMode.MOCK;
    }

    public void requireAccountMode(String brokerName, BrokerMode mode) {
        String normalized = normalizeBrokerName(brokerName);
        validateBrokerName(normalized);
        if (mode == null) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "券商账户环境不能为空");
        }
        if ("TRADIER".equals(normalized)) {
            if (mode != BrokerMode.MOCK
                    && mode != BrokerMode.SANDBOX
                    && mode != BrokerMode.PRODUCTION) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tradier 不支持该账户环境");
            }
            if (mode != BrokerMode.MOCK
                    && !isTradierEndpointConfigured(mode)) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Tradier " + mode + " API 地址配置不可用");
            }
            return;
        }
        if ("ETRADE".equals(normalized)) {
            if (mode == BrokerMode.PRODUCTION) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "E*TRADE Production 环境尚未完成官方验收");
            }
            if (mode != BrokerMode.MOCK
                    && !isEtradeEndpointConfigured(mode)) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "E*TRADE " + mode + " API 地址配置不可用");
            }
            return;
        }
        if ("BINANCE_STOCKS".equals(normalized)) {
            if (mode != BrokerMode.MOCK
                    && mode != BrokerMode.PRODUCTION) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Binance Stocks 不支持该账户环境");
            }
            if (mode == BrokerMode.PRODUCTION
                    && !isBinanceStocksEndpointConfigured()) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "Binance Stocks API 地址配置不可用");
            }
            return;
        }
        if (!"TASTYTRADE".equals(normalized)) {
            if (mode != BrokerMode.MOCK) {
                throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                        "该券商尚未接入账户级 API 环境");
            }
            return;
        }
        if (mode != BrokerMode.MOCK
                && !isTastytradeApiConfigured(mode)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade " + mode + " API 地址配置不可用");
        }
    }

    public BrokerConfigResponse updateMasterUrls(
            String brokerName,
            BrokerMasterUrlRequest request) {
        String normalized = normalizeBrokerName(brokerName);
        validateBrokerName(normalized);
        if (jdbcTemplate == null) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "券商 Master URL 配置存储不可用");
        }
        if (!isAllowedMasterUrl(normalized, false, request.productionBaseUrl())
                || !isBlankOrAllowed(normalized, true, request.sandboxBaseUrl())
                || !isBlankOrAllowedMock(request.mockBaseUrl())) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "券商 Master URL 非官方或格式无效");
        }
        int updated = jdbcTemplate.update(
                "UPDATE t_broker SET " +
                        "mock_base_url = ?, sandbox_base_url = ?, production_base_url = ?, " +
                        "base_url_updated_at = NOW(6), base_url_updated_by = 'admin-ui' " +
                        "WHERE broker_code = ?",
                blankToNull(request.mockBaseUrl()),
                blankToNull(request.sandboxBaseUrl()),
                blankToNull(request.productionBaseUrl()),
                normalized.toLowerCase(Locale.ROOT));
        if (updated != 1) {
            throw new BusinessException(
                    ErrorCode.BROKER_UNAVAILABLE,
                    "券商 Master 配置不存在");
        }
        return getBrokerConfig(normalized);
    }

    public String getEffectiveBaseUrl(String brokerName, String defaultBaseUrl) {
        validateBrokerName(normalizeBrokerName(brokerName));
        if (jdbcTemplate == null) {
            return defaultBaseUrl;
        }
        String normalized = normalizeBrokerName(brokerName);
        String column = isSandboxUrl(defaultBaseUrl)
                ? "sandbox_base_url"
                : "production_base_url";
        try {
            String configured = jdbcTemplate.queryForObject(
                    "SELECT " + column + " FROM t_broker WHERE broker_code = ? AND is_active = 1",
                    String.class,
                    normalized.toLowerCase(Locale.ROOT));
            if (configured != null && isAllowedBrokerUrl(normalized, isSandboxUrl(defaultBaseUrl), configured)) {
                return configured;
            }
        } catch (org.springframework.dao.DataAccessException ignored) {
        }
        return defaultBaseUrl;
    }

    private boolean isSandboxUrl(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.contains("sandbox")
                || lower.contains("cert.")
                || lower.contains("apisb.");
    }

    private boolean isAllowedBrokerUrl(
            String brokerName, boolean sandbox, String configuredUrl) {
        try {
            URI uri = URI.create(configuredUrl);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getUserInfo() != null
                    || (uri.getPort() != -1 && uri.getPort() != 443)
                    || uri.getQuery() != null
                    || uri.getFragment() != null) {
                return false;
            }
            String host = uri.getHost();
            if (host == null) {
                return false;
            }
            if ("TRADIER".equals(brokerName)) {
                return sandbox
                        ? "sandbox.tradier.com".equalsIgnoreCase(host)
                        : "api.tradier.com".equalsIgnoreCase(host);
            }
            if ("TASTYTRADE".equals(brokerName)) {
                return sandbox
                        ? "api.cert.tastyworks.com".equalsIgnoreCase(host)
                        : "api.tastyworks.com".equalsIgnoreCase(host);
            }
            if ("ETRADE".equals(brokerName)) {
                return sandbox
                        ? "apisb.etrade.com".equalsIgnoreCase(host)
                        : "api.etrade.com".equalsIgnoreCase(host);
            }
            if ("BINANCE_STOCKS".equals(brokerName)) {
                return "api.binance.com".equalsIgnoreCase(host);
            }
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isAllowedMasterUrl(
            String brokerName,
            boolean sandbox,
            String configuredUrl) {
        if (configuredUrl == null || configuredUrl.isBlank()) {
            return false;
        }
        return isAllowedBrokerUrl(brokerName, sandbox, configuredUrl);
    }

    private boolean isBlankOrAllowed(
            String brokerName,
            boolean sandbox,
            String configuredUrl) {
        return configuredUrl == null
                || configuredUrl.isBlank()
                || isAllowedBrokerUrl(brokerName, sandbox, configuredUrl);
    }

    private boolean isBlankOrAllowedMock(String configuredUrl) {
        if (configuredUrl == null || configuredUrl.isBlank()) {
            return true;
        }
        try {
            URI uri = URI.create(configuredUrl);
            return "http".equalsIgnoreCase(uri.getScheme())
                    && ("localhost".equalsIgnoreCase(uri.getHost())
                    || "127.0.0.1".equals(uri.getHost())
                    || "flashtrade-mock".equalsIgnoreCase(uri.getHost()))
                    && uri.getUserInfo() == null
                    && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean isTastytradeApiConfigured(BrokerMode mode) {
        String expectedHost = mode == BrokerMode.PRODUCTION
                ? "api.tastyworks.com" : "api.cert.tastyworks.com";
        try {
            URI uri = URI.create(tastytradeProperties.getBaseUrl(mode));
            String path = uri.getPath();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && expectedHost.equalsIgnoreCase(uri.getHost())
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getUserInfo() == null
                    && (path == null || path.isEmpty() || "/".equals(path))
                    && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isTradierEndpointConfigured(BrokerMode mode) {
        if (tradierProperties == null) {
            return false;
        }
        String baseUrl = mode == BrokerMode.PRODUCTION
                ? tradierProperties.getProductionBaseUrl()
                : tradierProperties.getSandboxBaseUrl();
        String expectedHost = mode == BrokerMode.PRODUCTION
                ? "api.tradier.com" : "sandbox.tradier.com";
        try {
            URI uri = URI.create(baseUrl);
            String path = uri.getPath();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && expectedHost.equalsIgnoreCase(uri.getHost())
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getUserInfo() == null
                    && (path == null || path.isEmpty() || "/v1".equals(path))
                    && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isEtradeEndpointConfigured(BrokerMode mode) {
        if (etradeProperties == null) {
            return false;
        }
        String baseUrl = etradeProperties.getBaseUrl(mode);
        String expectedHost = mode == BrokerMode.PRODUCTION
                ? "api.etrade.com" : "apisb.etrade.com";
        try {
            URI uri = URI.create(baseUrl);
            String path = uri.getPath();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && expectedHost.equalsIgnoreCase(uri.getHost())
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getUserInfo() == null
                    && (path == null || path.isEmpty() || "/v1".equals(path))
                    && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private boolean isBinanceStocksEndpointConfigured() {
        if (binanceStocksProperties == null) {
            return false;
        }
        try {
            URI uri = URI.create(binanceStocksProperties.getBaseUrl());
            String path = uri.getPath();
            return "https".equalsIgnoreCase(uri.getScheme())
                    && "api.binance.com".equalsIgnoreCase(uri.getHost())
                    && (uri.getPort() == -1 || uri.getPort() == 443)
                    && uri.getUserInfo() == null
                    && (path == null || path.isEmpty() || "/".equals(path))
                    && uri.getQuery() == null
                    && uri.getFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private List<String> availableAccountEnvironments(String brokerName) {
        if ("TRADIER".equals(brokerName)) {
            return java.util.Arrays.stream(BrokerMode.values())
                    .filter(mode -> mode == BrokerMode.MOCK || isTradierEndpointConfigured(mode))
                    .map(mode -> mode == BrokerMode.PRODUCTION ? "LIVE" : mode.name())
                    .toList();
        }
        if ("ETRADE".equals(brokerName)) {
            return java.util.Arrays.stream(BrokerMode.values())
                    .filter(mode -> mode == BrokerMode.MOCK
                            || (mode == BrokerMode.SANDBOX && isEtradeEndpointConfigured(mode)))
                    .map(mode -> mode == BrokerMode.PRODUCTION ? "LIVE" : mode.name())
                    .toList();
        }
        if ("BINANCE_STOCKS".equals(brokerName)) {
            return isBinanceStocksEndpointConfigured()
                    ? List.of("MOCK", "LIVE")
                    : List.of("MOCK");
        }
        if (!"TASTYTRADE".equals(brokerName)) {
            return List.of();
        }
        return java.util.Arrays.stream(BrokerMode.values())
                .filter(mode -> mode == BrokerMode.MOCK || isTastytradeApiConfigured(mode))
                .map(mode -> mode == BrokerMode.PRODUCTION ? "LIVE" : mode.name())
                .toList();
    }

    private void validateBrokerName(String brokerName) {
        if (brokerName == null || !SUPPORTED_BROKERS.contains(brokerName)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Unsupported broker: " + brokerName);
        }
    }

    private String normalizeBrokerName(String brokerName) {
        return brokerName == null ? null : brokerName.trim().toUpperCase(Locale.ROOT);
    }

}
