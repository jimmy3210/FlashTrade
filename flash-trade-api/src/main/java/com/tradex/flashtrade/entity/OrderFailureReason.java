package com.tradex.flashtrade.entity;

import java.util.Locale;

public enum OrderFailureReason {
    MARKET_CLOSED_OPENING_MARKET_ORDER(
            "MARKET_CLOSED_OPENING_MARKET_ORDER",
            "开仓市价单仅支持美股常规交易时段；盘前、盘后和夜盘请使用限价单"),
    INSUFFICIENT_BUYING_POWER(
            "INSUFFICIENT_BUYING_POWER", "账户购买力不足，请减少订单数量"),
    REQUEST_RATE_LIMITED(
            "REQUEST_RATE_LIMITED", "请求太频繁，请稍后再试"),
    BROKER_CONNECTION_FAILED(
            "BROKER_CONNECTION_FAILED", "交易服务连接失败，请稍后重试"),
    BROKER_UNAVAILABLE(
            "BROKER_UNAVAILABLE", "交易服务暂时不可用，请稍后重试"),
    ACCOUNT_RISK_BLOCKED(
            "ACCOUNT_RISK_BLOCKED", "账户当前不可交易，请联系管理员"),
    ACCOUNT_OPERATION_IN_PROGRESS(
            "ACCOUNT_OPERATION_IN_PROGRESS", "账户正在执行其他交易操作，请稍后重试"),
    ORDER_RECORD_UNAVAILABLE(
            "ORDER_RECORD_UNAVAILABLE", "订单暂时无法保存，请稍后重试"),
    ORDER_CHECK_FAILED(
            "ORDER_CHECK_FAILED", "下单前检查未通过，请检查订单信息和账户权限"),
    OPPOSITE_SIDE_ORDER_ACTIVE(
            "OPPOSITE_SIDE_ORDER_ACTIVE", "同一标的存在方向相反的未完成订单，请先处理后再提交"),
    INVALID_PRICE(
            "INVALID_PRICE", "订单价格不符合要求，请检查价格精度和报价"),
    INVALID_ORDER(
            "INVALID_ORDER", "订单信息无效，请检查后重试"),
    BROKER_REJECTED(
            "BROKER_REJECTED", "订单未被接受，请检查订单信息或账户权限");

    private final String code;
    private final String detail;

    OrderFailureReason(String code, String detail) {
        this.code = code;
        this.detail = detail;
    }

    public String getCode() {
        return code;
    }

    public String getDetail() {
        return detail;
    }

    public static OrderFailureReason fromCode(String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        for (OrderFailureReason reason : values()) {
            if (reason.code.equals(code)) {
                return reason;
            }
        }
        return BROKER_REJECTED;
    }

    public static String detailForCode(String code) {
        OrderFailureReason reason = fromCode(code);
        return reason == null ? null : reason.detail;
    }

    public static OrderFailureReason fromMessage(String message) {
        if (message == null || message.isBlank()) {
            return BROKER_REJECTED;
        }

        String normalized = message.toLowerCase(Locale.ROOT);
        if (containsAny(normalized, "tif_no_after_hours_opening_market_orders",
                "美股休市", "美股开盘期间", "market closed",
                "休市时段不接受开仓市价单", "盘前、盘后及夜盘仅支持限价单")) {
            return MARKET_CLOSED_OPENING_MARKET_ORDER;
        }
        if (containsAny(normalized, "insufficient_buying_power", "购买力不足",
                "insufficient buying power")) {
            return INSUFFICIENT_BUYING_POWER;
        }
        if (containsAny(normalized, "too_many_requests", "rate limit",
                "请求频率过高", "请求太频繁")) {
            return REQUEST_RATE_LIMITED;
        }
        if (containsAny(normalized, "connectexception", "connection refused",
                "connection timed out", "无法连接", "连接失败", "连接不可用", "未能连接")) {
            return BROKER_CONNECTION_FAILED;
        }
        if (containsAny(normalized, "broker_unavailable", "service unavailable",
                "upstream", "预检服务异常", "服务暂时不可用")) {
            return BROKER_UNAVAILABLE;
        }
        if (containsAny(normalized, "account_risk_blocked", "风控禁止",
                "账户已被风控")) {
            return ACCOUNT_RISK_BLOCKED;
        }
        if (containsAny(normalized, "一键平仓", "执行其他交易操作",
                "操作正在进行")) {
            return ACCOUNT_OPERATION_IN_PROGRESS;
        }
        if (containsAny(normalized, "订单记录无法保存", "订单记录暂时无法保存")) {
            return ORDER_RECORD_UNAVAILABLE;
        }
        if (containsAny(normalized, "illegal_buy_and_sell_on_same_symbol",
                "cannot buy and sell against the same symbol",
                "同一标的存在方向相反的未完成订单")) {
            return OPPOSITE_SIDE_ORDER_ACTIVE;
        }
        if (containsAny(normalized, "下单前检查", "订单预检", "订单预览失败", "preflight",
                "购买力")) {
            return ORDER_CHECK_FAILED;
        }
        if (containsAny(normalized, "invalid_price", "price tick is invalid",
                "订单价格不符合券商要求", "订单价格不符合要求")) {
            return INVALID_PRICE;
        }
        if (containsAny(normalized, "invalid order", "订单参数无效",
                "订单信息无效")) {
            return INVALID_ORDER;
        }
        return BROKER_REJECTED;
    }

    private static boolean containsAny(String value, String... candidates) {
        for (String candidate : candidates) {
            if (value.contains(candidate)) {
                return true;
            }
        }
        return false;
    }
}
