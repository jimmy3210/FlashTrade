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

    private final BigDecimal defaultRatePerShare;

    public PlatformFeePolicy(
            @Value("${app.fees.default-per-share:0.004}") BigDecimal defaultRatePerShare) {
        validateRate(defaultRatePerShare);
        this.defaultRatePerShare = defaultRatePerShare;
    }

    public BigDecimal getDefaultRatePerShare() {
        return defaultRatePerShare;
    }

    public BigDecimal resolveRate(User user) {
        BigDecimal override = user == null ? null : user.getPlatformFeePerShare();
        if (override == null) {
            return defaultRatePerShare;
        }
        validateRate(override);
        return override;
    }

    public BigDecimal calculateFee(BigDecimal quantity, BigDecimal ratePerShare) {
        validateRate(ratePerShare);
        return quantity.abs().multiply(ratePerShare).setScale(AMOUNT_SCALE, RoundingMode.HALF_UP);
    }

    public void validateOverride(BigDecimal ratePerShare) {
        if (ratePerShare != null) {
            validateRate(ratePerShare);
        }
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
