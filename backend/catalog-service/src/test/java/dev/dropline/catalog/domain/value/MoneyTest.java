package dev.dropline.catalog.domain.value;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;

class MoneyTest {

    @Test
    void shouldKeepAValidAmount() {
        assertThat(new Money(4500, "EUR")).isEqualTo(new Money(4500, "EUR"));
    }

    @Test
    void shouldNormaliseTheCurrency() {
        assertThat(new Money(100, "eur").currency()).isEqualTo("EUR");
        assertThat(new Money(100, null).currency()).as("default").isEqualTo("EUR");
    }

    @Test
    void shouldAllowZero() {
        assertThat(new Money(0, "EUR").cents()).isZero();
    }

    @Test
    void shouldRejectNegativeAmounts() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Money(-1, "EUR"))
                .withMessage("Money amount cannot be negative");
    }

    @Test
    void shouldRejectUnknownCurrencies() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Money(100, "ZZZ"))
                .withMessage("Invalid currency: ZZZ");
    }
}
