package com.tradex.flashtrade.exception;

import static org.assertj.core.api.Assertions.assertThat;

import com.tradex.flashtrade.dto.common.ApiResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletResponse;

class GlobalExceptionHandlerTraceIdTest {

    private final GlobalExceptionHandler exceptionHandler = new GlobalExceptionHandler();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void businessErrorUsesSameTraceIdInHeaderAndResponseBody() throws Exception {
        MDC.put("traceId", "request-trace-42");
        MockHttpServletResponse response = new MockHttpServletResponse();

        ApiResponse<ApiResponse.ErrorData> body = exceptionHandler
                .handleBusiness(new BusinessException(ErrorCode.INVALID_CREDENTIALS), response)
                .getBody();

        assertThat(response.getHeader("X-Trace-Id")).isEqualTo("request-trace-42");
        assertThat(body.code()).isEqualTo(ErrorCode.INVALID_CREDENTIALS.getCode());
        assertThat(body.data().traceId())
                .isEqualTo(response.getHeader("X-Trace-Id"));
    }

    @Test
    void businessErrorCreatesTraceIdWhenMdcIsMissing() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        ApiResponse<ApiResponse.ErrorData> body = exceptionHandler
                .handleBusiness(new BusinessException(ErrorCode.INVALID_CREDENTIALS), response)
                .getBody();

        String responseTraceId = response.getHeader("X-Trace-Id");
        assertThat(responseTraceId).matches("[0-9a-f]{16}");
        assertThat(body.data().traceId()).isEqualTo(responseTraceId);
    }

    @Test
    void brokerRejectionPreservesUnprocessableEntityStatus() throws Exception {
        MDC.put("traceId", "provider-rejection-trace");
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = exceptionHandler.handleBrokerApi(
                new BrokerApiException("TASTYTRADE", 422, "provider rejection"),
                response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(result.getHeaders()).doesNotContainKey("Retry-After");
        assertThat(result.getBody().code()).isEqualTo(ErrorCode.BROKER_REJECTED.getCode());
        assertThat(result.getBody().message()).isEqualTo(ErrorCode.BROKER_REJECTED.getMessage());
        assertThat(result.getBody().data().traceId()).isEqualTo("provider-rejection-trace");
    }

    @Test
    void brokerServerErrorRemainsServiceUnavailable() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = exceptionHandler.handleBrokerApi(
                new BrokerApiException("TASTYTRADE", 500, "provider error"),
                response);

        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(result.getHeaders().getFirst("Retry-After")).isEqualTo("30");
        assertThat(result.getBody().code()).isEqualTo(ErrorCode.BROKER_UNAVAILABLE.getCode());
        assertThat(result.getBody().message()).isEqualTo("暂时不可用");
        assertThat(result.getBody().message()).doesNotContain("TASTYTRADE");
    }

    @Test
    void businessErrorDoesNotExposeProviderDetails() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        var result = exceptionHandler.handleBusiness(
                new BusinessException(ErrorCode.TOO_MANY_REQUESTS, "Tastytrade 请求繁忙"),
                response);

        assertThat(result.getBody().message()).isEqualTo("请求繁忙，请稍后重试");
        assertThat(result.getBody().message()).doesNotContain("Tastytrade");
    }
}
