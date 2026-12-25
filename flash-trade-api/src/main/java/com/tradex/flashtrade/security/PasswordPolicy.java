package com.tradex.flashtrade.security;

import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;

import java.util.Locale;

public final class PasswordPolicy {

    private static final int MIN_IDENTITY_LENGTH_FOR_SUBSTRING_MATCH = 4;

    private PasswordPolicy() {}

    public static boolean containsIdentity(String password, String... identities) {
        if (password == null || password.isEmpty()) {
            return false;
        }

        String normalizedPassword = password.toLowerCase(Locale.ROOT);
        for (String identity : identities) {
            if (identity == null || identity.isBlank()) {
                continue;
            }
            String trimmedIdentity = identity.trim();
            String normalizedIdentity = trimmedIdentity.toLowerCase(Locale.ROOT);
            if (normalizedPassword.equals(normalizedIdentity)
                    || (trimmedIdentity.length() >= MIN_IDENTITY_LENGTH_FOR_SUBSTRING_MATCH
                    && normalizedPassword.contains(normalizedIdentity))) {
                return true;
            }
        }
        return false;
    }

    public static void validateUserPassword(String password, String username, String userId) {
        if (containsIdentity(password, username, userId)) {
            throw new BusinessException(
                    ErrorCode.PASSWORD_CONTAINS_IDENTITY,
                    "密码不能与用户名或登录 ID 相同；长度至少 4 位的完整用户名或登录 ID 不能出现在密码中");
        }
    }
}
