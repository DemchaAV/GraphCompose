package com.demcha.compose.document.templates.invoice.presets;

import java.math.BigDecimal;

/**
 * How the Metered invoice writes its figures.
 */
final class MeteredText {

    private MeteredText() {
    }

    /**
     * A rate or an amount behind its currency code, the way every figure on the sheet is
     * written, at the precision the author gave it.
     *
     * <p>Metered rates are fractions of a currency unit — an hour of compute at
     * 0.0680 rounds to 0.07 at two places, which is a different price and multiplies
     * out to a different bill.</p>
     */
    static String codedMoney(String currencyCode, BigDecimal value) {
        return code(currencyCode, InvoiceFigures.money(currencyCode, value));
    }

    /** A count and the thing it counts, or the count alone when the line names no unit. */
    static String quantityWithUnit(BigDecimal value, String unit) {
        BigDecimal stripped = value.stripTrailingZeros();
        String written = stripped.scale() <= 0
                ? stripped.toBigInteger().toString()
                : stripped.toPlainString();
        return unit == null || unit.isBlank() ? written : written + " " + unit;
    }

    private static String code(String currencyCode, String written) {
        return currencyCode == null || currencyCode.isBlank()
                ? written
                : currencyCode.trim() + " " + written;
    }
}
