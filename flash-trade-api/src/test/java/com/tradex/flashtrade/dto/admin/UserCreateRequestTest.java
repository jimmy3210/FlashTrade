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
                "{\"platformFeePerShare\":null}", UserCreateRequest.class);

        assertThat(omitted.isPlatformFeePerShareSpecified()).isFalse();
        assertThat(cleared.isPlatformFeePerShareSpecified()).isTrue();
        assertThat(cleared.getPlatformFeePerShare()).isNull();
    }
}
