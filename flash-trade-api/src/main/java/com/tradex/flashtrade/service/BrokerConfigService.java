package com.tradex.flashtrade.service;

import java.net.URI;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.broker.tastytrade.config.TastytradeProperties;
import com.tradex.flashtrade.dto.broker.BrokerConfigResponse;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

@Service
public class BrokerConfigService {

    private static final Set<BrokerMode> MOCK_ONLY = Set.of(BrokerMode.MOCK);
    private static final Set<BrokerMode> EXTERNAL_MODES =
            Set.of(BrokerMode.MOCK, BrokerMode.SANDBOX, BrokerMode.PRODUCTION);
    private static final Set<BrokerMode> SANDBOX_MODES =
            Set.of(BrokerMode.MOCK, BrokerMode.SANDBOX);
    private static final Set<String> SUPPORTED_BROKERS =
            Set.of("ETRADE", "SCHWAB", "TASTYTRADE", "TASTYWORKS");

    private final Environment environment;
    private final TastytradeProperties tastytradeProperties;
    private final Set<BrokerMode> configuredAllowedModes;
    private final Set<String> productionBrokers;

    public BrokerConfigService(
            TastytradeProperties tastytradeProperties,
            Environment environment,
            @Value("${app.broker.allowed-modes:MOCK}") String allowedModes,
            @Value("${app.broker.production-brokers:}") String productionBrokers) {
        this.environment = environment;
        this.tastytradeProperties = tastytradeProperties;
        this.configuredAllowedModes = parseAllowedModes(allowedModes);
        this.productionBrokers = parseProductionBrokers(productionBrokers);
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
        if (!effectiveAllowedModes(normalized).contains(mode)) {
            throw new BusinessException(ErrorCode.INVALID_STATE,
                    "当前部署不允许该券商账户环境: " + mode);
        }
        if ("TASTYTRADE".equals(normalized)
                && mode != BrokerMode.MOCK
                && !isTastytradeApiConfigured(mode)) {
            throw new BusinessException(ErrorCode.BROKER_UNAVAILABLE,
                    "Tastytrade " + mode + " API 地址配置不可用");
        }
    }

    public String getEffectiveBaseUrl(String brokerName, String defaultBaseUrl) {
        validateBrokerName(normalizeBrokerName(brokerName));
        return defaultBaseUrl;
    }

    private Set<BrokerMode> effectiveAllowedModes(String brokerName) {
        if (environment.acceptsProfiles(Profiles.of("test"))) {
            return MOCK_ONLY;
        }
        if (environment.acceptsProfiles(Profiles.of("dev"))) {
            if (!"TASTYTRADE".equals(brokerName)) {
                return MOCK_ONLY;
            }
            return configuredAllowedModes.stream()
                    .filter(SANDBOX_MODES::contains)
                    .collect(Collectors.toUnmodifiableSet());
        }
        if (environment.acceptsProfiles(Profiles.of("prod"))) {
            if (!productionBrokers.contains(brokerName)) {
                return MOCK_ONLY;
            }
            return configuredAllowedModes.stream()
                    .filter(EXTERNAL_MODES::contains)
                    .collect(Collectors.toUnmodifiableSet());
        }
        if (environment.acceptsProfiles(Profiles.of("sandbox"))) {
            if (!"TASTYTRADE".equals(brokerName)) {
                return MOCK_ONLY;
            }
            return configuredAllowedModes.stream()
                    .filter(SANDBOX_MODES::contains)
                    .collect(Collectors.toUnmodifiableSet());
        }
        return configuredAllowedModes;
    }

    private Set<String> parseProductionBrokers(String brokers) {
        if (brokers == null || brokers.isBlank()) {
            return Set.of();
        }
        Set<String> parsed = java.util.Arrays.stream(brokers.split(","))
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        if (!SUPPORTED_BROKERS.containsAll(parsed)) {
            Set<String> unsupported = parsed.stream()
                    .filter(broker -> !SUPPORTED_BROKERS.contains(broker))
                    .collect(Collectors.toUnmodifiableSet());
            throw new IllegalArgumentException("Unsupported app.broker.production-brokers value: " + unsupported);
        }
        return parsed;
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
        Set<BrokerMode> allowedModes = effectiveAllowedModes(brokerName);
        return java.util.Arrays.stream(BrokerMode.values())
                .filter(allowedModes::contains)
                .filter(mode -> mode == BrokerMode.MOCK || isTastytradeApiConfigured(mode))
                .map(mode -> mode == BrokerMode.PRODUCTION ? "LIVE" : mode.name())
                .toList();
    }

    private Set<BrokerMode> parseAllowedModes(String modes) {
        if (modes == null || modes.isBlank()) {
            return MOCK_ONLY;
        }
        EnumSet<BrokerMode> parsed = EnumSet.noneOf(BrokerMode.class);
        for (String value : modes.split(",")) {
            try {
                parsed.add(BrokerMode.valueOf(value.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Invalid app.broker.allowed-modes value: " + value, ex);
            }
        }
        if (!parsed.contains(BrokerMode.MOCK)) {
            throw new IllegalArgumentException("app.broker.allowed-modes must include MOCK");
        }
        return Collections.unmodifiableSet(parsed);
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
