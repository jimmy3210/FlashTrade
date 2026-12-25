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
        user.setPlatformFeePer10000SharesUnits(250000L);

        assertThat(policy.resolveRate(null)).isEqualByComparingTo("0.004");
        assertThat(policy.getDefaultRatePer10000Shares()).isEqualByComparingTo("40.0000");
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(null)))
                .isEqualByComparingTo("40");
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(user)))
                .isEqualByComparingTo("25");

        user.setPlatformFeePer10000SharesUnits(0L);
        assertThat(policy.calculateFee(new BigDecimal("10000"), policy.resolveRate(user)))
                .isEqualByComparingTo("0");
    }

    @Test
    void roundTripsScaledIntegerRatesWithoutChangingPerSharePrecision() {
        PlatformFeePolicy policy = new PlatformFeePolicy(new BigDecimal("0.004"));

        long units = policy.toStorageUnitsPer10000Shares(new BigDecimal("40.0001"));
        assertThat(units).isEqualTo(400001L);
        assertThat(policy.fromStorageUnitsPer10000Shares(units)).isEqualByComparingTo("40.0001");

        long shareRateUnits = policy.toStorageUnitsPerShare(new BigDecimal("0.00400001"));
        assertThat(policy.fromStorageUnitsPerShare(shareRateUnits))
                .isEqualByComparingTo("0.00400001");
    }

    @Test
    void rejectsNegativeOrOverPrecisionRates() {
        PlatformFeePolicy policy = new PlatformFeePolicy(new BigDecimal("0.004"));

        assertThatThrownBy(() -> policy.validateOverridePer10000Shares(new BigDecimal("-0.001")))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> policy.validateOverridePer10000Shares(new BigDecimal("0.00001")))
                .isInstanceOf(BusinessException.class);
        policy.validateOverridePer10000Shares(null);
    }
}
