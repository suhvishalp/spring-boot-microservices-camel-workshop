package com.shopcentral.shared.domain;

/** An amount in minor units (paise, pence) of one currency. */
public record Money(String currencyCode, long centAmount) {

    public Money {
        if (currencyCode == null || currencyCode.length() != 3) {
            throw new IllegalArgumentException("A currency code has three letters, not '" + currencyCode + "'");
        }
    }

    public static Money of(String currencyCode, long centAmount) {
        return new Money(currencyCode, centAmount);
    }

    public static Money zero(String currencyCode) {
        return new Money(currencyCode, 0);
    }

    public Money plus(Money other) {
        return new Money(currencyCode, centAmount + sameCurrency(other).centAmount);
    }

    public Money minus(Money other) {
        return new Money(currencyCode, centAmount - sameCurrency(other).centAmount);
    }

    public Money times(int quantity) {
        return new Money(currencyCode, centAmount * quantity);
    }

    /** {@code percent} of this amount, rounded half up to the minor unit. */
    public Money percent(int percent) {
        return new Money(currencyCode, (centAmount * percent + 50) / 100);
    }

    public boolean isAtLeast(long minimumCentAmount) {
        return centAmount >= minimumCentAmount;
    }

    private Money sameCurrency(Money other) {
        if (!currencyCode.equals(other.currencyCode)) {
            throw new IllegalArgumentException("Cannot combine " + currencyCode + " and " + other.currencyCode);
        }
        return other;
    }
}
