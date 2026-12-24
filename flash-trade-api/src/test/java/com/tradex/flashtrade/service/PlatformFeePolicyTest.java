package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformFeePolicyTest {

    @Test
    void appliesDefaultAndUserOverridePerShareRates() {
        PlatformFeePolicy policy = new PlatformFeePolicy(new BigDecimal("0.004"));
        User user = new User();
        user.setPlatformFeePerShare(new BigDecimal("0.0025"));

        assertThat(policy.resolveRate(null)).isEqualByComparingTo("0.004");
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(null)))
                .isEqualByComparingTo("40");
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(user)))
                .isEqualByComparingTo("25");

        user.setPlatformFeePerShare(BigDecimal.ZERO);
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(user)))
                .isEqualByComparingTo("0");
    }

    @Test
    void rejectsNegativeOrOverPrecisionRates() {
        PlatformFeePolicy policy = new PlatformFeePolicy(new BigDecimal("0.004"));

        assertThatThrownBy(() -> policy.validateOverride(new BigDecimal("-0.001")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policy.validateOverride(new BigDecimal("0.000000001")))
                .isInstanceOf(BusinessException.class);
    }
}
