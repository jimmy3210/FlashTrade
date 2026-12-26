package com.tradex.flashtrade.security;

import com.tradex.flashtrade.exception.BusinessException;
import com.tradex.flashtrade.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PasswordPolicyTest {

    @Test
    void matchesUsernameOrLoginIdCaseInsensitivelyWhenEmbeddedInPassword() {
        assertThat(PasswordPolicy.containsIdentity(
                "Strong-TRADER-LOGIN-91!", "trader-login")).isTrue();
        assertThat(PasswordPolicy.containsIdentity(
                "Strong-Alice-91!", "trader-login", "alice")).isTrue();
    }

    @Test
    void shortIdentityCannotEqualPasswordButMayAppearAsSubstring() {
        assertThat(PasswordPolicy.containsIdentity("xy", "XY")).isTrue();
        assertThat(PasswordPolicy.containsIdentity("Strong-XY-Password-91!", "xy")).isFalse();
    }

    @Test
    void fourCharacterIdentityIsRejectedWhenEmbeddedInPassword() {
        assertThat(PasswordPolicy.containsIdentity(
                "Strong-ABCD-91!", "abcd")).isTrue();
    }

    @Test
    void ignoresMissingIdentityValues() {
        assertThat(PasswordPolicy.containsIdentity(
                "Strong-Password-91!", null, "  ")).isFalse();
    }

    @Test
    void validationReturnsDedicatedErrorWithoutEchoingIdentity() {
        assertThatThrownBy(() ->
                PasswordPolicy.validateUserPassword(
                        "Strong-TRADER-LOGIN-91!", "Trader Name", "trader-login"))
                .isInstanceOf(BusinessException.class)
                .satisfies(error -> {
                    BusinessException businessError = (BusinessException) error;
                    assertThat(businessError.getErrorCode())
                            .isEqualTo(ErrorCode.PASSWORD_CONTAINS_IDENTITY);
                    assertThat(businessError.getMessage())
                            .doesNotContain("trader-login", "Trader Name");
                });
    }
}
