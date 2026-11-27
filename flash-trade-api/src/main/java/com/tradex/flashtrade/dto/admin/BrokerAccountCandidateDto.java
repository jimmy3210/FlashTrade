package com.tradex.flashtrade.dto.admin;

public record BrokerAccountCandidateDto(
        String accountNo,
        String nickname,
        String accountType,
        String authorityLevel) {
}
