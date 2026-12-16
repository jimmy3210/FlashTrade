package com.tradex.flashtrade.broker.tastytrade;

import java.util.concurrent.atomic.AtomicLong;

import io.netty.util.AttributeKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;

import reactor.netty.http.client.HttpClient;

final class TastytradeWebClientBuilder {

    private static final Logger log = LoggerFactory.getLogger(TastytradeWebClientBuilder.class);
    private static final AtomicLong REQUEST_SEQUENCE = new AtomicLong();
    private static final AttributeKey<Long> CHANNEL_INITIALIZED_AT =
            AttributeKey.valueOf("flashtrade.tastytrade.channelInitializedAt");
    private static final AttributeKey<Boolean> FIRST_REQUEST =
            AttributeKey.valueOf("flashtrade.tastytrade.firstRequest");
    private static final AttributeKey<Long> REQUEST_STARTED_AT =
            AttributeKey.valueOf("flashtrade.tastytrade.requestStartedAt");
    private static final AttributeKey<Long> REQUEST_ID =
            AttributeKey.valueOf("flashtrade.tastytrade.requestId");
    private static final AttributeKey<String> REQUEST_METHOD =
            AttributeKey.valueOf("flashtrade.tastytrade.requestMethod");

    private TastytradeWebClientBuilder() {
    }

    static WebClient.Builder builder() {
        HttpClient httpClient = HttpClient.create()
                .doOnChannelInit((observer, channel, remoteAddress) -> {
                    channel.attr(CHANNEL_INITIALIZED_AT).set(System.nanoTime());
                    channel.attr(FIRST_REQUEST).set(true);
                })
                .doOnRequest((request, connection) -> {
                    long requestId = REQUEST_SEQUENCE.incrementAndGet();
                    var channel = connection.channel();
                    Long channelInitializedAt = channel.attr(CHANNEL_INITIALIZED_AT).get();
                    if (Boolean.TRUE.equals(channel.attr(FIRST_REQUEST).get())
                            && channelInitializedAt != null) {
                        channel.attr(FIRST_REQUEST).set(false);
                        log.debug(
                                "Tastytrade HTTP connection ready request_id={} method={} channel_to_request_ms={}",
                                requestId,
                                request.method().name(),
                                elapsedMillis(channelInitializedAt));
                    }
                    channel.attr(REQUEST_ID).set(requestId);
                    channel.attr(REQUEST_METHOD).set(request.method().name());
                    channel.attr(REQUEST_STARTED_AT).set(System.nanoTime());
                })
                .doOnResponse((response, connection) -> {
                    var channel = connection.channel();
                    Long requestStartedAt = channel.attr(REQUEST_STARTED_AT).getAndSet(null);
                    Long requestId = channel.attr(REQUEST_ID).getAndSet(null);
                    String method = channel.attr(REQUEST_METHOD).getAndSet(null);
                    if (requestStartedAt == null || requestId == null) return;
                    log.debug(
                            "Tastytrade HTTP response headers request_id={} method={} status={} request_to_headers_ms={}",
                            requestId,
                            method,
                            response.status().code(),
                            elapsedMillis(requestStartedAt));
                });
        return WebClient.builder().clientConnector(new ReactorClientHttpConnector(httpClient));
    }

    private static long elapsedMillis(long startedAt) {
        return (System.nanoTime() - startedAt) / 1_000_000;
    }
}
