package com.tradex.flashtrade.service;

import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.dto.broker.BrokerConfigResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

@Service
public class BrokerConfigService {

    private static final Set<String> SUPPORTED_BROKERS =
            Set.of("ETRADE", "SCHWAB", "TASTYTRADE", "TASTYWORKS");

    private final TastytradeProperties tastytradeProperties;

    public BrokerConfigService(TastytradeProperties tastytradeProperties) {
        this.tastytradeProperties = tastytradeProperties;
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

    public String getEffectiveBaseUrl(String brokerName, String defaultBaseUrl) {
        validateBrokerName(normalizeBrokerName(brokerName));
        return defaultBaseUrl;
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

    private List<String> availableAccountEnvironments(String brokerName) {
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
