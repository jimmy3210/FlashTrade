package com.tradex.flashtrade.dto.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class UserCreateRequestTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void distinguishesAnOmittedFeeFromAnExplicitNullFee() throws Exception {
        UserCreateRequest omitted = objectMapper.readValue("{}", UserCreateRequest.class);
        UserCreateRequest cleared = objectMapper.readValue(
                "{\"platformFeePer10000Shares\":null}", UserCreateRequest.class);

        assertThat(omitted.isPlatformFeeRateSpecified()).isFalse();
        assertThat(cleared.isPlatformFeeRateSpecified()).isTrue();
        assertThat(cleared.getPlatformFeePer10000Shares()).isNull();
    }

    @Test
    void convertsLegacyPerShareRequestToTheNewRateUnit() throws Exception {
        UserCreateRequest request = objectMapper.readValue(
                "{\"platformFeePerShare\":0.00400001}", UserCreateRequest.class);

        assertThat(request.getRequestedPlatformFeePer10000Shares())
                .isEqualByComparingTo("40.0001");
    }
}
