package com.tradex.flashtrade.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OrderFailureReasonTest {

    @Test
    void mapsTastytradeMarketClosedCodeToReadableDetail() {
        OrderFailureReason reason = OrderFailureReason.fromMessage(
                "code=tif_no_after_hours_opening_market_orders");

        assertThat(reason.getCode()).isEqualTo("MARKET_CLOSED_OPENING_MARKET_ORDER");
        assertThat(reason.getDetail())
                .isEqualTo("开仓市价单仅支持美股常规交易时段；盘前、盘后和夜盘请使用限价单");
        assertThat(OrderFailureReason.fromCode(reason.getCode())).isEqualTo(reason);
        assertThat(OrderFailureReason.fromMessage("美股开盘期间才能提交开仓市价单"))
                .isEqualTo(reason);
    }

    @Test
    void mapsLocallyRejectedExtendedHoursMarketOrdersToTheSpecificReason() {
        assertThat(OrderFailureReason.fromMessage(
                "Tastytrade 盘前、盘后及夜盘仅支持限价单；市价单未发送"))
                .isEqualTo(OrderFailureReason.MARKET_CLOSED_OPENING_MARKET_ORDER);
        assertThat(OrderFailureReason.fromMessage(
                "Tastytrade 休市时段不接受开仓市价单；订单未发送"))
                .isEqualTo(OrderFailureReason.MARKET_CLOSED_OPENING_MARKET_ORDER);
    }

    @Test
    void mapsCommonBuyingPowerAndRateLimitMessages() {
        assertThat(OrderFailureReason.fromMessage("insufficient_buying_power"))
                .isEqualTo(OrderFailureReason.INSUFFICIENT_BUYING_POWER);
        assertThat(OrderFailureReason.fromMessage("请求频率过高，订单未发送"))
                .isEqualTo(OrderFailureReason.REQUEST_RATE_LIMITED);
        assertThat(OrderFailureReason.fromMessage("券商连接不可用，订单未发送"))
                .isEqualTo(OrderFailureReason.BROKER_CONNECTION_FAILED);
        assertThat(OrderFailureReason.fromMessage("E*TRADE 订单预览失败"))
                .isEqualTo(OrderFailureReason.ORDER_CHECK_FAILED);
    }

    @Test
    void mapsInvalidBrokerPriceToAUsefulSafeDetail() {
        assertThat(OrderFailureReason.fromMessage("code=invalid_price"))
                .isEqualTo(OrderFailureReason.INVALID_PRICE);
        assertThat(OrderFailureReason.fromCode("INVALID_PRICE").getDetail())
                .isEqualTo("订单价格不符合要求，请检查价格精度和报价");
    }

    @Test
    void mapsOpposingOrdersOnTheSameSymbolToAnActionableSafeDetail() {
        OrderFailureReason reason = OrderFailureReason.fromMessage(
                "code=illegal_buy_and_sell_on_same_symbol");

        assertThat(reason.getCode()).isEqualTo("OPPOSITE_SIDE_ORDER_ACTIVE");
        assertThat(reason.getDetail())
                .isEqualTo("同一标的存在方向相反的未完成订单，请先处理后再提交");
    }

    @Test
    void usesSafeGenericDetailForUnknownBrokerRejections() {
        OrderFailureReason reason = OrderFailureReason.fromMessage(
                "vendor private error payload");

        assertThat(reason).isEqualTo(OrderFailureReason.BROKER_REJECTED);
        assertThat(reason.getDetail()).isEqualTo("订单未被接受，请检查订单信息或账户权限");
    }
}
