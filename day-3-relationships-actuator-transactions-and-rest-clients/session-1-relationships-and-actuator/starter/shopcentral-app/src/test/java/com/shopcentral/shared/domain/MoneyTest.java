package com.shopcentral.shared.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void aPercentageIsRoundedHalfUpToTheMinorUnit() {
        assertThat(Money.of("INR", 877_125).percent(10)).isEqualTo(Money.of("INR", 87_713));
        assertThat(Money.of("GBP", 999).percent(5)).isEqualTo(Money.of("GBP", 50));
    }

    @Test
    void amountsOfTwoCurrenciesDoNotAddUp() {
        assertThatThrownBy(() -> Money.of("INR", 100).plus(Money.of("GBP", 100)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
