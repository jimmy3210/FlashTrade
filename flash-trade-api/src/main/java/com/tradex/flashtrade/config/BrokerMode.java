package com.tradex.flashtrade.config;

/**
 * 券商 Adapter 的连接模式。MOCK 是下游 API 测试替身，不负责模拟撮合或账户账本。
 */
public enum BrokerMode {
    /** 使用券商 API 测试替身，供隔离环境验证业务链路。 */
    MOCK,
    SANDBOX,
    PRODUCTION
}
