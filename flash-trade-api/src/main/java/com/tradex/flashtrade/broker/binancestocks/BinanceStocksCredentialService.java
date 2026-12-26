package com.tradex.flashtrade.broker.binancestocks;

import org.springframework.stereotype.Service;

import com.tradex.flashtrade.config.BrokerMode;
import com.tradex.flashtrade.exception.BrokerApiException;
import com.tradex.flashtrade.service.BrokerAccountCredentialStore;

@Service
public class BinanceStocksCredentialService {

    public static final String BROKER_NAME = "BINANCE_STOCKS";

    private final BrokerAccountCredentialStore credentialStore;

    public BinanceStocksCredentialService(
            BrokerAccountCredentialStore credentialStore) {
        this.credentialStore = credentialStore;
    }

    public String getApiKey(String accountId, BrokerMode mode) {
        return getCredential(accountId, mode, "API_KEY");
    }

    public String getSecretKey(String accountId, BrokerMode mode) {
        return getCredential(accountId, mode, "API_SECRET");
    }

    private String getCredential(
            String accountId,
            BrokerMode mode,
            String credentialType) {
        if (mode != BrokerMode.PRODUCTION) {
            throw new BrokerApiException(
                    BROKER_NAME,
                    401,
                    "Binance Stocks 账户仅支持 LIVE 外部凭证");
        }
        return credentialStore.getAccessTokenForBrokerAccount(
                BROKER_NAME,
                accountId,
                "LIVE",
                credentialType);
    }
}
