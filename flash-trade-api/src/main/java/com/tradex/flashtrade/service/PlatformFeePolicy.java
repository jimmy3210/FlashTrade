package com.tradex.flashtrade.service;

import com.tradex.flashtrade.entity.User;
import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Component
public class PlatformFeePolicy {

    private static final int RATE_SCALE = 8;
    private static final int AMOUNT_SCALE = 8;
    private static final int RATE_PER_10000_SHARES_SCALE = 4;
    private static final int RATE_STORAGE_SCALE = 8;

    private final BigDecimal defaultRatePerShare;

    public PlatformFeePolicy(
            @Value("${app.fees.default-per-share:0.004}") BigDecimal defaultRatePerShare) {
        validateRate(defaultRatePerShare);
        this.defaultRatePerShare = defaultRatePerShare;
    }

    public BigDecimal getDefaultRatePerShare() {
        return defaultRatePerShare;
    }

    public BigDecimal getDefaultRatePer10000Shares() {
        return defaultRatePerShare.movePointRight(4)
                .setScale(RATE_PER_10000_SHARES_SCALE);
    }

    public BigDecimal resolveRate(User user) {
        Long overrideUnits = user == null ? null : user.getPlatformFeePer10000SharesUnits();
        if (overrideUnits == null) {
            return defaultRatePerShare;
        }
        BigDecimal override = BigDecimal.valueOf(overrideUnits, RATE_STORAGE_SCALE);
        validateRate(override);
        return override;
    }

    public void validateOverridePer10000Shares(BigDecimal ratePer10000Shares) {
        if (ratePer10000Shares != null && (ratePer10000Shares.signum() < 0
                || ratePer10000Shares.scale() > RATE_PER_10000_SHARES_SCALE
                || ratePer10000Shares.precision() - ratePer10000Shares.scale() > 8)) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "每 10,000 股平台费必须是 0 到 99,999,999.9999 之间、最多 4 位小数的金额");
        }
    }

    public long toStorageUnitsPer10000Shares(BigDecimal ratePer10000Shares) {
        validateOverridePer10000Shares(ratePer10000Shares);
        return ratePer10000Shares.movePointRight(RATE_PER_10000_SHARES_SCALE).longValueExact();
    }

    public long toStorageUnitsPerShare(BigDecimal ratePerShare) {
        validateRate(ratePerShare);
        return ratePerShare.movePointRight(RATE_STORAGE_SCALE).longValueExact();
    }

    public BigDecimal fromStorageUnitsPer10000Shares(long units) {
        return BigDecimal.valueOf(units, RATE_PER_10000_SHARES_SCALE);
    }

    public BigDecimal fromStorageUnitsPerShare(long units) {
        BigDecimal ratePerShare = BigDecimal.valueOf(units, RATE_STORAGE_SCALE);
        validateRate(ratePerShare);
        return ratePerShare;
    }

    public BigDecimal calculateFee(BigDecimal quantity, BigDecimal ratePerShare) {
        validateRate(ratePerShare);
        return quantity.abs().multiply(ratePerShare).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    }

    private void validateRate(BigDecimal ratePerShare) {
        if (ratePerShare == null || ratePerShare.signum() < 0
                || ratePerShare.scale() > RATE_SCALE
                || ratePerShare.precision() - ratePerShare.scale() > 4) {
            throw new BusinessException(
                    ErrorCode.INVALID_ARGUMENT,
                    "每股平台费必须是 0 到 9999.99999999 之间、最多 8 位小数的金额");
        }
    }
}
